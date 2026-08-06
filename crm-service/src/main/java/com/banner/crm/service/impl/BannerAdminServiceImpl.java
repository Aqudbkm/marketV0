package com.banner.crm.service.impl;

import com.banner.crm.dto.BannerRequest;
import com.banner.crm.dto.BannerResponse;
import com.banner.crm.entity.Banner;
import com.banner.crm.kafka.BannerChangeProducer;
import com.banner.crm.repository.BannerRepository;
import com.banner.crm.service.BannerAdminService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Banner管理服务实现
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class BannerAdminServiceImpl implements BannerAdminService {
    
    private final BannerRepository bannerRepository;
    private final BannerChangeProducer bannerChangeProducer;
    
    @Override
    @Transactional
    public BannerResponse createBanner(BannerRequest request) {
        Banner banner = Banner.builder()
            .startDate(request.getStartDate())
            .endDate(request.getEndDate())
            .version(0L)
            .build();
        
        Banner saved = bannerRepository.save(banner);
        
        // 发送Kafka消息
        bannerChangeProducer.sendBannerChange(saved, "CREATE");
        
        log.info("创建Banner成功: id={}, version={}", saved.getBannerId(), saved.getVersion());
        
        return convertToResponse(saved);
    }
    
    @Override
    @Transactional
    public BannerResponse updateBanner(Long bannerId, BannerRequest request) {
        Banner banner = bannerRepository.findById(bannerId)
            .orElseThrow(() -> new RuntimeException("Banner not found: " + bannerId));
        
        banner.setStartDate(request.getStartDate());
        banner.setEndDate(request.getEndDate());
        banner.incrementVersion();
        
        Banner saved = bannerRepository.save(banner);
        
        // 发送Kafka消息
        bannerChangeProducer.sendBannerChange(saved, "UPDATE");
        
        log.info("更新Banner成功: id={}, version={}", saved.getBannerId(), saved.getVersion());
        
        return convertToResponse(saved);
    }
    
    @Override
    @Transactional
    public void deleteBanner(Long bannerId) {
        Banner banner = bannerRepository.findById(bannerId)
            .orElseThrow(() -> new RuntimeException("Banner not found: " + bannerId));
        
        bannerRepository.delete(banner);
        
        // 发送Kafka消息
        bannerChangeProducer.sendBannerChange(banner, "DELETE");
        
        log.info("删除Banner成功: id={}", bannerId);
    }
    
    @Override
    public BannerResponse getBanner(Long bannerId) {
        Banner banner = bannerRepository.findById(bannerId)
            .orElseThrow(() -> new RuntimeException("Banner not found: " + bannerId));
        return convertToResponse(banner);
    }
    
    @Override
    public List<BannerResponse> listAllBanners() {
        return bannerRepository.findAll().stream()
            .map(this::convertToResponse)
            .collect(Collectors.toList());
    }
    
    private BannerResponse convertToResponse(Banner banner) {
        return BannerResponse.builder()
            .bannerId(banner.getBannerId())
            .startDate(banner.getStartDate())
            .endDate(banner.getEndDate())
            .version(banner.getVersion())
            .updateTime(banner.getUpdateTime())
            .build();
    }
}
