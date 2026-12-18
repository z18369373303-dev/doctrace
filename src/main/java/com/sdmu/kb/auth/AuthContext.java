package com.sdmu.kb.auth;

import com.sdmu.kb.common.BusinessException;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;

/**
 * 会话用户读取工具。
 */
public final class AuthContext {

    public static final String SESSION_KEY = "loginUser";

    private AuthContext() {
    }

    public static LoginUser require(HttpSession session) {
        Object value = session.getAttribute(SESSION_KEY);
        if (value instanceof LoginUser user) {
            return user;
        }
        throw new BusinessException(HttpStatus.UNAUTHORIZED, "登录已失效，请重新登录");
    }
}
