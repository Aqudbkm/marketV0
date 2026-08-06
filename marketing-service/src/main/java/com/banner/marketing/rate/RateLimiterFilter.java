package com.banner.marketing.rate;

import com.banner.marketing.config.SystemConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import javax.servlet.*;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;

/**
 * 限流过滤器（入口层）
 * 
 * 过滤顺序：
 * 1. 布隆过滤器 - 拦截无效userId
 * 2. 单用户限流 - 防止脚本刷接口
 * 3. 本地令牌池 - 获取令牌（为空立即拒绝，绝不去Redis）
 * 
 * 关键设计：本地池为空立即返回429，绝不去Redis！
 */
@Component
@Order(1) // 最高优先级
@Slf4j
public class RateLimiterFilter implements Filter {
    
    private final BloomFilterService bloomFilterService;
    private final UserRateLimiter userRateLimiter;
    private final LocalTokenPool localTokenPool;
    private final TokenRefillService tokenRefillService;
    private final SystemConfig systemConfig;
    
    public RateLimiterFilter(BloomFilterService bloomFilterService,
                            UserRateLimiter userRateLimiter,
                            LocalTokenPool localTokenPool,
                            TokenRefillService tokenRefillService,
                            SystemConfig systemConfig) {
        this.bloomFilterService = bloomFilterService;
        this.userRateLimiter = userRateLimiter;
        this.localTokenPool = localTokenPool;
        this.tokenRefillService = tokenRefillService;
        this.systemConfig = systemConfig;
    }
    
    @Override
    public void init(FilterConfig filterConfig) throws ServletException {
        log.info("RateLimiterFilter初始化完成");
    }
    
    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        
        HttpServletRequest httpRequest = (HttpServletRequest) request;
        HttpServletResponse httpResponse = (HttpServletResponse) response;
        
        // 限流器关闭，直接放行
        if (!systemConfig.getRateLimiter().isEnabled()) {
            chain.doFilter(request, response);
            return;
        }
        
        // 获取userId
        Long userId = extractUserId(httpRequest);
        
        // Step 1: 布隆过滤器 - 拦截无效userId
        if (!bloomFilterService.mightContain(userId)) {
            rejectRequest(httpResponse, "Invalid userId");
            return;
        }
        
        // Step 2: 单用户限流 - 防止脚本刷接口
        if (!userRateLimiter.tryAcquire(userId)) {
            rejectRequest(httpResponse, "User rate limit exceeded");
            return;
        }
        
        // Step 3: 本地令牌池 - 获取令牌
        if (!localTokenPool.tryAcquire()) {
            // 本地池为空，立即拒绝
            // 触发紧急补货（异步）
            tokenRefillService.checkAndTriggerEmergencyRefill();
            rejectRequest(httpResponse, "Global rate limit exceeded");
            return;
        }
        
        // 【残留3修复】检查是否需要紧急补货（异步信号，不阻塞，绝不碰Redis）
        tokenRefillService.checkAndTriggerEmergencyRefill();
        
        // 放行
        chain.doFilter(request, response);
    }
    
    @Override
    public void destroy() {
        log.info("RateLimiterFilter销毁");
    }
    
    /**
     * 从请求中提取userId
     * 
     * 支持：
     * 1. Header: X-User-Id
     * 2. Query Param: userId
     * 3. Path Variable: /api/marketing/user-banners/{userId}
     */
    private Long extractUserId(HttpServletRequest request) {
        // 1. 从Header获取
        String userIdStr = request.getHeader("X-User-Id");
        if (userIdStr != null && !userIdStr.isEmpty()) {
            try {
                return Long.parseLong(userIdStr);
            } catch (NumberFormatException e) {
                log.warn("Invalid userId in header: {}", userIdStr);
            }
        }
        
        // 2. 从Query Param获取
        userIdStr = request.getParameter("userId");
        if (userIdStr != null && !userIdStr.isEmpty()) {
            try {
                return Long.parseLong(userIdStr);
            } catch (NumberFormatException e) {
                log.warn("Invalid userId in query param: {}", userIdStr);
            }
        }
        
        // 3. 从Path Variable获取（/api/marketing/user-banners/{userId}）
        String path = request.getRequestURI();
        if (path.contains("/user-banners/")) {
            String[] parts = path.split("/");
            if (parts.length > 0) {
                String lastPart = parts[parts.length - 1];
                try {
                    return Long.parseLong(lastPart);
                } catch (NumberFormatException e) {
                    // 不是数字，忽略
                }
            }
        }
        
        return null;
    }
    
    /**
     * 拒绝请求，返回429
     */
    private void rejectRequest(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_TOO_MANY_REQUESTS); // 429
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(String.format(
            "{\"code\":429,\"message\":\"%s\",\"data\":null}", message));
        
        // 采样记录限流日志
        if (shouldLogRejected()) {
            log.warn("请求被限流: {}", message);
        }
    }
    
    /**
     * 是否记录限流日志（采样）
     */
    private boolean shouldLogRejected() {
        if (!systemConfig.getRateLimiter().getMetrics().isLogRejected()) {
            return false;
        }
        double sampleRate = systemConfig.getRateLimiter().getMetrics().getLogSampleRate();
        return Math.random() < sampleRate;
    }
}
