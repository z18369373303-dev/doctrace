package com.sdmu.kb.document;

/**
 * 文档切片：表示原始文件中的一段连续文本及其物理位置。
 * TextExtractor 按页/按段切片，IndexService 后续对每个 slice 再做递归切分。
 * 这样每个 chunk 都能保留「原始出处」——PDF 页码、文档内章节、片段类型（正文/表格/代码块）。
 */
public record DocumentSlice(
        String text,
        /** 物理页码（PDF 从 1 开始；DOCX/TXT 为 0 表示不适用） */
        int pageIndex,
        /** 切片内识别到的章节/标题（可为 null） */
        String heading,
        /** 来源文件类型 pdf / docx / doc / txt */
        String fileType,
        /** 切片类型：paragraph（正文）/ table（结构化表格）/ code_block（完整代码块） */
        String sliceType
) {
    /** 兼容旧调用：默认正文 */
    public DocumentSlice(String text, int pageIndex, String fileType) {
        this(text, pageIndex, null, fileType, SliceType.PARAGRAPH);
    }

    /** 兼容旧调用：带 heading 但未显式指定类型 */
    public DocumentSlice(String text, int pageIndex, String heading, String fileType) {
        this(text, pageIndex, heading, fileType, SliceType.PARAGRAPH);
    }

    /** 切片类型常量（避免额外依赖 Enum 序列化的麻烦，用 String） */
    public static final class SliceType {
        public static final String PARAGRAPH  = "paragraph";
        public static final String TABLE      = "table";
        public static final String CODE_BLOCK = "code_block";
    }
}
