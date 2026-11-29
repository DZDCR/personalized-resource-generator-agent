package com.example.learning.config;

import org.springframework.amqp.core.*;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * RabbitMQ 组件拓扑。
 *
 * <pre>
 *                  ┌─────────────── 主链路 ───────────────┐
 * producer ──► learning.task.exchange ──(resource.generate)──► learning.resource.generate.queue
 *                  │                                                    │
 *                  │                              消费失败(未超上限) ──► retry.exchange
 *                  │                                                    ▼
 *                  │                                      retry.queue（TTL 10s）
 *                  │                                                    │ 过期死信回主交换机
 *                  │                                                    └──► 主队列
 *                  └── 消费失败(超过上限/拒收) ──► learning.task.dlx ──► learning.resource.generate.dlq
 * </pre>
 *
 * 关键点：
 * 1. 主队列配置死信交换机，拒收的消息不会丢，会进 DLQ 便于排查；
 * 2. 重试队列不直接消费，靠 x-message-ttl 延迟后又回到主队列，实现"延迟重试"；
 * 3. 消息用 JSON 序列化，便于在 RabbitMQ 控制台直接阅读。
 */
@Configuration
public class RabbitMqConfig {

    public static final String TASK_EXCHANGE = "learning.task.exchange";
    public static final String TASK_QUEUE = "learning.resource.generate.queue";
    public static final String TASK_ROUTING_KEY = "resource.generate";

    public static final String RETRY_EXCHANGE = "learning.task.retry.exchange";
    public static final String RETRY_QUEUE = "learning.resource.generate.retry.queue";
    public static final String RETRY_ROUTING_KEY = "resource.generate.retry";

    public static final String DLX = "learning.task.dlx";
    public static final String DLQ = "learning.resource.generate.dlq";
    public static final String DLQ_ROUTING_KEY = "resource.generate.dead";

    /** 重试延迟：消息在重试队列停留 10 秒后死信回主队列 */
    private static final int RETRY_TTL_MS = 10_000;

    @Bean
    public TopicExchange taskExchange() {
        return ExchangeBuilder.topicExchange(TASK_EXCHANGE).durable(true).build();
    }

    @Bean
    public Queue taskQueue() {
        return QueueBuilder.durable(TASK_QUEUE)
                .withArgument("x-dead-letter-exchange", DLX)
                .withArgument("x-dead-letter-routing-key", DLQ_ROUTING_KEY)
                .build();
    }

    @Bean
    public Binding taskBinding(@Qualifier("taskQueue") Queue taskQueue,
                               @Qualifier("taskExchange") TopicExchange taskExchange) {
        return BindingBuilder.bind(taskQueue).to(taskExchange).with(TASK_ROUTING_KEY);
    }

    @Bean
    public TopicExchange retryExchange() {
        return ExchangeBuilder.topicExchange(RETRY_EXCHANGE).durable(true).build();
    }

    /** 重试队列：没有消费者，靠 TTL 过期后死信回主交换机 */
    @Bean
    public Queue retryQueue() {
        return QueueBuilder.durable(RETRY_QUEUE)
                .withArgument("x-message-ttl", RETRY_TTL_MS)
                .withArgument("x-dead-letter-exchange", TASK_EXCHANGE)
                .withArgument("x-dead-letter-routing-key", TASK_ROUTING_KEY)
                .build();
    }

    @Bean
    public Binding retryBinding(@Qualifier("retryQueue") Queue retryQueue,
                                @Qualifier("retryExchange") TopicExchange retryExchange) {
        return BindingBuilder.bind(retryQueue).to(retryExchange).with(RETRY_ROUTING_KEY);
    }

    @Bean
    public DirectExchange deadLetterExchange() {
        return ExchangeBuilder.directExchange(DLX).durable(true).build();
    }

    @Bean
    public Queue deadLetterQueue() {
        return QueueBuilder.durable(DLQ).build();
    }

    @Bean
    public Binding deadLetterBinding(@Qualifier("deadLetterQueue") Queue deadLetterQueue,
                                     @Qualifier("deadLetterExchange") DirectExchange deadLetterExchange) {
        return BindingBuilder.bind(deadLetterQueue).to(deadLetterExchange).with(DLQ_ROUTING_KEY);
    }

    /** JSON 消息转换器：队列里存 JSON，而不是 Java 序列化的二进制 */
    @Bean
    public MessageConverter jsonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }
}
