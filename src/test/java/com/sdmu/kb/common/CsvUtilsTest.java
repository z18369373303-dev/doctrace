package com.sdmu.kb.common;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CsvUtilsTest {

    @Test
    void csvShouldStartWithUtf8Bom() {
        byte[] bytes = CsvUtils.toCsv(List.<String[]>of(new String[]{"问题", "回答"}));
        assertArrayEquals(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF},
                new byte[]{bytes[0], bytes[1], bytes[2]});
    }

    @Test
    void csvShouldEscapeCommaQuoteAndSemicolon() {
        byte[] bytes = CsvUtils.toCsv(List.of(
                new String[]{"姓名", "内容"},
                new String[]{"张三", "包含,逗号"},
                new String[]{"李四", "他说\"你好\""},
                new String[]{"王五", "换行\n内容"}
        ));
        String text = new String(bytes, StandardCharsets.UTF_8);
        assertTrue(text.contains("\"包含,逗号\""));
        assertTrue(text.contains("\"他说\"\"你好\"\"\""));
        assertTrue(text.contains("换行 内容"));
        assertTrue(text.endsWith("\r\n"));
    }

    @Test
    void nullCellShouldBecomeEmptyString() {
        java.util.List<String[]> rows = new java.util.ArrayList<>();
        rows.add(new String[]{"a", null});
        String text = new String(CsvUtils.toCsv(rows), StandardCharsets.UTF_8);
        assertEquals("\uFEFFa,\r\n", text);
    }
}
