package com.feng.fengaiagent.techtrend.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 一周的技术动向综述：对多份日报做二级聚合得到
 * <p>
 * 和日报（{@link Digest}）的区别：日报的输入是抓到的原始候选，周报的输入是已经筛选过的日报条目。
 * 分层的原因是把 7 天的原始候选一次性塞给模型会超出注意力范围，而且重复劳动——日报已经做过一轮取舍了。
 * <p>
 * 时间是格式化好的字符串，理由同 {@link Digest}：带时区的时间写进 JSON 再读回会变成 UTC。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class WeeklyDigest {

    /** ISO 周号，例如 2026-W51，也是文件名 */
    private String week;

    /** 生成时刻 */
    private String generatedAt;

    /** 参与聚合的日报日期，从早到晚 */
    private List<String> dates;

    /** 综述条目，按重要性从高到低 */
    private List<WeeklyItem> items;

    /**
     * 生成这份综述时生效的主题名快照。
     * <p>
     * 和日报的 {@code topics} 字段同一个用途：用户改了主题之后，前端靠比对快照和当前配置，
     * 提示"这份综述是按旧主题归纳的"，由人决定要不要重新生成（§13.2 的口径：不多花模型调用）。
     */
    private List<String> topics;

    /** 把时间格式化成简报使用的字符串 */
    public static String format(java.time.OffsetDateTime time) {
        return Digest.format(time);
    }
}
