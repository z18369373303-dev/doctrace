package com.sdmu.kb.dto;

import com.sdmu.kb.auth.Role;

import java.time.LocalDateTime;

/**
 * 管理员用户列表/详情视图。
 */
public record UserView(
        Long id,
        String loginId,
        String studentId,
        String name,
        String email,
        Role role,
        Long departmentId,
        String departmentName,
        int dailyQuestionLimit,
        int status,
        LocalDateTime createdAt
) {
}
