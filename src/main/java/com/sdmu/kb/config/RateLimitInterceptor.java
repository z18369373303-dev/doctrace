package com.sdmu.kb.config;

import com.sdmu.kb.auth.AuthContext;
import com.sdmu.kb.auth.LoginUser;
import com.sdmu.kb.common.BusinessException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.List;

/**
 * Redis 速率限制拦截器：拦截 @RateLimit 注解的 Controller 方法，
 * 对已登录用户按 userId 维度限流。Redis 不可用时自动放行。
 */
@Slf4j
@Component
public class RateLimitInterceptor implements HandlerInterceptor {

    /** INCR + 首次设 TTL，返回新值 */
    private static final String INCUR_LUA =
            "local v = redis.call('INCR', KEYS[1]) " +
            "if v == 1 then redis.call('EXPIRE', KEYS[1], ARGV[1]) end " +
            "return v";

    private final DefaultRedisScript<Long> incrScript =
            new DefaultRedisScript<>(INCUR_LUA, Long.class);

    @Autowired(required = false)
    private RedisTemplate<String, Object> redisTemplate;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod method)) return true;
        RateLimit ann = method.getMethodAnnotation(RateLimit.class);
        if (ann == null) return true;

        LoginUser user = null;
        HttpSession session = request.getSession(false);
        if (session != null) {
            Object attr = session.getAttribute(AuthContext.SESSION_KEY);
            if (attr instanceof LoginUser u) user = u;
        }
        if (user == null) return true;

        if (redisTemplate == null) {
            // Redis 未启用，直接放行
            return true;
        }

        String key = "kb:rate:" + ann.key() + ":" + user.id();
        try {
            Long count = redisTemplate.execute(
                    incrScript,
                    List.of(key),
                    String.valueOf(ann.windowSeconds())
            );
            if (count != null && count > ann.limit()) {
                throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS,
                        "操作过于频繁，请稍后再试（限制 " + ann.limit() + " 次/" + ann.windowSeconds() + "s）");
            }
            return true;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.warn("[RateLimit] Redis 异常，放行：{}", e.getMessage());
            return true;
        }
    }
}
