package com.banner.marketing.service;

import com.banner.marketing.dto.BannerDTO;

import java.util.List;

/**
 * Banner查询服务接口
 */
public interface BannerService {
    
    /**
     * 获取当前有效的Banner列表
     */
    List<BannerDTO> getActiveBanners();
    
    /**
     * 获取单个Banner
     */
    BannerDTO getBanner(Long bannerId);
}
