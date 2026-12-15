package com.feng.fengaiagent.techtrend.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.feng.fengaiagent.techtrend.model.Story;
import com.feng.fengaiagent.techtrend.model.WeeklyItem;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 校验周报模型输出：规则和日报的 {@link DigestValidator} 一致，任何一条不满足即失败
 * <p>
 * 日期和链接一律由这里按编号从日报条目里反查填回，不采用模型输出——模型不负责提供事实性数据。
 * 与日报校验的差别：编号指向"日报条目"（一条可能含多篇报道），所以一个 id 会展开成多篇 story；
 * 日期从被合并的各条日报里收集、去重、排序。
 * <p>
 * 唯一的例外是**编号重复使用**：日报候选量小，模型重复编号很少见，所以日报校验直接判失败；
 * 周报要跨 3~7 天归纳几十个编号，实测模型偶发把同一编号用进两条综述（5 轮挂 2 轮，见 design.md §15.5）。
 * 让整份周报因为一个重复编号而失败、逼用户重试，代价远大于收益，所以这里改为跳过重复编号：
 * 同一编号只在第一次出现时生效；一条综述的编号全被跳过时丢弃这条综述。
 * "编号必须存在于输入"的防幻觉校验不变——模型编造的编号仍然会让整份失败。
 */
@Slf4j
public class WeeklyValidator {

    /** 当前生效的主题白名单，构造时传入（用户可自定义主题） */
    private final List<String> allowedTags;

    /** 整段输出必须是一个合法 JSON，后面不许再跟别的文字 */
    private static final ObjectReader READER = new ObjectMapper()
            .reader()
            .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    public WeeklyValidator(List<String> allowedTags) {
        this.allowedTags = List.copyOf(allowedTags);
    }

    /**
     * 解析并校验模型输出
     *
     * @param text    模型返回的原始文字
     * @param entries 本次聚合的全部日报条目
     * @throws DigestInvalidException 输出不符合约定
     */
    public List<WeeklyItem> validate(String text, List<WeeklySelector.DailyEntry> entries) {
        JsonNode root;
        try {
            root = READER.readTree(text);
        } catch (JsonProcessingException e) {
            throw new DigestInvalidException("周报模型输出不是合法的 JSON", e);
        }
        if (root == null || !root.isArray()) {
            throw new DigestInvalidException("周报模型输出不是一个 JSON 数组");
        }
        if (root.size() > WeeklySelector.MAX_ITEMS) {
            throw new DigestInvalidException("周报条目数超过上限：" + root.size() + " > " + WeeklySelector.MAX_ITEMS);
        }
        Map<Integer, WeeklySelector.DailyEntry> byId = new HashMap<>();
        for (WeeklySelector.DailyEntry entry : entries) {
            byId.put(entry.getId(), entry);
        }
        Set<String> inputTags = tagsOf(entries);
        Set<Integer> usedIds = new HashSet<>();
        List<WeeklyItem> items = new ArrayList<>();
        for (int i = 0; i < root.size(); i++) {
            WeeklyItem item = readItem(root.get(i), i, byId, usedIds, inputTags);
            // 编号全被跳过（都是别的综述用过的）时这条综述没有意义，丢弃而不是让整份失败
            if (item != null) {
                items.add(item);
            }
        }
        return items;
    }

    /**
     * 本次输入的日报条目里真实出现过的标签。
     * <p>
     * 为什么需要它：周报聚合的是**历史**日报，而那些日报可能是在旧主题口径下生成的
     * （例如 2026-12-13 主题收窄之前的「前端」「Java 后端」）。这些条目仍然有归纳价值，
     * 用户也要求保留并标注为历史主题，所以标签白名单要放宽到"当前主题 ∪ 输入里出现过的标签"。
     * <p>
     * 这不会放松对模型编造的防范：凭空造出的标签在输入里没出现过，仍然会被拒绝。
     */
    private static Set<String> tagsOf(List<WeeklySelector.DailyEntry> entries) {
        Set<String> tags = new HashSet<>();
        for (WeeklySelector.DailyEntry entry : entries) {
            if (entry.getTags() != null) {
                tags.addAll(entry.getTags());
            }
        }
        return tags;
    }

    private WeeklyItem readItem(JsonNode node, int index, Map<Integer, WeeklySelector.DailyEntry> byId,
                                Set<Integer> usedIds, Set<String> inputTags) {
        String where = "第 " + (index + 1) + " 条";
        if (node == null || !node.isObject()) {
            throw new DigestInvalidException(where + "不是一个 JSON 对象");
        }
        JsonNode ids = node.get("ids");
        if (ids == null || !ids.isArray() || ids.isEmpty()) {
            throw new DigestInvalidException(where + "的 ids 不是非空的整数数组");
        }
        Set<String> dates = new TreeSet<>();
        List<Story> stories = new ArrayList<>();
        int kept = 0;
        for (JsonNode id : ids) {
            if (!id.isIntegralNumber()) {
                throw new DigestInvalidException(where + "的 ids 里有不是整数的值：" + id);
            }
            int value = id.intValue();
            WeeklySelector.DailyEntry entry = byId.get(value);
            if (entry == null) {
                // 编造的编号是幻觉，仍然整份失败——这道防线不放宽
                throw new DigestInvalidException(where + "引用了不存在的编号：" + value);
            }
            if (!usedIds.add(value)) {
                // 重复编号只跳过，不整份失败：周报编号多，模型偶发重复属正常（见类注释）
                log.warn("技术动向周报：{}重复引用了编号 {}，已跳过（同一编号只保留首次出现）", where, value);
                continue;
            }
            kept++;
            dates.add(entry.getDate());
            // 一条日报条目本身可能已含多篇报道，全部展开保留链接
            if (entry.getItem().getStories() != null) {
                stories.addAll(entry.getItem().getStories());
            }
        }
        if (kept == 0) {
            // 所有编号都被前面的综述用过了，这条综述没有任何有效内容，丢弃它
            log.warn("技术动向周报：{}的编号全部与其他综述重复，已丢弃这一条", where);
            return null;
        }
        JsonNode point = node.get("point");
        if (point == null || !point.isTextual() || point.asText().isBlank()) {
            throw new DigestInvalidException(where + "缺少一句综述");
        }
        JsonNode tags = node.get("tags");
        if (tags == null || !tags.isArray() || tags.isEmpty()) {
            throw new DigestInvalidException(where + "的 tags 不是非空数组");
        }
        List<String> tagList = new ArrayList<>();
        for (JsonNode tag : tags) {
            // 白名单 = 当前主题 ∪ 输入日报里出现过的标签（后者用于放行主题收窄前的历史条目）
            if (!tag.isTextual() || (!allowedTags.contains(tag.asText()) && !inputTags.contains(tag.asText()))) {
                throw new DigestInvalidException(where + "出现了约定以外的标签：" + tag);
            }
            if (!tagList.contains(tag.asText())) {
                tagList.add(tag.asText());
            }
        }
        // story 按发布时间排序，让"演进"在链接顺序上也体现出来；日期从早到晚
        stories.sort(Comparator.comparing(Story::getPublishedAt, Comparator.nullsLast(Comparator.naturalOrder())));
        List<String> dateList = new ArrayList<>(dates);
        dateList.sort(Comparator.naturalOrder());
        return new WeeklyItem(point.asText().trim(), tagList, dateList, stories);
    }
}
