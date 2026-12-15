package com.feng.fengaiagent.techtrend.service;

import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import com.feng.fengaiagent.techtrend.model.DigestItem;
import com.feng.fengaiagent.techtrend.model.RawItem;
import com.feng.fengaiagent.techtrend.model.Topic;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.List;

/**
 * 模型判断：把全部候选交给模型调用一次，由它按主题取舍、合并同一事件、排序
 * <p>
 * 模型只返回编号、一句重点和标签；链接由 {@link DigestValidator} 按编号从候选里取。
 * 当前 Spring AI 版本的结构化输出功能有缺陷，所以让模型直接输出 JSON 文本，由程序自己校验。
 */
@Slf4j
public class DigestSelector {

    /** 用于判断的模型。方案原定 qwen-turbo，但它在当前账号被持续限流，2026-12-10 用户决定改用 qwen-plus */
    public static final String MODEL = "qwen-plus";

    /** 每次请求都显式带上模型名，不依赖调用方装配 ChatClient 时设的默认值 */
    private final ChatOptions options;

    /** 用于判断的模型名，只用于日志 */
    private final String model;

    private static final String PROMPT = """
            你是一名技术资讯编辑。下面是过去 24 小时的技术动态候选，每条有编号、来源、标题和摘要。

            请做三件事：
            1. 只保留属于以下主题之一的条目，其余丢弃：
            %s
            判断归属只看"这条讲的是什么事"，不看篇幅长短、不看摘要里有没有细节、不看信息够不够写重点。
            有一类条目（主要是 Hacker News 来源）摘要里只有热度数字、没有正文材料，
            这类条目**同样要正常参与判断**：标题讲的事落在上面主题范围内就必须保留，
            重点直接依据标题撰写即可——这属于"依据所给信息"，不算下面输出要求第 4 条说的补充信息。
            归属确实拿不准的，倾向于保留。
            2. 默认不合并，每条候选各自成一条动态。只有两条候选讲的是**同一件具体的事**时才合并，ids 写出全部编号。
            判断是否同一件事的唯一标准：产品名、公司名、版本号或论文名对得上。
            只是主题相近、同属一个领域、同一天发生、都在讲同一类技术——这些都不算同一件事，一律不要合并。
            合并后的 point 必须把 ids 里的每一件事都讲到；讲不全就不要合并，宁可分成两条。
            3. 按重要性从高到低排序。

            输出要求：
            1. 只输出一个 JSON 数组，不要输出代码块标记、解释或任何其他文字。
            2. 最多 20 个对象；没有符合条件的条目时输出 []。
            3. 每个对象的格式：{"ids": [3, 9], "point": "一句中文重点", "tags": ["主题名"]}
            4. point 是给开发者看的一句中文重点，不超过 60 字，要写出具体发生了什么，只能依据所给的标题和摘要，不得补充标题和摘要以外的信息。摘要只包含热度数字时（如 Hacker News 的条目），依据标题撰写重点就是依据所给信息，不违反本条。
            5. ids 只能使用下面给出的编号，每个编号最多出现在一个对象里。
            6. tags 只能从上面列出的主题名里选，必须和主题名完全一致（包括大小写、空格和符号），不得自造或改写。

            候选：
            %s
            """;

    private final ChatClient chatClient;

    /**
     * @param model 用于判断的模型名
     */
    public DigestSelector(ChatClient chatClient, String model) {
        this.chatClient = chatClient;
        this.model = model;
        this.options = DashScopeChatOptions.builder().withModel(model).build();
    }

    /**
     * 让模型从候选里挑出今天的简报条目；候选为空时不会走到这里，由 DigestService 直接得到空简报
     *
     * @param topics 本次生效的主题（名称 + 归属说明），决定取舍口径和 tags 白名单
     * @throws IllegalStateException  调用模型失败
     * @throws DigestInvalidException 模型输出没有通过校验
     */
    public List<DigestItem> select(List<RawItem> candidates, List<Topic> topics) {
        String prompt = PROMPT.formatted(topicsText(topics), candidatesText(candidates));
        log.info("技术动向：开始调用模型，候选 {} 条，主题 {}，提示词 {} 字",
                candidates.size(), topics.stream().map(Topic::getName).toList(), prompt.length());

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
        // 这个版本的库只把输入 token 映射进来，模型名和输出 token 是空的，所以模型名记配置值
        Usage usage = response.getMetadata().getUsage();
        log.info("技术动向：模型调用 1 次，模型 {}，输入 {} token，耗时 {} 秒",
                model,
                usage == null ? "未知" : usage.getPromptTokens(),
                String.format("%.1f", seconds));
        log.debug("技术动向：模型原始输出：{}", text);

        List<DigestItem> items;
        try {
            items = new DigestValidator(topics.stream().map(Topic::getName).toList()).validate(text, candidates);
        } catch (DigestInvalidException e) {
            log.error("技术动向：模型输出没有通过校验：{}；原始输出：{}", e.getMessage(), text);
            throw e;
        }
        log.info("技术动向：校验通过，输出 {} 条", items.size());
        return items;
    }

    /** 主题清单拼进提示词：一行一个，有归属说明就附上 */
    private static String topicsText(List<Topic> topics) {
        StringBuilder text = new StringBuilder();
        for (Topic topic : topics) {
            text.append("- 「").append(topic.getName()).append("」");
            if (topic.getGuidance() != null && !topic.getGuidance().isBlank()) {
                text.append("：").append(topic.getGuidance().trim());
            }
            text.append('\n');
        }
        return text.toString().stripTrailing();
    }

    private static String candidatesText(List<RawItem> candidates) {
        StringBuilder text = new StringBuilder();
        for (RawItem item : candidates) {
            text.append("#").append(item.getId())
                    .append(" [").append(item.getSource()).append("] ")
                    .append(item.getTitle()).append('\n')
                    .append("摘要：").append(item.getSummary()).append("\n\n");
        }
        return text.toString().trim();
    }
}
