package com.banner.marketing.protobuf;

import com.banner.marketing.dto.BannerDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Protobuf序列化/反序列化工具
 */
@Component
@Slf4j
public class ProtobufSerializer {
    
    /**
     * 将BannerDTO序列化为Protobuf字节数组
     */
    public byte[] serializeBanner(BannerDTO banner) {
        try {
            BannerProto.BannerMessage message = BannerProto.BannerMessage.newBuilder()
                .setBannerId(banner.getBannerId())
                .setStartDate(banner.getStartDate().toString())
                .setEndDate(banner.getEndDate().toString())
                .setVersion(banner.getVersion())
                .build();
            
            return message.toByteArray();
        } catch (Exception e) {
            log.error("Banner序列化失败: {}", banner.getBannerId(), e);
            return null;
        }
    }
    
    /**
     * 将Protobuf字节数组反序列化为BannerDTO
     */
    public BannerDTO deserializeBanner(byte[] data) {
        try {
            BannerProto.BannerMessage message = BannerProto.BannerMessage.parseFrom(data);
            
            return BannerDTO.builder()
                .bannerId(message.getBannerId())
                .startDate(LocalDateTime.parse(message.getStartDate()))
                .endDate(LocalDateTime.parse(message.getEndDate()))
                .version(message.getVersion())
                .build();
        } catch (Exception e) {
            log.error("Banner反序列化失败", e);
            return null;
        }
    }
    
    /**
     * 将Banner列表序列化为Protobuf字节数组
     */
    public byte[] serializeBannerList(List<BannerDTO> banners) {
        try {
            BannerProto.UserBannerListMessage.Builder builder = 
                BannerProto.UserBannerListMessage.newBuilder();
            
            for (BannerDTO banner : banners) {
                builder.addBanners(
                    BannerProto.BannerMessage.newBuilder()
                        .setBannerId(banner.getBannerId())
                        .setStartDate(banner.getStartDate().toString())
                        .setEndDate(banner.getEndDate().toString())
                        .setVersion(banner.getVersion())
                        .build()
                );
            }
            
            return builder.build().toByteArray();
        } catch (Exception e) {
            log.error("Banner列表序列化失败", e);
            return null;
        }
    }
    
    /**
     * 将Protobuf字节数组反序列化为Banner列表
     */
    public List<BannerDTO> deserializeBannerList(byte[] data) {
        try {
            BannerProto.UserBannerListMessage message = 
                BannerProto.UserBannerListMessage.parseFrom(data);
            
            List<BannerDTO> banners = new ArrayList<>();
            for (BannerProto.BannerMessage bannerMsg : message.getBannersList()) {
                banners.add(BannerDTO.builder()
                    .bannerId(bannerMsg.getBannerId())
                    .startDate(LocalDateTime.parse(bannerMsg.getStartDate()))
                    .endDate(LocalDateTime.parse(bannerMsg.getEndDate()))
                    .version(bannerMsg.getVersion())
                    .build()
                );
            }
            
            return banners;
        } catch (Exception e) {
            log.error("Banner列表反序列化失败", e);
            return new ArrayList<>();
        }
    }
    
    /**
     * 计算压缩率
     */
    public double calculateCompressionRatio(String json, byte[] protobuf) {
        if (json == null || protobuf == null) {
            return 0.0;
        }
        return (double) protobuf.length / json.getBytes().length;
    }
}
