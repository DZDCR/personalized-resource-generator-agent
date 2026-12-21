package com.example.learning.config;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 注册限流拦截器。
 *
 * <p>排除文件上传接口：分片上传天然是高频请求，
 * 若与普通 API 共用同一个桶，会误伤大文件传输。
 */
@Configuration
@RequiredArgsConstructor
public class WebMvcConfig implements WebMvcConfigurer {

    private final ApiRateLimitInterceptor apiRateLimitInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(apiRateLimitInterceptor)
                .addPathPatterns("/api/**")
                // 监控指标接口不能限流：否则大屏轮询会自己消耗令牌，观测结果失真
                .excludePathPatterns("/api/files/**", "/api/ops/**");
    }
}
