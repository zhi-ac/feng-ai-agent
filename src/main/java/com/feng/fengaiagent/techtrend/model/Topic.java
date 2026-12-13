package com.feng.fengaiagent.techtrend.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 用户关注的一个主题：名称就是简报里的标签，归属说明是给模型的判定指引（可选）
 * <p>
 * 2026-12-13 起主题可由用户在页面上自定义，不再是代码常量（设计见 docs/techtrend/design.md §13）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Topic {

    /** 主题名，2～20 个字，同时是模型的 tags 白名单成员 */
    private String name;

    /** 归属说明（可选）：告诉模型什么内容算这个主题，降低短标题条目被误丢的概率 */
    private String guidance;
}
