package com.banner.common.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Banner变更事件
 * 用于Kafka消息传递
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BannerChangeEvent implements Serializable {
    
    private static final long serialVersionUID = 1L;
    
    /**
     * 消息唯一ID（用于幂等）
     */
    private String messageId;
    
    /**
     * Banner ID
     */
    private Long bannerId;
    
    /**
     * 操作类型：CREATE/UPDATE/DELETE
     */
    private String action;
    
    /**
     * 数据版本号
     */
    private Long version;
    
    /**
     * 消息时间戳
     */
    private Long timestamp;
    
    /**
     * 开始时间
     */
    private LocalDateTime startDate;
    
    /**
     * 结束时间
     */
    private LocalDateTime endDate;
}
