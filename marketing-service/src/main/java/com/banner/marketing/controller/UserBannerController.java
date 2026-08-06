package com.banner.marketing.controller;

import com.banner.marketing.dto.BannerDTO;
import com.banner.marketing.service.UserBannerService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 用户Banner查询控制器
 * 支持30w QPS高并发，userId精准投放
 */
@RestController
@RequestMapping("/api/marketing/user-banners")
@RequiredArgsConstructor
public class UserBannerController {
    
    private final UserBannerService userBannerService;
    
    /**
     * 获取用户Banner列表
     * 核心接口，支撑30w QPS
     * 
     * @param userId 用户ID
     * @return 用户个性化Banner列表
     */
    @GetMapping("/{userId}")
    public ResponseEntity<List<BannerDTO>> getUserBanners(@PathVariable Long userId) {
        List<BannerDTO> banners = userBannerService.getUserBanners(userId);
        return ResponseEntity.ok(banners);
    }
    
    /**
     * 批量获取用户Banner (用于预热)
     * 
     * @param userIds 用户ID列表
     * @return 批量用户Banner
     */
    @PostMapping("/batch")
    public ResponseEntity<Void> batchPreloadUsers(@RequestBody List<Long> userIds) {
        userBannerService.batchPreloadUsers(userIds);
        return ResponseEntity.ok().build();
    }
}
