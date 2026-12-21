package com.example.learning.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 队列指标采样参数（对应 application.yml 的 app.mq.metrics）。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.mq.metrics")
public class MqMetricsSamplingProperties {

    /** 是否开启定时采样；关掉后大屏只剩实时接口，没有趋势曲线 */
    private boolean sampleEnabled = true;

    /** 采样间隔（毫秒）。太密会把采样表写爆，太疏曲线会失真 */
    private long sampleIntervalMs = 5000;

    /** 采样数据保留时长（小时）：超过的旧行由采样任务顺带清理 */
    private int retentionHours = 72;
}
