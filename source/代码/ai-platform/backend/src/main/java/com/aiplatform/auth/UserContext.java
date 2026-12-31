package com.aiplatform.auth;

import com.aiplatform.common.BizException;

/** 当前请求的登录用户（ThreadLocal，由 AuthInterceptor 设置/清理） */
public class UserContext {

    private static final ThreadLocal<LoginUser> HOLDER = new ThreadLocal<>();

    public static void set(LoginUser user) {
        HOLDER.set(user);
    }

    public static LoginUser get() {
        return HOLDER.get();
    }

    public static LoginUser require() {
        LoginUser u = HOLDER.get();
        if (u == null) {
            throw new BizException("未登录");
        }
        return u;
    }

    public static void clear() {
        HOLDER.remove();
    }
}
