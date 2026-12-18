package com.sdmu.kb.auth;

import java.io.Serializable;

/**
 * 登录会话中保存的用户快照，避免每次请求都查询数据库。
 */
public record LoginUser(
        Long id,
        String loginId,
        String name,
        String email,
        Role role,
        Long departmentId,
        int dailyQuestionLimit
) implements Serializable {

    public boolean isAdmin() {
        return role == Role.ADMIN;
    }
}
