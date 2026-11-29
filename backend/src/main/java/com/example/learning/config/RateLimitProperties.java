package com.example.learning.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 后端接口限流参数（对应 application.yml 的 app.rate-limit）。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.rate-limit")
public class RateLimitProperties {

    /** 桶容量：允许的瞬时突发请求数 */
    private int burstCapacity = 20;

    /** 每秒补充令牌数：稳态 QPS */
    private double replenishRate = 10;

    /** 每个请求消耗的令牌数 */
    private int requestedTokens = 1;
}
