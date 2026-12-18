package com.sdmu.kb.document;

import com.sdmu.kb.auth.AuthContext;
import com.sdmu.kb.auth.LoginUser;
import com.sdmu.kb.common.ApiResponse;
import com.sdmu.kb.config.AppProperties;
import com.sdmu.kb.config.RateLimit;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * 文档上传与个人文档接口。
 */
@RestController
@RequestMapping("/api/documents")
@RequiredArgsConstructor
public class DocumentController {

    private final DocumentService documentService;
    private final KbChunkRepository chunkRepository;
    private final KbDocumentRepository documentRepository;
    private final AppProperties properties;
    private final com.sdmu.kb.knowledgebase.KnowledgeBaseService knowledgeBases;

    private KbDocument readable(Long id, LoginUser user) {
        KbDocument doc = documentRepository.findById(id)
                .orElseThrow(() -> new com.sdmu.kb.common.BusinessException("文档不存在"));
        if (doc.getKnowledgeBaseId() != null && doc.getKnowledgeBaseId() > 0) {
            knowledgeBases.get(doc.getKnowledgeBaseId(), user);
        } else if (!user.isAdmin() && !user.id().equals(doc.getUploaderId())) {
            throw new com.sdmu.kb.common.BusinessException("无权查看文档");
        }
        return doc;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RateLimit(key = "doc.upload", windowSeconds = 60, limit = 10)
    public ApiResponse<DocumentView> upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "title", required = false) String title,
            @RequestParam(value = "knowledgeBaseId") Long knowledgeBaseId,
            @RequestParam(value = "newVersion", defaultValue = "false") boolean newVersion,
            HttpSession session) throws IOException {
        LoginUser user = AuthContext.require(session);
        DocumentView view = documentService.upload(user, file, title, knowledgeBaseId, newVersion);
        String message = view.parseStatus().equals(ParseStatus.FAILED.name())
                ? "文件已保存到知识库「" + view.knowledgeBaseName() + "」，但解析失败：" + view.parseMessage()
                : "上传成功，已加入知识库「" + view.knowledgeBaseName() + "」";
        return ApiResponse.ok(message, view);
    }

    @GetMapping("/mine")
    public ApiResponse<List<DocumentView>> mine(HttpSession session) {
        return ApiResponse.ok(documentService.listMine(AuthContext.require(session)));
    }

    @GetMapping("/visible")
    public ApiResponse<List<DocumentView>> visible(HttpSession session) {
        return ApiResponse.ok(documentService.listVisible(AuthContext.require(session)));
    }

    @GetMapping("/{id}/versions")
    public ApiResponse<List<DocumentView>> versions(@PathVariable Long id, HttpSession session) {
        return ApiResponse.ok(documentService.versions(id, AuthContext.require(session)));
    }

    /**
     * 返回某个文档所有 chunk 的元数据（不含正文，节省带宽）。
     * 前端可据此渲染页码跳转导航。
     */
    @GetMapping("/{id}/chunks")
    public ApiResponse<List<ChunkMetaView>> chunks(@PathVariable Long id, HttpSession session) {
        LoginUser user = AuthContext.require(session);
        readable(id, user);
        List<KbChunk> chunks = chunkRepository.findByDocumentIdOrderByChunkIndexAsc(id);
        return ApiResponse.ok(chunks.stream()
                .map(c -> new ChunkMetaView(
                        c.getId(), c.getSegmentId(), c.getChunkIndex(),
                        c.getPageIndex() == null ? 0 : c.getPageIndex(),
                        c.getHeading(), c.getSliceType(),
                        c.getContent() == null ? 0 : c.getContent().length()))
                .toList());
    }

    /**
     * 返回指定 segmentId 的原文片段 —— 前端点击引用时可以预览完整上下文。
     */
    @GetMapping("/chunks/{segmentId}/content")
    public ApiResponse<ChunkContentView> chunkContent(@PathVariable String segmentId,
                                                      HttpSession session) {
        LoginUser user = AuthContext.require(session);
        KbChunk c = chunkRepository.findBySegmentId(segmentId);
        if (c == null) {
            return ApiResponse.fail("片段不存在：" + segmentId);
        }
        readable(c.getDocumentId(), user);
        return ApiResponse.ok(new ChunkContentView(
                c.getContent(),
                c.getPageIndex() == null ? 0 : c.getPageIndex(),
                c.getHeading(),
                c.getSliceType(),
                c.getChunkIndex()));
    }

    /**
     * 下载 / 预览原始文件（PDF / DOCX / TXT 等）。
     * 浏览器直接打开时，PDF 会自动用内置预览器，配合 #page=N 锚点跳转到指定页。
     */
    @GetMapping(value = "/{id}/file")
    public ResponseEntity<Resource> download(@PathVariable Long id, HttpSession session) {
        LoginUser user = AuthContext.require(session);
        KbDocument doc = readable(id, user);
        Path base = Paths.get(properties.getStorageDir()).toAbsolutePath().normalize();
        Path target = base.resolve(doc.getStoredName()).normalize();
        if (!target.startsWith(base)) { // 防路径穿越
            throw new com.sdmu.kb.common.BusinessException("非法路径");
        }
        if (!Files.exists(target)) {
            throw new com.sdmu.kb.common.BusinessException("文件不存在：" + doc.getStoredName());
        }
        Resource resource = new FileSystemResource(target);
        String contentType = doc.getFileType() != null
                ? switch (doc.getFileType().toLowerCase()) {
                    case "pdf" -> "application/pdf";
                    case "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
                    case "doc" -> "application/msword";
                    case "txt" -> "text/plain;charset=UTF-8";
                    case "md" -> "text/markdown;charset=UTF-8";
                    default -> "application/octet-stream";
                  }
                : "application/octet-stream";
        String encodedName = URLEncoder.encode(doc.getOriginalName(), StandardCharsets.UTF_8)
                .replace("+", "%20");
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(contentType))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "inline; filename=\"" + encodedName + "\"; filename*=UTF-8''" + encodedName)
                .body(resource);
    }

    // ---- DTO ----
    public record ChunkMetaView(
            Long id, String segmentId, int chunkIndex,
            int pageIndex, String heading, String sliceType, int length) {}

    public record ChunkContentView(
            String content, int pageIndex, String heading, String sliceType, int chunkIndex) {}
}
