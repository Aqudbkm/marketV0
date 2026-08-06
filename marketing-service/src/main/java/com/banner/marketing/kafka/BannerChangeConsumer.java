package com.banner.marketing.kafka;

import com.banner.common.event.BannerChangeEvent;
import com.banner.marketing.cache.LocalCacheManager;
import com.banner.marketing.cache.RedisCacheManager;
import com.banner.marketing.dto.BannerDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.concurrent.TimeUnit;

/**
 * Banner变更消息消费者
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class BannerChangeConsumer {
    
    private final RedisCacheManager redisCacheManager;
    private final LocalCacheManager localCacheManager;
    private final StringRedisTemplate redisTemplate;
    
    private static final String PROCESSED_MSGS_PREFIX = "processed_msgs:";
    
    @KafkaListener(topics = "banner-change", groupId = "marketing-group")
    public void consume(BannerChangeEvent event) {
        log.info("收到Kafka消息: messageId={}, bannerId={}, action={}, version={}",
            event.getMessageId(), event.getBannerId(), event.getAction(), event.getVersion());
        
        // 1. 幂等校验
        if (isProcessed(event.getMessageId(), event.getBannerId())) {
            log.info("消息已处理，跳过: {}", event.getMessageId());
            return;
        }
        
        // 2. 版本号比较
        Long redisVersion = redisCacheManager.getVersion(event.getBannerId());
        if (redisVersion != null && redisVersion >= event.getVersion()) {
            log.info("Redis版本较新，忽略旧消息: current={}, received={}",
                redisVersion, event.getVersion());
            return;
        }
        
        // 3. 处理消息
        if ("DELETE".equals(event.getAction())) {
            // 删除操作
            redisCacheManager.deleteBanner(event.getBannerId());
            localCacheManager.evict(event.getBannerId());
        } else {
            // CREATE或UPDATE操作
            BannerDTO banner = BannerDTO.builder()
                .bannerId(event.getBannerId())
                .startDate(event.getStartDate())
                .endDate(event.getEndDate())
                .version(event.getVersion())
                .build();
            
            redisCacheManager.putBanner(banner);
            localCacheManager.evict(event.getBannerId());
        }
        
        // 4. 记录幂等
        recordProcessed(event.getMessageId(), event.getBannerId());
        
        log.info("处理Kafka消息完成: messageId={}", event.getMessageId());
    }
    
    /**
     * 检查消息是否已处理
     */
    private boolean isProcessed(String messageId, Long bannerId) {
        String key = PROCESSED_MSGS_PREFIX + bannerId;
        Boolean isMember = redisTemplate.opsForSet().isMember(key, messageId);
        return Boolean.TRUE.equals(isMember);
    }
    
    /**
     * 记录已处理的消息
     */
    private void recordProcessed(String messageId, Long bannerId) {
        String key = PROCESSED_MSGS_PREFIX + bannerId;
        redisTemplate.opsForSet().add(key, messageId);
        redisTemplate.expire(key, 7, TimeUnit.DAYS);
    }
}
