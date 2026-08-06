package com.banner.marketing.rate;

import com.banner.marketing.config.SystemConfig;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 单用户限流器
 * 
 * 设计：
 * 1. 使用Caffeine滑动窗口计数
 * 2. 5秒窗口内最多500请求（100 QPS/用户）
 * 3. 防止脚本刷接口
 */
@Component
@Slf4j
public class UserRateLimiter {
    
    private final SystemConfig systemConfig;
    
    // userId -> 请求计数器
    private Cache<Long, AtomicInteger> userRequestCache;
    
    public UserRateLimiter(SystemConfig systemConfig) {
        this.systemConfig = systemConfig;
    }
    
    @PostConstruct
    public void init() {
        SystemConfig.UserRateLimitConfig config = systemConfig.getRateLimiter().getUser();
        
        userRequestCache = Caffeine.newBuilder()
            .maximumSize(config.getCacheMaxSize())
            .expireAfterWrite(Duration.ofSeconds(config.getCacheExpireSeconds()))
            .recordStats()
            .build();
        
        log.info("UserRateLimiter初始化完成，窗口={}s，最大请求={}", 
            config.getWindowSeconds(), config.getMaxRequestsPerWindow());
    }
    
    /**
     * 检查用户是否超过限流阈值
     * 
     * @param userId 用户ID
     * @return true=允许通过，false=超过限流
     */
    public boolean tryAcquire(Long userId) {
        if (!systemConfig.getRateLimiter().isEnabled() || 
            !systemConfig.getRateLimiter().getUser().isEnabled()) {
            return true; // 限流器关闭，直接放行
        }
        
        if (userId == null) {
            return true; // 无userId，放行
        }
        
        int maxRequests = systemConfig.getRateLimiter().getUser().getMaxRequestsPerWindow();
        
        AtomicInteger counter = userRequestCache.get(userId, k -> new AtomicInteger(0));
        int current = counter.incrementAndGet();
        
        if (current > maxRequests) {
            log.warn("用户限流触发: userId={}, current={}/{}", userId, current, maxRequests);
            return false;
        }
        
        return true;
    }
    
    /**
     * 获取用户当前请求数（用于监控）
     */
    public int getUserRequestCount(Long userId) {
        AtomicInteger counter = userRequestCache.getIfPresent(userId);
        return counter != null ? counter.get() : 0;
    }
    
    /**
     * 清除用户计数（用于测试）
     */
    public void evictUser(Long userId) {
        userRequestCache.invalidate(userId);
    }
    
    /**
     * 获取缓存统计
     */
    public String getCacheStats() {
        return String.format("UserRateLimiter: hit=%d, miss=%d, size=%d",
            userRequestCache.stats().hitCount(),
            userRequestCache.stats().missCount(),
            userRequestCache.estimatedSize());
    }
}
