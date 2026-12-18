package com.sdmu.kb.document;

import com.sdmu.kb.common.BusinessException;
import com.sdmu.kb.config.AppProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FileValidatorTest {

    private FileValidator validator;

    @BeforeEach
    void setUp() {
        AppProperties properties = new AppProperties();
        properties.getUpload().setMaxSizeMb(1);
        validator = new FileValidator(properties);
    }

    @Test
    void shouldAcceptValidTxt() {
        MockMultipartFile file = new MockMultipartFile("file", "制度.txt",
                "text/plain", "员工手册内容".getBytes(StandardCharsets.UTF_8));
        assertEquals("txt", validator.validate(file));
    }

    @Test
    void shouldNormalizeUpperCaseExtension() {
        MockMultipartFile file = new MockMultipartFile("file", "README.TXT",
                "text/plain", "内容".getBytes(StandardCharsets.UTF_8));
        assertEquals("txt", validator.validate(file));
    }

    @Test
    void shouldRejectUnsupportedExtension() {
        MockMultipartFile file = new MockMultipartFile("file", "virus.exe",
                "application/octet-stream", new byte[]{1, 2, 3});
        assertThrows(BusinessException.class, () -> validator.validate(file));
    }

    @Test
    void shouldRejectFakePdf() {
        MockMultipartFile file = new MockMultipartFile("file", "fake.pdf",
                "application/pdf", "not a real pdf".getBytes(StandardCharsets.UTF_8));
        assertThrows(BusinessException.class, () -> validator.validate(file));
    }

    @Test
    void shouldAcceptValidPdfHeader() {
        MockMultipartFile file = new MockMultipartFile("file", "doc.pdf",
                "application/pdf", "%PDF-1.7 content".getBytes(StandardCharsets.UTF_8));
        assertEquals("pdf", validator.validate(file));
    }

    @Test
    void shouldRejectDocxWithoutWordXml() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("hello.txt"));
            zip.write("not word".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        MockMultipartFile file = new MockMultipartFile("file", "fake.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", out.toByteArray());
        assertThrows(BusinessException.class, () -> validator.validate(file));
    }

    @Test
    void shouldAcceptDocxWithWordXml() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("word/document.xml"));
            zip.write("<w:document/>".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        MockMultipartFile file = new MockMultipartFile("file", "real.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", out.toByteArray());
        assertEquals("docx", validator.validate(file));
    }

    @Test
    void shouldRejectPathTraversalFileName() {
        MockMultipartFile file = new MockMultipartFile("file", "../evil.txt",
                "text/plain", "内容".getBytes(StandardCharsets.UTF_8));
        assertThrows(BusinessException.class, () -> validator.validate(file));
    }

    @Test
    void shouldRejectBinaryTxt() {
        MockMultipartFile file = new MockMultipartFile("file", "binary.txt",
                "text/plain", new byte[]{'a', 0, 'b'});
        assertThrows(BusinessException.class, () -> validator.validate(file));
    }

    @Test
    void shouldRejectEmptyFile() {
        MockMultipartFile file = new MockMultipartFile("file", "empty.txt", "text/plain", new byte[0]);
        assertThrows(BusinessException.class, () -> validator.validate(file));
    }

    @Test
    void shouldRejectOversizedFile() {
        byte[] bytes = new byte[1024 * 1024 + 1];
        MockMultipartFile file = new MockMultipartFile("file", "big.txt", "text/plain", bytes);
        assertThrows(BusinessException.class, () -> validator.validate(file));
    }

    @Test
    void shouldRejectFileWithoutExtension() {
        MockMultipartFile file = new MockMultipartFile("file", "README",
                "text/plain", "内容".getBytes(StandardCharsets.UTF_8));
        assertThrows(BusinessException.class, () -> validator.validate(file));
    }
}
