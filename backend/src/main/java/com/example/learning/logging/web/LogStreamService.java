package com.example.learning.logging.web;

import com.example.learning.common.JsonUtils;
import com.example.learning.logging.core.LogManager;
import com.example.learning.logging.core.MemoryAppender;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 日志实时推送（SSE）。
 *
 * <p>为什么用 SSE 而不是 WebSocket：这是单向的「服务器说、浏览器听」，SSE 原生支持自动重连、
 * 走普通 HTTP、不需要额外握手协议。项目已有 WebSocket 用于双向的 IM 与进度推送，
 * 日志流没必要再占一条双向通道。
 *
 * <p>线程模型是这里的关键：
 * 日志写入线程 → 环形缓冲的监听器 → {@link #pending} 队列 →（定时任务批量）→ SSE 客户端。
 * 中间隔一层队列，是为了让 <b>发送失败、客户端慢、网络抖动</b> 都影响不到业务写日志的线程。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LogStreamService {

    /** 没人订阅时不攒数据，避免空跑时队列被填满。 */
    private static final int MAX_PENDING = 5000;
    private static final int MAX_BATCH = 200;

    private final JsonUtils jsonUtils;

    private final List<SseEmitter> emitters = new CopyOnWriteArrayList<>();
    private final BlockingQueue<LogItem> pending = new LinkedBlockingQueue<>(MAX_PENDING);
    private final AtomicLong ticks = new AtomicLong();

    @PostConstruct
    void subscribe() {
        LogManager.getDefault().addMemoryListener(this::onLog);
    }

    private void onLog(MemoryAppender.StoredLog stored) {
        if (emitters.isEmpty()) {
            return;
        }
        // offer 而非 put：队列满时宁可丢几条实时日志（历史仍可在 /api/logs 查到），
        // 也不能在这里阻塞日志线程
        pending.offer(LogItem.of(stored));
    }

    public SseEmitter register() {
        // 30 分钟超时：不是为了让连接活 30 分钟，而是给浏览器一个自动重连的节拍。
        // 设成 0（永不超时）反而会让中间代理先掐断连接，且前端拿不到重连信号。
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
        log.info("日志实时流已连接，当前订阅数={}", emitters.size());
        return emitter;
    }

    /**
     * 摘除并关闭一个失效的连接。
     *
     * <p>只从列表里 remove、不调用 {@code complete()}，异步请求会一直挂到 30 分钟超时。
     * 到期时容器抛 {@code IOException: 你的主机中的软件中止了一个已建立的连接}，
     * 冒到全局异常处理器后，那里又会试图往 {@code text/event-stream} 的响应里写 JSON，
     * 于是产生 {@code No converter for ApiResult} 的二次异常 ——
     * 表现就是「每关一次页面，控制台红一片」。断开必须在这里了结干净。
     */
    private void drop(SseEmitter emitter) {
        emitters.remove(emitter);
        try {
            emitter.complete();
        } catch (RuntimeException ignored) {
            // 已经完成、已超时或连接已彻底失效，无需再处理
        }
    }

    public int subscriberCount() {
        return emitters.size();
    }

    /**
     * 定时批量下发。200ms 一次是「实时感」与「吞吐」的折中：
     * 再快就会把大量小包推给浏览器，再慢用户会觉得日志卡顿。
     *
     * <p>心跳不能省：SSE 是单向流，服务端只有<b>往连接写东西</b>时才会发现客户端已经断开。
     * 如果只在有日志时才写，页面关掉后这条连接会一直挂到 30 分钟超时，
     * 期间既占内存又占用一个异步请求位。所以即使没有日志，也要周期性写一个注释行来探活。
     */
    @Scheduled(fixedDelay = 200)
    public void pump() {
        if (emitters.isEmpty()) {
            pending.clear();
            return;
        }

        // 200ms × 25 ≈ 5 秒一次探活：足够快，让失效连接在几秒内被回收
        boolean heartbeat = ticks.incrementAndGet() % 25 == 0;

        List<LogItem> batch = new ArrayList<>(MAX_BATCH);
        pending.drainTo(batch, MAX_BATCH);
        if (batch.isEmpty() && !heartbeat) {
            return;
        }
        String payload = batch.isEmpty() ? null : jsonUtils.write(batch);

        for (SseEmitter emitter : emitters) {
            try {
                if (heartbeat) {
                    emitter.send(SseEmitter.event().comment("keep-alive"));
                }
                if (payload != null) {
                    emitter.send(SseEmitter.event()
                            .name("logs")
                            .data(payload, MediaType.APPLICATION_JSON));
                }
            } catch (Exception ex) {
                // 客户端关页面、断网、心跳探测失败都走这里：摘除并关闭
                drop(emitter);
            }
        }
    }
}
