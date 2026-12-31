package com.aiplatform.system.dto;

import lombok.Data;

import java.util.List;

@Data
public class UserReq {
    private String username;
    private String password;
    private String realName;
    private Long orgId;
    private String phone;
    private String email;
    private Integer status;
    private String remark;
    private List<Long> roleIds;
}
