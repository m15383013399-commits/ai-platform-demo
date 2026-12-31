package com.aiplatform.system.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class SysUser {
    private Long id;
    private String username;
    /** 密码哈希只用于后端校验，序列化时忽略 */
    @JsonIgnore
    private String password;
    private String realName;
    private Long orgId;
    private String phone;
    private String email;
    private Integer status;
    private String remark;
    private LocalDateTime lastLoginAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    /** 非表字段：展示用 */
    private String orgName;
    private java.util.List<String> roleCodes;
    private java.util.List<String> roleNames;
}
