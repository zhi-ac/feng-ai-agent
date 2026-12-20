package com.feng.fengaiagent.shared.auth;

import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.util.regex.Pattern;

/**
 * 注册 / 登录 / 当前用户查询。
 * <p>
 * 登录成功后手动把 SecurityContext 写进 HttpSession（Session + Cookie 方案）：
 * 浏览器 EventSource 不能带自定义请求头，Cookie 由浏览器自动携带，流式接口零改造。
 * 密码校验直接用 PasswordEncoder，不绕 AuthenticationManager，避免装配循环依赖。
 */
public class AuthService {

    private static final Pattern USERNAME = Pattern.compile("^[A-Za-z0-9_]{3,20}$");

    private final UserStore userStore;
    private final PasswordEncoder passwordEncoder;
    private final SecurityContextRepository contextRepository = new HttpSessionSecurityContextRepository();

    public AuthService(UserStore userStore, PasswordEncoder passwordEncoder) {
        this.userStore = userStore;
        this.passwordEncoder = passwordEncoder;
    }

    /**
     * 注册并直接登录。用户名不合法抛 IllegalArgumentException，已占用抛 UsernameTakenException。
     */
    public AuthUser register(String username, String password,
                             HttpServletRequest request, HttpServletResponse response) {
        validate(username, password);
        UserAccount account = userStore.create(username, passwordEncoder.encode(password));
        return establishSession(account, request, response);
    }

    /**
     * 登录：校验密码并把登录态写入 Session。用户不存在或密码错误统一抛 BadCredentialsException
     * （不区分"用户不存在/密码错误"，避免账号枚举）。
     */
    public AuthUser login(String username, String password,
                          HttpServletRequest request, HttpServletResponse response) {
        UserAccount account = userStore.findByUsername(username)
                .orElseThrow(() -> new BadCredentialsException("用户名或密码错误"));
        if (!passwordEncoder.matches(password, account.passwordHash())) {
            throw new BadCredentialsException("用户名或密码错误");
        }
        return establishSession(account, request, response);
    }

    private AuthUser establishSession(UserAccount account,
                                      HttpServletRequest request, HttpServletResponse response) {
        AuthUser user = new AuthUser(account);
        UsernamePasswordAuthenticationToken authentication =
                UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities());
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        // 显式保存：Spring Security 6 不再自动写 Session
        contextRepository.saveContext(context, request, response);
        return user;
    }

    /**
     * 注册参数校验：用户名 3~20 位字母数字下划线，密码 8~64 位
     */
    static void validate(String username, String password) {
        if (username == null || !USERNAME.matcher(username).matches()) {
            throw new IllegalArgumentException("用户名需要 3~20 位字母、数字或下划线");
        }
        if (password == null || password.length() < 8 || password.length() > 64) {
            throw new IllegalArgumentException("密码需要 8~64 位");
        }
    }
}