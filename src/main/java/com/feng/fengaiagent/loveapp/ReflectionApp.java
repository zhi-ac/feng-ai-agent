package com.feng.fengaiagent.loveapp;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.feng.fengaiagent.advisor.MyLoggerAdvisor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.stereotype.Component;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Mini Reflection Generator 应用
 * <p>
 * 用户输入一段日记或感受，系统输出三部分：
 * 1. summary         —— 一句话总结
 * 2. key_emotion     —— 核心情绪
 * 3. gentle_next_step—— 温柔的下一步建议
 * <p>
 * 回答语言与用户输入语言保持一致。
 */
@Component
@Slf4j
public class ReflectionApp {

    private final ChatClient chatClient;

    private static final String SYSTEM_PROMPT = """
            You are a gentle, warm reflection assistant.
            The user will share a diary entry or personal feelings.
            Analyze the content and produce a mini reflection with exactly three parts:
            1. summary: A concise one-sentence summary of what the user expressed and experienced.
            2. key_emotion: The dominant emotion, expressed as a short phrase (e.g. "self-doubt", "焦虑", "relief").
            3. gentle_next_step: A small, kind, actionable next step the user could take — never harsh or demanding.

            IMPORTANT:
            - Always respond in the SAME language the user used (Chinese input → Chinese output, English input → English output).
            - Be warm, non-judgmental, empathetic and concise.
            - Do not add any explanation outside the three fields.
            """;

    public ReflectionApp(ChatModel dashscopeChatModel) {
        this.chatClient = ChatClient.builder(dashscopeChatModel)
                .defaultSystem(SYSTEM_PROMPT)
                .defaultAdvisors(new MyLoggerAdvisor())
                .build();
    }

    /**
     * 反思结果 DTO
     * 字段通过 @JsonProperty 输出为 snake_case，与示例 JSON 一致
     */
    public record ReflectionResult(
            String summary,
            @JsonProperty("key_emotion") String keyEmotion,
            @JsonProperty("gentle_next_step") String gentleNextStep
    ) {
    }

    private static final Pattern CN_PATTERN = Pattern.compile("[\\u4e00-\\u9fa5]");

    /**
     * 生成 Mini Reflection（结构化输出，含兜底逻辑）
     *
     * @param content 用户输入的日记或感受
     * @return 反思结果
     */
    public ReflectionResult generate(String content) {
        if (content == null || content.isBlank()) {
            return fallbackEmpty();
        }
        try {
            // 主路径：Spring AI 结构化输出
            ReflectionResult result = chatClient
                    .prompt()
                    .user(content)
                    .call()
                    .entity(ReflectionResult.class);
            if (result != null && result.summary() != null && !result.summary().isBlank()) {
                log.info("Reflection 生成成功: {}", result);
                return result;
            }
            log.warn("结构化输出返回空，进入文本兜底解析");
            return fallbackByText(content);
        } catch (Exception e) {
            log.error("结构化输出失败，进入文本兜底解析: {}", e.getMessage());
            return fallbackByText(content);
        }
    }

    /**
     * 兜底路径 1：用纯文本调用，手动解析 JSON
     */
    private ReflectionResult fallbackByText(String content) {
        try {
            String text = chatClient
                    .prompt()
                    .user(content + "\n\n请仅以 JSON 格式返回，包含字段：summary、key_emotion、gentle_next_step，不要输出其它内容。")
                    .call()
                    .content();
            return parseJson(text, content);
        } catch (Exception e) {
            log.error("兜底文本解析也失败，使用静态兜底: {}", e.getMessage());
            return fallbackStatic(content);
        }
    }

    private static final Pattern FIELD_PATTERN = Pattern.compile(
            "\"(summary|key_emotion|gentle_next_step)\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"",
            Pattern.CASE_INSENSITIVE);

    /**
     * 解析模型返回的 JSON 文本，按字段名提取
     */
    private ReflectionResult parseJson(String text, String content) {
        if (text == null || text.isBlank()) {
            return fallbackStatic(content);
        }
        String summary = extract(text, "summary");
        String keyEmotion = extract(text, "key_emotion");
        String gentleNextStep = extract(text, "gentle_next_step");
        if (summary == null && keyEmotion == null && gentleNextStep == null) {
            return fallbackStatic(content);
        }
        ReflectionResult base = fallbackStatic(content);
        return new ReflectionResult(
                summary != null ? summary : base.summary(),
                keyEmotion != null ? keyEmotion : base.keyEmotion(),
                gentleNextStep != null ? gentleNextStep : base.gentleNextStep()
        );
    }

    private String extract(String json, String field) {
        Matcher m = FIELD_PATTERN.matcher(json);
        while (m.find()) {
            if (m.group(1).equalsIgnoreCase(field)) {
                return m.group(2)
                        .replace("\\\"", "\"")
                        .replace("\\n", "\n")
                        .replace("\\\\", "\\");
            }
        }
        return null;
    }

    /**
     * 兜底路径 2：静态兜底结果（根据输入语言返回中/英文）
     */
    private ReflectionResult fallbackStatic(String content) {
        boolean cn = CN_PATTERN.matcher(content).find();
        String trimmed = content.trim();
        String snippet = trimmed.length() > 60 ? trimmed.substring(0, 60) + "..." : trimmed;
        if (cn) {
            return new ReflectionResult(
                    (snippet.isBlank() ? "今天发生了一些事。" : snippet),
                    "难以平静",
                    "先做几次深呼吸，你不必现在就想清楚所有事。"
            );
        }
        return new ReflectionResult(
                (snippet.isBlank() ? "Something happened today." : snippet),
                "unsettled",
                "Take a few slow breaths; you don't need to figure everything out right now."
        );
    }

    private ReflectionResult fallbackEmpty() {
        return new ReflectionResult(
                "No content provided.",
                "neutral",
                "Try writing a sentence about how your day went."
        );
    }
}
