package com.example.learning.telemetry.service;

import com.example.learning.common.JsonUtils;
import com.example.learning.telemetry.dto.response.BusinessDashboardResponse;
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
 * 业务数据大屏实时推送（SSE）。
 *
 * <p>只有管理员打开大屏时才建立订阅；没有订阅者时定时任务直接跳过，
 * 不会为了一个没人看的页面每几秒扫描一次业务表。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BusinessDashboardStreamService {

    private final BusinessDashboardService businessDashboardService;
    private final JsonUtils jsonUtils;

    private final List<SseEmitter> emitters = new CopyOnWriteArrayList<>();

    public synchronized SseEmitter register() {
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
        log.info("业务数据大屏实时流已连接，当前订阅数={}", emitters.size());
        return emitter;
    }

    @Scheduled(fixedDelayString = "${app.dashboard.business-refresh-ms:5000}",
            initialDelayString = "${app.dashboard.business-initial-delay-ms:3000}")
    public synchronized void push() {
        if (emitters.isEmpty()) {
            return;
        }
        BusinessDashboardResponse snapshot;
        try {
            snapshot = businessDashboardService.snapshot();
        } catch (Exception e) {
            log.warn("业务大屏快照采集失败，本轮跳过: {}", e.getMessage());
            return;
        }
        String data;
        try {
            data = jsonUtils.write(snapshot);
        } catch (Exception e) {
            log.warn("业务大屏快照序列化失败，本轮跳过: {}", e.getMessage());
            return;
        }
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().name("business").data(data, MediaType.APPLICATION_JSON));
            } catch (Exception ex) {
                drop(emitter);
            }
        }
    }

    /** 心跳：探测浏览器是否已经断开，避免空连接一直占用资源。 */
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
