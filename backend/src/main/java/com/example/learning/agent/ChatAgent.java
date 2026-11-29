package com.example.learning.agent;

import com.example.learning.config.PromptLoader;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 自由对话智能体：像 DeepSeek / Claude 一样进行多轮问答。
 * <p>对话历史由上层维护，这里只负责把 system + 历史消息一起发给模型。
 */
@Component
public class ChatAgent extends BaseAgent {

    private static final String SYSTEM_PROMPT = """
            你是一位耐心、专业的学习助手。
            回答要求：
            1. 用清晰、结构化的中文回答，先给结论，再解释原因和步骤。
            2. 概念问题给生活类比和最小例子；代码问题给出可运行的修正代码；计算问题分步推导。
            3. 不确定的内容明确说明，不要编造。
            4. 学生问题含糊时先追问澄清。
            5. 回答保持简洁，除非学生要求展开。
            """;

    public ChatAgent(ChatClient.Builder chatClientBuilder, PromptLoader promptLoader) {
        super(chatClientBuilder, promptLoader);
    }

    @Override
    public String name() {
        return "chat";
    }

    /**
     * @param profileJson 学生画像（可为空或 "{}"）
     * @param history     最近若干轮 user / assistant 消息
     */
    public Optional<String> chat(String profileJson, List<Message> history) {
        String profile = (profileJson == null || profileJson.isBlank() || "{}".equals(profileJson))
                ? "暂无"
                : profileJson;

        List<Message> messages = new ArrayList<>();
        messages.add(new SystemMessage(SYSTEM_PROMPT + "\n学生画像（JSON，可能为“暂无”）：\n" + profile));
        messages.addAll(history);
        return callMessages(messages);
    }
}
