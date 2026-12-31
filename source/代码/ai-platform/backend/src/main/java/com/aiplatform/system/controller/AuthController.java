package com.aiplatform.system.controller;

import com.aiplatform.common.ApiResponse;
import com.aiplatform.system.dto.LoginReq;
import com.aiplatform.system.dto.LoginVO;
import com.aiplatform.system.dto.PasswordReq;
import com.aiplatform.system.dto.RefreshReq;
import com.aiplatform.system.dto.UserInfoVO;
import com.aiplatform.system.service.AuthService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/login")
    public ApiResponse<LoginVO> login(@RequestBody LoginReq req) {
        return ApiResponse.ok(authService.login(req));
    }

    /** 刷新访问令牌（免鉴权接口，校验请求体里的 refreshToken；旧 refreshToken 轮换失效） */
    @PostMapping("/refresh")
    public ApiResponse<LoginVO> refresh(@RequestBody(required = false) RefreshReq req) {
        return ApiResponse.ok(authService.refresh(req == null ? null : req.getRefreshToken()));
    }

    @PostMapping("/logout")
    public ApiResponse<Void> logout(@RequestBody(required = false) RefreshReq req) {
        authService.logout(req == null ? null : req.getRefreshToken());
        return ApiResponse.ok();
    }

    @GetMapping("/me")
    public ApiResponse<UserInfoVO> me() {
        return ApiResponse.ok(authService.me());
    }

    @PutMapping("/password")
    public ApiResponse<Void> changePassword(@RequestBody PasswordReq req) {
        authService.changePassword(req);
        return ApiResponse.ok();
    }
}
