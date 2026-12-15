package com.feng.fengaiagent.techtrend.service;

import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import com.feng.fengaiagent.techtrend.model.DigestItem;
import com.feng.fengaiagent.techtrend.model.Topic;
import com.feng.fengaiagent.techtrend.model.WeeklyItem;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.ArrayList;
import java.util.List;

/**
 * 周报聚合：把多份日报的条目交给模型做一次二级聚合，归纳出本周的主要事件
 * <p>
 * 和日报选型（{@link DigestSelector}）的三点不同：
 * 1. **输入是日报产物而不是原始候选**：日报已经做过一轮主题取舍，周报不用重新判相关性，只做归纳。
 *    同时避免把 7 天的原始候选（按现在量级约 400 条）一次性塞给模型——超出注意力范围，质量会塌。
 * 2. **合并是期望行为**：日报里"周一发布""周三社区质疑"是两条，周报应该合成一条讲清楚演进。
 *    所以提示词不禁止合并，但要求只有讲同一件具体的事才能合。
 * 3. **编号是"日报条目"而不是"候选文章"**：一条日报条目本身可能已经含多篇报道。
 * <p>
 * 链接和日期同样由 {@link WeeklyValidator} 按编号从日报条目里反查填回，不采用模型输出。
 */
@Slf4j
public class WeeklySelector {

    /** 和日报用同一个模型 */
    public static final String MODEL = DigestSelector.MODEL;

    /** 周报条目上限：一周的主要事件不该超过这个数 */
    public static final int MAX_ITEMS = 12;

    private static final String PROMPT = """
            你是一名技术资讯编辑。下面是最近几天每日技术简报里已经筛选过的条目，每条有编号、日期、主题标签和一句重点。

            请把它们归纳成一份本周综述：
            1. 讲的是同一件具体的事的条目合并成一条（例如同一个产品的发布和后续反应），ids 写出全部编号。
               合并时 point 要写出这件事的演进，例如"周初发布，随后社区质疑某点"。
               只是主题相近、讲的不是同一件事的，不要合并，各自独立成条。
            2. 按本周的重要性从高到低排序，最多 %d 条。
            3. 如果某些条目不重要、可以舍弃，就舍弃，不必把所有条目都写进综述。

            输出要求：
            1. 只输出一个 JSON 数组，不要输出代码块标记、解释或任何其他文字。
            2. 没有可归纳的内容时输出 []。
            3. 每个对象的格式：{"ids": [3, 9], "point": "一句中文综述", "tags": ["主题名"]}
            4. point 是给开发者看的一句中文综述，不超过 120 字，只能依据所给的日期、标签和重点，不得补充这些信息以外的内容，也不得推测没有写出来的进展。
            5. ids 只能使用下面给出的编号，每个编号最多出现在一个对象里。
            6. tags 沿用条目自带的标签，原样抄写，不得改写、翻译或自造。
               一条综述合并了多个条目时，把它们各自的标签都列上（去重）。
               有些条目的标签不在上面的"主题名"里——那是它被收录时的旧主题（关注方向后来调整过），
               这类条目同样要保留并归纳，标签照抄它自己的，不要换成现在的主题名，也不要因为它主题过时就丢掉。

            主题名：
            %s

            日报条目：
            %s
            """;

    private final ChatClient chatClient;

    private final ChatOptions options;

    private final String model;

    public WeeklySelector(ChatClient chatClient, String model) {
        this.chatClient = chatClient;
        this.model = model;
        this.options = DashScopeChatOptions.builder().withModel(model).build();
    }

    /**
     * 周报聚合的输入单元：一份日报里的一条动态，编号在整个周报生成过程内唯一
     */
    @Data
    @AllArgsConstructor
    public static class DailyEntry {

        /** 编号，从 1 开始 */
        private int id;

        /** 这条动态出现在哪一天的日报里 */
        private String date;

        /** 日报里的那句重点 */
        private String point;

        /** 日报里的标签 */
        private List<String> tags;

        /** 原始的简报条目，用于校验通过后反查链接；不喂给模型 */
        private DigestItem item;
    }

    /**
     * 让模型把日报条目归纳成周报
     *
     * @param entries 编号后的日报条目
     * @param topics  本次生效的主题，决定 tags 白名单
     * @throws IllegalStateException  调用模型失败
     * @throws DigestInvalidException 模型输出没有通过校验
     */
    public List<WeeklyItem> aggregate(List<DailyEntry> entries, List<Topic> topics) {
        String prompt = PROMPT.formatted(MAX_ITEMS, topicsText(topics), entriesText(entries));
        log.info("技术动向周报：开始调用模型，日报条目 {} 条，提示词 {} 字", entries.size(), prompt.length());

        long start = System.nanoTime();
        ChatResponse response;
        try {
            response = chatClient.prompt(new Prompt(new UserMessage(prompt), options)).call().chatResponse();
        } catch (Exception e) {
            throw new IllegalStateException("调用模型失败：" + e.getMessage(), e);
        }
        double seconds = (System.nanoTime() - start) / 1_000_000_000.0;
        if (response == null || response.getResult() == null
                || response.getResult().getOutput() == null
                || response.getResult().getOutput().getText() == null
                || response.getResult().getOutput().getText().isBlank()) {
            throw new DigestInvalidException("模型没有返回内容");
        }
        String text = response.getResult().getOutput().getText();
        Usage usage = response.getMetadata().getUsage();
        log.info("技术动向周报：模型调用 1 次，模型 {}，输入 {} token，耗时 {} 秒",
                model, usage == null ? "未知" : usage.getPromptTokens(), String.format("%.1f", seconds));
        log.debug("技术动向周报：模型原始输出：{}", text);

        List<WeeklyItem> items;
        try {
            items = new WeeklyValidator(topics.stream().map(Topic::getName).toList()).validate(text, entries);
        } catch (DigestInvalidException e) {
            log.error("技术动向周报：模型输出没有通过校验：{}；原始输出：{}", e.getMessage(), text);
            throw e;
        }
        log.info("技术动向周报：校验通过，输出 {} 条", items.size());
        return items;
    }

    /** 把多份日报摊平成带编号的条目，从新到旧；调用方决定取几天 */
    public static List<DailyEntry> flatten(List<com.feng.fengaiagent.techtrend.model.Digest> digests) {
        List<DailyEntry> entries = new ArrayList<>();
        for (com.feng.fengaiagent.techtrend.model.Digest digest : digests) {
            if (digest.getItems() == null) {
                continue;
            }
            for (DigestItem item : digest.getItems()) {
                entries.add(new DailyEntry(entries.size() + 1, digest.getDate(), item.getPoint(),
                        item.getTags(), item));
            }
        }
        return entries;
    }

    private static String topicsText(List<Topic> topics) {
        return String.join("、", topics.stream().map(t -> "「" + t.getName() + "」").toList());
    }

    private static String entriesText(List<DailyEntry> entries) {
        StringBuilder text = new StringBuilder();
        for (DailyEntry entry : entries) {
            text.append('#').append(entry.getId())
                    .append(" [").append(entry.getDate()).append("] ")
                    .append('[').append(String.join("、", entry.getTags())).append("] ")
                    .append(entry.getPoint()).append('\n');
        }
        return text.toString().trim();
    }
}
