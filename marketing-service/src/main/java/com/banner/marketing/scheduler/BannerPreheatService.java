package com.banner.marketing.scheduler;

import com.banner.marketing.cache.LocalCacheManager;
import com.banner.marketing.cache.RedisCacheManager;
import com.banner.marketing.config.SystemConfig;
import com.banner.marketing.dto.BannerDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Banner数据预热服务
 * 
 * 职责：提前加载即将生效的Banner到Redis
 * 
 * 配置参数：
 * - banner.preheat.window-minutes: 预热窗口（分钟）
 *   - 配置时：使用固定值
 *   - 不配置时：动态计算（根据即将生效banner数量）
 * 
 * 写入Redis时status=upcoming，防止提前暴露
 */
@Component
@Slf4j
public class BannerPreheatService {
    
    private final JdbcTemplate jdbcTemplate;
    private final StringRedisTemplate redisTemplate;
    private final RedisCacheManager redisCacheManager;
    private final LocalCacheManager localCacheManager;
    private final SystemConfig systemConfig;
    
    @Value("${banner.preheat.window-minutes:}")
    private Integer fixedWindowMinutes;

    @Value("${banner.preheat.dynamic.base-minutes:5}")
    private int dynamicBaseMinutes;

    @Value("${banner.preheat.dynamic.io-buffer-per-1000:1}")
    private int ioBufferPer1000;

    @Value("${banner.preheat.dynamic.max-window-minutes:60}")
    private int maxWindowMinutes;
    
    private static final String BANNER_KEY_PREFIX = "banner:";
    private static final String ACTIVE_LIST_KEY = "banner:active:list";
    
    public BannerPreheatService(JdbcTemplate jdbcTemplate, 
                                StringRedisTemplate redisTemplate,
                                RedisCacheManager redisCacheManager,
                                LocalCacheManager localCacheManager,
                                SystemConfig systemConfig) {
        this.jdbcTemplate = jdbcTemplate;
        this.redisTemplate = redisTemplate;
        this.redisCacheManager = redisCacheManager;
        this.localCacheManager = localCacheManager;
        this.systemConfig = systemConfig;
    }
    
    @PostConstruct
    public void init() {
        log.info("BannerPreheatService初始化完成，window配置={}", fixedWindowMinutes);
    }
    
    /**
     * 获取预热窗口（分钟）
     * 
     * 优先级：
     * 1. 配置值（fixedWindowMinutes）
     * 2. 动态计算（根据即将生效banner数量）
     */
    private int getPreheatWindow(LocalDateTime now) {
        if (fixedWindowMinutes != null && fixedWindowMinutes > 0) {
            log.debug("使用固定window: {}分钟", fixedWindowMinutes);
            return fixedWindowMinutes;
        }
        // 动态计算
        return calculateDynamicWindow(now);
    }
    
    /**
     * 动态计算预热窗口
     *
     * 原则：根据即将生效的banner数量，兼顾MySQL IO时间
     *
     * 算法：
     * - 基础时间：配置dynamicBaseMinutes（默认5分钟）
     * - IO缓冲：每1000个banner增加ioBufferPer1000分钟
     * - 上限：maxWindowMinutes（默认60分钟，防止过度预热）
     */
    private int calculateDynamicWindow(LocalDateTime now) {
        try {
            // 查询未来1小时内即将生效的banner数量
            String sql = "SELECT COUNT(*) FROM banner " +
                        "WHERE start_date BETWEEN ? AND ? AND end_date >= ?";
            LocalDateTime oneHourLater = now.plusHours(1);

            Integer upcomingCount = jdbcTemplate.queryForObject(sql,
                new Object[]{now, oneHourLater, now}, Integer.class);

            if (upcomingCount == null) {
                upcomingCount = 0;
            }

            // 基础时间 + IO缓冲
            int ioBuffer = (upcomingCount / 1000) * ioBufferPer1000;
            int window = dynamicBaseMinutes + ioBuffer;

            // 应用上限
            if (window > maxWindowMinutes) {
                log.debug("动态计算window超过上限: {}分钟 > {}分钟，使用上限值",
                    window, maxWindowMinutes);
                window = maxWindowMinutes;
            }

            log.debug("动态计算window: 基础={}分钟, banner数量={}, IO缓冲={}分钟, 总window={}分钟, 上限={}分钟",
                dynamicBaseMinutes, upcomingCount, ioBuffer, window, maxWindowMinutes);

            return window;
        } catch (Exception e) {
            log.error("动态计算window失败，使用默认值{}分钟", dynamicBaseMinutes, e);
            return dynamicBaseMinutes; // 使用配置的基础值作为默认
        }
    }
    
    /**
     * 服务启动时预热
     * 
     * 加载当前有效的Banner到Redis
     */
    @EventListener(ApplicationReadyEvent.class)
    public void preheatOnStartup() {
        log.info("开始启动预热...");
        LocalDateTime now = LocalDateTime.now();
        
        try {
            // 1. 从MySQL加载当前有效的Banner
            List<BannerDTO> activeBanners = loadActiveBannersFromMySQL(now);
            log.info("启动预热：从MySQL加载 {} 条有效Banner", activeBanners.size());
            
            // 2. 预热到Redis（status=active，启动时直接生效）
            for (BannerDTO banner : activeBanners) {
                preheatToRedis(banner, "active");
            }
            
            // 3. 更新有效列表
            redisCacheManager.updateActiveList(
                activeBanners.stream()
                    .map(BannerDTO::getBannerId)
                    .collect(Collectors.toSet())
            );
            
            // 4. 预热到LocalCache
            localCacheManager.putBannerList("active_banners", activeBanners);
            
            log.info("启动预热完成：共加载 {} 条Banner", activeBanners.size());
        } catch (Exception e) {
            log.error("启动预热失败", e);
        }
    }
    
    /**
     * 定时预热（每分钟检查）
     * 
     * 提前window分钟加载即将生效的Banner
     * 写入Redis时status=upcoming，防止提前暴露
     */
    @Scheduled(fixedRate = 60000)
    public void preheatUpcomingBanners() {
        LocalDateTime now = LocalDateTime.now();
        int window = getPreheatWindow(now);
        LocalDateTime upcoming = now.plusMinutes(window);
        
        try {
            // 查询window分钟内即将生效的Banner
            String sql = "SELECT banner_id, start_date, end_date, version " +
                        "FROM banner WHERE start_date BETWEEN ? AND ? AND end_date >= ?";
            
            List<BannerDTO> upcomingBanners = jdbcTemplate.query(sql,
                new Object[]{now, upcoming, now},
                (rs, rowNum) -> BannerDTO.builder()
                    .bannerId(rs.getLong("banner_id"))
                    .startDate(rs.getTimestamp("start_date").toLocalDateTime())
                    .endDate(rs.getTimestamp("end_date").toLocalDateTime())
                    .version(rs.getLong("version"))
                    .build()
            );
            
            if (!upcomingBanners.isEmpty()) {
                log.info("定时预热：发现 {} 条即将生效的Banner（window={}分钟）", 
                    upcomingBanners.size(), window);
                
                for (BannerDTO banner : upcomingBanners) {
                    // 【关键】写入status=upcoming，防止提前暴露
                    preheatToRedis(banner, "upcoming");
                    log.debug("预热即将生效Banner: bannerId={}, startDate={}, status=upcoming",
                        banner.getBannerId(), banner.getStartDate());
                }
            }
        } catch (Exception e) {
            log.error("定时预热失败", e);
        }
    }
    
    /**
     * 从MySQL加载当前有效的Banner
     */
    private List<BannerDTO> loadActiveBannersFromMySQL(LocalDateTime now) {
        String sql = "SELECT banner_id, start_date, end_date, version " +
                    "FROM banner WHERE start_date <= ? AND end_date >= ?";
        
        return jdbcTemplate.query(sql,
            new Object[]{now, now},
            (rs, rowNum) -> BannerDTO.builder()
                .bannerId(rs.getLong("banner_id"))
                .startDate(rs.getTimestamp("start_date").toLocalDateTime())
                .endDate(rs.getTimestamp("end_date").toLocalDateTime())
                .version(rs.getLong("version"))
                .build()
        );
    }
    
    /**
     * 预热到Redis
     * 
     * @param banner Banner数据
     * @param status 状态：upcoming/active/expired
     */
    private void preheatToRedis(BannerDTO banner, String status) {
        String redisKey = BANNER_KEY_PREFIX + banner.getBannerId();
        
        Map<String, String> map = new HashMap<>();
        map.put("bannerId", String.valueOf(banner.getBannerId()));
        map.put("startDate", banner.getStartDate().toString());
        map.put("endDate", banner.getEndDate().toString());
        map.put("version", String.valueOf(banner.getVersion()));
        map.put("status", status); // 【关键】状态字段
        map.put("updateTime", LocalDateTime.now().toString());
        
        redisTemplate.opsForHash().putAll(redisKey, map);
        
        // 只有active状态的banner才加入有效列表
        if ("active".equals(status)) {
            redisTemplate.opsForSet().add(ACTIVE_LIST_KEY, String.valueOf(banner.getBannerId()));
        }
    }
}
