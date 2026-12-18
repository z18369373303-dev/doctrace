package com.sdmu.kb.document;

import com.sdmu.kb.common.BusinessException;
import com.sdmu.kb.config.AppProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 上传文件安全校验：扩展名白名单、文件头魔数、大小限制、路径穿越与伪装文件检测。
 */
@Component
@RequiredArgsConstructor
public class FileValidator {

    private final AppProperties properties;

    /**
     * 校验文件并返回规范化后的扩展名。
     */
    public String validate(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("请选择要上传的文件");
        }
        long maxBytes = properties.getUpload().getMaxSizeMb() * 1024 * 1024;
        if (file.getSize() > maxBytes) {
            throw new BusinessException(HttpStatus.PAYLOAD_TOO_LARGE,
                    "文件大小超过 " + properties.getUpload().getMaxSizeMb() + "MB 限制");
        }
        String originalName = file.getOriginalFilename();
        if (originalName == null || originalName.isBlank()) {
            throw new BusinessException("文件名不能为空");
        }
        if (originalName.length() > 200
                || originalName.contains("..")
                || originalName.contains("/")
                || originalName.contains("\\")
                || originalName.indexOf('\0') >= 0) {
            throw new BusinessException("文件名包含非法字符");
        }
        String cleaned = StringUtils.cleanPath(originalName);
        int dot = cleaned.lastIndexOf('.');
        if (dot <= 0 || dot == cleaned.length() - 1) {
            throw new BusinessException("文件缺少扩展名");
        }
        String extension = cleaned.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (!properties.getUpload().extensionSet().contains(extension)) {
            throw new BusinessException("仅支持 " + properties.getUpload().getAllowedExtensions() + " 格式的文件");
        }
        try {
            checkMagic(file, extension);
        } catch (IOException e) {
            throw new BusinessException("文件读取失败，请重新上传");
        }
        return extension;
    }

    private void checkMagic(MultipartFile file, String extension) throws IOException {
        byte[] head = new byte[16];
        int length;
        try (InputStream in = file.getInputStream()) {
            length = in.read(head);
        }
        if (length <= 0) {
            throw new BusinessException("文件内容为空");
        }
        switch (extension) {
            case "pdf" -> {
                if (length < 5 || !"%PDF-".equals(new String(head, 0, 5))) {
                    throw new BusinessException("文件内容与 PDF 格式不符，已拒绝上传");
                }
            }
            case "doc" -> {
                byte[] ole = {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0,
                        (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1};
                if (length < 8 || !Arrays.equals(Arrays.copyOf(head, 8), ole)) {
                    throw new BusinessException("文件内容与 Word(.doc) 格式不符，已拒绝上传");
                }
            }
            case "docx" -> {
                if (length < 4 || head[0] != 'P' || head[1] != 'K') {
                    throw new BusinessException("文件内容与 Word(.docx) 格式不符，已拒绝上传");
                }
                if (!containsWordDocument(file)) {
                    throw new BusinessException("压缩包中未找到 Word 正文，已拒绝上传");
                }
            }
            case "txt" -> {
                if (containsNullByte(head, length)) {
                    throw new BusinessException("文本文件包含二进制内容，已拒绝上传");
                }
            }
            default -> throw new BusinessException("不支持的文件类型");
        }
    }

    private boolean containsWordDocument(MultipartFile file) throws IOException {
        try (ZipInputStream zip = new ZipInputStream(file.getInputStream())) {
            ZipEntry entry;
            int scanned = 0;
            while ((entry = zip.getNextEntry()) != null && scanned < 200) {
                if ("word/document.xml".equals(entry.getName())) {
                    return true;
                }
                scanned++;
            }
            return false;
        }
    }

    private boolean containsNullByte(byte[] bytes, int length) {
        for (int i = 0; i < length; i++) {
            if (bytes[i] == 0) {
                return true;
            }
        }
        return false;
    }
}
