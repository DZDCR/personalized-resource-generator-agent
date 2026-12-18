package com.example.learning.logging.aop;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 操作日志注解：给控制器方法标注可读的模块与动作名称。
 *
 * <p>不标注也能被切面按「写请求」自动记录，只是模块名会用类名、动作名会用方法名；
 * 标注后页面上的操作日志更易读，例如 {@code @OperationLog(module = "资源管理", action = "审核资源")}。
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface OperationLog {

    /** 业务模块，留空时按控制器类名推导。 */
    String module() default "";

    /** 操作动作，留空时按方法名推导。 */
    String action() default "";

    /** 补充说明，写入操作日志的 description 字段。 */
    String description() default "";
}