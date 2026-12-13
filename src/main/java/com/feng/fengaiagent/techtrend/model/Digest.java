package com.feng.fengaiagent.techtrend.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 一天的技术动向简报：存成文件，也原样返回给前端
 * <p>
 * 时间是按 {@link #TIME_FORMAT} 格式化好的字符串，写进文件和返回给前端的内容完全一致。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Digest {

    /** 时间格式：带时区，例如 2026-12-10T12:30:00+08:00 */
    public static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssxxx");

    /** 北京日期，例如 2026-12-10，也是文件名 */
    private String date;

    /** 生成时刻 */
    private String generatedAt;

    /** 时间窗口的起点：生成时刻前 24 小时 */
    private String windowStart;

    /** 动态条目，按重要性从高到低 */
    private List<DigestItem> items;

    /** 抓取失败的源名，空列表表示全部源都成功；旧文件没有这个字段时读出来是 null */
    private List<String> failedSources;

    /** 生成这份简报时生效的主题名快照；旧文件没有这个字段时读出来是 null，前端按默认主题兜底 */
    private List<String> topics;

    /** 把时间格式化成简报使用的字符串 */
    public static String format(OffsetDateTime time) {
        return TIME_FORMAT.format(time);
    }
}
