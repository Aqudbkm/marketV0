package com.banner.marketing.scheduler;

import com.banner.marketing.cache.UserBannerCacheManager;
import com.banner.marketing.config.SystemConfig;
import com.banner.marketing.dto.BannerDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.roaringbitmap.RoaringBitmap;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 用户Banner定时同步任务
 * 使用RoaringBitmap优化千万级用户处理
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class UserBannerSyncScheduler {
    
    private final JdbcTemplate jdbcTemplate;
    private final UserBannerCacheManager cacheManager;
    private final SystemConfig systemConfig;
    
    /**
     * 每5分钟全量刷新
     * 使用RoaringBitmap处理千万级用户
     */
    @Scheduled(fixedRateString = "${scheduler.sync.rate-ms:300000}")
    public void syncWithRoaringBitmap() {
        if (!systemConfig.getRoaringBitmap().isEnabled()) {
            log.warn("RoaringBitmap未启用，跳过同步");
            return;
        }
        
        log.info("开始RoaringBitmap全量同步...");
        long startTime = System.currentTimeMillis();
        
        try {
            // 1. 从数仓读取userId->banner映射 (千万级)
            List<UserBannerMapping> mappings = loadMappingsFromDoris();
            log.info("从数仓加载映射: {} 条", mappings.size());
            
            // 2. 按bannerId分组，构建RoaringBitmap
            Map<Long, RoaringBitmap> bannerToUsers = new HashMap<>();
            Map<Long, List<BannerDTO>> userToBanners = new HashMap<>();
            
            for (UserBannerMapping mapping : mappings) {
                // RoaringBitmap存储userId
                bannerToUsers
                    .computeIfAbsent(mapping.getBannerId(), k -> new RoaringBitmap())
                    .add(mapping.getUserId().intValue());
                
                // 构建user->banners映射
                userToBanners
                    .computeIfAbsent(mapping.getUserId(), k -> new ArrayList<>())
                    .add(mapping.getBanner());
            }
            
            log.info("构建RoaringBitmap: {} 个banner", bannerToUsers.size());
            
            // 3. 批量写入Redis (RoaringBitmap序列化)
            for (Map.Entry<Long, RoaringBitmap> entry : bannerToUsers.entrySet()) {
                Long bannerId = entry.getKey();
                RoaringBitmap users = entry.getValue();
                
                // RoaringBitmap序列化为字节数组
                byte[] bitmapBytes = serializeRoaringBitmap(users);
                
                // 写入Redis (这里简化处理，实际应该写入专门的bitmap key)
                log.debug("Banner {} 覆盖 {} 用户", bannerId, users.getCardinality());
            }
            
            // 4. 全量刷新LocalCache (热键/冷键统一处理)
            cacheManager.batchCacheUserBanners(userToBanners);
            
            long duration = System.currentTimeMillis() - startTime;
            log.info("RoaringBitmap全量同步完成: {} 用户, {} banner, 耗时 {}ms",
                userToBanners.size(), bannerToUsers.size(), duration);
            
        } catch (Exception e) {
            log.error("RoaringBitmap全量同步失败", e);
        }
    }
    
    /**
     * 从数仓加载userId->banner映射
     * 简化实现，实际应该连接Doris
     */
    private List<UserBannerMapping> loadMappingsFromDoris() {
        // 这里简化实现，实际应该从Doris读取
        // 模拟千万级数据
        String sql = "SELECT user_id, banner_id, start_date, end_date, version " +
                     "FROM user_banner_mapping " +
                     "WHERE start_date <= NOW() AND end_date >= NOW() " +
                     "LIMIT ?";
        
        int batchSize = systemConfig.getScheduler().getSync().getBatchSize();
        
        try {
            return jdbcTemplate.query(sql,
                new Object[]{batchSize},
                (rs, rowNum) -> {
                    BannerDTO banner = BannerDTO.builder()
                        .bannerId(rs.getLong("banner_id"))
                        .startDate(rs.getTimestamp("start_date").toLocalDateTime())
                        .endDate(rs.getTimestamp("end_date").toLocalDateTime())
                        .version(rs.getLong("version"))
                        .build();
                    
                    return new UserBannerMapping(
                        rs.getLong("user_id"),
                        rs.getLong("banner_id"),
                        banner
                    );
                }
            );
        } catch (Exception e) {
            log.warn("从数仓加载失败，返回空列表", e);
            return Collections.emptyList();
        }
    }
    
    /**
     * RoaringBitmap序列化
     */
    private byte[] serializeRoaringBitmap(RoaringBitmap bitmap) {
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            DataOutputStream dos = new DataOutputStream(baos);
            bitmap.serialize(dos);
            dos.flush();
            return baos.toByteArray();
        } catch (IOException e) {
            log.error("RoaringBitmap序列化失败", e);
            return null;
        }
    }
    
    /**
     * 用户Banner映射内部类
     */
    private static class UserBannerMapping {
        final Long userId;
        final Long bannerId;
        final BannerDTO banner;
        
        UserBannerMapping(Long userId, Long bannerId, BannerDTO banner) {
            this.userId = userId;
            this.bannerId = bannerId;
            this.banner = banner;
        }
    }
}
