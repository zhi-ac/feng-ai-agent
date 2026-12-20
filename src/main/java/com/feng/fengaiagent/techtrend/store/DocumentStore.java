package com.feng.fengaiagent.techtrend.store;

import java.util.List;

/**
 * 简报/周报的文档存储：一个键（日期或 ISO 周号）对应一份完整 JSON 文档。
 * <p>
 * 为什么整份 JSON 而不拆字段建表：简报/周报是"生成一次、整份读取"的缓存，
 * 没有按字段查询的需求；整份存可以原样保留时间字符串（§11.3 踩过时间类型变 UTC 的坑）
 * 和主题快照字段，序列化逻辑与文件时代完全一致。
 * <p>
 * 实现必须保证 save 是原子的：要么整份写入，要么失败不动旧数据（对应"失败不写缓存"约定）。
 */
public interface DocumentStore {

    /** 读取一份文档；没有这个键返回 null */
    String load(String key);

    /** 保存（覆盖）一份文档；失败抛异常且不破坏已有内容 */
    void save(String key, String json);

    /** 已有的键，从新到旧（日期/周号都是 ISO 格式，字典序即时间序） */
    List<String> keys();
}
