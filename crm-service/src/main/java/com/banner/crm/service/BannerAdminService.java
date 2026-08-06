package com.banner.crm.service;

import com.banner.crm.dto.BannerRequest;
import com.banner.crm.dto.BannerResponse;

import java.util.List;

/**
 * Banner管理服务接口
 */
public interface BannerAdminService {
    
    /**
     * 创建Banner
     */
    BannerResponse createBanner(BannerRequest request);
    
    /**
     * 更新Banner
     */
    BannerResponse updateBanner(Long bannerId, BannerRequest request);
    
    /**
     * 删除Banner
     */
    void deleteBanner(Long bannerId);
    
    /**
     * 查询Banner详情
     */
    BannerResponse getBanner(Long bannerId);
    
    /**
     * 查询所有Banner
     */
    List<BannerResponse> listAllBanners();
}
