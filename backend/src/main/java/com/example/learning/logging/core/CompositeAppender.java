package com.example.learning.logging.core;

import java.util.List;

/**
 * 组合输出端：一条事件广播给多个下游。
 *
 * <p>存在的意义是把「一条日志同时去控制台、文件、内存」变成一次异步投递。
 * 如果分别给三个 Appender 各自包一层 AsyncAppender，就要开三个线程、排三次队，
 * 事件顺序在三个队列之间还会错乱。
 */
public final class CompositeAppender implements Appender {

    private final List<Appender> delegates;

    public CompositeAppender(Appender... delegates) {
        this.delegates = List.of(delegates);
    }

    @Override
    public String name() {
        return "composite(" + delegates.stream().map(Appender::name).reduce((a, b) -> a + "," + b).orElse("") + ")";
    }

    @Override
    public void append(LogEvent event) {
        for (Appender delegate : delegates) {
            // 单个下游出错不能影响其他下游
            try {
                delegate.append(event);
            } catch (RuntimeException ignored) {
                // 刻意忽略：日志框架不能因为写日志失败而影响业务
            }
        }
    }

    @Override
    public void flush() {
        delegates.forEach(Appender::flush);
    }

    @Override
    public void close() {
        delegates.forEach(Appender::close);
    }
}
