package com.example.learning.logging.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import lombok.Data;

import java.time.Instant;

/**
 * 持久化操作日志：由 {@code OperationLogAspect} 切面在控制器写操作结束后写入。
 *
 * <p>与内存环形缓冲的区别：内存只保留最近 2000 条、重启即失；
 * 这张表用于事后追溯「谁在什么时候对什么模块做了什么、结果如何」。
 */
@Data
@Entity
@Table(name = "sys_operation_log", indexes = {
        @Index(name = "idx_sys_op_log_created", columnList = "created_at"),
        @Index(name = "idx_sys_op_log_user", columnList = "username"),
        @Index(name = "idx_sys_op_log_trace", columnList = "trace_id")
})
public class SysOperationLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 与访问日志、业务日志共用的链路标识，用于跳回日志控制台看完整上下文。 */
    @Column(length = 64)
    private String traceId;

    /** 操作人（JWT 认证用户名；匿名请求记 anonymous）。 */
    @Column(length = 64)
    private String username;

    /** 业务模块，如「资源管理」「智能答疑」。 */
    @Column(length = 64)
    private String module;

    /** 操作动作，如「生成资源」「提交测验」。 */
    @Column(length = 128)
    private String action;

    @Column(length = 255)
    private String description;

    @Column(length = 16)
    private String httpMethod;

    @Column(length = 512)
    private String requestUri;

    /** 脱敏并截断后的请求参数 JSON。 */
    @Lob
    private String requestParams;

    @Column(length = 32)
    private String resultCode;

    @Column(length = 500)
    private String resultMessage;

    @Column(nullable = false)
    private boolean success;

    @Lob
    private String errorMessage;

    @Column(length = 128)
    private String exceptionType;

    private Long costMs;

    @Column(length = 64)
    private String clientIp;

    @Column(nullable = false)
    private Instant createdAt;
}