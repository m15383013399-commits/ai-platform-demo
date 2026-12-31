package com.aiplatform.system.controller;

import com.aiplatform.auth.RequirePerm;
import com.aiplatform.common.ApiResponse;
import com.aiplatform.system.entity.SysOrg;
import com.aiplatform.system.service.SysOrgService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/system/orgs")
@RequiredArgsConstructor
@RequirePerm("system:org")
public class SysOrgController {

    private final SysOrgService orgService;

    @GetMapping
    public ApiResponse<List<SysOrg>> tree() {
        return ApiResponse.ok(orgService.tree());
    }

    @PostMapping
    public ApiResponse<SysOrg> create(@RequestBody SysOrg org) {
        return ApiResponse.ok(orgService.create(org));
    }

    @PutMapping("/{id}")
    public ApiResponse<Void> update(@PathVariable Long id, @RequestBody SysOrg org) {
        orgService.update(id, org);
        return ApiResponse.ok();
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        orgService.delete(id);
        return ApiResponse.ok();
    }
}
