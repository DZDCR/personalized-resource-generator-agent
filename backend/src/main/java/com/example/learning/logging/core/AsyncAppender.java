package com.example.learning.logging.core;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 异步输出端：业务线程只入队，真正的落盘/格式化交给一个后台线程。
 *
 * <p>关键取舍是 <b>放弃阻塞</b>：队列满时直接丢弃并计数，而不是 {@code put()} 等待。
 * 日志的目的是观测业务，一旦反过来拖慢甚至卡死业务，就本末倒置了。
 * 丢弃数量可以在「日志统计」里看到，属于显式的、可观测的降级。
 *
 * <p>线程设为 daemon：应用退出时不因为还有日志没写完而挂住 JVM。
 */
public final class AsyncAppender implements Appender {

    private final Appender delegate;
    private final BlockingQueue<LogEvent> queue;
    private final Thread worker;
    private final AtomicLong dropped = new AtomicLong();
    private final AtomicLong handled = new AtomicLong();

    private volatile boolean running = true;

    public AsyncAppender(Appender delegate, int queueCapacity) {
        this.delegate = delegate;
        this.queue = new ArrayBlockingQueue<>(Math.max(128, queueCapacity));
        this.worker = new Thread(this::drainLoop, "self-log-async");
        this.worker.setDaemon(true);
        this.worker.start();
    }

    @Override
    public String name() {
        return "async(" + delegate.name() + ")";
    }

    @Override
    public void append(LogEvent event) {
        if (!running) {
            // 关闭过程中兜底直接同步写，保证退出前的日志不丢
            delegate.append(event);
            return;
        }
        if (!queue.offer(event)) {
            dropped.incrementAndGet();
        }
    }

    @Override
    public void flush() {
        if (queue.isEmpty()) {
            delegate.flush();
        }
    }

    public long dropped() {
        return dropped.get();
    }

    public long handled() {
        return handled.get();
    }

    public int queueSize() {
        return queue.size();
    }

    @Override
    public void close() {
        running = false;
        worker.interrupt();
        try {
            worker.join(1000);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
        drainOnce();   // 收尾：把残留事件写完
        delegate.flush();
        delegate.close();
    }

    private void drainLoop() {
        while (running) {
            try {
                LogEvent event = queue.poll(200, java.util.concurrent.TimeUnit.MILLISECONDS);
                if (event == null) {
                    // 空闲时统一刷一次，避免 Buffer 里的内容迟迟不落地
                    delegate.flush();
                    continue;
                }
                delegate.append(event);
                handled.incrementAndGet();
                drainOnce();   // 顺手清空积压，减少线程唤醒次数
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException ignored) {
                // 下游异常不能让异步线程死掉，否则后续日志全部静默丢失
            }
        }
    }

    private void drainOnce() {
        LogEvent event;
        while ((event = queue.poll()) != null) {
            try {
                delegate.append(event);
                handled.incrementAndGet();
            } catch (RuntimeException ignored) {
                // 同上
            }
        }
    }
}
