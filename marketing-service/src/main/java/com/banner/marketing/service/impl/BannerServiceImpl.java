package com.banner.marketing.service.impl;

import com.banner.marketing.cache.LocalCacheManager;
import com.banner.marketing.cache.RedisCacheManager;
import com.banner.marketing.dto.BannerDTO;
import com.banner.marketing.service.BannerService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Banner查询服务实现
 * 多级缓存：LocalCache -> Redis -> MySQL
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class BannerServiceImpl implements BannerService {
    
    private final LocalCacheManager localCacheManager;
    private final RedisCacheManager redisCacheManager;
    private final JdbcTemplate jdbcTemplate;
    
    @Override
    public List<BannerDTO> getActiveBanners() {
        // 1. 从LocalCache获取
        List<BannerDTO> cachedList = localCacheManager.getBannerList("active_banners");
        if (cachedList != null) {
            log.debug("从LocalCache获取Banner列表: size={}", cachedList.size());
            return cachedList;
        }
        
        // 2. 从Redis获取
        Set<Long> activeIds = redisCacheManager.getActiveBannerIds();
        if (!activeIds.isEmpty()) {
            List<BannerDTO> banners = new ArrayList<>();
            for (Long id : activeIds) {
                BannerDTO banner = redisCacheManager.getBanner(id);
                if (banner != null) {
                    banners.add(banner);
                }
            }
            
            if (!banners.isEmpty()) {
                log.debug("从Redis获取Banner列表: size={}", banners.size());
                // 回填LocalCache
                localCacheManager.putBannerList("active_banners", banners);
                return banners;
            }
        }
        
        // 3. 从MySQL获取（降级）
        log.warn("缓存未命中，从MySQL获取Banner列表");
        List<BannerDTO> banners = loadActiveBannersFromMySQL();
        
        // 回填缓存
        for (BannerDTO banner : banners) {
            redisCacheManager.putBanner(banner);
        }
        localCacheManager.putBannerList("active_banners", banners);
        
        return banners;
    }
    
    @Override
    public BannerDTO getBanner(Long bannerId) {
        // 1. 从LocalCache获取
        BannerDTO cached = localCacheManager.getBanner(bannerId);
        if (cached != null) {
            log.debug("从LocalCache获取Banner: bannerId={}", bannerId);
            return cached;
        }
        
        // 2. 从Redis获取
        BannerDTO banner = redisCacheManager.getBanner(bannerId);
        if (banner != null) {
            log.debug("从Redis获取Banner: bannerId={}", bannerId);
            // 回填LocalCache
            localCacheManager.putBanner(bannerId, banner);
            return banner;
        }
        
        // 3. 从MySQL获取（降级）
        log.warn("缓存未命中，从MySQL获取Banner: bannerId={}", bannerId);
        banner = loadBannerFromMySQL(bannerId);
        
        if (banner != null) {
            // 回填缓存
            redisCacheManager.putBanner(banner);
            localCacheManager.putBanner(bannerId, banner);
        }
        
        return banner;
    }
    
    /**
     * 从MySQL加载当前有效的Banner列表
     */
    private List<BannerDTO> loadActiveBannersFromMySQL() {
        String sql = "SELECT banner_id, start_date, end_date, version " +
                     "FROM banner WHERE start_date <= NOW() AND end_date >= NOW()";
        
        return jdbcTemplate.query(sql,
            (rs, rowNum) -> BannerDTO.builder()
                .bannerId(rs.getLong("banner_id"))
                .startDate(rs.getTimestamp("start_date").toLocalDateTime())
                .endDate(rs.getTimestamp("end_date").toLocalDateTime())
                .version(rs.getLong("version"))
                .build()
        );
    }
    
    /**
     * 从MySQL加载单个Banner
     */
    private BannerDTO loadBannerFromMySQL(Long bannerId) {
        String sql = "SELECT banner_id, start_date, end_date, version " +
                     "FROM banner WHERE banner_id = ?";
        
        List<BannerDTO> banners = jdbcTemplate.query(sql,
            new Object[]{bannerId},
            (rs, rowNum) -> BannerDTO.builder()
                .bannerId(rs.getLong("banner_id"))
                .startDate(rs.getTimestamp("start_date").toLocalDateTime())
                .endDate(rs.getTimestamp("end_date").toLocalDateTime())
                .version(rs.getLong("version"))
                .build()
        );
        
        return banners.isEmpty() ? null : banners.get(0);
    }
}
