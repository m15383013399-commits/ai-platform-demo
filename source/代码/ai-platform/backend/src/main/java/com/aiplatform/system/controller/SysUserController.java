package com.aiplatform.system.controller;

import com.aiplatform.auth.RequirePerm;
import com.aiplatform.common.ApiResponse;
import com.aiplatform.system.dto.UserReq;
import com.aiplatform.system.entity.SysRole;
import com.aiplatform.system.entity.SysUser;
import com.aiplatform.system.service.SysUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/system/users")
@RequiredArgsConstructor
@RequirePerm("system:user")
public class SysUserController {

    private final SysUserService userService;

    /** 用户表单的角色下拉：仅需 system:user，不返回角色权限明细（角色管理仍走 /api/system/roles） */
    @GetMapping("/role-options")
    public ApiResponse<List<SysRole>> roleOptions() {
        return ApiResponse.ok(userService.roleOptions());
    }

    @GetMapping
    public ApiResponse<List<SysUser>> list(@RequestParam(required = false) String keyword,
                                           @RequestParam(required = false) Long orgId,
                                           @RequestParam(required = false) Integer status) {
        return ApiResponse.ok(userService.list(keyword, orgId, status));
    }

    @PostMapping
    public ApiResponse<SysUser> create(@RequestBody UserReq req) {
        return ApiResponse.ok(userService.create(req));
    }

    @PutMapping("/{id}")
    public ApiResponse<Void> update(@PathVariable Long id, @RequestBody UserReq req) {
        userService.update(id, req);
        return ApiResponse.ok();
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        userService.delete(id);
        return ApiResponse.ok();
    }

    @PutMapping("/{id}/password")
    public ApiResponse<Void> resetPassword(@PathVariable Long id, @RequestBody Map<String, String> body) {
        userService.resetPassword(id, body.get("password"));
        return ApiResponse.ok();
    }
}
