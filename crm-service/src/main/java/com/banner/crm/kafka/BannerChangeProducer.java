package com.banner.crm.kafka;

import com.banner.common.event.BannerChangeEvent;
import com.banner.crm.entity.Banner;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Banner变更消息生产者
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class BannerChangeProducer {
    
    private static final String TOPIC = "banner-change";
    
    private final KafkaTemplate<String, BannerChangeEvent> kafkaTemplate;
    
    /**
     * 发送Banner变更消息
     */
    public void sendBannerChange(Banner banner, String action) {
        BannerChangeEvent event = BannerChangeEvent.builder()
            .messageId(UUID.randomUUID().toString())
            .bannerId(banner.getBannerId())
            .action(action)
            .version(banner.getVersion())
            .timestamp(System.currentTimeMillis())
            .startDate(banner.getStartDate())
            .endDate(banner.getEndDate())
            .build();
        
        kafkaTemplate.send(TOPIC, String.valueOf(banner.getBannerId()), event)
            .whenComplete((result, ex) -> {
                if (ex != null) {
                    log.error("发送Kafka消息失败: {}", event.getMessageId(), ex);
                } else {
                    log.debug("发送Kafka消息成功: {}", event.getMessageId());
                }
            });
        
        log.info("发送Banner变更消息: bannerId={}, action={}, version={}", 
            banner.getBannerId(), action, banner.getVersion());
    }
}
