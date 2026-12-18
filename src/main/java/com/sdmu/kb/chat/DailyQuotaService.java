package com.sdmu.kb.chat;

import com.sdmu.kb.auth.LoginUser;
import com.sdmu.kb.config.RedisConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * 用户每日提问计数服务：
 *   Redis 开启 → INCR + EXPIRE（TTL 到当日 24:00）
 *   Redis 不可用 → 自动降级 DB COUNT（保持原有逻辑）
 *
 * Redis 不可用时 Spring 容器里没有 RedisTemplate Bean，
 * 所以用 @ConditionalOnBean 装配，ChatService 用 @Autowired(required=false) 注入。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DailyQuotaService {

    private final QaRecordRepository qaRecordRepository;

    @Autowired(required = false)
    private RedisTemplate<String, Object> redisTemplate;

    private static final String KEY_PREFIX = "kb:quota:";

    /**
     * 统计今日用户已用次数（只读，不影响额度）。
     */
    public long usedToday(LoginUser user) {
        if (user.isAdmin()) return 0;
        if (redisTemplate != null) {
            String key = keyOf(user.id());
            try {
                Object val = redisTemplate.opsForValue().get(key);
                return val == null ? 0L : ((Number) val).longValue();
            } catch (Exception e) {
                log.warn("[Quota] Redis 异常，降级 DB 查询：{}", e.getMessage());
            }
        }
        LocalDateTime dayStart = LocalDate.now().atStartOfDay();
        return qaRecordRepository.countByUserIdAndCreatedAtAfter(user.id(), dayStart);
    }

    /**
     * 扣减额度：INCR 并返回新值。超限时返回 null。
     */
    public Long consume(LoginUser user) {
        if (user.isAdmin()) return 0L;
        int limit = user.dailyQuestionLimit();
        if (redisTemplate != null) {
            String key = keyOf(user.id());
            try {
                // 先看当前值是否已达上限（快速拒绝）
                Object cur = redisTemplate.opsForValue().get(key);
                long curLong = cur == null ? 0L : ((Number) cur).longValue();
                if (curLong >= limit) {
                    return null; // 超限
                }
                DefaultRedisScript<Long> script = RedisConfig.quotaIncrScript();
                long ttlSeconds = secondsUntilMidnight();
                Long newVal = redisTemplate.execute(script, List.of(key), Math.max(1L, ttlSeconds));
                if (newVal != null && newVal > limit) {
                    // 并发穿透保护：超限了就撤销本次计数（用 DECR 回去）
                    redisTemplate.opsForValue().decrement(key);
                    return null;
                }
                return newVal;
            } catch (Exception e) {
                log.warn("[Quota] Redis INCR 异常，降级 DB：{}", e.getMessage());
            }
        }
        // DB 路径
        LocalDateTime dayStart = LocalDate.now().atStartOfDay();
        long used = qaRecordRepository.countByUserIdAndCreatedAtAfter(user.id(), dayStart);
        if (used >= limit) return null;
        return used + 1;
    }

    private String keyOf(Long userId) {
        return KEY_PREFIX + userId + ":" + LocalDate.now();
    }

    private long secondsUntilMidnight() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime midnight = now.plusDays(1).toLocalDate().atStartOfDay();
        return java.time.Duration.between(now, midnight).getSeconds();
    }
}
