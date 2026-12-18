package com.sdmu.kb.knowledgebase;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface KnowledgeBaseRepository extends JpaRepository<KnowledgeBase, Long> {

    List<KnowledgeBase> findByOwnerUserIdAndStatusNotOrderByIdDesc(Long ownerUserId, KnowledgeBase.Status exclude);

    /** 查用户有成员关系的所有知识库（公共库 + 自己创建/加入的） */
    @Query("SELECT DISTINCT kb FROM KnowledgeBase kb " +
            "LEFT JOIN KbPermission p ON p.knowledgeBaseId = kb.id " +
            "WHERE kb.status = 'ACTIVE' AND (" +
            "  (kb.scope = 'COURSE' AND kb.departmentId = 0) " +
            "  OR kb.ownerUserId = :userId " +
            "  OR p.userId = :userId" +
            ")")
    List<KnowledgeBase> findVisibleTo(Long userId);

    /** 查用户可写的知识库（OWNER 或 EDITOR） */
    @Query("SELECT DISTINCT kb FROM KnowledgeBase kb " +
            "JOIN KbPermission p ON p.knowledgeBaseId = kb.id " +
            "WHERE kb.status = 'ACTIVE' AND p.userId = :userId AND p.role IN ('OWNER', 'EDITOR')")
    List<KnowledgeBase> findWritableTo(Long userId);

    Optional<KnowledgeBase> findByIdAndStatusNot(Long id, KnowledgeBase.Status exclude);
}
