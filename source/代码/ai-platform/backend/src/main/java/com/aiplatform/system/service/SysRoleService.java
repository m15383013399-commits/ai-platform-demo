package com.aiplatform.system.service;

import com.aiplatform.common.BizException;
import com.aiplatform.system.entity.SysRole;
import com.aiplatform.system.mapper.SysRoleMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;

@Service
@RequiredArgsConstructor
public class SysRoleService {

    private static final List<String> SCOPES = List.of("ALL", "ORG_AND_CHILD", "ORG", "SELF");

    private final SysRoleMapper roleMapper;

    public List<SysRole> list() {
        List<SysRole> roles = roleMapper.listAll();
        for (SysRole r : roles) {
            r.setPermissionIds(roleMapper.listPermissionIds(r.getId()));
            r.setUserCount(roleMapper.countUsers(r.getId()));
        }
        return roles;
    }

    public SysRole create(SysRole r) {
        validate(r);
        if (roleMapper.getByCode(r.getCode()) != null) {
            throw new BizException("角色编码已存在");
        }
        if (r.getStatus() == null) {
            r.setStatus(1);
        }
        if (r.getDataScope() == null) {
            r.setDataScope("ORG_AND_CHILD");
        }
        roleMapper.insert(r);
        savePermissions(r.getId(), r.getPermissionIds());
        r.setPermissionIds(roleMapper.listPermissionIds(r.getId()));
        r.setUserCount(0);
        return r;
    }

    public void update(Long id, SysRole r) {
        SysRole old = roleMapper.get(id);
        if (old == null) {
            throw new BizException("角色不存在");
        }
        if ("ADMIN".equals(old.getCode())) {
            throw new BizException("超级管理员角色不可修改");
        }
        validate(r);
        SysRole same = roleMapper.getByCode(r.getCode());
        if (same != null && !same.getId().equals(id)) {
            throw new BizException("角色编码已存在");
        }
        r.setId(id);
        if (r.getStatus() == null) {
            r.setStatus(old.getStatus());
        }
        roleMapper.update(r);
        savePermissions(id, r.getPermissionIds());
    }

    public void delete(Long id) {
        SysRole old = roleMapper.get(id);
        if (old == null) {
            throw new BizException("角色不存在");
        }
        if ("ADMIN".equals(old.getCode())) {
            throw new BizException("超级管理员角色不可删除");
        }
        if (roleMapper.countUsers(id) > 0) {
            throw new BizException("该角色已分配给用户，请先解除分配");
        }
        roleMapper.deleteRolePerms(id);
        roleMapper.delete(id);
    }

    public void savePermissions(Long roleId, List<Long> permissionIds) {
        roleMapper.deleteRolePerms(roleId);
        if (permissionIds == null) {
            return;
        }
        for (Long pid : permissionIds) {
            if (pid != null) {
                roleMapper.insertRolePerm(roleId, pid);
            }
        }
    }

    private void validate(SysRole r) {
        if (!StringUtils.hasText(r.getCode()) || !StringUtils.hasText(r.getName())) {
            throw new BizException("角色编码和名称不能为空");
        }
        if (r.getDataScope() != null && !SCOPES.contains(r.getDataScope())) {
            throw new BizException("数据范围只能是 ALL / ORG_AND_CHILD / ORG / SELF");
        }
    }
}
