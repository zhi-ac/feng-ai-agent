package com.feng.fengaiagent.manus.tool;

import org.springframework.ai.chat.model.ToolContext;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.file.Path;

/**
 * 工具沙箱的公共规则（docs/production/design.md §5）。
 * <p>
 * 开关 manus.sandbox.enabled：local 默认关（保持开发体验），prod 默认开。
 * 开启时：文件类工具按 tmp/users/{userId} 分目录 + 文件名白名单校验；
 * 下载禁内网地址（SSRF 防线）；终端工具整体不注册。
 * userId 经 ToolContext 传入（模型看不到该参数），取不到时回落共享 tmp 目录（等价沙箱关闭）。
 */
public final class ToolSandbox {

    /** ToolContext 里存放用户 id 的键，控制器与工具共用 */
    public static final String USER_ID_KEY = "userId";

    private ToolSandbox() {
    }

    /**
     * 从工具上下文取用户 id；没有返回 null（沙箱关闭或旧调用路径）
     */
    public static Long userId(ToolContext context) {
        if (context == null || context.getContext() == null) {
            return null;
        }
        Object value = context.getContext().get(USER_ID_KEY);
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String s && !s.isBlank()) {
            try {
                return Long.parseLong(s);
            } catch (NumberFormatException ignored) {
                // 非法值按无用户处理
            }
        }
        return null;
    }

    /**
     * 工具的文件根目录：有用户时 tmp/users/{userId}，否则共享 tmp。
     * 返回字符串保持与配置写法一致（工具返回给模型的路径文字和配置一致）。
     */
    public static String rootFor(String tmpDir, Long userId) {
        return userId == null ? tmpDir : tmpDir + "/users/" + userId;
    }

    /**
     * 文件名安全校验：只允许单个文件名，禁止路径分隔符与 ".."。
     * 模型给的 fileName 是不可信输入，拼接前必须过这道闸。
     */
    public static boolean isSafeFileName(String fileName) {
        if (fileName == null || fileName.isBlank() || fileName.length() > 200) {
            return false;
        }
        return !fileName.contains("/") && !fileName.contains("\\") && !fileName.contains("..");
    }

    /**
     * 双保险：拼接后的目标路径必须仍在根目录内（normalize 消掉 ".." 后判断）
     */
    public static boolean insideRoot(Path root, Path target) {
        return target.toAbsolutePath().normalize().startsWith(root.toAbsolutePath().normalize());
    }

    /**
     * 下载 URL 校验（SSRF 防线）：仅 http/https；解析目标地址，
     * 回环/内网/链路本地/组播地址一律拒绝（覆盖云元数据 169.254.169.254）。
     * 返回 null 表示放行，否则返回拒绝原因。
     */
    public static String rejectUrl(String url) {
        URI uri;
        try {
            uri = URI.create(url);
        } catch (Exception e) {
            return "URL 不合法";
        }
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
            return "只允许 http/https 地址";
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            return "URL 缺少主机名";
        }
        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(host);
        } catch (UnknownHostException e) {
            return "无法解析主机名：" + host;
        }
        for (InetAddress address : addresses) {
            if (address.isLoopbackAddress() || address.isSiteLocalAddress()
                    || address.isLinkLocalAddress() || address.isAnyLocalAddress()
                    || address.isMulticastAddress()) {
                return "不允许访问内网或本机地址";
            }
        }
        return null;
    }
}