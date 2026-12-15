package com.feng.fengaiagent.techtrend.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import com.alibaba.cloud.ai.dashscope.api.DashScopeApi;
import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatModel;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.feng.fengaiagent.techtrend.model.Digest;
import com.feng.fengaiagent.techtrend.model.DigestItem;
import com.feng.fengaiagent.techtrend.model.Story;
import com.feng.fengaiagent.techtrend.model.WeeklyDigest;
import com.feng.fengaiagent.techtrend.model.WeeklyItem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 周报聚合的联网实测：用真实的日报内容喂给真实模型，验证提示词能产出通过校验的综述
 * <p>
 * 为什么需要这个测试：周报要等日报积累到 3 天才能在页面上触发，本地开发时数据往往不够，
 * 真实链路就一次也跑不到。这个测试直接用仓库里已有的简报文件（tmp/tech-trend/*.json）当输入，
 * 不够 3 天就用同一批内容复制成多天，目的是验证**提示词和校验**，不是验证日期逻辑
 * （日期逻辑由 WeeklyServiceTest 离线覆盖）。
 * <p>
 * 默认不跑（产生 1 次模型调用费用）；手动执行：
 * JAVA_HOME=F:/install/java/JDK-21 mvn -o test -Dtest='WeeklySelectorLiveTest' -Dtechtrend.live=true -DfailIfNoTests=false
 * 换模型对比：-Dtechtrend.model=qwen-flash
 */
@EnabledIfSystemProperty(named = "techtrend.live", matches = "true")
class WeeklySelectorLiveTest {

    @TempDir
    Path weeklyDir;

    @TempDir
    Path dataDir;

    /** 真实简报文件所在目录，和 TechTrendConfig 里的约定一致 */
    private static final Path DIGEST_DIR = Path.of(System.getProperty("user.dir"), "tmp", "tech-trend");

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void aggregate_realModelOutputPassesValidation() throws IOException {
        ((Logger) LoggerFactory.getLogger(WeeklySelector.class)).setLevel(Level.DEBUG);

        List<Digest> digests = loadRealDigests();
        assertFalse(digests.isEmpty(), "tmp/tech-trend 下没有任何简报文件，先在页面上生成一次日报再跑这个测试");

        String model = System.getProperty("techtrend.model", WeeklySelector.MODEL);
        ChatClient chatClient = ChatClient.builder(new DashScopeChatModel(new DashScopeApi(dashscopeApiKey()))).build();
        WeeklySelector selector = new WeeklySelector(chatClient, model);

        int runs = Integer.getInteger("techtrend.runs", 3);
        int passed = 0;
        int overLength = 0;
        int totalItems = 0;
        int maxPointLength = 0;
        StringBuilder report = new StringBuilder();
        for (int run = 1; run <= runs; run++) {
            // 每轮用独立的目录，避免上一轮的缓存让这一轮不调模型
            Path runDir = Files.createTempDirectory(weeklyDir, "run");
            Path runDataDir = Files.createTempDirectory(dataDir, "run");
            WeeklyService service = new WeeklyService(new FixedDigestService(digests), selector,
                    new TopicStore(runDataDir, objectMapper), objectMapper, runDir);
            long start = System.nanoTime();
            try {
                WeeklyDigest weekly = service.regenerate();
                double seconds = (System.nanoTime() - start) / 1_000_000_000.0;
                checkBusinessRules(weekly, digests, runDir);
                passed++;
                // 字数只统计不判失败，理由见下面 POINT_LIMIT 的说明
                for (WeeklyItem item : weekly.getItems()) {
                    totalItems++;
                    maxPointLength = Math.max(maxPointLength, item.getPoint().length());
                    if (item.getPoint().length() > POINT_LIMIT) {
                        overLength++;
                    }
                }
                report.append(String.format("%n---------- 第 %d 次：通过，输出 %d 条综述，耗时 %.1f 秒 ----------%n",
                        run, weekly.getItems().size(), seconds));
                report.append(describe(weekly));
            } catch (Exception e) {
                report.append(String.format("%n---------- 第 %d 次：失败（%s）：%s ----------%n",
                        run, e.getClass().getSimpleName(), e.getMessage()));
            }
        }

        System.out.printf("%n========== 周报聚合实测（%s）==========%n输入 %d 天日报（%s），共 %d 条日报条目%n%s%n" +
                        "通过 %d / %d 次；综述共 %d 条，超过 %d 字的 %d 条，最长 %d 字%n",
                model, digests.size(), digestDates(digests), countEntries(digests), report,
                passed, runs, totalItems, POINT_LIMIT, overLength, maxPointLength);

        // 周报跨天合并、编号多，模型偶发把同一编号用两次是正常的（校验会挡住、不写文件、用户重试）。
        // 所以门槛不是"全过"，而是"大多数能过"：全过说明提示词稳定，掉到一半以下说明提示词或模型出了问题。
        int minPass = (runs + 1) / 2;
        assertTrue(passed >= minPass,
                String.format("周报聚合只有 %d/%d 次通过校验，低于门槛 %d 次，提示词可能需要调整", passed, runs, minPass));
        // 字数超限只报数不判失败：如果大多数都超，说明提示词里的字数约定没起作用，要改提示词而不是改校验
        assertTrue(overLength <= totalItems / 2,
                String.format("超过 %d 字的综述有 %d/%d 条，过半数字数约定失效，提示词需要调整", POINT_LIMIT, overLength, totalItems));
    }

    /**
     * 提示词里约定的综述字数上限。
     * <p>
     * 这里只做统计不做硬校验，和日报一致（日报的 60 字约定同样没有校验，见 design.md §11.5）。
     * 理由：超几个字就整份生成失败、让用户重试，代价远大于一句稍长的综述；
     * 字数是"写作风格"约束，不是"数据正确性"约束，不该由校验器把关。
     * <p>
     * 2026-12-15 从 80 调到 120：实测 6/12 条超过 80 字（最长 135），过半超限说明约定与模型
     * 的自然输出脱节——周报要写出"周一发布、周三社区质疑"这类演进，80 字本来就紧。
     * 与其让提示词长期处于失效状态，不如把上限放到模型能遵守的水平。
     */
    private static final int POINT_LIMIT = 120;

    /** 校验通过后，再补几条业务上的断言：校验只管格式，这些管内容合理性 */
    private void checkBusinessRules(WeeklyDigest weekly, List<Digest> digests, Path runDir) {
        assertNotNull(weekly, "日报足够时不应该返回 null");
        List<WeeklyItem> items = weekly.getItems();
        assertFalse(items.isEmpty(), "有日报内容却归纳不出任何综述，提示词可能有问题");
        List<String> inputDates = digestDates(digests);
        for (WeeklyItem item : items) {
            assertFalse(item.getPoint().isBlank(), "综述的重点不能为空");
            assertFalse(item.getDates().isEmpty(), "综述必须带上涉及的日期");
            assertFalse(item.getStories().isEmpty(), "综述必须带上原文链接，否则点不进去");
            for (String date : item.getDates()) {
                assertTrue(inputDates.contains(date), "综述里的日期 " + date + " 不在输入的日报范围内");
            }
        }
        assertTrue(items.size() <= WeeklySelector.MAX_ITEMS, "综述条数超过上限");
        // 这一轮的缓存文件必须真的落盘
        assertTrue(Files.exists(runDir.resolve(weekly.getWeek() + ".json")), "生成后应写入缓存文件");
    }

    private static List<String> digestDates(List<Digest> digests) {
        return digests.stream().map(Digest::getDate).toList();
    }

    private String describe(WeeklyDigest weekly) {
        StringBuilder report = new StringBuilder();
        for (WeeklyItem item : weekly.getItems()) {
            report.append(String.format("  [%s] %s%n      日期 %s，%d 篇报道%n",
                    String.join("、", item.getTags()), item.getPoint(),
                    String.join("/", item.getDates()), item.getStories().size()));
            for (Story story : item.getStories()) {
                report.append(String.format("        - [%s] %s%n", story.getSource(), story.getTitle()));
            }
        }
        return report.toString();
    }

    /** 读仓库里已有的真实简报；不足 MIN_DAYS 天时循环复用到够，凑够天数才能触发聚合 */
    private List<Digest> loadRealDigests() throws IOException {
        List<Digest> digests = new ArrayList<>();
        if (!Files.isDirectory(DIGEST_DIR)) {
            return digests;
        }
        List<String> names;
        try (var files = Files.list(DIGEST_DIR)) {
            names = files.filter(Files::isRegularFile)
                    .map(p -> p.getFileName().toString())
                    .filter(n -> n.endsWith(".json"))
                    .sorted()
                    .toList();
        }
        for (String name : names) {
            Digest digest = objectMapper.readValue(Files.readString(DIGEST_DIR.resolve(name), StandardCharsets.UTF_8),
                    Digest.class);
            if (digest.getItems() != null && !digest.getItems().isEmpty()) {
                digests.add(digest);
            }
        }
        if (digests.isEmpty()) {
            return digests;
        }
        // 不够 3 天就把已有的日报改个日期再用一遍：目的是验证提示词，日期本身不影响聚合质量
        List<Digest> padded = new ArrayList<>(digests);
        LocalDate base = LocalDate.now().minusDays(1);
        int i = 0;
        while (padded.size() < WeeklyService.MIN_DAYS) {
            Digest copy = copyWithDate(digests.get(i % digests.size()), base.minusDays(i).toString());
            padded.add(copy);
            i++;
        }
        return padded;
    }

    private Digest copyWithDate(Digest source, String date) throws IOException {
        Digest copy = objectMapper.readValue(objectMapper.writeValueAsString(source), Digest.class);
        copy.setDate(date);
        // 报道时间也跟着挪，避免周报里出现和日期矛盾的时间
        for (DigestItem item : copy.getItems()) {
            List<Story> stories = new ArrayList<>();
            for (Story story : item.getStories()) {
                String time = story.getPublishedAt();
                String shifted = time == null || time.length() < 10 ? time
                        : date + time.substring(10);
                stories.add(new Story(story.getSource(), story.getTitle(), story.getUrl(), shifted));
            }
            item.setStories(stories);
        }
        return copy;
    }

    private static int countEntries(List<Digest> digests) {
        return digests.stream().mapToInt(d -> d.getItems() == null ? 0 : d.getItems().size()).sum();
    }

    /** 只喂固定日报的服务：不碰真实的简报目录，也不触发抓取 */
    private static class FixedDigestService extends DigestService {

        private final List<Digest> digests;

        FixedDigestService(List<Digest> digests) {
            super(new CandidateCollector(List.of()), null, null, new ObjectMapper(), Path.of("."));
            this.digests = digests;
        }

        @Override
        public List<Digest> recentDigests(int days) {
            return digests.stream().limit(days).toList();
        }
    }

    /** 从本地配置里读取模型密钥（只在内存里使用，不输出） */
    @SuppressWarnings("unchecked")
    private static String dashscopeApiKey() throws IOException {
        try (InputStream in = WeeklySelectorLiveTest.class.getResourceAsStream("/application-local.yml")) {
            Map<String, Object> root = new Yaml().load(in);
            Map<String, Object> spring = (Map<String, Object>) root.get("spring");
            Map<String, Object> ai = (Map<String, Object>) spring.get("ai");
            Map<String, Object> dashscope = (Map<String, Object>) ai.get("dashscope");
            return (String) dashscope.get("api-key");
        }
    }
}
