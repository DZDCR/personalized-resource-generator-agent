package com.example.learning.resource.service;

import com.example.learning.config.RabbitMqConfig;
import com.example.learning.resource.dto.message.ResourceGenerateMessage;
import com.example.learning.resource.dto.request.ResourceGenerateRequest;
import com.example.learning.resource.dto.response.GenerateTaskResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * 资源生成任务生产者：接口层只负责"入队"，真正的生成由消费者异步执行。
 *
 * <p>这样做的好处：
 * 1. 削峰：突发流量先堆在队列里，后端按自身能力消费；
 * 2. 解耦：接口响应时间不再取决于大模型生成耗时；
 * 3. 可靠：消息持久化 + 失败重试 + 死信队列兜底。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ResourceTaskProducer {

    private final RabbitTemplate rabbitTemplate;
    private final TaskStatusService taskStatusService;

    public GenerateTaskResponse submit(ResourceGenerateRequest request) {
        String taskId = UUID.randomUUID().toString();
        ResourceGenerateMessage message = new ResourceGenerateMessage(
                taskId,
                request.studentId(),
                request.topic(),
                request.resourceTypes(),
                request.constraints(),
                0,
                System.currentTimeMillis());

        // 先写状态再发消息：即使消息投递稍慢，前端立刻能查到 QUEUED
        taskStatusService.markQueued(taskId);

        rabbitTemplate.convertAndSend(
                RabbitMqConfig.TASK_EXCHANGE,
                RabbitMqConfig.TASK_ROUTING_KEY,
                message,
                msg -> {
                    // messageId 用于链路追踪与消费端幂等
                    msg.getMessageProperties().setMessageId(taskId);
                    // 持久化：RabbitMQ 重启后消息不丢
                    msg.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                    return msg;
                });

        log.info("resource task enqueued, taskId={}, topic={}", taskId, request.topic());
        return new GenerateTaskResponse(taskId, "QUEUED", "任务已进入队列，等待处理");
    }
}
