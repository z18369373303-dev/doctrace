package com.sdmu.kb.document;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface KbDocumentRepository extends JpaRepository<KbDocument, Long> {

    Optional<KbDocument> findFirstBySha256AndDepartmentIdAndStatusNot(
            String sha256, Long departmentId, DocumentStatus status);

    Optional<KbDocument> findTopByTitleAndDepartmentIdOrderByVersionDesc(String title, Long departmentId);

    List<KbDocument> findByGroupIdOrderByVersionDesc(String groupId);

    List<KbDocument> findByUploaderIdOrderByUploadTimeDesc(Long uploaderId);

    List<KbDocument> findByStatusNotOrderByUploadTimeDesc(DocumentStatus status);

    List<KbDocument> findByStatusAndParseStatus(DocumentStatus status, ParseStatus parseStatus);

    long countByStatusNot(DocumentStatus status);

    long countByParseStatus(ParseStatus parseStatus);

    // ===== 知识库过滤 =====
    List<KbDocument> findByKnowledgeBaseIdOrderByUploadTimeDesc(Long knowledgeBaseId);

    List<KbDocument> findByKnowledgeBaseIdInAndStatusNotAndParseStatusOrderByUploadTimeDesc(
            Collection<Long> kbIds, DocumentStatus status, ParseStatus parseStatus);

    Optional<KbDocument> findTopByTitleAndKnowledgeBaseIdOrderByVersionDesc(String title, Long knowledgeBaseId);

    Optional<KbDocument> findFirstBySha256AndKnowledgeBaseIdAndStatusNot(
            String sha256, Long knowledgeBaseId, DocumentStatus status);
}
