package com.example.learning.telemetry.service;

import com.example.learning.config.RabbitManagementProperties;
import com.example.learning.config.RabbitMqConfig;
import com.example.learning.telemetry.dto.response.MqMetricsResponse;
import com.example.learning.telemetry.dto.response.MqMetricsResponse.QueueStats;
import com.example.learning.telemetry.dto.response.MqMetricsResponse.TaskCounters;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.QueueInformation;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import com.example.learning.resource.service.TaskStatusService;

/**
 * 读取 RabbitMQ 队列指标。
 *
 * <p>优先调用 RabbitMQ Management HTTP API（能拿到未确认数、收发速率）；
 * 管理端口不可用时降级为 AmqpAdmin（只能拿到积压数和消费者数），
 * 保证大屏在任何情况下都不会白屏。
 */
@Slf4j
@Service
public class MqMetricsService {

    private static final String VHOST_ROOT = "%2F";

    private final AmqpAdmin amqpAdmin;
    private final TaskStatusService taskStatusService;
    private final RabbitManagementProperties properties;
    private final RestClient restClient;
    private final String authorization;

    public MqMetricsService(AmqpAdmin amqpAdmin,
                            TaskStatusService taskStatusService,
                            RabbitManagementProperties properties) {
        this.amqpAdmin = amqpAdmin;
        this.taskStatusService = taskStatusService;
        this.properties = properties;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.getConnectTimeoutMs());
        factory.setReadTimeout(properties.getReadTimeoutMs());
        this.restClient = RestClient.builder().requestFactory(factory).build();

        String raw = properties.getUsername() + ":" + properties.getPassword();
        this.authorization = "Basic " + Base64.getEncoder()
                .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public MqMetricsResponse metrics() {
        QueueStats main = fetch(RabbitMqConfig.TASK_QUEUE);
        QueueStats retry = fetch(RabbitMqConfig.RETRY_QUEUE);
        QueueStats deadLetter = fetch(RabbitMqConfig.DLQ);
        TaskCounters counters = taskStatusService.counters();

        boolean managementAvailable = main.available() && retry.available() && deadLetter.available();
        return new MqMetricsResponse(
                System.currentTimeMillis(), managementAvailable, main, retry, deadLetter, counters);
    }

    private QueueStats fetch(String queueName) {
        try {
            Map<String, Object> body = restClient.get()
                    .uri(URI.create(properties.getManagementUrl() + "/api/queues/" + VHOST_ROOT + "/" + queueName))
                    .header(HttpHeaders.AUTHORIZATION, authorization)
                    .retrieve()
                    .body(new ParameterizedTypeReference<Map<String, Object>>() {
                    });

            if (body == null) {
                return fallback(queueName, false);
            }

            return new QueueStats(
                    queueName,
                    number(body.get("messages_ready")),
                    number(body.get("messages_unacknowledged")),
                    number(body.get("consumers")),
                    rate(body, "publish_details"),
                    rate(body, "deliver_get_details"),
                    true);
        } catch (Exception e) {
            log.debug("rabbitmq management api unavailable for queue {}: {}", queueName, e.getMessage());
            return fallback(queueName, false);
        }
    }

    /** 管理端口不可用时的降级方案：只取积压数与消费者数。 */
    private QueueStats fallback(String queueName, boolean available) {
        try {
            QueueInformation info = amqpAdmin.getQueueInfo(queueName);
            if (info != null) {
                return new QueueStats(queueName, info.getMessageCount(), 0,
                        info.getConsumerCount(), 0, 0, available);
            }
        } catch (Exception e) {
            log.debug("amqp admin unavailable for queue {}: {}", queueName, e.getMessage());
        }
        return new QueueStats(queueName, 0, 0, 0, 0, 0, false);
    }

    private long number(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private double rate(Map<String, Object> body, String section) {
        Object messageStats = body.get("message_stats");
        if (!(messageStats instanceof Map<?, ?> stats)) {
            return 0;
        }
        Object details = stats.get(section);
        if (!(details instanceof Map<?, ?> detail)) {
            return 0;
        }
        Object rate = detail.get("rate");
        return rate instanceof Number number ? number.doubleValue() : 0;
    }
}
