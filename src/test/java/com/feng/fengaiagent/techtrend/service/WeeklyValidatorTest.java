package com.feng.fengaiagent.techtrend.service;

import com.feng.fengaiagent.techtrend.model.DigestItem;
import com.feng.fengaiagent.techtrend.model.Story;
import com.feng.fengaiagent.techtrend.model.WeeklyItem;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 周报校验器的离线测试：不调模型，直接喂模型可能输出的各种文本，确认校验和回填正确
 */
class WeeklyValidatorTest {

    private static final List<String> TAGS = List.of("AI/大模型/Agent", "开源项目");

    private final WeeklyValidator validator = new WeeklyValidator(TAGS);

    /** 三条日报条目：#1#2 是同一件事跨两天，#3 独立 */
    private List<WeeklySelector.DailyEntry> entries() {
        return List.of(
                entry(1, "2026-12-09", "某模型发布 1.0", "AI/大模型/Agent",
                        new Story("OpenAI", "发布 1.0", "https://a.com/1", "2026-12-09T10:00:00+08:00")),
                entry(2, "2026-12-11", "某模型 1.0 社区反馈积极", "AI/大模型/Agent",
                        new Story("HackerNews", "社区反馈", "https://a.com/2", "2026-12-11T10:00:00+08:00")),
                entry(3, "2026-12-10", "某开源工具发布 2.0", "开源项目",
                        new Story("InfoQ", "工具 2.0", "https://a.com/3", "2026-12-10T10:00:00+08:00")));
    }

    private static WeeklySelector.DailyEntry entry(int id, String date, String point, String tag, Story story) {
        return new WeeklySelector.DailyEntry(id, date, point, List.of(tag),
                new DigestItem(point, List.of(tag), List.of(story)));
    }

    @Test
    void validOutput_mergesDatesAndStories() {
        String json = """
                [{"ids":[1,2],"point":"某模型发布 1.0，两天后社区反馈积极","tags":["AI/大模型/Agent"]},
                 {"ids":[3],"point":"某开源工具发布 2.0","tags":["开源项目"]}]""";

        List<WeeklyItem> items = validator.validate(json, entries());

        assertEquals(2, items.size());
        WeeklyItem first = items.get(0);
        assertEquals(List.of("2026-12-09", "2026-12-11"), first.getDates(), "日期从早到晚");
        assertEquals(2, first.getStories().size());
        // story 按发布时间排序
        assertEquals("https://a.com/1", first.getStories().get(0).getUrl());
        assertEquals("https://a.com/2", first.getStories().get(1).getUrl());
    }

    @Test
    void storiesSortedByPublishTime() {
        // #2 在前 #1 在后，回填时仍应按发布时间排序
        String json = "[{\"ids\":[2,1],\"point\":\"合并\",\"tags\":[\"AI/大模型/Agent\"]}]";
        List<WeeklyItem> items = validator.validate(json, entries());
        assertEquals("https://a.com/1", items.get(0).getStories().get(0).getUrl());
    }

    @Test
    void notJsonArray_rejected() {
        assertThrows(DigestInvalidException.class, () -> validator.validate("{\"ids\":[1]}", entries()));
    }

    @Test
    void trailingText_rejected() {
        String json = "[{\"ids\":[1],\"point\":\"x\",\"tags\":[\"开源项目\"]}] 这是多余的解释";
        assertThrows(DigestInvalidException.class, () -> validator.validate(json, entries()));
    }

    @Test
    void codeFence_rejected() {
        String json = "```json\n[{\"ids\":[1],\"point\":\"x\",\"tags\":[\"开源项目\"]}]\n```";
        assertThrows(DigestInvalidException.class, () -> validator.validate(json, entries()));
    }

    @Test
    void unknownId_rejected() {
        String json = "[{\"ids\":[99],\"point\":\"x\",\"tags\":[\"开源项目\"]}]";
        DigestInvalidException e = assertThrows(DigestInvalidException.class, () -> validator.validate(json, entries()));
        assertTrue(e.getMessage().contains("不存在的编号"));
    }

    @Test
    void duplicateIdAcrossItems_secondUseSkippedNotFailed() {
        // 2026-12-15 修复：编号重复使用不再让整份周报失败（实测 5 轮挂 2 轮，见 design.md §15.5）。
        // 同一编号只在首次出现时生效，后面重复引用的被跳过。
        String json = """
                [{"ids":[1],"point":"a","tags":["开源项目"]},
                 {"ids":[1],"point":"b","tags":["开源项目"]}]""";

        List<WeeklyItem> items = validator.validate(json, entries());

        // 第 1 条正常保留；第 2 条的编号 1 已被占用，跳过后无有效编号，整条被丢弃
        assertEquals(1, items.size());
        assertEquals("a", items.get(0).getPoint());
    }

    @Test
    void duplicateIdMixedWithValidId_keepsValidPart() {
        // 一条综述里既有重复编号、又有自己独占的编号：重复的跳过，独占的保留，这条综述仍然有效
        String json = """
                [{"ids":[1],"point":"a","tags":["AI/大模型/Agent"]},
                 {"ids":[1,2],"point":"b","tags":["AI/大模型/Agent"]}]""";

        List<WeeklyItem> items = validator.validate(json, entries());

        assertEquals(2, items.size());
        // 第 2 条只剩编号 2 有效，链接和日期都来自 #2
        assertEquals("b", items.get(1).getPoint());
        assertEquals(List.of("2026-12-11"), items.get(1).getDates());
        assertEquals(1, items.get(1).getStories().size());
        assertEquals("https://a.com/2", items.get(1).getStories().get(0).getUrl());
    }

    @Test
    void unknownId_stillFailedEvenWhenDuplicatesTolerated() {
        // 放宽只针对"重复编号"；编造的编号是幻觉，仍然整份失败——这道防线不动
        String json = """
                [{"ids":[1],"point":"a","tags":["开源项目"]},
                 {"ids":[99],"point":"b","tags":["开源项目"]}]""";
        DigestInvalidException e = assertThrows(DigestInvalidException.class,
                () -> validator.validate(json, entries()));
        assertTrue(e.getMessage().contains("不存在的编号"));
    }

    @Test
    void emptyIds_rejected() {
        String json = "[{\"ids\":[],\"point\":\"x\",\"tags\":[\"开源项目\"]}]";
        assertThrows(DigestInvalidException.class, () -> validator.validate(json, entries()));
    }

    @Test
    void blankPoint_rejected() {
        String json = "[{\"ids\":[1],\"point\":\"  \",\"tags\":[\"开源项目\"]}]";
        assertThrows(DigestInvalidException.class, () -> validator.validate(json, entries()));
    }

    @Test
    void tagOutsideWhitelist_rejected() {
        String json = "[{\"ids\":[1],\"point\":\"x\",\"tags\":[\"前端\"]}]";
        DigestInvalidException e = assertThrows(DigestInvalidException.class, () -> validator.validate(json, entries()));
        assertTrue(e.getMessage().contains("约定以外的标签"));
    }

    @Test
    void emptyTags_rejected() {
        String json = "[{\"ids\":[1],\"point\":\"x\",\"tags\":[]}]";
        assertThrows(DigestInvalidException.class, () -> validator.validate(json, entries()));
    }

    @Test
    void tooManyItems_rejected() {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i <= WeeklySelector.MAX_ITEMS; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append("{\"ids\":[1],\"point\":\"x\",\"tags\":[\"开源项目\"]}");
        }
        sb.append(']');
        DigestInvalidException e = assertThrows(DigestInvalidException.class,
                () -> validator.validate(sb.toString(), entries()));
        assertTrue(e.getMessage().contains("超过上限"));
    }

    @Test
    void emptyArray_ok() {
        List<WeeklyItem> items = validator.validate("[]", entries());
        assertTrue(items.isEmpty());
    }

    // ---------- 历史主题标签 ----------
    // 回归用例：2026-12-15 线上报错「第 9 条出现了约定以外的标签：前端」。
    // 周报聚合的是历史日报，其中 12-10 那份是主题收窄（12-13，§12.6）之前生成的，带「前端」标签。
    // 校验用的是当前主题白名单，历史标签不在里面，导致整份周报生成失败。
    // 用户决定：这类条目保留并标注为历史主题，所以白名单放宽到"当前主题 ∪ 输入里出现过的标签"。

    /** 带历史标签的日报条目：#4 的「前端」在 12-13 收窄后已不是当前主题 */
    private List<WeeklySelector.DailyEntry> entriesWithLegacyTag() {
        List<WeeklySelector.DailyEntry> list = new ArrayList<>(entries());
        list.add(entry(4, "2026-12-10", "GitHub 从 CSS-in-JS 迁移到 CSS Modules", "前端",
                new Story("InfoQ", "CSS Modules 迁移", "https://a.com/4", "2026-12-10T10:00:00+08:00")));
        return list;
    }

    @Test
    void legacyTagFromInput_isAccepted() {
        List<WeeklySelector.DailyEntry> entries = entriesWithLegacyTag();
        String json = "[{\"ids\":[4],\"point\":\"GitHub 完成 CSS 方案迁移\",\"tags\":[\"前端\"]}]";

        List<WeeklyItem> items = validator.validate(json, entries);

        assertEquals(1, items.size());
        assertEquals(List.of("前端"), items.get(0).getTags(), "历史标签原样保留，不改写成当前主题");
        assertEquals("https://a.com/4", items.get(0).getStories().get(0).getUrl());
    }

    @Test
    void legacyTagMixedWithCurrentTag_bothAccepted() {
        List<WeeklySelector.DailyEntry> entries = entriesWithLegacyTag();
        // 模型把历史条目和当前条目合并成一条时，两类标签都要能留下
        String json = "[{\"ids\":[3,4],\"point\":\"开源工具与前端工程化的进展\",\"tags\":[\"开源项目\",\"前端\"]}]";

        List<WeeklyItem> items = validator.validate(json, entries);

        assertEquals(List.of("开源项目", "前端"), items.get(0).getTags());
        assertEquals(2, items.get(0).getStories().size());
    }

    @Test
    void tagInventedByModel_stillRejected() {
        // 放宽只针对"输入里真实出现过"的标签；模型凭空编造的仍然拒绝，
        // 否则这道校验就失去防幻觉的作用了。「前端」这类旧主题也一样：
        // 只有当本次输入里真的存在带它的历史条目时才放行（见 legacyTagFromInput_isAccepted），
        // 这批输入没有，所以必须被拒——和 tagOutsideWhitelist_rejected 是同一条规则的两种表述。
        String json = "[{\"ids\":[1],\"point\":\"x\",\"tags\":[\"区块链\"]}]";
        DigestInvalidException e = assertThrows(DigestInvalidException.class,
                () -> validator.validate(json, entries()));
        assertTrue(e.getMessage().contains("约定以外的标签"));
    }
}
