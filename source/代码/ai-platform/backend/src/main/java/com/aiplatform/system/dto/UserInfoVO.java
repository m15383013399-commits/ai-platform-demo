package com.aiplatform.system.dto;

import lombok.Data;

import java.util.List;
import java.util.Set;

@Data
public class UserInfoVO {
    private Long id;
    private String username;
    private String realName;
    private Long orgId;
    private String orgName;
    private List<String> roleCodes;
    private List<String> roleNames;
    private Set<String> permissions;
    private boolean admin;
    private String dataScope;
}
