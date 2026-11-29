package com.example.learning.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 队列消费参数（对应 application.yml 的 app.mq）。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.mq")
public class MqProperties {

    /** 最大重试次数，超过后进入死信队列 */
    private int maxRetry = 3;

    /** 并发名额租约时长（秒），持有者崩溃后自动释放 */
    private long leaseSeconds = 300;

    /** 同一时刻允许真正调用大模型的任务数 */
    private int maxConcurrentLlm = 3;
}
