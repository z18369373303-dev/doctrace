package com.sdmu.kb.document;

import com.sdmu.kb.auth.LoginUser;
import com.sdmu.kb.common.BusinessException;
import com.sdmu.kb.config.AppProperties;
import com.sdmu.kb.knowledgebase.KnowledgeBase;
import com.sdmu.kb.knowledgebase.KnowledgeBaseRepository;
import com.sdmu.kb.knowledgebase.KnowledgeBaseService;
import com.sdmu.kb.async.AsyncTaskProducer;
import com.sdmu.kb.user.Department;
import com.sdmu.kb.user.DepartmentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 文档上传、版本管理、启停与查询服务。
 * upload() 根据配置选择同步或异步处理：
 *   - app.async.enabled=false（默认）：同步阻塞，用户等待解析完成
 *   - app.async.enabled=true：保存元数据后发 RabbitMQ 消息立即返回
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentService {

    private final KbDocumentRepository documentRepository;
    private final DepartmentRepository departmentRepository;
    private final KnowledgeBaseService knowledgeBaseService;
    private final KnowledgeBaseRepository knowledgeBaseRepository;
    private final FileValidator fileValidator;
    private final IndexService indexService;
    private final AppProperties properties;

    @Autowired(required = false)
    private AsyncTaskProducer asyncTaskProducer;

    /**
     * 上传文档到指定知识库，完成解析、切分与向量入库。
     */
    @Transactional
    public DocumentView upload(LoginUser user, MultipartFile file, String title,
                               Long knowledgeBaseId, boolean newVersion) throws IOException {
        String extension = fileValidator.validate(file);
        KnowledgeBase kb = knowledgeBaseService.get(knowledgeBaseId, user);
        if (!knowledgeBaseService.canEdit(kb, user)) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "无权向该知识库上传文档");
        }

        String sha256 = sha256(file);
        KbDocument duplicate = documentRepository
                .findFirstBySha256AndKnowledgeBaseIdAndStatusNot(sha256, kb.getId(), DocumentStatus.ARCHIVED)
                .orElse(null);
        if (duplicate != null && !newVersion) {
            throw new BusinessException(HttpStatus.CONFLICT,
                    "检测到重复文件：与《" + duplicate.getTitle() + "》v" + duplicate.getVersion()
                            + " 内容完全一致（上传人：" + duplicate.getUploaderName() + "）。若需覆盖，请确认后作为新版本上传。");
        }

        String safeTitle = normalizeTitle(title, file.getOriginalFilename());
        KbDocument existingVersion = documentRepository
                .findTopByTitleAndKnowledgeBaseIdOrderByVersionDesc(safeTitle, kb.getId())
                .orElse(null);
        KbDocument base = duplicate != null ? duplicate : existingVersion;

        String groupId;
        int version;
        if (base == null) {
            groupId = UUID.randomUUID().toString();
            version = 1;
        } else {
            groupId = base.getGroupId();
            safeTitle = base.getTitle();
            version = documentRepository.findByGroupIdOrderByVersionDesc(groupId).stream()
                    .mapToInt(KbDocument::getVersion)
                    .max().orElse(0) + 1;
            archiveOldVersions(groupId);
        }

        String storedName = store(file.getInputStream(), extension);
        KbDocument document = new KbDocument();
        document.setGroupId(groupId);
        document.setTitle(safeTitle);
        document.setOriginalName(sanitizeFileName(file.getOriginalFilename()));
        document.setStoredName(storedName);
        document.setFileType(extension);
        document.setFileSize(file.getSize());
        document.setSha256(sha256);
        document.setKnowledgeBaseId(kb.getId());
        document.setDepartmentId(kb.getDepartmentId());
        document.setUploaderId(user.id());
        document.setUploaderName(user.name());
        document.setVersion(version);
        document.setStatus(DocumentStatus.ENABLED);
        document.setParseStatus(ParseStatus.PROCESSING);
        document.setUploadTime(LocalDateTime.now());
        document.setUpdateTime(LocalDateTime.now());
        documentRepository.save(document);

        kb.setDocCount(kb.getDocCount() + 1);
        kb.setUpdatedAt(LocalDateTime.now());
        knowledgeBaseRepository.save(kb);

        if (asyncTaskProducer != null) {
            // 异步路径：发 RabbitMQ 消息（运行时不可用时自动回退同步）
            boolean sent = asyncTaskProducer.sendIndex(document.getId(), kb.getId());
            if (!sent) {
                log.warn("RabbitMQ 发送失败，同步解析 docId={}", document.getId());
                try {
                    doParseAndIndex(document);
                } catch (Exception e) {
                    // doParseAndIndex 已写入 FAILED 状态
                }
            }
        } else {
            // 同步路径：直接解析
            try {
                doParseAndIndex(document);
            } catch (Exception e) {
                // 已有状态由 doParseAndIndex 写入 FAILED/正确 message
            }
        }

        return toView(document, departmentNames(), kbNames());
    }

    /**
     * 核心解析逻辑：可同步调用或由 RabbitMQ 消费者调用（幂等）。
     */
    public void doParseAndIndex(KbDocument document) throws IOException {
        if (document.getParseStatus() == ParseStatus.PARSED) return;
        removeDocumentIndex(document.getId());
        try {
            indexService.indexDocument(document);
            document.setParseStatus(ParseStatus.PARSED);
            document.setParseMessage(null);
            document.setUpdateTime(LocalDateTime.now());
            documentRepository.save(document);
        } catch (Exception e) {
            document.markFailed(rootMessage(e));
            documentRepository.save(document);
            throw new RuntimeException("文档解析失败：" + rootMessage(e), e);
        }
    }

    /**
     * 清理索引（文档删除/归档时调用，幂等）。
     */
    public void doRemoveIndex(Long documentId) {
        indexService.removeDocumentIndex(documentId);
    }

    private void removeDocumentIndex(Long documentId) {
        indexService.removeDocumentIndex(documentId);
    }

    public List<DocumentView> listMine(LoginUser user) {
        Map<Long, String> departments = departmentNames();
        Map<Long, String> kbs = kbNames();
        return documentRepository.findByUploaderIdOrderByUploadTimeDesc(user.id()).stream()
                .map(doc -> toView(doc, departments, kbs))
                .toList();
    }

    public List<DocumentView> listVisible(LoginUser user) {
        Map<Long, String> departments = departmentNames();
        Map<Long, String> kbs = kbNames();
        List<Long> kbIds = knowledgeBaseService.listVisibleIds(user);
        if (user.isAdmin()) {
            return documentRepository.findByStatusNotOrderByUploadTimeDesc(DocumentStatus.ARCHIVED).stream()
                    .filter(doc -> doc.getStatus() == DocumentStatus.ENABLED)
                    .filter(doc -> doc.getParseStatus() == ParseStatus.PARSED)
                    .map(doc -> toView(doc, departments, kbs))
                    .toList();
        }
        return documentRepository
                .findByKnowledgeBaseIdInAndStatusNotAndParseStatusOrderByUploadTimeDesc(
                        kbIds, DocumentStatus.ARCHIVED, ParseStatus.PARSED).stream()
                .filter(doc -> doc.getStatus() == DocumentStatus.ENABLED)
                .map(doc -> toView(doc, departments, kbs))
                .toList();
    }

    public List<DocumentView> listAll(String keyword, Long departmentId, String status) {
        Map<Long, String> departments = departmentNames();
        Map<Long, String> kbs = kbNames();
        String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        return documentRepository.findByStatusNotOrderByUploadTimeDesc(DocumentStatus.ARCHIVED).stream()
                .filter(doc -> kw.isEmpty()
                        || doc.getTitle().toLowerCase(Locale.ROOT).contains(kw)
                        || doc.getOriginalName().toLowerCase(Locale.ROOT).contains(kw))
                .filter(doc -> departmentId == null || departmentId.equals(doc.getDepartmentId()))
                .filter(doc -> status == null || status.isBlank()
                        || status.equalsIgnoreCase(doc.getStatus().name()))
                .map(doc -> toView(doc, departments, kbs))
                .toList();
    }

    public List<DocumentView> versions(Long documentId, LoginUser user) {
        KbDocument document = documentRepository.findById(documentId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "文档不存在"));
        if (!user.isAdmin() && !user.id().equals(document.getUploaderId())) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "无权查看该文档版本");
        }
        Map<Long, String> departments = departmentNames();
        Map<Long, String> kbs = kbNames();
        List<DocumentView> views = new ArrayList<>();
        for (KbDocument item : documentRepository.findByGroupIdOrderByVersionDesc(document.getGroupId())) {
            views.add(toView(item, departments, kbs));
        }
        return views;
    }

    public DocumentView changeStatus(Long documentId, boolean enabled) {
        KbDocument document = documentRepository.findById(documentId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "文档不存在"));
        if (document.getStatus() == DocumentStatus.ARCHIVED) {
            throw new BusinessException("历史版本不可操作，请操作最新版本");
        }
        if (!enabled) {
            document.setStatus(DocumentStatus.DISABLED);
            document.setUpdateTime(LocalDateTime.now());
            documentRepository.save(document);
            indexService.removeDocumentIndex(documentId);
            return toView(document, departmentNames(), kbNames());
        }
        document.setStatus(DocumentStatus.ENABLED);
        document.setParseStatus(ParseStatus.PROCESSING);
        documentRepository.save(document);
        try {
            indexService.indexDocument(document);
            document.setParseStatus(ParseStatus.PARSED);
            document.setParseMessage(null);
            document.setUpdateTime(LocalDateTime.now());
            documentRepository.save(document);
        } catch (Exception e) {
            String message = rootMessage(e);
            document.setStatus(DocumentStatus.DISABLED);
            document.markFailed(message);
            documentRepository.save(document);
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "启用失败：" + message);
        }
        return toView(document, departmentNames(), kbNames());
    }

    public void importSample(LoginUser uploader, String title, Long knowledgeBaseId,
                             String originalName, String content) {
        try {
            byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
            String storedName = storeBytes(bytes, "txt");
            KbDocument document = new KbDocument();
            document.setGroupId(UUID.randomUUID().toString());
            document.setTitle(title);
            document.setOriginalName(originalName);
            document.setStoredName(storedName);
            document.setFileType("txt");
            document.setFileSize(bytes.length);
            document.setSha256(HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(bytes)));
            document.setKnowledgeBaseId(knowledgeBaseId);
            document.setDepartmentId(uploader.departmentId());
            document.setUploaderId(uploader.id());
            document.setUploaderName(uploader.name());
            document.setVersion(1);
            document.setStatus(DocumentStatus.ENABLED);
            document.setParseStatus(ParseStatus.PROCESSING);
            documentRepository.save(document);
            try {
                indexService.indexText(document, content);
                document.setParseStatus(ParseStatus.PARSED);
                document.setParseMessage(null);
                document.setUpdateTime(LocalDateTime.now());
                documentRepository.save(document);
            } catch (Exception e) {
                document.markFailed(rootMessage(e));
                documentRepository.save(document);
            }
        } catch (Exception e) {
            log.warn("示例文档《{}》导入失败：{}", title, e.getMessage());
        }
    }

    private void archiveOldVersions(String groupId) {
        for (KbDocument old : documentRepository.findByGroupIdOrderByVersionDesc(groupId)) {
            if (old.getStatus() != DocumentStatus.ARCHIVED) {
                old.setStatus(DocumentStatus.ARCHIVED);
                old.setUpdateTime(LocalDateTime.now());
                documentRepository.save(old);
                indexService.removeDocumentIndex(old.getId());
            }
        }
    }

    private Map<Long, String> departmentNames() {
        return departmentRepository.findAll().stream()
                .collect(Collectors.toMap(Department::getId, Department::getName,
                        (a, b) -> a, LinkedHashMap::new));
    }

    private Map<Long, String> kbNames() {
        return knowledgeBaseRepository.findAll().stream()
                .collect(Collectors.toMap(KnowledgeBase::getId, KnowledgeBase::getName,
                        (a, b) -> a, LinkedHashMap::new));
    }

    private DocumentView toView(KbDocument doc, Map<Long, String> departments, Map<Long, String> kbs) {
        return new DocumentView(
                doc.getId(),
                doc.getTitle(),
                doc.getOriginalName(),
                doc.getFileType(),
                doc.getFileSize(),
                doc.getDepartmentId(),
                departments.getOrDefault(doc.getDepartmentId(), "未知课程组"),
                doc.getKnowledgeBaseId(),
                kbs.getOrDefault(doc.getKnowledgeBaseId(), "未知知识库"),
                doc.getUploaderName(),
                doc.getVersion(),
                doc.getStatus().name(),
                doc.getParseStatus().name(),
                doc.getParseMessage(),
                doc.getChunkCount(),
                doc.getUploadTime(),
                doc.getGroupId()
        );
    }

    private String normalizeTitle(String title, String originalName) {
        String value = title == null ? "" : title.trim();
        if (value.isEmpty()) {
            value = sanitizeFileName(originalName);
            int dot = value.lastIndexOf('.');
            if (dot > 0) {
                value = value.substring(0, dot);
            }
        }
        value = value.replaceAll("[\\\\/:*?\"<>|]", "_");
        if (value.length() > 120) {
            value = value.substring(0, 120);
        }
        if (value.isBlank()) {
            value = "未命名文档";
        }
        return value;
    }

    private String sanitizeFileName(String name) {
        String value = name == null ? "unknown" : name;
        return value.replaceAll("[\\\\/:*?\"<>|]", "_");
    }

    private String sha256(MultipartFile file) throws IOException {
        try (InputStream in = file.getInputStream()) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                digest.update(buffer, 0, read);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (Exception e) {
            throw new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR, "文件摘要计算失败");
        }
    }

    private String store(InputStream in, String extension) throws IOException {
        Path base = storageBase();
        String folder = YearMonth.now().format(DateTimeFormatter.ofPattern("yyyyMM"));
        Path dir = base.resolve(folder);
        Files.createDirectories(dir);
        String relative = folder + "/" + UUID.randomUUID() + "." + extension;
        Path target = base.resolve(relative).normalize();
        if (!target.startsWith(base)) {
            throw new BusinessException("文件存储路径非法");
        }
        try (InputStream input = in) {
            Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
        }
        return relative;
    }

    private String storeBytes(byte[] bytes, String extension) throws IOException {
        Path base = storageBase();
        String folder = YearMonth.now().format(DateTimeFormatter.ofPattern("yyyyMM"));
        Path dir = base.resolve(folder);
        Files.createDirectories(dir);
        String relative = folder + "/" + UUID.randomUUID() + "." + extension;
        Path target = base.resolve(relative).normalize();
        if (!target.startsWith(base)) {
            throw new BusinessException("文件存储路径非法");
        }
        Files.write(target, bytes);
        return relative;
    }

    private Path storageBase() {
        return Paths.get(properties.getStorageDir()).toAbsolutePath().normalize();
    }

    private String rootMessage(Exception e) {
        Throwable cause = e;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        String message = cause.getMessage();
        return message == null || message.isBlank() ? e.getClass().getSimpleName() : message;
    }
}
