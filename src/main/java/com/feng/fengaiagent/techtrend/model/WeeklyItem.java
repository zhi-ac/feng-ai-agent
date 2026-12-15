package com.feng.fengaiagent.techtrend.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 周报里的一条：一周内围绕同一件事的多篇报道聚合成一条，可以看到事情的演进
 * <p>
 * {@code dates} 和 {@code stories} 都由程序按编号从日报条目里反查填回，不采用模型输出，
 * 理由和日报一样：模型不负责提供事实性数据，只负责取舍和归纳。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class WeeklyItem {

    /** 一句中文综述，可以写出跨天演进（例如"周初发布，周末社区开始质疑"） */
    private String point;

    /** 标签，只能是约定主题之一或多个 */
    private List<String> tags;

    /** 这条综述涉及的日期，从早到晚 */
    private List<String> dates;

    /** 相关的全部报道链接 */
    private List<Story> stories;
}
