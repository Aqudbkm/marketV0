package com.banner.marketing.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * 系统统一配置
 * 从application-config.yml加载
 */
@Data
@Configuration
@ConfigurationProperties(prefix = "")
public class SystemConfig {
    
    private SystemInfo system;
    private RateLimitConfig rateLimit;
    private CacheConfig cache;
    private KafkaConfig kafka;
    private SchedulerConfig scheduler;
    private RoaringBitmapConfig roaringBitmap;
    private ProtobufConfig protobuf;
    private DorisConfig doris;
    private DegradeConfig degrade;
    
    @Data
    public static class SystemInfo {
        private String name;
        private String version;
    }
    
    @Data
    public static class RateLimitConfig {
        private int permitsPerSecond = 50000;
        private int maxBurst = 100000;
        private int warmupPeriodSeconds = 10;
    }

    // 新限流器配置
    private RateLimiterConfig rateLimiter;

    @Data
    public static class RateLimiterConfig {
        private boolean enabled = true;
        private boolean failOpen = true;
        private boolean alertEnabled = true;
        private GlobalRateLimitConfig global;
        private UserRateLimitConfig user;
        private BloomFilterConfig bloom;
        private RateLimitRedisConfig redis;
        private RefillExecutorConfig refillExecutor;
        private MetricsConfig metrics;
        private EmergencyConfig emergency;
    }

    @Data
    public static class GlobalRateLimitConfig {
        private int capacity = 600000;        // 30W QPS: 2秒缓冲
        private int rate = 600000;            // 30W QPS: 每秒填充速率
        private int batchSize = 30000;        // 30W QPS: 单次补货3万
        private int lowWaterMark = 3000;      // 30W QPS: 10%水位线
        private int refillIntervalMs = 100;   // 30W QPS: 100ms周期
        private String redisKey = "rate_limit:global";
        private int keyTtlSeconds = 30;
    }

    @Data
    public static class UserRateLimitConfig {
        private boolean enabled = true;
        private int windowSeconds = 5;
        private int maxRequestsPerWindow = 500;
        private int cacheMaxSize = 100000;
        private int cacheExpireSeconds = 5;
    }

    @Data
    public static class BloomFilterConfig {
        private boolean enabled = true;
        private long expectedInsertions = 10000000L;
        private double fpp = 0.01;
        private int refreshIntervalMinutes = 5;
        private boolean incrementalUpdate = true;
    }

    @Data
    public static class RateLimitRedisConfig {
        private int database = 1;
        private String host = "localhost";
        private int port = 6379;
        private String password = "";
        private ConnectionPoolConfig connectionPool;
    }

    @Data
    public static class ConnectionPoolConfig {
        private int maxActive = 20;
        private int maxIdle = 10;
        private int minIdle = 2;
        private int maxWait = 500;
    }

    @Data
    public static class RefillExecutorConfig {
        private int corePoolSize = 1;
        private int maxPoolSize = 1;
        private int queueCapacity = 10;
        private String threadNamePrefix = "rate-limiter-refiller";
    }

    @Data
    public static class MetricsConfig {
        private boolean enabled = true;
        private boolean logRejected = true;
        private double logSampleRate = 0.01;
    }

    @Data
    public static class EmergencyConfig {
        private boolean enabled = true;
        private int retryTimes = 3;
        private int retryIntervalMs = 10;
    }
    
    @Data
    public static class CacheConfig {
        private LocalCacheConfig local;
        private RedisCacheConfig redis;
    }
    
    @Data
    public static class LocalCacheConfig {
        private String type = "caffeine";
        private int maxSize = 100000;
        private int expireMinutes = 5;
        private boolean protobufCompression = true;
    }
    
    @Data
    public static class RedisCacheConfig {
        private String host = "localhost";
        private int port = 6379;
        private int database = 0;
        private int timeoutMs = 2000;
        private LettuceConfig lettuce;
    }
    
    @Data
    public static class LettuceConfig {
        private PoolConfig pool;
    }
    
    @Data
    public static class PoolConfig {
        private int maxActive = 100;
        private int maxIdle = 50;
        private int minIdle = 10;
    }
    
    @Data
    public static class KafkaConfig {
        private String bootstrapServers;
        private ConsumerConfig consumer;
        private ProducerConfig producer;
    }
    
    @Data
    public static class ConsumerConfig {
        private String groupId = "marketing-group";
        private String autoOffsetReset = "earliest";
    }
    
    @Data
    public static class ProducerConfig {
        private String acks = "all";
        private int retries = 3;
        private boolean enableIdempotence = true;
    }
    
    @Data
    public static class SchedulerConfig {
        private SyncConfig sync;
        private PreloadConfig preload;
    }
    
    @Data
    public static class SyncConfig {
        private long rateMs = 300000;
        private int batchSize = 10000;
    }
    
    @Data
    public static class PreloadConfig {
        private String cron = "0 0 0 * * ?";
    }
    
    @Data
    public static class RoaringBitmapConfig {
        private boolean enabled = true;
        private int bufferSize = 8192;
    }
    
    @Data
    public static class ProtobufConfig {
        private boolean enabled = true;
    }
    
    @Data
    public static class DorisConfig {
        private String jdbcUrl;
        private String username;
        private String password;
        private String driverClassName;
    }
    
    @Data
    public static class DegradeConfig {
        private List<Long> defaultBannerIds;
    }
}
