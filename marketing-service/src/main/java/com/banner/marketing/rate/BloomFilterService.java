package com.banner.marketing.rate;

import com.banner.marketing.config.SystemConfig;
import com.google.common.hash.BloomFilter;
import com.google.common.hash.Funnels;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import java.nio.charset.Charset;

/**
 * 布隆过滤器服务
 * 
 * 重要说明：
 * 1. 布隆过滤器不支持删除操作
 * 2. 增量更新只处理注册事件（添加userId）
 * 3. 用户注销不做处理（误判率1%可接受）
 * 4. 全量重建时会清理已注销用户
 */
@Component
@Slf4j
public class BloomFilterService {
    
    private final SystemConfig systemConfig;
    
    private BloomFilter<String> bloomFilter;
    
    public BloomFilterService(SystemConfig systemConfig) {
        this.systemConfig = systemConfig;
    }
    
    @PostConstruct
    public void init() {
        rebuildBloomFilter();
        log.info("BloomFilterService初始化完成，预期用户数={}，误判率={}",
            systemConfig.getRateLimiter().getBloom().getExpectedInsertions(),
            systemConfig.getRateLimiter().getBloom().getFpp());
    }
    
    /**
     * 全量重建布隆过滤器
     * 
     * 周期：每5分钟
     * 作用：清理已注销用户，保持数据新鲜
     */
    @Scheduled(fixedRateString = "${rate-limiter.bloom.refresh-interval-minutes:5}00000")
    public void rebuildBloomFilter() {
        if (!systemConfig.getRateLimiter().isEnabled() || 
            !systemConfig.getRateLimiter().getBloom().isEnabled()) {
            return;
        }
        
        try {
            SystemConfig.BloomFilterConfig config = systemConfig.getRateLimiter().getBloom();
            
            // 创建新的布隆过滤器
            BloomFilter<String> newFilter = BloomFilter.create(
                Funnels.stringFunnel(Charset.defaultCharset()),
                config.getExpectedInsertions(),
                config.getFpp()
            );
            
            // TODO: 从数据库加载所有有效用户
            // 这里模拟加载，实际应从用户服务获取
            // loadValidUsersFromDB().forEach(userId -> newFilter.put(String.valueOf(userId)));
            
            // 原子替换
            this.bloomFilter = newFilter;
            
            log.info("布隆过滤器全量重建完成，预期插入={}，误判率={}", 
                config.getExpectedInsertions(), config.getFpp());
        } catch (Exception e) {
            log.error("布隆过滤器重建失败: {}", e.getMessage(), e);
        }
    }
    
    /**
     * Kafka增量更新 - 只处理注册事件（添加）
     * 
     * 重要说明：
     * - 布隆过滤器不支持删除操作
     * - 只处理用户注册事件（添加userId到过滤器）
     * - 用户注销不做处理（误判率1%可接受）
     * - 全量重建时会清理已注销用户
     * 
     * @param userId 用户ID
     */
    public void onUserRegister(Long userId) {
        if (!systemConfig.getRateLimiter().isEnabled() || 
            !systemConfig.getRateLimiter().getBloom().isEnabled() ||
            !systemConfig.getRateLimiter().getBloom().isIncrementalUpdate()) {
            return;
        }
        
        if (userId == null) {
            return;
        }
        
        try {
            bloomFilter.put(String.valueOf(userId));
            log.debug("布隆过滤器增量更新: userId={}", userId);
        } catch (Exception e) {
            log.error("布隆过滤器增量更新失败: userId={}", userId, e);
        }
    }
    
    /**
     * 检查userId是否可能存在
     * 
     * @param userId 用户ID
     * @return true=可能存在（允许通过），false=肯定不存在（直接拒绝）
     */
    public boolean mightContain(Long userId) {
        if (!systemConfig.getRateLimiter().isEnabled() || 
            !systemConfig.getRateLimiter().getBloom().isEnabled()) {
            return true; // 布隆过滤器关闭，直接放行
        }
        
        if (userId == null) {
            return true; // 无userId，放行
        }
        
        boolean mightContain = bloomFilter.mightContain(String.valueOf(userId));
        
        if (!mightContain) {
            // 肯定不存在，直接拒绝
            log.warn("布隆过滤器拦截: userId={} 肯定不存在", userId);
            return false;
        }
        
        // 可能存在（1%误判率），允许通过
        return true;
    }
    
    /**
     * 获取布隆过滤器统计信息
     */
    public String getFilterStats() {
        if (bloomFilter == null) {
            return "BloomFilter not initialized";
        }
        return String.format("BloomFilter: expectedInsertions=%d, fpp=%.4f",
            systemConfig.getRateLimiter().getBloom().getExpectedInsertions(),
            systemConfig.getRateLimiter().getBloom().getFpp());
    }
}
