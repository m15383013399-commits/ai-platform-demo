package com.aiplatform.auth;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.Set;

/** 当前登录用户的权限上下文 */
@Data
@AllArgsConstructor
public class LoginUser {
    private Long userId;
    private String username;
    private String realName;
    private Long orgId;
    /** 是否超级管理员（拥有 ADMIN 角色） */
    private boolean admin;
    private Set<String> perms;
    /** 生效的数据范围：ALL / ORG_AND_CHILD / ORG / SELF */
    private String dataScope;
    /** JWT id，用于退出登录时加入黑名单 */
    private String jti;

    public boolean hasPerm(String code) {
        return admin || perms.contains(code);
    }
}
