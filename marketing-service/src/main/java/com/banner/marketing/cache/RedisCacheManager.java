package com.banner.marketing.cache;

import com.banner.marketing.dto.BannerDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Redis缓存管理器
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class RedisCacheManager {
    
    private final StringRedisTemplate redisTemplate;
    
    private static final String BANNER_KEY_PREFIX = "banner:";
    private static final String ACTIVE_LIST_KEY = "banner:active:list";
    private static final long CACHE_TTL = 7; // 7天
    
    /**
     * 获取Banner
     */
    public BannerDTO getBanner(Long bannerId) {
        String key = BANNER_KEY_PREFIX + bannerId;
        Map<Object, Object> entries = redisTemplate.opsForHash().entries(key);
        
        if (entries.isEmpty()) {
            return null;
        }
        
        return convertToDTO(entries);
    }
    
    /**
     * 缓存Banner
     */
    public void putBanner(BannerDTO banner) {
        String key = BANNER_KEY_PREFIX + banner.getBannerId();
        Map<String, String> map = new HashMap<>();
        map.put("bannerId", String.valueOf(banner.getBannerId()));
        map.put("startDate", banner.getStartDate().toString());
        map.put("endDate", banner.getEndDate().toString());
        map.put("version", String.valueOf(banner.getVersion()));
        
        redisTemplate.opsForHash().putAll(key, map);
        redisTemplate.expire(key, CACHE_TTL, TimeUnit.DAYS);
        
        // 添加到有效列表
        redisTemplate.opsForSet().add(ACTIVE_LIST_KEY, String.valueOf(banner.getBannerId()));
        
        log.debug("Redis缓存Banner: bannerId={}", banner.getBannerId());
    }
    
    /**
     * 获取当前有效BannerID列表
     */
    public Set<Long> getActiveBannerIds() {
        Set<String> members = redisTemplate.opsForSet().members(ACTIVE_LIST_KEY);
        if (members == null) {
            return Set.of();
        }
        return members.stream()
            .map(Long::parseLong)
            .collect(Collectors.toSet());
    }
    
    /**
     * 更新有效Banner列表
     */
    public void updateActiveList(Set<Long> activeIds) {
        redisTemplate.delete(ACTIVE_LIST_KEY);
        if (!activeIds.isEmpty()) {
            String[] ids = activeIds.stream()
                .map(String::valueOf)
                .toArray(String[]::new);
            redisTemplate.opsForSet().add(ACTIVE_LIST_KEY, ids);
        }
        log.debug("更新Redis有效Banner列表: size={}", activeIds.size());
    }
    
    /**
     * 删除Banner缓存
     */
    public void deleteBanner(Long bannerId) {
        String key = BANNER_KEY_PREFIX + bannerId;
        redisTemplate.delete(key);
        redisTemplate.opsForSet().remove(ACTIVE_LIST_KEY, String.valueOf(bannerId));
        log.debug("删除Redis缓存: bannerId={}", bannerId);
    }
    
    /**
     * 获取Banner版本
     */
    public Long getVersion(Long bannerId) {
        String key = BANNER_KEY_PREFIX + bannerId;
        String version = (String) redisTemplate.opsForHash().get(key, "version");
        return version != null ? Long.parseLong(version) : null;
    }
    
    /**
     * 检查Banner是否存在
     */
    public boolean exists(Long bannerId) {
        String key = BANNER_KEY_PREFIX + bannerId;
        return Boolean.TRUE.equals(redisTemplate.hasKey(key));
    }
    
    private BannerDTO convertToDTO(Map<Object, Object> entries) {
        return BannerDTO.builder()
            .bannerId(Long.parseLong((String) entries.get("bannerId")))
            .startDate(LocalDateTime.parse((String) entries.get("startDate")))
            .endDate(LocalDateTime.parse((String) entries.get("endDate")))
            .version(Long.parseLong((String) entries.get("version")))
            .build();
    }
}
