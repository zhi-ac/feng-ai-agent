package com.feng.fengaiagent.techtrend.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 简报里的一条动态：同一事件被多篇报道时合并成一条，链接都保留
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class DigestItem {

    /** 一句中文重点 */
    private String point;

    /** 标签，只能是四个约定主题之一或多个 */
    private List<String> tags;

    /** 这个事件对应的报道 */
    private List<Story> stories;
}
