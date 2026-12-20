package com.feng.fengmcpgateway;

import com.feng.fengmcpgateway.guard.TokenAuthFilter;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 鉴权 Filter 三模式离线测试：none 直通 / static 对错缺 /
 * introspect 有效·无效·不可达 503·缓存命中不重复内省·异常不缓存。
 */
class TokenAuthFilterTest {

    private MockHttpServletRequest requestWith(String authHeader) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp/message");
        if (authHeader != null) {
            request.addHeader("Authorization", authHeader);
        }
        return request;
    }

    @Test
    void none模式直通() throws Exception {
        TokenAuthFilter filter = new TokenAuthFilter("none", "", null);
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(requestWith(null), new MockHttpServletResponse(), chain);
        assertNotNull(chain.getRequest(), "none 模式无 token 也应放行");
    }

    @Test
    void static模式_对放行_错与缺401() throws Exception {
        TokenAuthFilter filter = new TokenAuthFilter("static", "secret-token", null);

        MockFilterChain ok = new MockFilterChain();
        filter.doFilter(requestWith("Bearer secret-token"), new MockHttpServletResponse(), ok);
        assertNotNull(ok.getRequest());

        MockHttpServletResponse wrong = new MockHttpServletResponse();
        filter.doFilter(requestWith("Bearer bad"), wrong, new MockFilterChain());
        assertEquals(401, wrong.getStatus());

        MockHttpServletResponse missing = new MockHttpServletResponse();
        filter.doFilter(requestWith(null), missing, new MockFilterChain());
        assertEquals(401, missing.getStatus());
        assertTrue(missing.getContentAsString().contains("missing token"));
    }

    @Test
    void static模式缺配置拒绝构造() {
        assertThrows(IllegalStateException.class, () -> new TokenAuthFilter("static", "", null));
        assertThrows(IllegalStateException.class, () -> new TokenAuthFilter("introspect", "", null));
    }

    @Test
    void introspect_有效放行_无效401() throws Exception {
        TokenAuthFilter filter = new TokenAuthFilter("introspect", "",
                token -> "good".equals(token) ? 42L : null);

        MockFilterChain ok = new MockFilterChain();
        filter.doFilter(requestWith("Bearer good"), new MockHttpServletResponse(), ok);
        assertNotNull(ok.getRequest());

        MockHttpServletResponse bad = new MockHttpServletResponse();
        filter.doFilter(requestWith("Bearer bad"), bad, new MockFilterChain());
        assertEquals(401, bad.getStatus());
    }

    @Test
    void introspect_不可达503且不缓存_恢复后放行() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        TokenAuthFilter filter = new TokenAuthFilter("introspect", "", token -> {
            if (calls.incrementAndGet() == 1) {
                throw new TokenAuthFilter.UnreachableException("connect refused", null);
            }
            return 42L;
        });

        MockHttpServletResponse down = new MockHttpServletResponse();
        filter.doFilter(requestWith("Bearer good"), down, new MockFilterChain());
        assertEquals(503, down.getStatus());
        assertTrue(down.getContentAsString().contains("retry"));

        // 异常不缓存：第二次重新内省并放行
        MockFilterChain ok = new MockFilterChain();
        filter.doFilter(requestWith("Bearer good"), new MockHttpServletResponse(), ok);
        assertNotNull(ok.getRequest());
        assertEquals(2, calls.get());
    }

    @Test
    void introspect_缓存命中不重复内省_无效也缓存() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        TokenAuthFilter filter = new TokenAuthFilter("introspect", "", token -> {
            calls.incrementAndGet();
            return "good".equals(token) ? 42L : null;
        });

        for (int i = 0; i < 3; i++) {
            MockFilterChain ok = new MockFilterChain();
            filter.doFilter(requestWith("Bearer good"), new MockHttpServletResponse(), ok);
            assertNotNull(ok.getRequest());
        }
        assertEquals(1, calls.get(), "有效结果 60s 内只内省一次");

        for (int i = 0; i < 2; i++) {
            MockHttpServletResponse bad = new MockHttpServletResponse();
            filter.doFilter(requestWith("Bearer bad"), bad, new MockFilterChain());
            assertEquals(401, bad.getStatus());
        }
        assertEquals(2, calls.get(), "无效结果同样缓存，不重复打主应用");
    }

    @Test
    void 空Bearer与格式错视为缺失() throws Exception {
        TokenAuthFilter filter = new TokenAuthFilter("static", "secret-token", null);
        MockHttpServletResponse resp = new MockHttpServletResponse();
        filter.doFilter(requestWith("Bearer   "), resp, new MockFilterChain());
        assertEquals(401, resp.getStatus());

        MockHttpServletResponse basic = new MockHttpServletResponse();
        filter.doFilter(requestWith("Basic abc"), basic, new MockFilterChain());
        assertEquals(401, basic.getStatus());
        assertNull(new MockFilterChain().getRequest());
    }
}