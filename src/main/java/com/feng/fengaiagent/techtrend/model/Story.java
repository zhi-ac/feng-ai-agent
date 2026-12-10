package com.feng.fengaiagent.techtrend.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 简报里的一篇报道：标题、地址、时间都来自程序抓到的候选条目，不采用模型输出的内容
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Story {

    /** 来源名称：InfoQ 或 OpenAI */
    private String source;

    /** 原标题 */
    private String title;

    /** 原文地址 */
    private String url;

    /** 发布时间，格式见 {@link Digest#TIME_FORMAT} */
    private String publishedAt;
}
