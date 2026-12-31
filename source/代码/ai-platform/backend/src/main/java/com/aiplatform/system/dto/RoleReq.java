package com.aiplatform.system.dto;

import lombok.Data;

import java.util.List;

@Data
public class RoleReq {
    private String code;
    private String name;
    private String description;
    private String dataScope;
    private Integer status;
    private List<Long> permissionIds;
}
