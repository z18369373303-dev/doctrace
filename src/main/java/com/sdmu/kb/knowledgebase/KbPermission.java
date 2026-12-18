package com.sdmu.kb.knowledgebase;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 知识库成员权限。
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "kb_permission", indexes = {
        @Index(name = "idx_kp_user", columnList = "user_id"),
        @Index(name = "idx_kp_kb", columnList = "knowledge_base_id")
}, uniqueConstraints = {
        @jakarta.persistence.UniqueConstraint(columnNames = {"knowledge_base_id", "user_id"})
})
public class KbPermission {

    public enum Role { OWNER, EDITOR, VIEWER }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "knowledge_base_id", nullable = false)
    private Long knowledgeBaseId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Role role = Role.VIEWER;

    @Column(name = "joined_at", nullable = false)
    private LocalDateTime joinedAt = LocalDateTime.now();
}
