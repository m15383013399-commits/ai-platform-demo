package com.aiplatform.system.entity;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class SysRole {
    private Long id;
    private String code;
    private String name;
    private String description;
    /** ALL / ORG_AND_CHILD / ORG / SELF */
    private String dataScope;
    private Integer status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    /** 非表字段：角色拥有的权限点 id */
    private List<Long> permissionIds;
    /** 非表字段：已分配该角色的用户数 */
    private Integer userCount;
}
