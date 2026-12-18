package com.sdmu.kb.config;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 方法级限流注解：在指定窗口内允许最多 limit 次请求。
 * 基于 Redis INCR + EXPIRE 实现；Redis 不可用时自动放行。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RateLimit {

    /** 限流键前缀，最终拼成 kb:rate:{prefix}:{userId} */
    String key();

    /** 时间窗口（秒） */
    int windowSeconds();

    /** 窗口内最多允许次数 */
    int limit();

    /** 超限返回的 HTTP 状态 */
    int status() default 429;
}
