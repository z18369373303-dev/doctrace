package com.sdmu.kb.user;

import com.sdmu.kb.auth.Role;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 系统用户。学生使用学号登录，管理员使用 admin 登录。
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "sys_user")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "login_id", nullable = false, unique = true, length = 32)
    private String loginId;

    @Column(length = 128)
    private String email;

    /** 学号（可选，管理员账号没有学号） */
    @Column(name = "student_id", unique = true, length = 32)
    private String studentId;

    @Column(nullable = false, length = 64)
    private String name;

    @Column(name = "password_hash", nullable = false, length = 200)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Role role = Role.EMPLOYEE;

    /** 0 表示全公司/全校 */
    @Column(name = "department_id", nullable = false)
    private Long departmentId;

    @Column(name = "daily_question_limit", nullable = false)
    private int dailyQuestionLimit = 50;

    @Column(nullable = false)
    private int status = 1;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public com.sdmu.kb.auth.LoginUser toLoginUser() {
        return new com.sdmu.kb.auth.LoginUser(
                id, loginId, name, email, role, departmentId, dailyQuestionLimit);
    }
}
