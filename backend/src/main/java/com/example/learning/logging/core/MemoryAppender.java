package com.example.learning.logging.core;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * 内存输出端 —— 「捕获」与「实时显示」的数据源。
 *
 * <p>它做两件事：
 * <ol>
 *   <li>用一个固定容量的环形数组保留最近 N 条日志，供 HTTP 接口回看历史；</li>
 *   <li>每条新日志通知订阅者，由订阅者（这里是一个 SSE 服务）推给浏览器。</li>
 * </ol>
 *
 * <p>为什么必须是环形数组而不是 {@code ArrayList}：
 * 日志是只增不减的流，用 List 迟早把堆吃光。容量固定的环形缓冲在内存上是可预期的，
 * 丢弃最旧的一条由框架自己承担，不需要外部定时清理。
 */
public final class MemoryAppender implements Appender {

    /** 缓冲中的一条日志：seq 单调递增，前端靠它做增量拉取与去重。 */
    public record StoredLog(long seq, LogEvent event) {
    }

    private final StoredLog[] ring;
    private final List<Consumer<StoredLog>> listeners = new CopyOnWriteArrayList<>();

    private int head;          // 下一条写入位置
    private int size;          // 当前条数
    private long nextSeq = 1;
    private long totalAppended;
    private long evicted;

    public MemoryAppender(int capacity) {
        int safeCapacity = Math.max(50, capacity);
        this.ring = new StoredLog[safeCapacity];
    }

    @Override
    public String name() {
        return "memory(" + ring.length + ")";
    }

    @Override
    public void append(LogEvent event) {
        StoredLog stored;
        List<Consumer<StoredLog>> snapshot;
        synchronized (this) {
            stored = new StoredLog(nextSeq++, event);
            if (size == ring.length) {
                // 满了就覆盖最旧的一条
                ring[head] = stored;
                head = (head + 1) % ring.length;
                evicted++;
            } else {
                ring[(head + size) % ring.length] = stored;
                size++;
            }
            totalAppended++;
            snapshot = List.copyOf(listeners);
        }
        // 通知放在锁外：订阅者做慢操作时不阻塞其他写日志的线程
        for (Consumer<StoredLog> listener : snapshot) {
            try {
                listener.accept(stored);
            } catch (RuntimeException ignored) {
                // 订阅者异常不能影响日志主链路
            }
        }
    }

    public void addListener(Consumer<StoredLog> listener) {
        listeners.add(listener);
    }

    public void removeListener(Consumer<StoredLog> listener) {
        listeners.remove(listener);
    }

    /** 从旧到新的全量快照。 */
    public synchronized List<StoredLog> snapshot() {
        List<StoredLog> list = new ArrayList<>(size);
        int start = size == ring.length ? head : 0;
        for (int i = 0; i < size; i++) {
            list.add(ring[(start + i) % ring.length]);
        }
        return list;
    }

    /** 只取 seq 大于 {@code afterSeq} 的部分，用于增量拉取。 */
    public synchronized List<StoredLog> snapshotAfter(long afterSeq) {
        List<StoredLog> list = new ArrayList<>();
        int start = size == ring.length ? head : 0;
        for (int i = 0; i < size; i++) {
            StoredLog stored = ring[(start + i) % ring.length];
            if (stored.seq() > afterSeq) {
                list.add(stored);
            }
        }
        return list;
    }

    public synchronized void clear() {
        java.util.Arrays.fill(ring, null);
        head = 0;
        size = 0;
    }

    public synchronized int capacity() {
        return ring.length;
    }

    public synchronized int size() {
        return size;
    }

    public synchronized long totalAppended() {
        return totalAppended;
    }

    public synchronized long evicted() {
        return evicted;
    }

    public synchronized long lastSeq() {
        return nextSeq - 1;
    }
}
