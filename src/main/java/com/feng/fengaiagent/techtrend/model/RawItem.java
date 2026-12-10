package com.feng.fengaiagent.techtrend.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;

/**
 * 候选条目：从订阅源抓到、还没交给模型筛选的一条动态
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class RawItem {

    /** 编号，从 1 开始，只在一次生成内有效 */
    private Integer id;

    /** 来源名称：InfoQ 或 OpenAI */
    private String source;

    /** 原标题 */
    private String title;

    /** 原文地址（已去掉跟踪参数） */
    private String url;

    /** 发布时间，统一成带时区的时间 */
    private OffsetDateTime publishedAt;

    /** 给模型看的重点材料：InfoQ 是文章页自带的摘要和关键观点，OpenAI 是订阅源自带的摘要 */
    private String summary;
}
