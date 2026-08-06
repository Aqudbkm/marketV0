package com.banner.marketing.rate;

import com.banner.marketing.config.SystemConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import java.util.Collections;
import java.util.List;

/**
 * Redis令牌库（DB1）
 * 
 * 职责：
 * 1. 连接Redis DB1，与业务数据DB0隔离
 * 2. 提供统一acquire方法，仅供补货线程调用
 * 3. Redis故障时fail-open + 强告警
 */
@Component
@Slf4j
public class RedisTokenStore {
    
    private final StringRedisTemplate redisTemplate;
    private final SystemConfig systemConfig;
    
    private DefaultRedisScript<List> rateLimiterScript;
    
    public RedisTokenStore(StringRedisTemplate redisTemplate, SystemConfig systemConfig) {
        this.redisTemplate = redisTemplate;
        this.systemConfig = systemConfig;
    }
    
    @PostConstruct
    public void init() {
        // 加载Lua脚本
        rateLimiterScript = new DefaultRedisScript<>();
        rateLimiterScript.setScriptText(loadScript());
        rateLimiterScript.setResultType(List.class);
        log.info("RedisTokenStore初始化完成，使用DB1");
    }
    
    /**
     * 从Redis全局桶获取令牌
     * 
     * 重要：此方法仅供补货线程调用（requested=5000）
     * 业务线程绝不直接调用此方法！
     * 
     * @param requested 请求的令牌数（只能是5000，补货专用）
     * @return 实际获取的令牌数（不足时返回0，拒绝）
     */
    public int acquire(int requested) {
        if (!systemConfig.getRateLimiter().isEnabled()) {
            return requested; // 限流器关闭，直接放行
        }
        
        String redisKey = systemConfig.getRateLimiter().getGlobal().getRedisKey();
        int capacity = systemConfig.getRateLimiter().getGlobal().getCapacity();
        int rate = systemConfig.getRateLimiter().getGlobal().getRate();
        int ttl = systemConfig.getRateLimiter().getGlobal().getKeyTtlSeconds();
        
        try {
            List<Long> result = redisTemplate.execute(
                rateLimiterScript,
                Collections.singletonList(redisKey),
                String.valueOf(requested),
                String.valueOf(capacity),
                String.valueOf(rate),
                String.valueOf(ttl)
            );
            
            if (result == null || result.isEmpty()) {
                log.error("Lua脚本执行返回空结果");
                return handleRedisFailure(requested);
            }
            
            int success = result.get(0).intValue();
            long remaining = result.get(1);
            
            if (success == 1) {
                // 成功获取全部令牌
                log.debug("Redis令牌获取成功: requested={}, remaining={}", requested, remaining);
                return requested;
            } else {
                // Redis令牌不足，返回0拒绝（不返回部分令牌）
                log.warn("Redis令牌不足: requested={}, remaining={}，拒绝补货", 
                    requested, remaining);
                return 0; // 不足时返回0，拒绝
            }
            
        } catch (Exception e) {
            log.error("Redis令牌获取失败: {}", e.getMessage(), e);
            return handleRedisFailure(requested);
        }
    }
    
    /**
     * 处理Redis故障
     *
     * 【残留4修复】fail-open不灌假令牌，返回0
     *
     * 策略：
     * 1. fail-open=true: 返回0，不灌假令牌（本地池不会无限膨胀）
     * 2. fail-open=false: 返回0，触发限流
     * 3. 无论哪种策略，都发送强告警（P0级别）
     */
    private int handleRedisFailure(int requested) {
        // 发送强告警（P0级别）
        sendAlert("Redis限流器故障", "Redis令牌库访问失败，请立即检查Redis集群状态");

        // 【残留4】不灌假令牌，返回0
        // 本地池有上限保护，不会无限膨胀
        log.error("Redis故障，返回0，不灌假令牌");
        return 0;
    }
    
    /**
     * 发送强告警
     */
    private void sendAlert(String title, String message) {
        if (systemConfig.getRateLimiter().isAlertEnabled()) {
            // TODO: 接入告警系统（钉钉/企业微信/短信）
            log.error("[P0告警] {}: {}", title, message);
        }
    }
    
    /**
     * 获取当前剩余令牌数（用于监控）
     */
    public long getRemainingTokens() {
        String redisKey = systemConfig.getRateLimiter().getGlobal().getRedisKey();
        Object currentTokens = redisTemplate.opsForHash().get(redisKey, "current_tokens");
        return currentTokens != null ? Long.parseLong(currentTokens.toString()) : 
            systemConfig.getRateLimiter().getGlobal().getCapacity();
    }
    
    /**
     * 加载Lua脚本
     * 
     * 使用多行字符串，避免\n转义问题
     */
    private String loadScript() {
        return "local key = KEYS[1] " +
            "local requested = tonumber(ARGV[1]) " +
            "local capacity = tonumber(ARGV[2]) " +
            "local rate = tonumber(ARGV[3]) " +
            "local ttl = tonumber(ARGV[4]) " +
            "local time_result = redis.call('TIME') " +
            "local now = tonumber(time_result[1]) * 1000 + tonumber(time_result[2]) / 1000 " +
            "local data = redis.call('hmget', key, 'current_tokens', 'last_refill') " +
            "local current = tonumber(data[1]) or capacity " +
            "local last_refill = tonumber(data[2]) or now " +
            "local elapsed = (now - last_refill) / 1000 " +
            "local refill = math.floor(elapsed * rate) " +
            "current = math.min(capacity, current + refill) " +
            "if current >= requested then " +
            "    current = current - requested " +
            "    redis.call('hmset', key, 'current_tokens', current, 'last_refill', now) " +
            "    redis.call('expire', key, ttl) " +
            "    return {1, current} " +
            "else " +
            "    redis.call('hmset', key, 'current_tokens', current, 'last_refill', now) " +
            "    redis.call('expire', key, ttl) " +
            "    return {0, current} " +
            "end";
    }
}
