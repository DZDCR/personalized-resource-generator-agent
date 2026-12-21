package com.example.learning.agent;

import com.example.learning.config.PromptLoader;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;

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

    /**
     * Spring AI 1.0.0-M3 的 entity() 会把 JSON Schema 作为 format 参数拼进 user 文本，
     * 而底层 PromptTemplate 以 {} 作为模板定界符，Schema 里的花括号会直接解析失败。
     * 因此这里统一按文本调用，再由本地 Jackson 解析结构化结果。
     */
    private static final ObjectMapper JSON = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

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
     * 调用 LLM 并结构化解析为指定类型。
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
            String content = chatClient.prompt().user(promptText).call().content();
            T result = parseJson(content, type);
            log.info("agent[{}] LLM 返回 结构化={} 有结果={} 耗时={}ms",
                    name(), type.getSimpleName(), result != null, elapsedMillis(startNanos));
            return Optional.ofNullable(result);
        } catch (Exception e) {
            log.warn("agent[{}] structured call failed: {} 耗时={}ms", name(), e.getMessage(), elapsedMillis(startNanos));
            return Optional.empty();
        }
    }

    /**
     * 兼容模型偶尔返回 ```json 代码块或前后缀说明文字的情况。
     *
     * <p>注意：不能用“第一个 ``` 到下一个 ```”来截取 JSON —— Markdown 正文里
     * 经常自带代码块围栏，那会把合法 JSON 从中间截断，表现为
     * “Unexpected end-of-input: was expecting closing quote”。这里只在整段输出
     * 以围栏开头时剥掉首行，再按第一个 { 与最后一个 } 取完整 JSON 对象。
     */
    static <T> T parseJson(String content, Class<T> type) throws Exception {
        if (content == null || content.isBlank()) {
            return null;
        }
        String json = content.trim();
        if (json.startsWith("```")) {
            int firstNewline = json.indexOf('\n');
            if (firstNewline > 0) {
                json = json.substring(firstNewline + 1).trim();
            }
        }
        int objectStart = json.indexOf('{');
        int objectEnd = json.lastIndexOf('}');
        if (objectStart >= 0 && objectEnd > objectStart) {
            json = json.substring(objectStart, objectEnd + 1);
        }
        return JSON.readValue(json, type);
    }

    /**
     * 调用 LLM 获取纯文本。
     */
    protected Optional<String> callText(String promptText) {
        long startNanos = System.nanoTime();
        log.debug("agent[{}] 请求 LLM 文本 prompt={}字符", name(), lengthOf(promptText));
        try {
            String result = chatClient.prompt().user(promptText).call().content();
            log.info("agent[{}] LLM 返回 文本 字数={} 耗时={}ms",
                    name(), result == null ? 0 : result.length(), elapsedMillis(startNanos));
            return Optional.ofNullable(result);
        } catch (Exception e) {
            log.warn("agent[{}] text call failed: {} 耗时={}ms", name(), e.getMessage(), elapsedMillis(startNanos));
            return Optional.empty();
        }
    }

    private static int lengthOf(String text) {
        return text == null ? 0 : text.length();
    }

    private static long elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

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
    }
}