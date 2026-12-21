package com.example.learning.logging.web;

import com.example.learning.common.ApiResult;
import com.example.learning.logging.LoggingProperties;
import com.example.learning.logging.core.LogChannel;
import com.example.learning.logging.core.LogLevel;
import com.example.learning.logging.core.LogManager;
import com.example.learning.logging.core.MemoryAppender;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 日志查询与实时流接口。
 *
 * <p>读路径全部走内存环形缓冲：不碰文件、不碰数据库，即使日志量大也不会给业务带来额外压力。
 * 文件日志的作用是「事后可追溯」，页面看的是「此刻发生了什么」，两者职责不同。
 */
@RestController
@RequestMapping("/api/logs")
@RequiredArgsConstructor
public class LogController {

    private static final int MAX_LIMIT = 1000;
    private static final int MAX_FILE_LIMIT = 2000;
    private static final int MAX_RECORD_CHARS = 8000;

    private final LogStreamService streamService;
    private final LoggingProperties loggingProperties;

    /**
     * 查询最近日志。
     *
     * @param level    最小级别过滤（INFO 表示只看 INFO 及以上），为空表示不过滤
     * @param keyword  关键字，匹配消息 / logger / traceId，忽略大小写
     * @param logger   logger 名前缀，例如 com.example.learning.agent
     * @param afterSeq 增量拉取：只返回 seq 大于该值的日志
     * @param limit    返回条数上限，返回的是「最新的 N 条」
     */
    @GetMapping
    public ApiResult<LogQueryResult> query(
            @RequestParam(required = false) String level,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String logger,
            // 通道：SYSTEM / OPERATION / LOGIN，空表示不过滤
            @RequestParam(required = false) String channel,
            @RequestParam(defaultValue = "0") long afterSeq,
            @RequestParam(defaultValue = "200") int limit) {

        MemoryAppender memory = LogManager.getDefault().getMemoryAppender();
        int safeLimit = Math.max(1, Math.min(limit, MAX_LIMIT));

        LogLevel minLevel = (level == null || level.isBlank()) ? null : LogLevel.parse(level, null);
        LogChannel channelFilter = LogChannel.parse(channel);
        // 多个关键字按「同时包含」处理：搜 "生成 失败" 只返回两者都出现的日志
        String[] terms = (keyword == null || keyword.isBlank())
                ? null
                : keyword.trim().toLowerCase().split("\\s+");
        String loggerFilter = (logger == null || logger.isBlank()) ? null : logger.trim().toLowerCase();

        List<MemoryAppender.StoredLog> all = memory == null ? List.of() : memory.snapshotAfter(afterSeq);
        List<LogItem> matched = new ArrayList<>();
        for (MemoryAppender.StoredLog stored : all) {
            if (matches(stored, minLevel, terms, loggerFilter, channelFilter)) {
                matched.add(LogItem.of(stored));
            }
        }

        // 只保留最新的 safeLimit 条：日志页面关心的是「刚刚发生了什么」
        int from = Math.max(0, matched.size() - safeLimit);
        List<LogItem> items = matched.subList(from, matched.size());

        long lastSeq = items.isEmpty()
                ? Math.max(afterSeq, memory == null ? 0 : memory.lastSeq())
                : items.get(items.size() - 1).seq();

        return ApiResult.success(new LogQueryResult(List.copyOf(items), all.size(), matched.size(), lastSeq));
    }

    /**
     * 框架运行状态：级别、输出端、缓冲水位、异步队列积压与丢弃量。
     * 这些数字能直接回答「日志是不是被丢了」「缓冲是不是该调大」。
     */
    @GetMapping("/stats")
    public ApiResult<Map<String, Object>> stats() {
        LogManager manager = LogManager.getDefault();
        Map<String, Object> stats = new LinkedHashMap<>(manager.stats());

        MemoryAppender memory = manager.getMemoryAppender();
        Map<String, Integer> byLevel = new LinkedHashMap<>();
        for (LogLevel level : List.of(LogLevel.DEBUG, LogLevel.INFO, LogLevel.WARN, LogLevel.ERROR)) {
            byLevel.put(level.name(), 0);
        }
        // 通道计数：控制台的分栏标签要显示「系统 320 / 操作 45 / 登录 2」，
        // 计数必须基于全量缓冲，不能拿筛过的结果算
        Map<String, Integer> byChannel = new LinkedHashMap<>();
        for (LogChannel channel : LogChannel.values()) {
            byChannel.put(channel.name(), 0);
        }
        if (memory != null) {
            for (MemoryAppender.StoredLog stored : memory.snapshot()) {
                byLevel.merge(stored.event().level().name(), 1, Integer::sum);
                byChannel.merge(LogChannel.of(stored.event().loggerName(), stored.event().message()).name(),
                        1, Integer::sum);
            }
        }
        stats.put("levelCounts", byLevel);
        stats.put("channelCounts", byChannel);
        stats.put("subscribers", streamService.subscriberCount());
        return ApiResult.success(stats);
    }

    /** 实时流（SSE）：先收到 ready，随后每次推送一个日志数组。 */
    @GetMapping(value = "/stream", produces = "text/event-stream;charset=UTF-8")
    public SseEmitter stream() {
        return streamService.register();
    }

    /** 清空页面缓冲。文件日志不受影响 —— 排查问题靠的是「别把现场清了」。 */
    @DeleteMapping
    public ApiResult<Map<String, Object>> clear() {
        MemoryAppender memory = LogManager.getDefault().getMemoryAppender();
        int before = memory == null ? 0 : memory.size();
        if (memory != null) {
            memory.clear();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("cleared", before);
        return ApiResult.success(result);
    }

    /**
     * 运行期调整级别：验证「自研框架的级别是活的」。
     * 例如把 com.example.learning.agent 调到 DEBUG，无需重启即可看到更细的日志。
     */
    @PostMapping("/level")
    public ApiResult<Map<String, Object>> setLevel(@RequestParam String name, @RequestParam String level) {
        LogLevel parsed = LogLevel.parse(level, null);
        if (parsed == null) {
            return ApiResult.error(400, "不支持的级别：" + level);
        }
        LogManager.getDefault().setLevel(name, parsed);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("name", name);
        result.put("level", parsed.name());
        result.put("effective", LogManager.getDefault().effectiveLevel(name).name());
        return ApiResult.success(result);
    }

    /**
     * 匹配规则与前端保持一致，三处细节是踩过坑的：
     * <ul>
     *   <li>logger 用「包含」而不是「前缀」——表格显示的是短名 {@code agent.Orchestrator}，
     *       用户照着屏幕输入时不可能知道前面的 {@code com.example.learning}。</li>
     *   <li>关键字也搜异常堆栈——排查问题时最常搜的就是异常类名。</li>
     *   <li>堆栈渲染有成本（每次都要拼字符串），只在其他字段都没命中时才做。</li>
     * </ul>
     */
    private boolean matches(MemoryAppender.StoredLog stored, LogLevel minLevel, String[] terms,
                            String loggerFilter, LogChannel channelFilter) {
        var event = stored.event();
        if (minLevel != null && !minLevel.allows(event.level())) {
            return false;
        }

        if (channelFilter != null
                && LogChannel.of(event.loggerName(), event.message()) != channelFilter) {
            return false;
        }

        String loggerName = event.loggerName() == null ? "" : event.loggerName();
        if (loggerFilter != null) {
            String lower = loggerName.toLowerCase();
            if (!lower.contains(loggerFilter) && !LogItem.shorten(loggerName).toLowerCase().contains(loggerFilter)) {
                return false;
            }
        }

        if (terms != null) {
            String haystack = ((event.message() == null ? "" : event.message()) + "\n" + loggerName
                    + "\n" + (event.traceId() == null ? "" : event.traceId())).toLowerCase();

            boolean needStackTrace = false;
            for (String term : terms) {
                if (!haystack.contains(term)) {
                    needStackTrace = true;
                    break;
                }
            }
            if (needStackTrace) {
                if (event.throwable() == null) {
                    return false;
                }
                String withStack = haystack + "\n" + LogItem.renderThrowable(event.throwable()).toLowerCase();
                for (String term : terms) {
                    if (!withStack.contains(term)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    // ------------------------------------------------------------------
    // 历史日志文件（logback 的 system.log / error.log + 自研框架的 app-*.log）
    // ------------------------------------------------------------------

    /** 日志目录下可查看的 .log 文件列表（按最后修改时间倒序）。 */
    @GetMapping("/files")
    public ApiResult<List<LogFileInfo>> files() {
        Path dir = logDir();
        if (!Files.isDirectory(dir)) {
            return ApiResult.success(List.of());
        }
        try (var stream = Files.list(dir)) {
            List<LogFileInfo> list = stream
                    .filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".log"))
                    .map(this::toFileInfo)
                    .filter(Objects::nonNull)
                    .sorted(Comparator.comparingLong(LogFileInfo::lastModified).reversed())
                    .toList();
            return ApiResult.success(list);
        } catch (IOException ex) {
            return ApiResult.error(500, "读取日志目录失败：" + ex.getMessage());
        }
    }

    /**
     * 读取某个日志文件的尾部内容：按「时间戳开头」切分记录，异常堆栈跟随其所属记录。
     * 支持按最低级别与关键字过滤，只返回最后 limit 条匹配记录。
     * 页面内存缓冲重启即失，这个接口用于事后从落盘文件里追溯。
     */
    @GetMapping("/files/{name}")
    public ApiResult<LogFileContent> fileContent(
            @PathVariable String name,
            @RequestParam(required = false) String level,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "500") int limit) {
        Path dir = logDir().toAbsolutePath().normalize();
        // 只允许读日志目录下的 .log 文件，防止目录穿越
        if (name == null || name.contains("/") || name.contains("\\") || name.startsWith(".")
                || !name.endsWith(".log")) {
            return ApiResult.error(400, "非法的日志文件名");
        }
        Path file = dir.resolve(name).normalize();
        if (!file.startsWith(dir) || !Files.isRegularFile(file)) {
            return ApiResult.error(404, "日志文件不存在：" + name);
        }
        int safeLimit = Math.max(1, Math.min(limit, MAX_FILE_LIMIT));
        LogLevel minLevel = (level == null || level.isBlank()) ? null : LogLevel.parse(level, null);
        String term = (keyword == null || keyword.isBlank()) ? null : keyword.trim().toLowerCase();

        Deque<String> matched = new ArrayDeque<>();
        long total = 0;
        long hits = 0;
        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            StringBuilder record = new StringBuilder();
            boolean hasRecord = false;
            String line;
            while ((line = reader.readLine()) != null) {
                if (!hasRecord || isRecordStart(line)) {
                    if (hasRecord) {
                        total++;
                        if (matchesRecord(record.toString(), minLevel, term)) {
                            hits++;
                            matched.addLast(clip(record.toString()));
                            if (matched.size() > safeLimit) {
                                matched.removeFirst();
                            }
                        }
                    }
                    record.setLength(0);
                    record.append(line);
                    hasRecord = true;
                } else {
                    record.append('\n').append(line);
                }
            }
            if (hasRecord) {
                total++;
                if (matchesRecord(record.toString(), minLevel, term)) {
                    hits++;
                    matched.addLast(clip(record.toString()));
                    if (matched.size() > safeLimit) {
                        matched.removeFirst();
                    }
                }
            }
        } catch (IOException ex) {
            return ApiResult.error(500, "读取日志文件失败：" + ex.getMessage());
        }

        long size = 0;
        long lastModified = 0;
        try {
            size = Files.size(file);
            FileTime time = Files.getLastModifiedTime(file);
            lastModified = time == null ? 0 : time.toMillis();
        } catch (IOException ignored) {
            // 文件刚被滚动时可能取不到元信息，不影响内容返回
        }
        return ApiResult.success(new LogFileContent(name, size, lastModified, total, hits,
                List.copyOf(matched), safeLimit));
    }

    private Path logDir() {
        return Path.of(loggingProperties.getFile().getDir());
    }

    private LogFileInfo toFileInfo(Path path) {
        try {
            return new LogFileInfo(path.getFileName().toString(), Files.size(path),
                    Files.getLastModifiedTime(path).toMillis());
        } catch (IOException ex) {
            return null;
        }
    }

    /** 一条日志记录的开头：logback 与自研框架的时间格式都以 yyyy-MM-dd HH:mm:ss.SSS 开头。 */
    private static boolean isRecordStart(String line) {
        return line.length() >= 19
                && Character.isDigit(line.charAt(0)) && line.charAt(4) == '-'
                && line.charAt(7) == '-' && (line.charAt(10) == ' ' || line.charAt(10) == 'T')
                && line.charAt(13) == ':' && line.charAt(16) == ':';
    }

    private static boolean matchesRecord(String record, LogLevel minLevel, String term) {
        if (term != null && !record.toLowerCase().contains(term)) {
            return false;
        }
        if (minLevel != null) {
            LogLevel recordLevel = LogLevel.parse(extractLevel(record), null);
            if (recordLevel == null || !minLevel.allows(recordLevel)) {
                return false;
            }
        }
        return true;
    }

    /** 从「日期 时间 级别 [线程]」中取出级别词。 */
    private static String extractLevel(String record) {
        int cursor = 10;
        while (cursor < record.length() && record.charAt(cursor) == ' ') {
            cursor++;
        }
        // 跳过时间部分（HH:mm:ss.SSS）
        int timeEnd = record.indexOf(' ', cursor);
        if (timeEnd < 0) {
            return null;
        }
        cursor = timeEnd;
        while (cursor < record.length() && record.charAt(cursor) == ' ') {
            cursor++;
        }
        int end = record.indexOf(' ', cursor);
        if (end < 0) {
            end = record.length();
        }
        String token = record.substring(cursor, end).trim();
        return token.isEmpty() ? null : token;
    }

    private static String clip(String record) {
        return record.length() <= MAX_RECORD_CHARS ? record : record.substring(0, MAX_RECORD_CHARS) + "\n...(truncated)";
    }

    /**
     * @param items   本次返回的日志（按时间正序）
     * @param scanned 本次扫描的缓冲条数
     * @param matched 命中过滤条件的条数（可能大于 items.size()）
     * @param lastSeq 本次返回的最大 seq，前端下次可带上它做增量拉取
     */
    public record LogQueryResult(List<LogItem> items, int scanned, int matched, long lastSeq) {
    }

    public record LogFileInfo(String name, long size, long lastModified) {
    }

    public record LogFileContent(String name, long size, long lastModified, long totalRecords,
                                 long matched, List<String> items, int limit) {
    }
}
