package com.aiplatform.system.service;

import com.aiplatform.auth.LoginUser;
import com.aiplatform.auth.TokenService;
import com.aiplatform.auth.UserContext;
import com.aiplatform.common.BizException;
import com.aiplatform.system.dto.*;
import com.aiplatform.system.entity.SysOrg;
import com.aiplatform.system.entity.SysPermission;
import com.aiplatform.system.entity.SysRole;
import com.aiplatform.system.entity.SysUser;
import com.aiplatform.system.mapper.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private static final String BLACKLIST_PREFIX = "auth:blacklist:";
    private static final String LOGIN_FAIL_PREFIX = "auth:login:fail:";
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysPermissionMapper permissionMapper;
    private final SysOrgMapper orgMapper;
    private final TokenService tokenService;
    private final StringRedisTemplate redis;

    @Value("${app.jwt.expire-hours:12}")
    private long expireHours;

    @Value("${app.auth.login-max-failures:5}")
    private int loginMaxFailures;

    @Value("${app.auth.login-lock-minutes:15}")
    private long loginLockMinutes;

    public LoginVO login(LoginReq req) {
        if (!StringUtils.hasText(req.getUsername()) || !StringUtils.hasText(req.getPassword())) {
            throw new BizException("请输入用户名和密码");
        }
        String username = req.getUsername().trim();
        String failKey = loginFailKey(username);
        Long lockedTtl = lockedSeconds(failKey);
        if (lockedTtl != null) {
            throw new BizException("登录失败次数过多，请 " + formatWait(lockedTtl) + "后再试");
        }
        SysUser u = userMapper.getByUsername(username);
        if (u == null || !encoder.matches(req.getPassword(), u.getPassword())) {
            boolean justLocked = recordLoginFailure(failKey);
            if (justLocked) {
                throw new BizException("登录失败次数过多，账号已临时锁定，请 " + formatWait(lockSeconds()) + "后再试");
            }
            throw new BizException("用户名或密码错误");
        }
        if (u.getStatus() == null || u.getStatus() == 0) {
            throw new BizException("账号已停用，请联系管理员");
        }
        clearLoginFailures(failKey);
        userMapper.updateLastLogin(u.getId(), LocalDateTime.now());
        String token = tokenService.create(u.getId(), u.getUsername());
        String refreshToken = tokenService.createRefresh(u.getId(), u.getUsername());
        return new LoginVO(token, refreshToken, buildInfo(u));
    }

    /**
     * 用刷新令牌换取新的访问令牌（轮换：旧 refresh token 立即拉黑，返回新的一对 token）。
     * 刷新令牌不能作为访问令牌使用；退出登录后的 refresh token 也会失效。
     */
    public LoginVO refresh(String refreshToken) {
        if (!StringUtils.hasText(refreshToken)) {
            throw new BizException("缺少刷新令牌");
        }
        TokenService.Payload p;
        try {
            p = tokenService.parse(refreshToken.trim());
        } catch (Exception e) {
            throw new BizException("刷新令牌无效或已过期，请重新登录");
        }
        if (!p.isRefresh()) {
            throw new BizException("刷新令牌无效");
        }
        if (isBlacklisted(p.jti())) {
            throw new BizException("刷新令牌已失效，请重新登录");
        }
        SysUser u = userMapper.get(p.userId());
        if (u == null) {
            throw new BizException("账号不存在");
        }
        if (u.getStatus() == null || u.getStatus() == 0) {
            throw new BizException("账号已停用，请联系管理员");
        }
        long remain = Math.max(1, p.exp() - System.currentTimeMillis() / 1000);
        blacklist(p.jti(), remain);
        String token = tokenService.create(u.getId(), u.getUsername());
        String newRefresh = tokenService.createRefresh(u.getId(), u.getUsername());
        return new LoginVO(token, newRefresh, buildInfo(u));
    }

    // ---------- 登录失败锁定（Redis 计数，达到阈值后锁定 login-lock-minutes 分钟） ----------

    private String loginFailKey(String username) {
        return LOGIN_FAIL_PREFIX + username.toLowerCase(Locale.ROOT);
    }

    private long lockSeconds() {
        return Math.max(1, loginLockMinutes) * 60;
    }

    private Long lockedSeconds(String key) {
        try {
            String v = redis.opsForValue().get(key);
            if (v == null) {
                return null;
            }
            long count;
            try {
                count = Long.parseLong(v);
            } catch (NumberFormatException e) {
                return null;
            }
            if (count < Math.max(1, loginMaxFailures)) {
                return null;
            }
            Long ttl = redis.getExpire(key, TimeUnit.SECONDS);
            return ttl != null && ttl > 0 ? ttl : lockSeconds();
        } catch (Exception e) {
            // Redis 不可用时放行，避免登录整体不可用
            log.warn("check login lock failed: {}", e.toString());
            return null;
        }
    }

    private boolean recordLoginFailure(String key) {
        try {
            Long c = redis.opsForValue().increment(key);
            redis.expire(key, lockSeconds(), TimeUnit.SECONDS);
            return c != null && c >= Math.max(1, loginMaxFailures);
        } catch (Exception e) {
            log.warn("record login failure failed: {}", e.toString());
            return false;
        }
    }

    private void clearLoginFailures(String key) {
        try {
            redis.delete(key);
        } catch (Exception e) {
            log.warn("clear login failure failed: {}", e.toString());
        }
    }

    private String formatWait(long seconds) {
        long mins = Math.max(1, (seconds + 59) / 60);
        return mins + " 分钟";
    }

    /** 拦截器每个请求调用：按 userId 实时加载角色/权限，改权限后无需重新登录即可生效 */
    public LoginUser loadLoginUser(Long userId, String jti) {
        SysUser u = userMapper.get(userId);
        if (u == null) {
            throw new BizException("账号不存在");
        }
        if (u.getStatus() == null || u.getStatus() == 0) {
            throw new BizException("账号已停用，请联系管理员");
        }
        UserInfoVO info = buildInfo(u);
        return new LoginUser(u.getId(), u.getUsername(), u.getRealName(), u.getOrgId(),
                info.isAdmin(), info.getPermissions(), info.getDataScope(), jti);
    }

    public UserInfoVO me() {
        LoginUser cur = UserContext.require();
        SysUser u = userMapper.get(cur.getUserId());
        if (u == null) {
            throw new BizException("账号不存在");
        }
        return buildInfo(u);
    }

    public void logout() {
        logout(null);
    }

    /** 退出登录：当前访问令牌 + 传入的刷新令牌一并拉黑 */
    public void logout(String refreshToken) {
        LoginUser cur = UserContext.get();
        if (cur != null) {
            blacklist(cur.getJti(), expireHours * 3600);
        }
        if (StringUtils.hasText(refreshToken)) {
            try {
                TokenService.Payload p = tokenService.parse(refreshToken.trim());
                if (p.isRefresh()) {
                    long remain = Math.max(1, p.exp() - System.currentTimeMillis() / 1000);
                    blacklist(p.jti(), remain);
                }
            } catch (Exception ignored) {
                // 刷新令牌本就无效或已过期，无需再拉黑
            }
        }
    }

    private void blacklist(String jti, long ttlSeconds) {
        if (!StringUtils.hasText(jti)) {
            return;
        }
        try {
            redis.opsForValue().set(BLACKLIST_PREFIX + jti, "1", Math.max(1, ttlSeconds), TimeUnit.SECONDS);
        } catch (Exception e) {
            // Redis 不可用时仅前端丢弃 token
            log.warn("blacklist token failed: {}", e.toString());
        }
    }

    private boolean isBlacklisted(String jti) {
        try {
            return Boolean.TRUE.equals(redis.hasKey(BLACKLIST_PREFIX + jti));
        } catch (Exception e) {
            return false;
        }
    }

    public void changePassword(PasswordReq req) {
        LoginUser cur = UserContext.require();
        if (!StringUtils.hasText(req.getOldPassword()) || !StringUtils.hasText(req.getNewPassword())) {
            throw new BizException("原密码和新密码不能为空");
        }
        if (req.getNewPassword().length() < 6 || req.getNewPassword().length() > 32) {
            throw new BizException("新密码长度需在 6~32 位之间");
        }
        SysUser u = userMapper.get(cur.getUserId());
        if (u == null || !encoder.matches(req.getOldPassword(), u.getPassword())) {
            throw new BizException("原密码不正确");
        }
        userMapper.updatePassword(u.getId(), encoder.encode(req.getNewPassword()));
        clearLoginFailures(loginFailKey(u.getUsername()));
    }

    /** 组装前端需要的用户信息：角色、权限码、组织名、数据范围 */
    public UserInfoVO buildInfo(SysUser u) {
        List<SysRole> roles = roleMapper.listByUserId(u.getId());
        boolean admin = roles.stream().anyMatch(r -> "ADMIN".equals(r.getCode()) && Integer.valueOf(1).equals(r.getStatus()));

        Set<String> perms = new LinkedHashSet<>();
        if (admin) {
            for (SysPermission p : permissionMapper.listAll()) {
                perms.add(p.getCode());
            }
        } else {
            for (SysRole r : roles) {
                if (Integer.valueOf(1).equals(r.getStatus())) {
                    perms.addAll(roleMapper.listPermCodes(r.getId()));
                }
            }
        }

        String scope = "SELF";
        int best = 0;
        for (SysRole r : roles) {
            if (!Integer.valueOf(1).equals(r.getStatus())) {
                continue;
            }
            int rank = scopeRank(r.getDataScope());
            if (rank > best) {
                best = rank;
                scope = r.getDataScope();
            }
        }
        if (admin) {
            scope = "ALL";
        }

        UserInfoVO vo = new UserInfoVO();
        vo.setId(u.getId());
        vo.setUsername(u.getUsername());
        vo.setRealName(u.getRealName());
        vo.setOrgId(u.getOrgId());
        if (u.getOrgId() != null) {
            SysOrg org = orgMapper.get(u.getOrgId());
            vo.setOrgName(org == null ? null : org.getName());
        }
        vo.setRoleCodes(roles.stream().map(SysRole::getCode).toList());
        vo.setRoleNames(roles.stream().map(SysRole::getName).toList());
        vo.setPermissions(perms);
        vo.setAdmin(admin);
        vo.setDataScope(scope);
        return vo;
    }

    private int scopeRank(String scope) {
        if (scope == null) {
            return 1;
        }
        return switch (scope) {
            case "ALL" -> 4;
            case "ORG_AND_CHILD" -> 3;
            case "ORG" -> 2;
            default -> 1;
        };
    }
}
