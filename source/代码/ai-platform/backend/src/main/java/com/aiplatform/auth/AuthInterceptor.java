package com.aiplatform.auth;

import com.aiplatform.common.ApiResponse;
import com.aiplatform.system.service.AuthService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;

/**
 * 登录校验 + 权限点校验。
 * 1. 解析 Authorization: Bearer <token>
 * 2. 查 Redis 黑名单（退出登录的 token 立即失效）
 * 3. 把 LoginUser 放进 UserContext
 * 4. 按 @RequirePerm 校验权限（ADMIN 放行）
 */
@Component
@RequiredArgsConstructor
public class AuthInterceptor implements HandlerInterceptor {

    private static final String BLACKLIST_PREFIX = "auth:blacklist:";

    private final TokenService tokenService;
    private final AuthService authService;
    private final StringRedisTemplate redis;
    private final ObjectMapper om;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ")) {
            return deny(response, 401, "未登录或登录已过期");
        }
        TokenService.Payload payload;
        try {
            payload = tokenService.parse(header.substring(7).trim());
        } catch (Exception e) {
            return deny(response, 401, "登录已过期，请重新登录");
        }
        if (payload.isRefresh()) {
            return deny(response, 401, "令牌类型错误，请使用访问令牌");
        }
        if (isBlacklisted(payload.jti())) {
            return deny(response, 401, "登录已失效，请重新登录");
        }
        LoginUser user;
        try {
            user = authService.loadLoginUser(payload.userId(), payload.jti());
        } catch (Exception e) {
            return deny(response, 401, e.getMessage() == null ? "账号不可用" : e.getMessage());
        }
        UserContext.set(user);

        if (handler instanceof HandlerMethod hm) {
            RequirePerm rp = hm.getMethodAnnotation(RequirePerm.class);
            if (rp == null) {
                rp = hm.getBeanType().getAnnotation(RequirePerm.class);
            }
            if (rp != null && !user.hasPerm(rp.value())) {
                UserContext.clear();
                return deny(response, 403, "无权限访问：" + rp.value());
            }
        }
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        UserContext.clear();
    }

    private boolean isBlacklisted(String jti) {
        try {
            return Boolean.TRUE.equals(redis.hasKey(BLACKLIST_PREFIX + jti));
        } catch (Exception e) {
            // Redis 挂了不阻断登录态校验
            return false;
        }
    }

    private boolean deny(HttpServletResponse response, int code, String msg) throws Exception {
        response.setStatus(code);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(om.writeValueAsString(ApiResponse.fail(code, msg)));
        return false;
    }
}
