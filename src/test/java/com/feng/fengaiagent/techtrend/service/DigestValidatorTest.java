package com.feng.fengaiagent.techtrend.service;

import com.feng.fengaiagent.techtrend.model.DigestItem;
import com.feng.fengaiagent.techtrend.model.RawItem;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 模型输出校验的离线测试：每条校验规则对应一个用例
 */
class DigestValidatorTest {

    private static final List<RawItem> CANDIDATES = new ArrayList<>(List.of(
            raw(1, "https://example.com/a"),
            raw(2, "https://example.com/b"),
            raw(3, "https://example.com/c")));

    private final DigestValidator validator = new DigestValidator(List.of("AI/大模型/Agent", "开源项目"));

    @Test
    void validate_usesCallerProvidedTagWhitelist() {
        // 白名单由调用方传入：自定义主题合法，不在白名单里的（哪怕是旧默认）非法
        DigestValidator custom = new DigestValidator(List.of("Rust"));
        assertEquals(List.of("Rust"),
                custom.validate("[{\"ids\":[1],\"point\":\"重点\",\"tags\":[\"Rust\"]}]", CANDIDATES)
                        .get(0).getTags());
        assertThrows(DigestInvalidException.class,
                () -> custom.validate("[{\"ids\":[1],\"point\":\"重点\",\"tags\":[\"开源项目\"]}]", CANDIDATES));
    }

    @Test
    void validate_acceptsWellFormedOutput_andFillsStoriesFromCandidates() {
        String json = """
                [
                  {"ids": [3, 1], "point": "两个模型厂商发布新版本", "tags": ["AI/大模型/Agent", "开源项目"]},
                  {"ids": [2], "point": "开源框架发布", "tags": ["开源项目"]}
                ]""";

        List<DigestItem> items = validator.validate(json, CANDIDATES);

        assertEquals(2, items.size());
        DigestItem first = items.get(0);
        assertEquals("两个模型厂商发布新版本", first.getPoint());
        assertEquals(List.of("AI/大模型/Agent", "开源项目"), first.getTags());
        assertEquals(2, first.getStories().size());
        // 标题、地址、时间都来自候选条目
        assertEquals("https://example.com/c", first.getStories().get(0).getUrl());
        assertEquals("标题3", first.getStories().get(0).getTitle());
        assertEquals("InfoQ", first.getStories().get(0).getSource());
        assertEquals("2026-12-10T08:00:00+08:00", first.getStories().get(0).getPublishedAt());
        assertEquals("https://example.com/b", items.get(1).getStories().get(0).getUrl());
    }

    @Test
    void validate_acceptsEmptyArray() {
        assertTrue(validator.validate("[]", CANDIDATES).isEmpty());
    }

    @Test
    void validate_rejectsTextBeforeTheArray() {
        assertThrows(DigestInvalidException.class,
                () -> validator.validate("以下是整理结果：[{\"ids\":[1],\"point\":\"重点\",\"tags\":[\"开源项目\"]}]", CANDIDATES));
    }

    @Test
    void validate_rejectsTextAfterTheArray() {
        assertThrows(DigestInvalidException.class,
                () -> validator.validate("[{\"ids\":[1],\"point\":\"重点\",\"tags\":[\"开源项目\"]}]\n\n以上共 1 条。", CANDIDATES));
    }

    @Test
    void validate_rejectsCodeFence() {
        assertThrows(DigestInvalidException.class,
                () -> validator.validate("```json\n[{\"ids\":[1],\"point\":\"重点\",\"tags\":[\"开源项目\"]}]\n```", CANDIDATES));
    }

    @Test
    void validate_rejectsObjectInsteadOfArray() {
        assertThrows(DigestInvalidException.class,
                () -> validator.validate("{\"items\":[]}", CANDIDATES));
    }

    @Test
    void validate_rejectsEmptyIds() {
        assertThrows(DigestInvalidException.class,
                () -> validator.validate("[{\"ids\":[],\"point\":\"重点\",\"tags\":[\"开源项目\"]}]", CANDIDATES));
    }

    @Test
    void validate_rejectsMissingIds() {
        assertThrows(DigestInvalidException.class,
                () -> validator.validate("[{\"point\":\"重点\",\"tags\":[\"开源项目\"]}]", CANDIDATES));
    }

    @Test
    void validate_rejectsNonIntegerIds() {
        assertThrows(DigestInvalidException.class,
                () -> validator.validate("[{\"ids\":[\"1\"],\"point\":\"重点\",\"tags\":[\"开源项目\"]}]", CANDIDATES));
        assertThrows(DigestInvalidException.class,
                () -> validator.validate("[{\"ids\":[1.5],\"point\":\"重点\",\"tags\":[\"开源项目\"]}]", CANDIDATES));
    }

    @Test
    void validate_rejectsInventedId() {
        DigestInvalidException e = assertThrows(DigestInvalidException.class,
                () -> validator.validate("[{\"ids\":[99],\"point\":\"重点\",\"tags\":[\"开源项目\"]}]", CANDIDATES));

        assertEquals("第 1 条引用了不存在的编号：99", e.getMessage());
    }

    @Test
    void validate_rejectsIdUsedTwice() {
        DigestInvalidException e = assertThrows(DigestInvalidException.class,
                () -> validator.validate(
                        "[{\"ids\":[1,2],\"point\":\"重点\",\"tags\":[\"开源项目\"]},{\"ids\":[2,3],\"point\":\"重点\",\"tags\":[\"开源项目\"]}]",
                        CANDIDATES));

        assertEquals("编号 2 被两条动态重复使用", e.getMessage());
    }

    @Test
    void validate_rejectsMissingOrBlankPoint() {
        assertThrows(DigestInvalidException.class,
                () -> validator.validate("[{\"ids\":[1],\"tags\":[\"开源项目\"]}]", CANDIDATES));
        assertThrows(DigestInvalidException.class,
                () -> validator.validate("[{\"ids\":[1],\"point\":\"  \",\"tags\":[\"开源项目\"]}]", CANDIDATES));
    }

    @Test
    void validate_rejectsEmptyOrUnknownTags() {
        assertThrows(DigestInvalidException.class,
                () -> validator.validate("[{\"ids\":[1],\"point\":\"重点\",\"tags\":[]}]", CANDIDATES));
        assertThrows(DigestInvalidException.class,
                () -> validator.validate("[{\"ids\":[1],\"point\":\"重点\",\"tags\":[\"科技\"]}]", CANDIDATES));
        // 白名单以外的主题（如未启用的 Java 后端、前端）非法
        assertThrows(DigestInvalidException.class,
                () -> validator.validate("[{\"ids\":[1],\"point\":\"重点\",\"tags\":[\"前端\"]}]", CANDIDATES));
        // 多了空格的变体也算约定以外
        assertThrows(DigestInvalidException.class,
                () -> validator.validate("[{\"ids\":[1],\"point\":\"重点\",\"tags\":[\"AI / 大模型 / Agent\"]}]", CANDIDATES));
    }

    @Test
    void validate_removesDuplicateTags() {
        List<DigestItem> items = validator.validate(
                "[{\"ids\":[1],\"point\":\"重点\",\"tags\":[\"开源项目\",\"开源项目\"]}]", CANDIDATES);

        assertEquals(List.of("开源项目"), items.get(0).getTags());
    }

    @Test
    void validate_rejectsMoreThanTwentyItems() {
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < DigestValidator.MAX_ITEMS + 1; i++) {
            json.append(i > 0 ? "," : "")
                    .append("{\"ids\":[").append(i % 3 + 1).append("],\"point\":\"重点\",\"tags\":[\"开源项目\"]}");
        }
        json.append("]");

        DigestInvalidException e = assertThrows(DigestInvalidException.class, () -> validator.validate(json.toString(), CANDIDATES));

        assertTrue(e.getMessage().contains("超过上限"));
    }

    private static RawItem raw(int id, String url) {
        return new RawItem(id, "InfoQ", "标题" + id, url,
                OffsetDateTime.parse("2026-12-10T08:00:00+08:00"), "摘要" + id);
    }
}
