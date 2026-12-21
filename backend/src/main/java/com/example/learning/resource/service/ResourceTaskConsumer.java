package com.example.learning.resource.service;

import com.example.learning.agent.Orchestrator;
import com.example.learning.config.MqProperties;
import com.example.learning.config.RabbitMqConfig;
import com.example.learning.resource.dto.message.ResourceGenerateMessage;
import com.rabbitmq.client.Channel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Duration;
import com.example.learning.telemetry.service.DistributedSemaphore;

/**
 * 资源生成任务消费者。
 *
 * <p>可靠性三件套：
 * 1. 幂等：Redis SETNX 做消息去重，重复投递同一 taskId 直接跳过；
 * 2. 流控：分布式信号量限制同时调用大模型的任务数，抢不到名额就延迟重投；
 * 3. 重试/死信：失败先投递到 TTL 重试队列，超过次数后 nack 进死信队列。
 *
 * <p>手动 ack：业务处理完成后才确认，避免"还没生成完消息就没了"。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ResourceTaskConsumer {

    private static final String DEDUP_PREFIX = "task:dedup:";
    private static final String SEMAPHORE_NAME = "llm:concurrency";

    private final Orchestrator orchestrator;
    private final TaskStatusService taskStatusService;
    private final DistributedSemaphore semaphore;
    private final StringRedisTemplate stringRedisTemplate;
    private final RabbitTemplate rabbitTemplate;
    private final MqProperties mqProperties;

    @RabbitListener(queues = RabbitMqConfig.TASK_QUEUE)
    public void handle(ResourceGenerateMessage message,
                       Channel channel,
                       @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag) throws IOException {
        String taskId = message.taskId();
        String dedupKey = DEDUP_PREFIX + taskId;

        // 1. 幂等：SET NX EX 是原子命令，重复消息只有第一次能写入成功
        Boolean firstDelivery = stringRedisTemplate.opsForValue()
                .setIfAbsent(dedupKey, "1", Duration.ofHours(2));
        if (Boolean.FALSE.equals(firstDelivery)) {
            log.info("duplicate message ignored, taskId={}", taskId);
            channel.basicAck(deliveryTag, false);
            return;
        }

        // 2. 流控：抢不到 LLM 并发名额，交给重试队列延迟重投，不阻塞消费线程
        String permitId = semaphore.tryAcquire(
                SEMAPHORE_NAME,
                mqProperties.getMaxConcurrentLlm(),
                Duration.ofSeconds(mqProperties.getLeaseSeconds()));
        if (permitId == null) {
            log.info("llm concurrency limit reached, requeue taskId={}", taskId);
            stringRedisTemplate.delete(dedupKey);
            handleRetryOrDead(message, "并发资源繁忙", channel, deliveryTag);
            return;
        }

        try {
            taskStatusService.markRunning(taskId);
            orchestrator.runTask(taskId, message.toRequest());
            taskStatusService.markDone(taskId);
            // 3. 业务成功后才确认消息
            channel.basicAck(deliveryTag, false);
            log.info("resource task done, taskId={}", taskId);
        } catch (Exception e) {
            log.error("resource task failed, taskId={}, retryCount={}", taskId, message.retryCount(), e);
            // 允许相同 taskId 重试，因此删除去重标记
            stringRedisTemplate.delete(dedupKey);
            handleRetryOrDead(message, e.getMessage(), channel, deliveryTag);
        } finally {
            semaphore.release(SEMAPHORE_NAME, permitId);
        }
    }

    /**
     * 未超过重试上限：投递到 TTL 重试队列（10 秒后自动回到主队列）；
     * 超过上限：nack 且不重回原队列，按主队列死信配置进入 DLQ。
     */
    private void handleRetryOrDead(ResourceGenerateMessage message, String reason,
                                   Channel channel, long deliveryTag) throws IOException {
        if (message.retryCount() < mqProperties.getMaxRetry()) {
            rabbitTemplate.convertAndSend(
                    RabbitMqConfig.RETRY_EXCHANGE,
                    RabbitMqConfig.RETRY_ROUTING_KEY,
                    message.nextRetry());
            log.info("task requeued for retry, taskId={}, nextRetry={}",
                    message.taskId(), message.retryCount() + 1);
            channel.basicAck(deliveryTag, false);
        } else {
            taskStatusService.markFailed(message.taskId(), reason);
            log.warn("task exhausted retries, sent to DLQ, taskId={}", message.taskId());
            channel.basicNack(deliveryTag, false, false);
        }
    }
}
