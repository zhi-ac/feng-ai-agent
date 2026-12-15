package com.feng.fengaiagent.techtrend.evals;

import com.feng.fengaiagent.techtrend.model.Digest;

import java.time.format.DateTimeFormatter;

/**
 * 评测数据集里的时间格式：与主链路简报一致（Digest.TIME_FORMAT），
 * 单独放一个常量是为了让构建器和读取方引用同一个格式。
 */
final class DigestItemTimeFormat {

    static final DateTimeFormatter FORMATTER = Digest.TIME_FORMAT;

    private DigestItemTimeFormat() {
    }
}
