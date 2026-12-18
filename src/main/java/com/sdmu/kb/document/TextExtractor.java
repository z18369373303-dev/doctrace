package com.sdmu.kb.document;

import com.sdmu.kb.common.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.extractor.WordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 文档正文提取：PDF 使用 PDFBox 逐页提取并保留页码；Word 使用 Apache POI；TXT 自动识别 UTF-8 / GBK。
 *
 * 智能切分增强（阶段 8）：
 *   - DOCX 表格 → 转 Markdown 表格，作为独立 TABLE slice（不与正文合并）
 *   - PDF 启发式表格 → 检测到 ≥3 列对齐行时抽成 Markdown，作为独立 TABLE slice
 *   - TXT/DOC fenced code block (```) + 缩进代码块 → 独立 CODE_BLOCK slice（不被 heading 层合并）
 *   - 统一 heading 识别层 → 只对 PARAGRAPH slice 做段落合并；TABLE/CODE_BLOCK 原样保留
 */
@Slf4j
@Component
public class TextExtractor {

    /** 从 1 开始的章节式标题识别（如 "1 绪论"、"3.2 数据模型"、"第 2 章 ..."） */
    private static final Pattern HEADING_PATTERN = Pattern.compile(
            "^\\s*(第\\s*\\d+\\s*[章节部分篇]|[0-9]+(\\.[0-9]+)*[、.\\s]\\S{2,30})\\s*$");

    /** fenced code block 起始/结束：``` 或 ~~~ 后可选语言名 */
    private static final Pattern FENCE_START = Pattern.compile("^\\s*```.*$|^\\s*~~~.*$");
    private static final Pattern FENCE_END   = Pattern.compile("^\\s*```\\s*$|^\\s*~~~\\s*$");

    /** 缩进代码块：连续 ≥4 空格或 ≥2 个 tab 开头 */
    private static final Pattern INDENT_CODE = Pattern.compile("^[\\s]{4,}.+$|^\\t{2,}.+$");

    /** 判定 PDF 行是表格列的最小 tab 数 / 对齐空格数 */
    private static final int MIN_TABLE_COLUMNS = 3;

    // ============================================================
    // 旧接口兼容
    // ============================================================

    public String extract(Path file, String fileType) throws IOException {
        List<DocumentSlice> slices = extractSlices(file, fileType);
        StringBuilder sb = new StringBuilder();
        for (DocumentSlice s : slices) sb.append(s.text()).append('\n');
        String normalized = normalize(sb.toString());
        if (normalized.length() < 10) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "文档内容为空或无法解析，请检查文件");
        }
        return normalized;
    }

    // ============================================================
    // 主入口：extractSlices —— 按文件类型分发
    // ============================================================

    public List<DocumentSlice> extractSlices(Path file, String fileType) throws IOException {
        List<DocumentSlice> raw = switch (fileType.toLowerCase()) {
            case "pdf"  -> extractPdfSlices(file);
            case "docx" -> extractDocxSlices(file);
            case "doc"  -> List.of(new DocumentSlice(extractDocRaw(file), 0, "doc"));
            case "txt"  -> List.of(new DocumentSlice(extractTxt(file), 0, "txt"));
            default -> throw new BusinessException("不支持的文件类型：" + fileType);
        };

        // 跨 slice 的统一处理：规范化 + 过滤空 slice + heading 逐段落识别（仅对 PARAGRAPH）
        return applyHeadingLayer(raw);
    }

    // ============================================================
    // 统一 heading 识别层 —— 只对 PARAGRAPH 做段落合并；TABLE/CODE_BLOCK 原样保留
    // ============================================================

    private List<DocumentSlice> applyHeadingLayer(List<DocumentSlice> raw) {
        List<DocumentSlice> result = new ArrayList<>();
        String curHeading = null;

        for (DocumentSlice s : raw) {
            String normalizedText = normalize(s.text());

            // ===== 非 PARAGRAPH：跳过 heading 层，直接输出（但继承最近 heading 作为其归属） =====
            if (!DocumentSlice.SliceType.PARAGRAPH.equals(s.sliceType())) {
                if (!normalizedText.isBlank()) {
                    result.add(new DocumentSlice(normalizedText, s.pageIndex(), curHeading, s.fileType(), s.sliceType()));
                }
                continue;
            }

            // ===== 行级别切分 → 合并表格 → 段落级处理 =====
            String[] rawLines = normalizedText.split("\n");

            // 第一轮：把连续 Markdown 表格行合并成一个 paragraph
            List<String> mergedParas = new ArrayList<>();
            StringBuilder tableBuf = new StringBuilder();
            for (String rawLine : rawLines) {
                String line = rawLine.trim();
                if (isMarkdownTableLine(line)) {
                    if (tableBuf.length() > 0) tableBuf.append('\n');
                    tableBuf.append(line);
                } else {
                    if (tableBuf.length() >= 10) {
                        mergedParas.add(tableBuf.toString());
                        tableBuf.setLength(0);
                    }
                    if (!line.isEmpty()) mergedParas.add(line);
                }
            }
            if (tableBuf.length() >= 10) mergedParas.add(tableBuf.toString());

            // 第二轮：在合并后的段落里做 heading / fenced code / 缩进代码 / 正文切分
            StringBuilder curParaBuf = new StringBuilder();
            boolean inFencedCode = false;
            StringBuilder codeBuf = new StringBuilder();

            for (String para : mergedParas) {
                String trimmed = para.trim();
                if (trimmed.isEmpty()) continue;

                // --- fenced code block 检测 ---
                if (FENCE_START.matcher(trimmed).matches() && !inFencedCode) {
                    flushPara(curParaBuf, result, s, curHeading);
                    curParaBuf.setLength(0);
                    codeBuf.setLength(0);
                    codeBuf.append(trimmed).append('\n');
                    inFencedCode = true;
                    continue;
                }
                if (inFencedCode) {
                    codeBuf.append(trimmed).append('\n');
                    if (FENCE_END.matcher(trimmed).matches()) {
                        String code = codeBuf.toString().trim();
                        if (code.length() >= 5) {
                            result.add(new DocumentSlice(code, s.pageIndex(), curHeading,
                                    s.fileType(), DocumentSlice.SliceType.CODE_BLOCK));
                        }
                        codeBuf.setLength(0);
                        inFencedCode = false;
                    }
                    continue;
                }

                // --- 合并后的 markdown 表格 → 作为 TABLE slice ---
                // mergedParas 里表格是合并成了一个多行字符串（\n 连接）
                if (countMarkdownTableLines(trimmed) >= 2) {
                    flushPara(curParaBuf, result, s, curHeading);
                    curParaBuf.setLength(0);
                    result.add(new DocumentSlice(trimmed, s.pageIndex(), curHeading,
                            s.fileType(), DocumentSlice.SliceType.TABLE));
                    continue;
                }

                // --- heading 检测 ---
                boolean looksLikeHeading = HEADING_PATTERN.matcher(trimmed).matches()
                        && trimmed.length() <= 40;
                if (looksLikeHeading) {
                    flushPara(curParaBuf, result, s, curHeading);
                    curParaBuf.setLength(0);
                    curHeading = trimmed;
                    continue;
                }

                // --- 普通段落累积 ---
                if (curParaBuf.length() > 0) curParaBuf.append('\n');
                curParaBuf.append(trimmed);
            }

            // flush 最后一段正文
            flushPara(curParaBuf, result, s, curHeading);
            // 未闭合的 fenced code
            if (codeBuf.length() >= 5) {
                result.add(new DocumentSlice(codeBuf.toString().trim(), s.pageIndex(), curHeading,
                        s.fileType(), DocumentSlice.SliceType.CODE_BLOCK));
            }
        }

        if (result.isEmpty()) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "文档内容为空或无法解析，请检查文件");
        }
        return result;
    }

    /** 判断一段文本是否每行都是缩进代码（缩进 ≥4 空格或 ≥2 tab） */
    private static boolean isAllIndented(String text) {
        String[] lines = text.split("\n");
        if (lines.length < 2) return false;
        int indentCount = 0;
        for (String line : lines) {
            if (line.isBlank()) continue;
            if (INDENT_CODE.matcher(line).matches()) indentCount++;
        }
        return indentCount >= 2 && indentCount >= lines.length * 0.8;
    }

    private static boolean endsWithIndentOnly(String text) {
        int idx = text.lastIndexOf('\n');
        String last = idx >= 0 ? text.substring(idx + 1) : text;
        return INDENT_CODE.matcher(last).matches();
    }

    /** 把累积的正文缓冲区 flush 为 PARAGRAPH slice（≥ 10 字符才输出） */
    private static void flushPara(StringBuilder buf, List<DocumentSlice> out, DocumentSlice template, String heading) {
        if (buf.length() >= 10) {
            out.add(new DocumentSlice(buf.toString().trim(), template.pageIndex(),
                    heading, template.fileType()));
        }
        buf.setLength(0);
    }

    /** 判断单行是否为 Markdown 表格行（以 | 开头并以 | 结尾，或包含 |） */
    private static boolean isMarkdownTableLine(String trimmed) {
        if (trimmed == null || trimmed.isBlank()) return false;
        return trimmed.startsWith("|") && trimmed.endsWith("|") && trimmed.length() >= 3;
    }

    /** 统计一段文本中 Markdown 表格行的数量 */
    private static int countMarkdownTableLines(String text) {
        if (text == null) return 0;
        int n = 0;
        for (String l : text.split("\n")) {
            if (isMarkdownTableLine(l.trim())) n++;
        }
        return n;
    }

    /** 取文本最后一行（不含尾部换行） */
    private static String lastLine(String text) {
        if (text == null) return "";
        int idx = text.lastIndexOf('\n');
        return idx >= 0 ? text.substring(idx + 1) : text;
    }

    /**
     * 把连续的 Markdown 表格行合并成一个"伪段落"（中间的空行忽略）。
     * 表格行之间用 \n\n 连接，这样后面的 split("\n+") 会把整张表格作为一个 paragraph。
     */
    private static String mergeConsecutiveTableLines(String text) {
        if (text == null || text.isBlank()) return text;
        String[] lines = text.split("\n");
        StringBuilder out = new StringBuilder();
        StringBuilder tableBuf = new StringBuilder();
        boolean inTable = false;

        for (String rawLine : lines) {
            String line = rawLine.trim();
            boolean isTableLine = isMarkdownTableLine(line);

            if (isTableLine) {
                if (!inTable) {
                    inTable = true;
                    // 表格开始前先确保有空行分隔
                    if (out.length() > 0 && !out.toString().endsWith("\n\n")) out.append("\n\n");
                }
                if (tableBuf.length() > 0) tableBuf.append('\n');
                tableBuf.append(line);
            } else {
                if (inTable) {
                    // 表格结束 —— flush 到 out，末尾确保 \n\n 让 split 把整张表格当一段
                    if (out.length() > 0 && !out.toString().endsWith("\n\n")) out.append("\n\n");
                    out.append(tableBuf).append("\n\n");
                    tableBuf.setLength(0);
                    inTable = false;
                }
                // 非空行直接输出
                if (!line.isEmpty()) {
                    if (out.length() > 0 && !out.toString().endsWith("\n")) out.append('\n');
                    out.append(line);
                }
            }
        }
        // flush 末尾表格
        if (inTable && tableBuf.length() > 0) {
            if (out.length() > 0 && !out.toString().endsWith("\n\n")) out.append("\n\n");
            out.append(tableBuf);
        }
        return out.toString().trim();
    }

    // ============================================================
    // PDF —— 逐页 slice + 启发式表格识别
    // ============================================================

    private List<DocumentSlice> extractPdfSlices(Path file) throws IOException {
        List<DocumentSlice> out = new ArrayList<>();
        try (PDDocument document = PDDocument.load(file.toFile())) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            int totalPages = document.getNumberOfPages();
            for (int i = 1; i <= totalPages; i++) {
                document.getPage(i - 1); // 确保页存在
                stripper.setStartPage(i);
                stripper.setEndPage(i);
                String pageText = normalize(stripper.getText(document));
                if (pageText.isBlank()) continue;

                // 尝试抽表格
                List<String> tableGroups = extractHeuristicTables(pageText);
                if (!tableGroups.isEmpty()) {
                    // 把表格从正文中移除，剩余文本作为 PARAGRAPH
                    String body = removeTables(pageText, tableGroups);
                    if (!body.isBlank()) {
                        out.add(new DocumentSlice(body, i, "pdf"));
                    }
                    for (String mdTable : tableGroups) {
                        out.add(new DocumentSlice(mdTable, i, null, "pdf", DocumentSlice.SliceType.TABLE));
                    }
                } else {
                    out.add(new DocumentSlice(pageText, i, "pdf"));
                }
            }
        }
        return out;
    }

    /**
     * 启发式：检测文本中包含 ≥3 列的表格区域，返回 Markdown 表格字符串列表。
     * 判定：连续 ≥2 行，每行有 ≥2 个水平制表符，或者有明显列对齐（同一位置多列内容）。
     */
    private List<String> extractHeuristicTables(String text) {
        List<String> tables = new ArrayList<>();
        String[] lines = text.split("\n+");
        List<String> buf = new ArrayList<>();

        for (String line : lines) {
            // 统计水平制表符或明显列数
            int colsByTab = countOccurrences(line, '\t') + 1;
            // 用多空格 / 纯数字对齐做第二信号
            int colsBySpace = countColumnGaps(line);

            int cols = Math.max(colsByTab, colsBySpace);
            if (cols >= MIN_TABLE_COLUMNS && !line.isBlank()) {
                buf.add(line);
            } else {
                if (buf.size() >= 2) {
                    tables.add(linesToMarkdown(buf));
                }
                buf.clear();
            }
        }
        if (buf.size() >= 2) {
            tables.add(linesToMarkdown(buf));
        }
        return tables;
    }

    private String removeTables(String text, List<String> tables) {
        String result = text;
        for (String t : tables) {
            // 从 Markdown 表格还原出原始行集合做移除
            String[] mdLines = t.split("\n");
            StringBuilder origBlock = new StringBuilder();
            for (int i = 0; i < mdLines.length; i++) {
                String cellLine = mdLines[i].replace("|", "").trim();
                origBlock.append(cellLine).append(i < mdLines.length - 1 ? "\n" : "");
            }
            // 简单地按行移除（宽松匹配）
            result = result.replace(origBlock.toString(), "");
        }
        return result.trim();
    }

    private static int countOccurrences(String s, char c) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == c) n++;
        return n;
    }

    /**
     * 估算一行文本的列数：把 ≥2 个连续空格视为列间间隙。
     */
    private static int countColumnGaps(String line) {
        if (line == null || line.isBlank()) return 0;
        int gaps = 0;
        boolean inSpace = false;
        int spaceRun = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == ' ') {
                spaceRun++;
                inSpace = true;
            } else {
                if (inSpace && spaceRun >= 2) gaps++;
                spaceRun = 0;
                inSpace = false;
            }
        }
        return gaps + 1; // N 个间隙 = N+1 列
    }

    /** 把 PDF/TEXT 中的对齐行转为 Markdown 表格 */
    private static String linesToMarkdown(List<String> rows) {
        if (rows.isEmpty()) return "";
        // 简单：把 tab 和多空格都转成 |
        StringBuilder sb = new StringBuilder();
        // 标题行（第 1 行）
        String header = rows.get(0).replaceAll("\\t{1,}", " | ").replaceAll(" {2,}", " | ").trim();
        sb.append("| ").append(header).append(" |\n");
        // 分隔行
        sb.append("| ").append(repeat("--- ", countOccurrences(header, '|') + 1)).append("|\n");
        // 数据行
        for (int i = 1; i < rows.size(); i++) {
            String cell = rows.get(i).replaceAll("\\t{1,}", " | ").replaceAll(" {2,}", " | ").trim();
            sb.append("| ").append(cell).append(" |\n");
        }
        return sb.toString().trim();
    }

    private static String repeat(String s, int n) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < n; i++) out.append(s);
        return out.toString().trim();
    }

    // ============================================================
    // DOCX —— Heading 样式 + 表格独立 slice
    // ============================================================

    private List<DocumentSlice> extractDocxSlices(Path file) throws IOException {
        List<DocumentSlice> out = new ArrayList<>();
        try (FileInputStream in = new FileInputStream(file.toFile());
             XWPFDocument document = new XWPFDocument(in)) {
            StringBuilder cur = new StringBuilder();
            String curHeading = null;
            // 将 Heading 段落作为 slice 分界点
            for (XWPFParagraph paragraph : document.getParagraphs()) {
                String text = paragraph.getText() == null ? "" : paragraph.getText().trim();
                if (text.isBlank()) continue;
                String style = paragraph.getStyle() == null ? "" : paragraph.getStyle();
                boolean isHeading = style.toLowerCase().contains("heading")
                        || HEADING_PATTERN.matcher(text).matches();
                if (isHeading && cur.length() > 100) {
                    out.add(new DocumentSlice(cur.toString(), 0, curHeading, "docx"));
                    cur.setLength(0);
                    curHeading = text;
                } else if (isHeading) {
                    curHeading = text;
                }
                cur.append(text).append('\n');
            }
            // 正文收尾
            if (cur.length() > 10) {
                out.add(new DocumentSlice(cur.toString(), 0, curHeading, "docx"));
            }

            // ===== 表格独立 slice（Markdown 格式）=====
            for (XWPFTable table : document.getTables()) {
                String md = tableToMarkdown(table);
                if (md.length() >= 10) {
                    out.add(new DocumentSlice(md, 0, curHeading, "docx", DocumentSlice.SliceType.TABLE));
                }
            }
        }
        return out;
    }

    /** DOCX 表格 → Markdown 表格 */
    private static String tableToMarkdown(XWPFTable table) {
        StringBuilder sb = new StringBuilder();
        int rowIdx = 0;
        int colCount = 0;
        for (XWPFTableRow row : table.getRows()) {
            List<String> cells = new ArrayList<>();
            for (XWPFTableCell cell : row.getTableCells()) {
                cells.add(cell.getText() == null ? "" : cell.getText().trim().replace("\n", " "));
            }
            if (colCount == 0) colCount = cells.size();
            while (cells.size() < colCount) cells.add("");

            sb.append("| ").append(String.join(" | ", cells)).append(" |\n");
            if (rowIdx == 0) {
                sb.append("| ").append(repeat("--- ", colCount)).append("|\n");
            }
            rowIdx++;
        }
        return sb.toString().trim();
    }

    // ============================================================
    // DOC / TXT
    // ============================================================

    @SuppressWarnings("deprecation")
    private String extractDocRaw(Path file) throws IOException {
        try (FileInputStream in = new FileInputStream(file.toFile());
             HWPFDocument document = new HWPFDocument(in);
             WordExtractor extractor = new WordExtractor(document)) {
            return extractor.getText();
        }
    }

    private String extractTxt(Path file) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException e) {
            return new String(bytes, Charset.forName("GBK"));
        }
    }

    // ============================================================
    // Normalize
    // ============================================================

    private String normalize(String text) {
        if (text == null) return "";
        return text.replace("\r\n", "\n")
                .replace('\r', '\n')
                .replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]", "")
                .replaceAll("\n{3,}", "\n\n")
                .trim();
    }
}
