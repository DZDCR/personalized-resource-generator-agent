package com.example.learning.agent;

import com.example.learning.config.PromptLoader;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;

import java.util.List;
import java.util.Optional;

/**
 * 智能体抽象基类。
 * 统一提供：Prompt 模板加载、LLM 调用（文本/结构化）、失败重试与兜底。
 *
 * <p>约定：
 * <ul>
 *   <li>每个 Agent 一个 Spring Bean，负责单一职责的产物生成。</li>
 *   <li>LLM 调用统一经过 callEntity / callText，失败返回 empty 不抛异常，由编排层兜底。</li>
 * </ul>
 */
@Slf4j
public abstract class BaseAgent {

    protected final ChatClient chatClient;
    protected final PromptLoader promptLoader;

    protected BaseAgent(ChatClient.Builder chatClientBuilder, PromptLoader promptLoader) {
        this.chatClient = chatClientBuilder.build();
        this.promptLoader = promptLoader;
    }

    /** 智能体名称（日志/任务进度中标识） */
    public abstract String name();

    protected String template(String name) {
        return promptLoader.load(name);
    }

    /**
     * 调用 LLM 并结构化解析为指定类型（Spring AI 内置 JSON Schema 校验）。
     *
     * <p>埋点放在基类：9 个 Agent 全部经由这里调模型，一处改动就能让「谁在什么时间调了多久、
     * 有没有拿到结果」全部落到日志里。这是多智能体系统最需要观测的位置 ——
     * Agent 内部是黑盒，唯一能看到的就是「进出」。
     *
     * <p>只记 prompt 长度不记正文：prompt 里包含学生画像和原始问题，属于隐私数据。
     */
    protected <T> Optional<T> callEntity(String promptText, Class<T> type) {
        long startNanos = System.nanoTime();
        log.debug("agent[{}] 请求 LLM 结构化={} prompt={}字符", name(), type.getSimpleName(), lengthOf(promptText));
        try {
<<<<<<< HEAD
            T result = chatClient.prompt().user(promptText).call().entity(type);
            log.info("agent[{}] LLM 返回 结构化={} 有结果={} 耗时={}ms",
                    name(), type.getSimpleName(), result != null, elapsedMillis(startNanos));
=======
            T result = chatClient.prompt().messages(new UserMessage(promptText)).call().entity(type);
>>>>>>> big-screen
            return Optional.ofNullable(result);
        } catch (Exception e) {
            log.warn("agent[{}] structured call failed: {} 耗时={}ms", name(), e.getMessage(), elapsedMillis(startNanos));
            return Optional.empty();
        }
    }

    /**
     * 调用 LLM 获取纯文本。
     */
    protected Optional<String> callText(String promptText) {
        long startNanos = System.nanoTime();
        log.debug("agent[{}] 请求 LLM 文本 prompt={}字符", name(), lengthOf(promptText));
        try {
<<<<<<< HEAD
            String result = chatClient.prompt().user(promptText).call().content();
            log.info("agent[{}] LLM 返回 文本 字数={} 耗时={}ms",
                    name(), result == null ? 0 : result.length(), elapsedMillis(startNanos));
=======
            String result = chatClient.prompt().messages(new UserMessage(promptText)).call().content();
>>>>>>> big-screen
            return Optional.ofNullable(result);
        } catch (Exception e) {
            log.warn("agent[{}] text call failed: {} 耗时={}ms", name(), e.getMessage(), elapsedMillis(startNanos));
            return Optional.empty();
        }
    }

<<<<<<< HEAD
    private static int lengthOf(String text) {
        return text == null ? 0 : text.length();
    }

    private static long elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
=======
    /**
     * 按完整消息列表调用 LLM，用于多轮对话（含 system / user / assistant）。
     */
    protected Optional<String> callMessages(List<Message> messages) {
        try {
            String result = chatClient.prompt().messages(messages).call().content();
            return Optional.ofNullable(result);
        } catch (Exception e) {
            log.warn("agent[{}] chat call failed: {}", name(), e.getMessage());
            return Optional.empty();
        }
>>>>>>> big-screen
    }
}