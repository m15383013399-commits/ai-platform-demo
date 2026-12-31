package com.aiplatform.system.dto;

import lombok.Data;

/** 刷新 / 退出登录入参：携带 refreshToken 以便轮换或吊销 */
@Data
public class RefreshReq {
    private String refreshToken;
}
