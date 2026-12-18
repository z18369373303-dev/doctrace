package com.sdmu.kb.knowledgebase;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface KbPermissionRepository extends JpaRepository<KbPermission, Long> {

    List<KbPermission> findByKnowledgeBaseId(Long knowledgeBaseId);

    Optional<KbPermission> findByKnowledgeBaseIdAndUserId(Long knowledgeBaseId, Long userId);

    List<KbPermission> findByUserId(Long userId);

    boolean existsByKnowledgeBaseIdAndUserIdAndRoleIn(Long kbId, Long userId, List<KbPermission.Role> roles);

    @Modifying
    @Query("DELETE FROM KbPermission p WHERE p.knowledgeBaseId = :kbId AND p.userId = :userId AND p.role <> 'OWNER'")
    int removeMember(Long kbId, Long userId);
}
