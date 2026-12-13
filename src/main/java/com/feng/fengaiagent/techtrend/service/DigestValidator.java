package com.feng.fengaiagent.techtrend.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.feng.fengaiagent.techtrend.model.Digest;
import com.feng.fengaiagent.techtrend.model.DigestItem;
import com.feng.fengaiagent.techtrend.model.RawItem;
import com.feng.fengaiagent.techtrend.model.Story;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 校验模型的输出：任何一条规则不满足就判为失败
 * <p>
 * 链接、标题、时间一律由这里按编号从候选条目里取，不采用模型输出的内容。
 */
public class DigestValidator {

    /** 约定标签，模型的 tags 只能从这里选。2026-12-13 起由调用方传入（用户可自定义主题，§13），不再写死 */
    private final List<String> allowedTags;

    /** 简报上限 */
    public static final int MAX_ITEMS = 20;

    public DigestValidator(List<String> allowedTags) {
        this.allowedTags = List.copyOf(allowedTags);
    }

    /** 整段输出必须是一个合法 JSON，后面不许再跟别的文字 */
    private static final ObjectReader READER = new ObjectMapper()
            .reader()
            .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    /**
     * 解析并校验模型的输出
     *
     * @param text       模型返回的原始文字
     * @param candidates 本次生成的全部候选条目
     * @return 简报条目
     * @throws DigestInvalidException 输出不符合约定
     */
    public List<DigestItem> validate(String text, List<RawItem> candidates) {
        JsonNode root;
        try {
            root = READER.readTree(text);
        } catch (JsonProcessingException e) {
            throw new DigestInvalidException("模型输出不是合法的 JSON", e);
        }
        if (root == null || !root.isArray()) {
            throw new DigestInvalidException("模型输出不是一个 JSON 数组");
        }
        if (root.size() > MAX_ITEMS) {
            throw new DigestInvalidException("模型输出的条目数超过上限：" + root.size() + " > " + MAX_ITEMS);
        }
        Map<Integer, RawItem> byId = new HashMap<>();
        for (RawItem candidate : candidates) {
            byId.put(candidate.getId(), candidate);
        }
        Set<Integer> usedIds = new HashSet<>();
        List<DigestItem> items = new ArrayList<>();
        for (int i = 0; i < root.size(); i++) {
            items.add(readItem(root.get(i), i, byId, usedIds));
        }
        return items;
    }

    private DigestItem readItem(JsonNode node, int index, Map<Integer, RawItem> byId, Set<Integer> usedIds) {
        String where = "第 " + (index + 1) + " 条";
        if (node == null || !node.isObject()) {
            throw new DigestInvalidException(where + "不是一个 JSON 对象");
        }
        JsonNode ids = node.get("ids");
        if (ids == null || !ids.isArray() || ids.isEmpty()) {
            throw new DigestInvalidException(where + "的 ids 不是非空的整数数组");
        }
        List<Story> stories = new ArrayList<>();
        for (JsonNode id : ids) {
            if (!id.isIntegralNumber()) {
                throw new DigestInvalidException(where + "的 ids 里有不是整数的值：" + id);
            }
            int value = id.intValue();
            RawItem candidate = byId.get(value);
            if (candidate == null) {
                throw new DigestInvalidException(where + "引用了不存在的编号：" + value);
            }
            if (!usedIds.add(value)) {
                throw new DigestInvalidException("编号 " + value + " 被两条动态重复使用");
            }
            stories.add(new Story(candidate.getSource(), candidate.getTitle(), candidate.getUrl(),
                    Digest.format(candidate.getPublishedAt())));
        }
        JsonNode point = node.get("point");
        if (point == null || !point.isTextual() || point.asText().isBlank()) {
            throw new DigestInvalidException(where + "缺少一句重点");
        }
        JsonNode tags = node.get("tags");
        if (tags == null || !tags.isArray() || tags.isEmpty()) {
            throw new DigestInvalidException(where + "的 tags 不是非空数组");
        }
        List<String> tagList = new ArrayList<>();
        for (JsonNode tag : tags) {
            if (!tag.isTextual() || !allowedTags.contains(tag.asText())) {
                throw new DigestInvalidException(where + "出现了约定以外的标签：" + tag);
            }
            if (!tagList.contains(tag.asText())) {
                tagList.add(tag.asText());
            }
        }
        return new DigestItem(point.asText().trim(), tagList, stories);
    }
}
