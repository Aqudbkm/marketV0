package com.banner.marketing.cache;

import com.banner.marketing.config.SystemConfig;
import com.banner.marketing.dto.BannerDTO;
import com.banner.marketing.protobuf.ProtobufSerializer;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * 用户Banner缓存管理器
 * 
 * Redis设计:
 *   Key: user:banner:{userId}
 *   Value: Hash
 *     Field: {bannerId}
 *     Value: Protobuf(Banner对象)
 * 
 * LocalCache设计:
 *   Key: userId (Long)
 *   Value: List<BannerDTO> (Java对象)
 * 
 * 【关键】查询时过滤status=active，防止提前暴露
 */
@Component
@Slf4j
public class UserBannerCacheManager {
    
    private final StringRedisTemplate redisTemplate;
    private final ProtobufSerializer protobufSerializer;
    private final SystemConfig systemConfig;
    
    // LocalCache: userId -> List<BannerDTO>
    private Cache<Long, List<BannerDTO>> localCache;
    
    // Redis Key前缀
    private static final String USER_BANNER_KEY_PREFIX = "user:banner:";
    private static final String BANNER_KEY_PREFIX = "banner:";
    private static final String ACTIVE_LIST_KEY = "banner:active:list";

    // 懒唤醒Lua脚本
    private RedisScript<Long> lazyActivateScript;

    @Value("${banner.lazy-activate.enabled:true}")
    private boolean lazyActivateEnabled;

    public UserBannerCacheManager(StringRedisTemplate redisTemplate,
                                   ProtobufSerializer protobufSerializer,
                                   SystemConfig systemConfig) {
        this.redisTemplate = redisTemplate;
        this.protobufSerializer = protobufSerializer;
        this.systemConfig = systemConfig;
    }

    @PostConstruct
    public void init() {
        this.localCache = Caffeine.newBuilder()
            .maximumSize(systemConfig.getCache().getLocal().getMaxSize())
            .expireAfterWrite(Duration.ofMinutes(systemConfig.getCache().getLocal().getExpireMinutes()))
            .recordStats()
            .build();

        // 加载懒唤醒Lua脚本
        try {
            ClassPathResource resource = new ClassPathResource("lua/banner_lazy_activate.lua");
            String script = new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            lazyActivateScript = new DefaultRedisScript<>(script, Long.class);
            log.info("UserBannerCacheManager初始化完成，懒唤醒开关={}", lazyActivateEnabled);
        } catch (IOException e) {
            log.error("加载懒唤醒Lua脚本失败", e);
            throw new RuntimeException("加载懒唤醒Lua脚本失败", e);
        }
    }
    
    /**
     * 获取用户Banner列表
     *
     * 查询流程:
     * 1. LocalCache (userId -> List<BannerDTO>)
     * 2. Redis Hash (userId -> {bannerId: Protobuf})
     * 3. 【关键】懒唤醒：检查upcoming banner是否到达生效时间
     * 4. 【关键】过滤status=active的Banner
     * 5. 返回空列表
     */
    public List<BannerDTO> getUserBanners(Long userId) {
        // L1: LocalCache
        List<BannerDTO> cached = localCache.getIfPresent(userId);
        if (cached != null) {
            log.debug("LocalCache命中: userId={}", userId);
            return cached;
        }

        // L2: Redis Hash
        String redisKey = USER_BANNER_KEY_PREFIX + userId;
        Map<Object, Object> entries = redisTemplate.opsForHash().entries(redisKey);

        if (!entries.isEmpty()) {
            log.debug("Redis命中: userId={}, banner数量={}", userId, entries.size());

            List<BannerDTO> banners = new ArrayList<>();
            LocalDateTime now = LocalDateTime.now();

            for (Map.Entry<Object, Object> entry : entries.entrySet()) {
                String bannerIdStr = (String) entry.getKey();
                byte[] protobufBytes = (byte[]) entry.getValue();

                BannerDTO banner = protobufSerializer.deserializeBanner(protobufBytes);
                if (banner != null) {
                    Long bannerId = banner.getBannerId();

                    // 【关键】查询banner详情，检查status
                    String bannerStatus = getBannerStatus(bannerId);
                    banner.setStatus(bannerStatus);

                    // 【关键】懒唤醒：如果status=upcoming且已到达生效时间，触发唤醒
                    if ("upcoming".equals(bannerStatus) && lazyActivateEnabled) {
                        if (banner.getStartDate() != null && !now.isBefore(banner.getStartDate())) {
                            // 已到达生效时间，触发懒唤醒
                            boolean activated = tryLazyActivate(bannerId, now, banner.getStartDate());
                            if (activated) {
                                banner.setStatus("active");
                                bannerStatus = "active";
                                log.debug("懒唤醒成功: bannerId={}", bannerId);
                            }
                        }
                    }

                    // 只返回active状态的banner
                    if ("active".equals(bannerStatus)) {
                        banners.add(banner);
                    } else {
                        log.debug("过滤未生效Banner: bannerId={}, status={}",
                            bannerId, bannerStatus);
                    }
                }
            }

            // 回填LocalCache
            if (!banners.isEmpty()) {
                localCache.put(userId, banners);
            }

            return banners;
        }

        // 未命中
        log.debug("缓存未命中: userId={}", userId);
        return Collections.emptyList();
    }

    /**
     * 懒唤醒：将upcoming banner转为active
     *
     * 【惊群防护】使用Lua脚本保证原子性，只有第一个请求执行升级
     *
     * @param bannerId banner ID
     * @param now 当前时间
     * @param startDate 生效时间
     * @return true: 升级成功, false: 状态已是active或升级失败
     */
    private boolean tryLazyActivate(Long bannerId, LocalDateTime now, LocalDateTime startDate) {
        try {
            String bannerKey = BANNER_KEY_PREFIX + bannerId;
            List<String> keys = Arrays.asList(bannerKey, ACTIVE_LIST_KEY);
            List<String> args = Arrays.asList(
                String.valueOf(bannerId),
                now.toString(),
                startDate.toString()
            );

            Long result = redisTemplate.execute(lazyActivateScript, keys, args.toArray());

            // result=1表示升级成功，result=0表示状态已是active或不存在
            if (result != null && result == 1) {
                log.debug("懒唤醒成功: bannerId={}, 当前请求执行了升级", bannerId);
                return true;
            } else {
                log.debug("懒唤醒跳过: bannerId={}, 状态已是active或其他请求已升级", bannerId);
                return false;
            }
        } catch (Exception e) {
            log.error("懒唤醒失败: bannerId={}", bannerId, e);
            // 降级：返回false，让查询继续，不阻塞用户
            return false;
        }
    }
    
    /**
     * 获取Banner状态
     * 
     * 从Redis查询banner的status字段
     */
    private String getBannerStatus(Long bannerId) {
        String bannerKey = BANNER_KEY_PREFIX + bannerId;
        Object status = redisTemplate.opsForHash().get(bannerKey, "status");
        return status != null ? status.toString() : "active"; // 默认active
    }
    
    /**
     * 批量缓存用户Banner
     * 
     * Redis: userId -> Hash{bannerId: Protobuf}
     * LocalCache: userId -> List<BannerDTO>
     */
    public void batchCacheUserBanners(Map<Long, List<BannerDTO>> userBannerMap) {
        for (Map.Entry<Long, List<BannerDTO>> entry : userBannerMap.entrySet()) {
            Long userId = entry.getKey();
            List<BannerDTO> banners = entry.getValue();
            
            // 【关键】过滤只缓存active状态的banner
            List<BannerDTO> activeBanners = banners.stream()
                .filter(b -> "active".equals(b.getStatus()))
                .collect(Collectors.toList());
            
            // Redis Hash: userId -> {bannerId: Protobuf}
            String redisKey = USER_BANNER_KEY_PREFIX + userId;
            Map<String, byte[]> hashMap = new HashMap<>();
            
            for (BannerDTO banner : activeBanners) {
                byte[] protobufBytes = protobufSerializer.serializeBanner(banner);
                if (protobufBytes != null) {
                    hashMap.put(String.valueOf(banner.getBannerId()), protobufBytes);
                }
            }
            
            if (!hashMap.isEmpty()) {
                redisTemplate.opsForHash().putAll(redisKey, hashMap);
                redisTemplate.expire(redisKey, 7, TimeUnit.DAYS);
            }
            
            // LocalCache: userId -> List<BannerDTO>
            localCache.put(userId, activeBanners);
        }
        
        log.info("批量缓存完成: {} 用户", userBannerMap.size());
    }
    
    /**
     * 全量替换LocalCache
     * 解决热键/冷键问题
     */
    public void replaceAllLocalCache(Map<Long, List<BannerDTO>> newCache) {
        localCache.invalidateAll();
        localCache.putAll(newCache);
        log.info("LocalCache全量替换完成: {} 用户", newCache.size());
    }
    
    /**
     * 清除用户缓存
     */
    public void evict(Long userId) {
        localCache.invalidate(userId);
        redisTemplate.delete(USER_BANNER_KEY_PREFIX + userId);
        log.debug("清除用户缓存: userId={}", userId);
    }
    
    /**
     * 清除所有缓存
     */
    public void evictAll() {
        localCache.invalidateAll();
        Set<String> keys = redisTemplate.keys(USER_BANNER_KEY_PREFIX + "*");
        if (keys != null && !keys.isEmpty()) {
            redisTemplate.delete(keys);
        }
        log.info("清除所有用户缓存");
    }
    
    /**
     * 获取缓存统计
     */
    public String getCacheStats() {
        return String.format("LocalCache: hit=%d, miss=%d, size=%d",
            localCache.stats().hitCount(),
            localCache.stats().missCount(),
            localCache.estimatedSize());
    }
}
