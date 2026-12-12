package com.example.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * API 网关入口。
 *
 * <p>职责：统一入口、路由转发、基于 Redis 令牌桶的限流。
 * 默认监听 8088，将 /api/** 转发到后端 8080。
 */
@SpringBootApplication
public class GatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(GatewayApplication.class, args);
    }
}
