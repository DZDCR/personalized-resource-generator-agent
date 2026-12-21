package com.example.learning.logging.core;

/**
 * 日志通道：把同一条日志流按「用途」切成三类，供控制台分栏展示。
 *
 * <p>为什么在展示层推导，而不是让每个埋点自己声明通道：
 * 现有业务代码已经有几十处 {@code log.info("消息已保存" ...)}，要求每处都多传一个通道参数
 * 既侵入现有代码，也容易漏。而「这条日志是给谁看的」其实可以从 logger 名和消息内容
 * 稳定推导出来 —— 框架/Spring 打的是系统日志，业务层打的是操作日志，身份相关的是登录日志。
 *
 * <p>推导规则必须是纯函数、无副作用：查询时按需计算，不改动 {@link LogEvent} 的结构，
 * 这样既不影响既有日志的产生路径，也不需要迁移任何存储。
 */
public enum LogChannel {

    /** 系统运行：框架自身、Spring/tomcat、异常、HTTP 访问记录。 */
    SYSTEM("系统", "框架 / Spring / 异常 / 访问记录"),

    /** 业务操作：消息、资源生成、上传、会话管理等会改变数据的行为。 */
    OPERATION("操作", "业务变更：消息、资源、上传、会话"),

    /** 登录与身份：会话签发、失效、验签失败。 */
    LOGIN("登录", "身份签发、会话失效、验签失败");

    private final String label;
    private final String description;

    LogChannel(String label, String description) {
        this.label = label;
        this.description = description;
    }

    public String label() {
        return label;
    }

    public String description() {
        return description;
    }

    /** 解析查询参数（支持枚举名或中文标签）；无法识别时返回 null，表示不过滤。 */
    public static LogChannel parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim();
        for (LogChannel channel : values()) {
            if (channel.name().equalsIgnoreCase(value) || channel.label.equals(value)) {
                return channel;
            }
        }
        return null;
    }

    /**
     * 由一条日志推导所属通道。
     *
     * <p>判断顺序有讲究：登录判定必须早于「service 包 → 操作」，
     * 因为 {@code CurrentUserService} 本身就在 service 包下，
     * 否则身份日志会被误归到操作通道。
     */
    public static LogChannel of(String loggerName, String message) {
        String logger = loggerName == null ? "" : loggerName;
        String msg = message == null ? "" : message;

        // 登录通道只认 logger 来源，不看消息内容。
        // 早期版本用 msg.contains("身份") 辅助判断，但操作日志开始记录内容正文后，
        // 学生问「什么是身份认证」也会命中，导致答疑被误归到登录通道。
        // 身份相关日志统一由 CurrentUserService / AuthAuditService 产生，按来源判定既准确又无歧义。
        if (logger.endsWith("CurrentUserService") || logger.endsWith("AuthAuditService")) {
            return LOGIN;
        }

        // AOP 操作日志切面产生的是业务审计日志，不是系统运行日志
        if (logger.endsWith("OperationLogAspect") || msg.startsWith("[操作日志]")) {
            return OPERATION;
        }

        // 写请求即便由访问日志记录，本质仍是业务操作；GET 查询算系统记录
        if (msg.startsWith("POST ") || msg.startsWith("PUT ")
                || msg.startsWith("PATCH ") || msg.startsWith("DELETE ")) {
            return OPERATION;
        }

        if (logger.startsWith("com.example.learning.service.")
                || logger.startsWith("com.example.learning.agent.")
                || logger.startsWith("com.example.learning.controller.")) {
            return OPERATION;
        }

        // 其余（框架自身、Spring、tomcat、jpa、GET 访问日志）都属于系统运行信息
        return SYSTEM;
    }
}
