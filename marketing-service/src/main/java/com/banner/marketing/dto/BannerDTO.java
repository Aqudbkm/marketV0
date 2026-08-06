package com.banner.marketing.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Banner数据传输对象
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BannerDTO {
    
    private Long bannerId;
    
    private LocalDateTime startDate;
    
    private LocalDateTime endDate;
    
    private Long version;
}
