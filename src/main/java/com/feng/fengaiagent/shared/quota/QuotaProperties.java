package com.feng.fengaiagent.shared.quota;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 每用户每日额度，application.yml 可调。按服务器时区自然日重置。
 */
@Data
@ConfigurationProperties(prefix = "app.quota")
public class QuotaProperties {

    /** free 用户每天对话次数（loveapp / reflection） */
    private int freeChatPerDay = 50;

    /** free 用户每天任务次数（manus / autofix / techtrend 重新生成） */
    private int freeTaskPerDay = 10;

    /** paid 用户每天对话次数 */
    private int paidChatPerDay = 500;

    /** paid 用户每天任务次数 */
    private int paidTaskPerDay = 100;

    public int limit(String tier, QuotaStore.Kind kind) {
        boolean paid = "paid".equalsIgnoreCase(tier);
        return switch (kind) {
            case CHAT -> paid ? paidChatPerDay : freeChatPerDay;
            case TASK -> paid ? paidTaskPerDay : freeTaskPerDay;
        };
    }
}