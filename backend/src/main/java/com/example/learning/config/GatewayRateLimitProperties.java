package com.example.learning.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 网关限流参数（与 gateway/application.yml 保持一致，用于大屏展示）。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.gateway-rate-limit")
public class GatewayRateLimitProperties {

    /** 每秒补充令牌数 */
    private int replenishRate = 10;

    /** 桶容量（瞬时突发上限） */
    private int burstCapacity = 20;

    /** 单次请求消耗令牌数 */
    private int requestedTokens = 1;
}
