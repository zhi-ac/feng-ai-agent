package com.feng.fengaiagent.autofix.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 一条依据：来自日志或代码，必须能在对应位置找到这句原话
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Evidence {

    /** 来源类型：LOG 或 CODE */
    private String type;

    /** 位置：日志文件名或源码文件名 */
    private String location;

    /** 原话：必须逐字出现在该位置 */
    private String quote;

    public static Evidence ofLog(String location, String quote) {
        return new Evidence("LOG", location, quote);
    }

    public static Evidence ofCode(String location, String quote) {
        return new Evidence("CODE", location, quote);
    }
}
