package com.banner.marketing.service;

import com.banner.marketing.cache.UserBannerCacheManager;
import com.banner.marketing.config.SystemConfig;
import com.banner.marketing.dto.BannerDTO;
import com.banner.marketing.rate.TokenBucketRateLimiter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;

/**
 * 用户Banner服务
 * 支持userId查询，令牌桶限流，二级缓存
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class UserBannerService {
    
    private final UserBannerCacheManager cacheManager;
    private final TokenBucketRateLimiter rateLimiter;
    private final SystemConfig systemConfig;
    
    /**
     * 获取用户Banner列表
     * 1. 令牌桶限流
     * 2. 二级缓存查询
     * 3. 降级处理
     */
    public List<BannerDTO> getUserBanners(Long userId) {
        // 1. 令牌桶限流
        if (!rateLimiter.tryAcquire()) {
            log.warn("限流触发: userId={}", userId);
            // 限流时返回默认Banner
            return getDefaultBanners();
        }
        
        // 2. 查询缓存
        List<BannerDTO> banners = cacheManager.getUserBanners(userId);
        
        // 3. 未命中返回默认Banner
        if (banners.isEmpty()) {
            log.debug("用户无个性化Banner，返回默认: userId={}", userId);
            return getDefaultBanners();
        }
        
        return banners;
    }
    
    /**
     * 获取默认Banner (降级)
     */
    private List<BannerDTO> getDefaultBanners() {
        List<Long> defaultIds = systemConfig.getDegrade().getDefaultBannerIds();
        // 从缓存获取默认Banner详情
        return defaultIds.stream()
            .map(id -> BannerDTO.builder()
                .bannerId(id)
                .startDate(java.time.LocalDateTime.now())
                .endDate(java.time.LocalDateTime.now().plusDays(7))
                .version(1L)
                .build())
            .collect(java.util.stream.Collectors.toList());
    }
    
    /**
     * 批量获取用户Banner (用于预热)
     */
    public void batchPreloadUsers(List<Long> userIds) {
        for (Long userId : userIds) {
            getUserBanners(userId);
        }
    }
}
