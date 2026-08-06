package com.banner.marketing.rate;

import com.banner.marketing.config.SystemConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 令牌补货服务
 *
 * 【残留修复后】
 * 1. 删除triggerEmergencyRefillAsync前置抢锁空操作
 * 2. CompletableFuture.runAsync异常兜底
 * 3. 删除同步降级，请求线程绝不碰Redis
 * 4. 单锁控制，重试在锁外
 */
@Service
@Slf4j
public class TokenRefillService {

    private final LocalTokenPool localTokenPool;
    private final RedisTokenStore redisTokenStore;
    private final SystemConfig systemConfig;

    private ThreadPoolTaskExecutor refillExecutor;

    // 唯一补货锁
    private final AtomicBoolean isRefilling = new AtomicBoolean(false);

    public TokenRefillService(LocalTokenPool localTokenPool,
                              RedisTokenStore redisTokenStore,
                              SystemConfig systemConfig) {
        this.localTokenPool = localTokenPool;
        this.redisTokenStore = redisTokenStore;
        this.systemConfig = systemConfig;
    }

    @PostConstruct
    public void init() {
        SystemConfig.RefillExecutorConfig config = systemConfig.getRateLimiter().getRefillExecutor();
        refillExecutor = new ThreadPoolTaskExecutor();
        refillExecutor.setCorePoolSize(config.getCorePoolSize());
        refillExecutor.setMaxPoolSize(config.getMaxPoolSize());
        refillExecutor.setQueueCapacity(config.getQueueCapacity());
        refillExecutor.setThreadNamePrefix(config.getThreadNamePrefix());
        refillExecutor.initialize();

        log.info("TokenRefillService初始化完成（残留修复版）");
    }

    @PreDestroy
    public void destroy() {
        if (refillExecutor != null) {
            refillExecutor.shutdown();
        }
    }

    /**
     * 定时补货任务
     *
     * 周期：100ms
     */
    @Scheduled(fixedRateString = "${rate-limiter.global.refill-interval-ms:100}")
    public void scheduledRefill() {
        if (!systemConfig.getRateLimiter().isEnabled()) {
            return;
        }

        // CAS抢锁
        if (!isRefilling.compareAndSet(false, true)) {
            log.debug("定时补货：其他补货正在进行，跳过");
            return;
        }

        try {
            doRefill("定时补货");
        } finally {
            isRefilling.set(false);
        }
    }


    public void triggerEmergencyRefillAsync() {
        if (!systemConfig.getRateLimiter().isEnabled()) {
            return;
        }

        try {
            CompletableFuture.runAsync(() -> {
                executeEmergencyRefillWithRetry();
            }, refillExecutor);
        } catch (RejectedExecutionException e) {
            // 【残留2】线程池满，记录告警，等定时补货兜底
            log.warn("紧急补货线程池满，跳过本次补货，等定时补货兜底");
        }
    }

    private void executeEmergencyRefillWithRetry() {
        int retryTimes = systemConfig.getRateLimiter().getEmergency().getRetryTimes();
        int retryIntervalMs = systemConfig.getRateLimiter().getEmergency().getRetryIntervalMs();

        for (int i = 0; i < retryTimes; i++) {
            // 每次重试都重新抢锁
            if (!isRefilling.compareAndSet(false, true)) {
                log.debug("紧急补货(第{}次)：其他补货正在进行，等待重试", i + 1);
            } else {
                try {
                    int acquired = doRefill("紧急补货(第" + (i + 1) + "次)");
                    if (acquired > 0) {
                        log.info("紧急补货成功(第{}次): +{} tokens", i + 1, acquired);
                        return;
                    }
                } finally {
                    isRefilling.set(false);
                }
            }

            // 失败则sleep后重试（锁外）
            if (i < retryTimes - 1) {
                try {
                    Thread.sleep(retryIntervalMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }

        log.error("紧急补货失败，已重试{}次", retryTimes);
    }


    public void checkAndTriggerEmergencyRefill() {
        if (localTokenPool.needRefill()) {
            // 只触发异步补货，队列满就跳过（try-catch在triggerEmergencyRefillAsync内部处理）
            triggerEmergencyRefillAsync();
        }
    }
    
    private int doRefill(String source) {
        int batchSize = systemConfig.getRateLimiter().getGlobal().getBatchSize();
        int acquired = redisTokenStore.acquire(batchSize);
        if (acquired > 0) {
            localTokenPool.addTokens(acquired);
            log.debug("{}完成: +{} tokens", source, acquired);
        }
        return acquired;
    }
}
