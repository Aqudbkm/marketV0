package com.banner.crm.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Banner请求DTO
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BannerRequest {
    
    private Long bannerId;
    
    private LocalDateTime startDate;
    
    private LocalDateTime endDate;
}
