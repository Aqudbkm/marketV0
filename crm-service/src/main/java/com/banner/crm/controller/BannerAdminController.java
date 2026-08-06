package com.banner.crm.controller;

import com.banner.crm.dto.BannerRequest;
import com.banner.crm.dto.BannerResponse;
import com.banner.crm.service.BannerAdminService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Banner管理控制器
 */
@RestController
@RequestMapping("/api/crm/banners")
@RequiredArgsConstructor
public class BannerAdminController {
    
    private final BannerAdminService bannerAdminService;
    
    /**
     * 创建Banner
     */
    @PostMapping
    public ResponseEntity<BannerResponse> createBanner(@RequestBody BannerRequest request) {
        return ResponseEntity.ok(bannerAdminService.createBanner(request));
    }
    
    /**
     * 更新Banner
     */
    @PutMapping("/{bannerId}")
    public ResponseEntity<BannerResponse> updateBanner(
            @PathVariable Long bannerId,
            @RequestBody BannerRequest request) {
        return ResponseEntity.ok(bannerAdminService.updateBanner(bannerId, request));
    }
    
    /**
     * 删除Banner
     */
    @DeleteMapping("/{bannerId}")
    public ResponseEntity<Void> deleteBanner(@PathVariable Long bannerId) {
        bannerAdminService.deleteBanner(bannerId);
        return ResponseEntity.ok().build();
    }
    
    /**
     * 查询Banner详情
     */
    @GetMapping("/{bannerId}")
    public ResponseEntity<BannerResponse> getBanner(@PathVariable Long bannerId) {
        return ResponseEntity.ok(bannerAdminService.getBanner(bannerId));
    }
    
    /**
     * 查询所有Banner
     */
    @GetMapping
    public ResponseEntity<List<BannerResponse>> listAllBanners() {
        return ResponseEntity.ok(bannerAdminService.listAllBanners());
    }
}
