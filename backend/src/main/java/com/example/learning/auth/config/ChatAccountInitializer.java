package com.example.learning.auth.config;

import com.example.learning.auth.service.ChatAccountService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 启动时把每个 RBAC 账号绑定到一个聊天账号（students.id）。
 *
 * <p>排在 {@link AuthDataInitializer} 之后、IM 演示数据初始化之前：
 * 先保证内置账号已创建，再补齐聊天身份，最后示例群聊才能把新账号加入成员列表。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@Order(10)
public class ChatAccountInitializer implements ApplicationRunner {

    private final ChatAccountService chatAccountService;

    @Override
    public void run(ApplicationArguments args) {
        chatAccountService.ensureAllAccounts();
        log.info("RBAC 账号与聊天账号绑定检查完成");
    }
}
