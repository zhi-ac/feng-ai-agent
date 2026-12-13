package com.feng.fengaiagent.techtrend.service;

import com.feng.fengaiagent.techtrend.model.RawItem;

import java.util.List;

/**
 * 一次抓取的结果：候选条目和失败的源名
 */
public record CollectResult(List<RawItem> candidates, List<String> failedSources) {
}
