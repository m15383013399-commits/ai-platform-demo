package com.aiplatform.system.controller;

import com.aiplatform.auth.RequirePerm;
import com.aiplatform.common.ApiResponse;
import com.aiplatform.system.dto.RoleReq;
import com.aiplatform.system.entity.SysRole;
import com.aiplatform.system.service.SysRoleService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/system/roles")
@RequiredArgsConstructor
@RequirePerm("system:role")
public class SysRoleController {

    private final SysRoleService roleService;

    @GetMapping
    public ApiResponse<List<SysRole>> list() {
        return ApiResponse.ok(roleService.list());
    }

    @PostMapping
    public ApiResponse<SysRole> create(@RequestBody RoleReq req) {
        return ApiResponse.ok(roleService.create(toRole(req)));
    }

    @PutMapping("/{id}")
    public ApiResponse<Void> update(@PathVariable Long id, @RequestBody RoleReq req) {
        roleService.update(id, toRole(req));
        return ApiResponse.ok();
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        roleService.delete(id);
        return ApiResponse.ok();
    }

    private SysRole toRole(RoleReq req) {
        SysRole r = new SysRole();
        r.setCode(req.getCode());
        r.setName(req.getName());
        r.setDescription(req.getDescription());
        r.setDataScope(req.getDataScope());
        r.setStatus(req.getStatus());
        r.setPermissionIds(req.getPermissionIds());
        return r;
    }
}
