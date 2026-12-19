package com.example.learning.service;

import com.example.learning.common.JsonUtils;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

/**
 * 队列采样结果的实时推送（SSE）。
 *
 * <p>复用「单向、服务器说浏览器听」的场景，不新增 HTTP 轮询：
 * 采样任务每 N 秒产生一份快照，这里直接写进已建立的 SSE 连接。
 * 与日志流一样，连接失效必须在这里了结，不能留给全局异常处理器。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MqMetricsStreamService {

    private final JsonUtils jsonUtils;

    private final List<SseEmitter> emitters = new CopyOnWriteArrayList<>();

    public synchronized SseEmitter register() {
        // 30 分钟超时：给浏览器一个自动重连的节拍，而不是永不超时挂死连接
        SseEmitter emitter = new SseEmitter(TimeUnit.MINUTES.toMillis(30));
        emitter.onCompletion(() -> emitters.remove(emitter));
        emitter.onTimeout(() -> drop(emitter));
        emitter.onError(ex -> drop(emitter));
        emitters.add(emitter);
        try {
            emitter.send(SseEmitter.event().name("ready").data("{\"ok\":true}", MediaType.APPLICATION_JSON));
        } catch (IOException ex) {
            drop(emitter);
        }
        log.info("队列指标实时流已连接，当前订阅数={}", emitters.size());
        return emitter;
    }

    /**
     * 队列采样与安全指标由两个定时任务分别推送，这里串行化发送，
     * 避免同一个 SseEmitter 被并发写入。
     */
    public synchronized void broadcast(String eventName, Object payload) {
        if (emitters.isEmpty()) {
            return;
        }
        String data = jsonUtils.write(payload);
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().name(eventName).data(data, MediaType.APPLICATION_JSON));
            } catch (Exception ex) {
                drop(emitter);
            }
        }
    }

    /**
     * 心跳。采样任务本身是定时推送，但采样被关闭或连续失败时，
     * 服务端只有往连接写字才能发现客户端已经断开，所以仍要定时探活。
     */
    @Scheduled(fixedDelay = 15_000)
    public synchronized void heartbeat() {
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().comment("keep-alive"));
            } catch (Exception ex) {
                drop(emitter);
            }
        }
    }

    public int subscriberCount() {
        return emitters.size();
    }

    private void drop(SseEmitter emitter) {
        emitters.remove(emitter);
        try {
            emitter.complete();
        } catch (RuntimeException ignored) {
            // 已经完成/超时/连接彻底失效，无需再处理
        }
    }

    @PreDestroy
    void shutdown() {
        for (SseEmitter emitter : emitters) {
            try {
                emitter.complete();
            } catch (RuntimeException ignored) {
                // 关闭阶段忽略
            }
        }
        emitters.clear();
    }
}
