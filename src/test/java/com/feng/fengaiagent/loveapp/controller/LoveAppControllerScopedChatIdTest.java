package com.feng.fengaiagent.loveapp.controller;

import com.feng.fengaiagent.shared.auth.AuthUser;
import com.feng.fengaiagent.shared.auth.UserAccount;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * 会话归属隔离：外部 chatId 加用户命名空间后，
 * 两个用户即使传同一个 chatId，记忆与首问缓存的 key 也不同。
 */
class LoveAppControllerScopedChatIdTest {

    private static AuthUser user(long id) {
        return new AuthUser(new UserAccount(id, "u" + id, "hash", UserAccount.TIER_FREE));
    }

    @Test
    void 同一chatId不同用户得到不同key() {
        String a = LoveAppController.scopedChatId(user(1L), "abc");
        String b = LoveAppController.scopedChatId(user(2L), "abc");
        assertEquals("1:abc", a);
        assertEquals("2:abc", b);
        assertNotEquals(a, b);
    }

    @Test
    void 同一用户同一chatId保持稳定() {
        assertEquals(LoveAppController.scopedChatId(user(1L), "abc"),
                LoveAppController.scopedChatId(user(1L), "abc"));
        // chatId 缺失不抛异常（服务端兜底空串）
        assertEquals("1:", LoveAppController.scopedChatId(user(1L), null));
    }
}
