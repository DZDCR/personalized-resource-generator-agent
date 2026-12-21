package com.example.learning.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * RabbitMQ 管理端 API 配置（用于大屏读取队列指标）。
 *
 * <p>Management API 默认地址 http://localhost:15672，
 * 账号与 docker-compose 中的 RABBITMQ_DEFAULT_USER/PASS 一致。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.rabbitmq")
public class RabbitManagementProperties {

    private String managementUrl = "http://localhost:15672";
    private String username = "learning";
    private String password = "learning123";

    /** 超时时间要短：大屏每 2 秒轮询一次，不能卡住 */
    private int connectTimeoutMs = 1500;
    private int readTimeoutMs = 1500;
}
