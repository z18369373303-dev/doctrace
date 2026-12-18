package com.sdmu.kb.common;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 简易 CSV 导出工具，带 UTF-8 BOM，保证 Excel 打开中文不乱码。
 */
public final class CsvUtils {

    private CsvUtils() {
    }

    public static byte[] toCsv(List<String[]> rows) {
        StringBuilder builder = new StringBuilder("\uFEFF");
        for (String[] row : rows) {
            for (int i = 0; i < row.length; i++) {
                if (i > 0) {
                    builder.append(',');
                }
                builder.append(escape(row[i]));
            }
            builder.append("\r\n");
        }
        return builder.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String escape(String value) {
        String text = value == null ? "" : value.replace("\r", " ").replace("\n", " ");
        if (text.contains(",") || text.contains("\"") || text.contains(";")) {
            return "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }
}
