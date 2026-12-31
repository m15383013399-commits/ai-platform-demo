package com.aiplatform.system.service;

import com.aiplatform.auth.LoginUser;
import com.aiplatform.auth.UserContext;
import com.aiplatform.common.BizException;
import com.aiplatform.system.dto.UserReq;
import com.aiplatform.system.entity.SysOrg;
import com.aiplatform.system.entity.SysRole;
import com.aiplatform.system.entity.SysUser;
import com.aiplatform.system.mapper.SysOrgMapper;
import com.aiplatform.system.mapper.SysRoleMapper;
import com.aiplatform.system.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 用户管理。列表按当前用户角色的 data_scope 做数据权限过滤：
 * ALL 全部 / ORG_AND_CHILD 本组织及下级 / ORG 本组织 / SELF 仅自己。
 */
@Service
@RequiredArgsConstructor
public class SysUserService {

    private static final String DEFAULT_PASSWORD = "123456";
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    private final SysUserMapper userMapper;
    private final SysOrgMapper orgMapper;
    private final SysRoleMapper roleMapper;
    private final SysOrgService orgService;

    /** 用户表单的角色下拉选项（不含权限明细，供只有 system:user 的角色管理员使用） */
    public List<SysRole> roleOptions() {
        return roleMapper.listAll();
    }

    public List<SysUser> list(String keyword, Long orgId, Integer status) {
        LoginUser cur = UserContext.require();
        List<Long> orgIds = null;
        Long onlySelf = null;

        if (!cur.isAdmin() && !"ALL".equals(cur.getDataScope())) {
            if ("SELF".equals(cur.getDataScope()) || cur.getOrgId() == null) {
                onlySelf = cur.getUserId();
            } else {
                Set<Long> visible = "ORG_AND_CHILD".equals(cur.getDataScope())
                        ? orgService.subtreeIds(cur.getOrgId())
                        : new LinkedHashSet<>(List.of(cur.getOrgId()));
                if (orgId != null) {
                    if (!visible.contains(orgId)) {
                        throw new BizException("无权查看该组织的用户");
                    }
                    orgIds = List.of(orgId);
                } else {
                    orgIds = new ArrayList<>(visible);
                }
            }
        } else if (orgId != null) {
            orgIds = List.of(orgId);
        }

        List<SysUser> users = userMapper.search(keyword, orgIds, onlySelf, status);
        Map<Long, String> orgNames = orgMapper.listAll().stream()
                .collect(Collectors.toMap(SysOrg::getId, SysOrg::getName));
        for (SysUser u : users) {
            u.setOrgName(u.getOrgId() == null ? null : orgNames.get(u.getOrgId()));
            List<SysRole> roles = roleMapper.listByUserId(u.getId());
            u.setRoleCodes(roles.stream().map(SysRole::getCode).toList());
            u.setRoleNames(roles.stream().map(SysRole::getName).toList());
        }
        return users;
    }

    @Transactional
    public SysUser create(UserReq req) {
        LoginUser cur = UserContext.require();
        if (!StringUtils.hasText(req.getUsername()) || !StringUtils.hasText(req.getRealName())) {
            throw new BizException("登录名和姓名不能为空");
        }
        if (req.getUsername().length() > 64 || !req.getUsername().matches("[A-Za-z0-9_.-]+")) {
            throw new BizException("登录名只能包含字母、数字、下划线、点和短横线");
        }
        if (userMapper.getByUsername(req.getUsername()) != null) {
            throw new BizException("登录名已存在");
        }
        checkOrgScope(cur, req.getOrgId());
        checkRoleAssignable(cur, req.getRoleIds());

        SysUser u = new SysUser();
        u.setUsername(req.getUsername());
        String raw = StringUtils.hasText(req.getPassword()) ? req.getPassword() : DEFAULT_PASSWORD;
        if (raw.length() < 6) {
            throw new BizException("密码长度至少 6 位");
        }
        u.setPassword(encoder.encode(raw));
        u.setRealName(req.getRealName());
        u.setOrgId(req.getOrgId());
        u.setPhone(req.getPhone());
        u.setEmail(req.getEmail());
        u.setStatus(req.getStatus() == null ? 1 : req.getStatus());
        u.setRemark(req.getRemark());
        userMapper.insert(u);
        saveRoles(u.getId(), req.getRoleIds());
        return userMapper.get(u.getId());
    }

    @Transactional
    public void update(Long id, UserReq req) {
        LoginUser cur = UserContext.require();
        SysUser old = userMapper.get(id);
        if (old == null) {
            throw new BizException("用户不存在");
        }
        if (!StringUtils.hasText(req.getRealName())) {
            throw new BizException("姓名不能为空");
        }
        boolean targetAdmin = isAdminUser(id);
        if (targetAdmin && !cur.isAdmin()) {
            throw new BizException("无权修改超级管理员");
        }
        if (id.equals(cur.getUserId()) && Integer.valueOf(0).equals(req.getStatus())) {
            throw new BizException("不能停用自己的账号");
        }
        checkOrgScope(cur, req.getOrgId());
        if (!targetAdmin) {
            checkRoleAssignable(cur, req.getRoleIds());
        }

        SysUser u = new SysUser();
        u.setId(id);
        u.setRealName(req.getRealName());
        u.setOrgId(req.getOrgId());
        u.setPhone(req.getPhone());
        u.setEmail(req.getEmail());
        u.setStatus(req.getStatus() == null ? old.getStatus() : req.getStatus());
        u.setRemark(req.getRemark());
        userMapper.update(u);
        if (!targetAdmin) {
            saveRoles(id, req.getRoleIds());
        }
    }

    @Transactional
    public void delete(Long id) {
        LoginUser cur = UserContext.require();
        SysUser old = userMapper.get(id);
        if (old == null) {
            throw new BizException("用户不存在");
        }
        if (id.equals(cur.getUserId())) {
            throw new BizException("不能删除自己的账号");
        }
        if (isAdminUser(id)) {
            throw new BizException("超级管理员不可删除");
        }
        userMapper.deleteUserRoles(id);
        userMapper.delete(id);
    }

    public void resetPassword(Long id, String newPassword) {
        LoginUser cur = UserContext.require();
        SysUser old = userMapper.get(id);
        if (old == null) {
            throw new BizException("用户不存在");
        }
        if (isAdminUser(id) && !cur.isAdmin()) {
            throw new BizException("无权重置超级管理员密码");
        }
        String raw = StringUtils.hasText(newPassword) ? newPassword : DEFAULT_PASSWORD;
        if (raw.length() < 6 || raw.length() > 32) {
            throw new BizException("密码长度需在 6~32 位之间");
        }
        userMapper.updatePassword(id, encoder.encode(raw));
    }

    private boolean isAdminUser(Long userId) {
        return roleMapper.listByUserId(userId).stream().anyMatch(r -> "ADMIN".equals(r.getCode()));
    }

    private void saveRoles(Long userId, List<Long> roleIds) {
        userMapper.deleteUserRoles(userId);
        if (roleIds == null) {
            return;
        }
        for (Long rid : roleIds) {
            if (rid != null) {
                userMapper.insertUserRole(userId, rid);
            }
        }
    }

    /** 非管理员只能把用户放到自己可见的组织范围内 */
    private void checkOrgScope(LoginUser cur, Long orgId) {
        if (cur.isAdmin() || "ALL".equals(cur.getDataScope())) {
            return;
        }
        if (orgId == null) {
            throw new BizException("请选择所属组织");
        }
        Set<Long> visible = "ORG_AND_CHILD".equals(cur.getDataScope()) && cur.getOrgId() != null
                ? orgService.subtreeIds(cur.getOrgId())
                : (cur.getOrgId() == null ? Set.of() : Set.of(cur.getOrgId()));
        if (!visible.contains(orgId)) {
            throw new BizException("只能管理自己组织范围内的用户");
        }
    }

    /** 非管理员不能分配 ADMIN 角色 */
    private void checkRoleAssignable(LoginUser cur, List<Long> roleIds) {
        if (cur.isAdmin() || roleIds == null) {
            return;
        }
        for (Long rid : roleIds) {
            SysRole r = roleMapper.get(rid);
            if (r != null && "ADMIN".equals(r.getCode())) {
                throw new BizException("只有超级管理员可以分配超级管理员角色");
            }
        }
    }
}
