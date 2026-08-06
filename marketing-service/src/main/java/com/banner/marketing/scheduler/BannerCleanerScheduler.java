package com.banner.marketing.scheduler;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.List;

/**
 * Banner清理者
 *
 * 【架构优化后职责】
 * 1. 清理过期banner（end_date已过期）
 * 2. 清理僵尸banner（upcoming且start_date过期超过expireHours）
 *
 * 执行频率：每30分钟执行一次
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class BannerCleanerScheduler {

    private final StringRedisTemplate redisTemplate;

    private static final String BANNER_KEY_PREFIX = "banner:";
    private static final String ACTIVE_LIST_KEY = "banner:active:list";

    // 僵尸清理Lua脚本
    private RedisScript<Long> cleanZombieScript;

    @Value("${banner.cleaner.enabled:true}")
    private boolean cleanerEnabled;

    @Value("${banner.cleaner.expire-hours:2}")
    private int expireHours;

    @Value("${banner.cleaner.scan-count:100}")
    private int scanCount;

    @PostConstruct
    public void init() {
        try {
            ClassPathResource resource = new ClassPathResource("lua/banner_clean_zombie.lua");
            String script = new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            cleanZombieScript = new DefaultRedisScript<>(script, Long.class);
            log.info("BannerCleanerScheduler初始化完成，清理开关={}, 过期时间={}小时",
                cleanerEnabled, expireHours);
        } catch (IOException e) {
            log.error("加载僵尸清理Lua脚本失败", e);
            throw new RuntimeException("加载僵尸清理Lua脚本失败", e);
        }
    }

    /**
     * 每30分钟执行一次清理
     *
     * 清理内容：
     * 1. 过期banner（end_date < now）
     * 2. 僵尸banner（upcoming且start_date过期超过expireHours）
     */
    @Scheduled(cron = "${banner.cleaner.cron:0 */30 * * * ?}")
    public void cleanBanners() {
        if (!cleanerEnabled) {
            log.debug("Banner清理已禁用，跳过执行");
            return;
        }

        LocalDateTime now = LocalDateTime.now();
        log.info("开始Banner清理: 当前时间={}", now);

        // 1. 清理过期banner
        int expiredDeleted = cleanExpiredBanners(now);

        // 2. 清理僵尸banner
        int zombieDeleted = cleanZombieBanners(now);

        log.info("Banner清理完成: 过期删除={}, 僵尸删除={}", expiredDeleted, zombieDeleted);
    }

    /**
     * 清理过期banner（end_date已过期）
     */
    private int cleanExpiredBanners(LocalDateTime now) {
        int scannedCount = 0;
        int deletedCount = 0;

        ScanOptions scanOptions = ScanOptions.scanOptions()
            .match(BANNER_KEY_PREFIX + "*")
            .count(scanCount)
            .build();

        Cursor<byte[]> cursor = null;
        try {
            cursor = redisTemplate.executeWithStickyConnection(
                connection -> connection.scan(scanOptions)
            );

            while (cursor != null && cursor.hasNext()) {
                byte[] keyBytes = cursor.next();
                String key = new String(keyBytes, StandardCharsets.UTF_8);
                scannedCount++;

                if (key.equals(ACTIVE_LIST_KEY)) {
                    continue;
                }

                try {
                    String idStr = key.replace(BANNER_KEY_PREFIX, "");
                    Long bannerId = Long.parseLong(idStr);

                    // 获取end_date
                    String endDateStr = (String) redisTemplate.opsForHash().get(key, "endDate");
                    if (endDateStr != null) {
                        LocalDateTime endDate = LocalDateTime.parse(endDateStr);
                        if (now.isAfter(endDate)) {
                            // 已过期，删除
                            redisTemplate.delete(key);
                            redisTemplate.opsForSet().remove(ACTIVE_LIST_KEY, String.valueOf(bannerId));
                            deletedCount++;
                            log.debug("删除过期Banner: bannerId={}, endDate={}", bannerId, endDate);
                        }
                    }
                } catch (Exception e) {
                    log.warn("清理过期banner失败: key={}", key, e);
                }
            }
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Exception e) {
                    log.warn("关闭SCAN cursor失败", e);
                }
            }
        }

        if (deletedCount > 0) {
            log.info("过期Banner清理: 扫描={}, 删除={}", scannedCount, deletedCount);
        }
        return deletedCount;
    }

    /**
     * 清理僵尸banner（upcoming且start_date过期超过expireHours）
     */
    private int cleanZombieBanners(LocalDateTime now) {
        LocalDateTime expireThreshold = now.minus(expireHours, ChronoUnit.HOURS);
        int scannedCount = 0;
        int deletedCount = 0;

        ScanOptions scanOptions = ScanOptions.scanOptions()
            .match(BANNER_KEY_PREFIX + "*")
            .count(scanCount)
            .build();

        Cursor<byte[]> cursor = null;
        try {
            cursor = redisTemplate.executeWithStickyConnection(
                connection -> connection.scan(scanOptions)
            );

            while (cursor != null && cursor.hasNext()) {
                byte[] keyBytes = cursor.next();
                String key = new String(keyBytes, StandardCharsets.UTF_8);
                scannedCount++;

                if (key.equals(ACTIVE_LIST_KEY)) {
                    continue;
                }

                try {
                    String idStr = key.replace(BANNER_KEY_PREFIX, "");
                    Long bannerId = Long.parseLong(idStr);

                    // 使用Lua脚本检查并删除僵尸banner
                    boolean deleted = tryCleanZombie(bannerId, expireThreshold);
                    if (deleted) {
                        deletedCount++;
                        log.debug("删除僵尸Banner: bannerId={}", bannerId);
                    }
                } catch (Exception e) {
                    log.warn("清理僵尸banner失败: key={}", key, e);
                }
            }
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Exception e) {
                    log.warn("关闭SCAN cursor失败", e);
                }
            }
        }

        if (deletedCount > 0) {
            log.info("僵尸Banner清理: 扫描={}, 删除={}", scannedCount, deletedCount);
        }
        return deletedCount;
    }

    /**
     * 尝试清理僵尸banner
     *
     * @param bannerId banner ID
     * @param expireThreshold 过期时间阈值
     * @return true: 删除成功, false: 不是僵尸或删除失败
     */
    private boolean tryCleanZombie(Long bannerId, LocalDateTime expireThreshold) {
        try {
            String bannerKey = BANNER_KEY_PREFIX + bannerId;
            List<String> keys = Collections.singletonList(bannerKey);
            List<String> args = Collections.singletonList(expireThreshold.toString());

            Long result = redisTemplate.execute(cleanZombieScript, keys, args.toArray());

            // result=1表示删除成功，result=0表示不是僵尸
            return result != null && result == 1;
        } catch (Exception e) {
            log.error("清理僵尸banner失败: bannerId={}", bannerId, e);
            return false;
        }
    }
}
