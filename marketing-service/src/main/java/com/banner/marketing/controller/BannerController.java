package com.banner.marketing.controller;

import com.banner.marketing.dto.BannerDTO;
import com.banner.marketing.service.BannerService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Banner查询控制器
 * 支撑30w QPS的高并发查询
 */
@RestController
@RequestMapping("/api/marketing/banners")
@RequiredArgsConstructor
public class BannerController {
    
    private final BannerService bannerService;
    
    /**
     * 获取当前有效的Banner列表
     * 支撑30w QPS的高并发查询
     */
    @GetMapping
    public ResponseEntity<List<BannerDTO>> getActiveBanners() {
        return ResponseEntity.ok(bannerService.getActiveBanners());
    }
    
    /**
     * 获取单个Banner
     */
    @GetMapping("/{bannerId}")
    public ResponseEntity<BannerDTO> getBanner(@PathVariable Long bannerId) {
        BannerDTO banner = bannerService.getBanner(bannerId);
        if (banner == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(banner);
    }
}
