package com.banner.crm.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Banner响应DTO
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BannerResponse {
    
    private Long bannerId;
    
    private LocalDateTime startDate;
    
    private LocalDateTime endDate;
    
    private Long version;
    
    private LocalDateTime updateTime;
}
