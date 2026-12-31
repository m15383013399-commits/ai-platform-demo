package com.aiplatform.system.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class LoginVO {
    private String token;
    /** 刷新令牌：access token 过期后用于 /api/auth/refresh 静默换新（仅存前端 localStorage，不随普通接口发送） */
    private String refreshToken;
    private UserInfoVO user;
}
