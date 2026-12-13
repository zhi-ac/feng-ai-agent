package com.feng.fengaiagent.techtrend.service;

/**
 * 用户提交的主题不合法：接口返回 400，不落盘
 */
public class TopicsInvalidException extends RuntimeException {

    public TopicsInvalidException(String message) {
        super(message);
    }
}
