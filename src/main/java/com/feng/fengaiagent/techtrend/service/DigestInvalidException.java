package com.feng.fengaiagent.techtrend.service;

/**
 * 模型输出没有通过校验：本次生成失败
 */
public class DigestInvalidException extends RuntimeException {

    public DigestInvalidException(String message) {
        super(message);
    }

    public DigestInvalidException(String message, Throwable cause) {
        super(message, cause);
    }
}
