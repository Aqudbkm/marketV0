package com.banner.marketing.cache;

import com.banner.marketing.dto.BannerDTO;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 本地缓存管理器
 * 使用Caffeine实现
 */
@Component
@Slf4j
public class LocalCacheManager {
    
    /**
     * Banner列表缓存
     */
    private final Cache<String, List<BannerDTO>> bannerListCache;
    
    /**
     * 单个Banner缓存
     */
    private final Cache<Long, BannerDTO> bannerCache;
    
    public LocalCacheManager() {
        // Banner列表缓存：5分钟过期，最大10000条
        this.bannerListCache = Caffeine.newBuilder()
            .maximumSize(10000)
            .expireAfterWrite(5, TimeUnit.MINUTES)
            .recordStats()
            .build();
        
        // 单个Banner缓存：5分钟过期，最大10000条
        this.bannerCache = Caffeine.newBuilder()
            .maximumSize(10000)
            .expireAfterWrite(5, TimeUnit.MINUTES)
            .recordStats()
            .build();
    }
    
    /**
     * 获取Banner列表
     */
    public List<BannerDTO> getBannerList(String key) {
        return bannerListCache.getIfPresent(key);
    }
    
    /**
     * 缓存Banner列表
     */
    public void putBannerList(String key, List<BannerDTO> banners) {
        bannerListCache.put(key, banners);
        log.debug("本地缓存Banner列表: key={}, size={}", key, banners.size());
    }
    
    /**
     * 获取单个Banner
     */
    public BannerDTO getBanner(Long bannerId) {
        return bannerCache.getIfPresent(bannerId);
    }
    
    /**
     * 缓存单个Banner
     */
    public void putBanner(Long bannerId, BannerDTO banner) {
        bannerCache.put(bannerId, banner);
        log.debug("本地缓存Banner: bannerId={}", bannerId);
    }
    
    /**
     * 清除Banner缓存
     */
    public void evict(Long bannerId) {
        bannerCache.invalidate(bannerId);
        // 同时清除列表缓存
        bannerListCache.invalidate("active_banners");
        log.info("清除本地缓存: bannerId={}", bannerId);
    }
    
    /**
     * 清除所有缓存
     */
    public void evictAll() {
        bannerListCache.invalidateAll();
        bannerCache.invalidateAll();
        log.info("清除所有本地缓存");
    }
}
