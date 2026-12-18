package com.sdmu.kb.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sdmu.kb.common.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 基于 Session 的登录与角色校验拦截器，仅拦截 /api/** 接口。
 */
@Component
@RequiredArgsConstructor
public class AuthInterceptor implements HandlerInterceptor {

    private final ObjectMapper objectMapper;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        HttpSession session = request.getSession(false);
        Object value = session == null ? null : session.getAttribute(AuthContext.SESSION_KEY);
        if (!(value instanceof LoginUser user)) {
            writeError(response, HttpStatus.UNAUTHORIZED, "请先登录");
            return false;
        }
        request.setAttribute("currentUser", user);

        if (handler instanceof HandlerMethod handlerMethod) {
            RequireRole requireRole = handlerMethod.getMethodAnnotation(RequireRole.class);
            if (requireRole == null) {
                requireRole = handlerMethod.getBeanType().getAnnotation(RequireRole.class);
            }
            if (requireRole != null) {
                boolean allowed = false;
                for (Role role : requireRole.value()) {
                    if (role == user.role()) {
                        allowed = true;
                        break;
                    }
                }
                if (!allowed) {
                    writeError(response, HttpStatus.FORBIDDEN, "无权访问该功能");
                    return false;
                }
            }
        }
        return true;
    }

    private void writeError(HttpServletResponse response, HttpStatus status, String message) throws Exception {
        response.setStatus(status.value());
        response.setCharacterEncoding("UTF-8");
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), ApiResponse.fail(message));
    }
}
