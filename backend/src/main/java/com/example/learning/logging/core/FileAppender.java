package com.example.learning.logging.core;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * 文件输出端：按天滚动 + 单文件大小上限 + 历史清理。
 *
 * <p>为什么按天也按大小滚：
 * 只按天，出事故时一天一个几十 GB 的文件，编辑器打不开、压缩传不动；
 * 只按大小，跨天排查时日志被切在任意位置，无法按日期定位。
 *
 * <p>文件名形如 {@code app-2026-12-01.log}，同一天超过大小上限后为
 * {@code app-2026-12-01.2.log}、{@code app-2026-12-01.3.log}。
 *
 * <p>写入策略：不每条 flush。先攒在 BufferedWriter 里，超过 8KB 或距上次刷盘
 * 超过 500ms 才落地，避免「一条日志一次 syscall」把吞吐拖到磁盘 IOPS 的量级。
 */
public final class FileAppender implements Appender {

    private static final long FLUSH_INTERVAL_MILLIS = 500;
    private static final long FLUSH_THRESHOLD_CHARS = 8 * 1024;

    private final Path dir;
    private final String baseName;
    private final PatternLayout layout;
    private final long maxFileSizeBytes;
    private final int maxHistoryDays;

    private BufferedWriter writer;
    private LocalDate currentDate;
    private Path currentFile;
    private int sequence = 1;
    private long writtenChars;
    private long writtenBytes;
    private long lastFlushAt = System.currentTimeMillis();
    private boolean broken;

    public FileAppender(Path dir, String baseName, PatternLayout layout, long maxFileSizeBytes, int maxHistoryDays) {
        this.dir = dir;
        this.baseName = baseName;
        this.layout = layout;
        this.maxFileSizeBytes = maxFileSizeBytes;
        this.maxHistoryDays = maxHistoryDays;
    }

    @Override
    public String name() {
        return "file(" + dir.resolve(baseName) + ")";
    }

    public Path currentFile() {
        return currentFile;
    }

    @Override
    public synchronized void append(LogEvent event) {
        if (broken) {
            return;
        }
        try {
            ensureOpen(LocalDate.now());
            String line = layout.format(event);
            writer.write(line);
            writtenChars += line.length();
            writtenBytes += line.getBytes(StandardCharsets.UTF_8).length;

            if (maxFileSizeBytes > 0 && writtenBytes >= maxFileSizeBytes) {
                rollToNextSequence();
            } else if (writtenChars >= FLUSH_THRESHOLD_CHARS
                    || System.currentTimeMillis() - lastFlushAt >= FLUSH_INTERVAL_MILLIS) {
                flushBuffer();
            }
        } catch (IOException | UncheckedIOException ex) {
            // 磁盘满、权限不足、文件被占用：只报一次，之后静默丢弃，
            // 绝不能让「写日志失败」升级成「业务失败」
            broken = true;
            System.err.println("[self-log] 文件日志已停用：" + ex.getMessage());
        }
    }

    @Override
    public synchronized void flush() {
        if (broken) {
            return;
        }
        try {
            flushBuffer();
        } catch (IOException ex) {
            broken = true;
            System.err.println("[self-log] flush 失败：" + ex.getMessage());
        }
    }

    @Override
    public synchronized void close() {
        try {
            flushBuffer();
        } catch (IOException ignored) {
            // 关闭阶段的失败没有补救手段，忽略
        } finally {
            closeQuietly();
        }
    }

    // ------------------------------------------------------------------

    private void ensureOpen(LocalDate today) throws IOException {
        if (writer != null && today.equals(currentDate)) {
            return;
        }
        closeQuietly();
        currentDate = today;
        sequence = 1;
        writtenBytes = 0;
        writtenChars = 0;
        currentFile = resolveFile(today, sequence);
        open(today);
        cleanupHistory();
    }

    private void open(LocalDate today) throws IOException {
        Files.createDirectories(dir);
        boolean exists = Files.exists(currentFile);
        writer = Files.newBufferedWriter(currentFile, StandardCharsets.UTF_8,
                java.nio.file.StandardOpenOption.CREATE,
                java.nio.file.StandardOpenOption.APPEND);
        if (exists) {
            // 续写已有文件时把体量算进去，否则重启后大小切分失效
            writtenBytes = Files.size(currentFile);
        }
        currentDate = today;
    }

    private Path resolveFile(LocalDate date, int seq) {
        String day = date.format(DateTimeFormatter.ISO_LOCAL_DATE);
        String fileName = seq <= 1
                ? baseName + "-" + day + ".log"
                : baseName + "-" + day + "." + seq + ".log";
        return dir.resolve(fileName);
    }

    private void rollToNextSequence() throws IOException {
        flushBuffer();
        closeQuietly();
        sequence++;
        writtenBytes = 0;
        writtenChars = 0;
        currentFile = resolveFile(currentDate, sequence);
        open(currentDate);
    }

    private void flushBuffer() throws IOException {
        if (writer != null) {
            writer.flush();
        }
        writtenChars = 0;
        lastFlushAt = System.currentTimeMillis();
    }

    private void closeQuietly() {
        if (writer != null) {
            try {
                writer.close();
            } catch (IOException ignored) {
                // 已在关闭流程中，无补救手段
            }
            writer = null;
        }
    }

    /**
     * 删除超过保留天数的历史文件。
     * 按文件最后修改时间判定，比解析文件名更宽容（人工改名、复制进来的文件也能清掉）。
     */
    private void cleanupHistory() {
        if (maxHistoryDays <= 0) {
            return;
        }
        long deadline = System.currentTimeMillis() - Duration.ofDays(maxHistoryDays).toMillis();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, baseName + "-*.log")) {
            for (Path path : stream) {
                if (path.equals(currentFile)) {
                    continue;
                }
                FileTime time = Files.getLastModifiedTime(path);
                if (time.toMillis() < deadline) {
                    Files.deleteIfExists(path);
                }
            }
        } catch (IOException ignored) {
            // 清理是尽力而为，失败不影响写日志
        }
    }
}
