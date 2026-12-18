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
 * 知识库业务实体：一个知识库可以是个人私有的、课程共享的或学习小组的。
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "knowledge_base", indexes = {
        @Index(name = "idx_kb_owner", columnList = "owner_user_id"),
        @Index(name = "idx_kb_scope", columnList = "scope, department_id")
})
public class KnowledgeBase {

    public enum Scope { PRIVATE, COURSE, GROUP }
    public enum Status { ACTIVE, ARCHIVED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(length = 500)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Scope scope = Scope.PRIVATE;

    @Column(name = "course_name", length = 120)
    private String courseName;

    @Column(name = "owner_user_id", nullable = false)
    private Long ownerUserId;

    @Column(name = "department_id", nullable = false)
    private Long departmentId = 0L;

    @Column(name = "member_count", nullable = false)
    private int memberCount = 1;

    @Column(name = "doc_count", nullable = false)
    private int docCount = 0;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Status status = Status.ACTIVE;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now();
}
