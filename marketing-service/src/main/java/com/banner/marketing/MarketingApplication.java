package com.banner.marketing;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.scheduling.annotation.EnableScheduling;

import com.banner.marketing.config.SystemConfig;

/**
 * 营销服务启动类
 * 高并发精准投放系统
 */
@SpringBootApplication
@EnableCaching
@EnableScheduling
@EnableConfigurationProperties(SystemConfig.class)
public class MarketingApplication {

    public static void main(String[] args) {
        SpringApplication.run(MarketingApplication.class, args);
    }
}
