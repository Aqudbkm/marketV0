package com.banner.marketing.rate;

import com.banner.marketing.config.SystemConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 本地令牌池（JVM内存）
 *
 * 【残留4修复】addTokens添加上限，防止无限膨胀
 *
 * 设计要点：
 * 1. 使用AtomicLong原子计数器
 * 2. 本地池拦截99%+流量，绝不去Redis
 * 3. 【残留4】本地池容量上限 = batchSize * 2
 */
@Component
@Slf4j
public class LocalTokenPool {

    // 本地令牌池
    private final AtomicLong localTokens = new AtomicLong(0);

    private final SystemConfig systemConfig;

    // 【残留4】本地池容量上限（batchSize * 2）
    private long maxCapacity;

    public LocalTokenPool(SystemConfig systemConfig) {
        this.systemConfig = systemConfig;
    }

    @PostConstruct
    public void init() {
        int batchSize = systemConfig.getRateLimiter().getGlobal().getBatchSize();
        this.maxCapacity = batchSize * 2L;
        log.info("LocalTokenPool初始化完成，容量上限={} (batchSize={} * 2)",
            maxCapacity, batchSize);
    }

    /**
     * 尝试从本地池获取1个令牌
     */
    public boolean tryAcquire() {
        if (!systemConfig.getRateLimiter().isEnabled()) {
            return true;
        }

        for (int i = 0; i < 3; i++) {
            long current = localTokens.get();
            if (current > 0) {
                if (localTokens.compareAndSet(current, current - 1)) {
                    return true;
                }
            } else {
                return false;
            }
        }
        return false;
    }

    /**
     * 批量添加令牌到本地池
     *
     * 【残留4修复】添加上限，超过上限的部分丢弃
     */
    public void addTokens(int count) {
        if (count <= 0) {
            return;
        }

        // CAS添加，但不超过上限
        for (int i = 0; i < 3; i++) {
            long current = localTokens.get();
            long newValue = Math.min(current + count, maxCapacity);
            if (localTokens.compareAndSet(current, newValue)) {
                int added = (int) (newValue - current);
                if (added < count) {
                    log.warn("本地池达到上限，丢弃{}个令牌", count - added);
                }
                log.debug("本地池补货: +{} tokens, current={}", added, newValue);
                return;
            }
        }
    }

    /**
     * 获取当前令牌数
     */
    public long getCurrentTokens() {
        return localTokens.get();
    }

    /**
     * 检查是否需要补货
     */
    public boolean needRefill() {
        return localTokens.get() < systemConfig.getRateLimiter().getGlobal().getLowWaterMark();
    }
}
