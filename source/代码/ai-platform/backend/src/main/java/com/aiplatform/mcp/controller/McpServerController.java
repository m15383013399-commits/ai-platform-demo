package com.aiplatform.mcp.controller;

import com.aiplatform.auth.RequirePerm;
import com.aiplatform.common.ApiResponse;
import com.aiplatform.mcp.dto.McpServerReq;
import com.aiplatform.mcp.dto.McpServerVO;
import com.aiplatform.mcp.dto.McpSyncVO;
import com.aiplatform.mcp.dto.McpTestVO;
import com.aiplatform.mcp.service.McpServerService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * MCP 服务管理（P0 MCP 客户端）：服务配置 + 测试连接 + 同步工具。
 * 读接口 tool:view；新建 / 编辑 / 删除 / 测试 / 同步需 tool:mcp。
 */
@RestController
@RequestMapping("/api/mcp/servers")
@RequiredArgsConstructor
@RequirePerm("tool:view")
public class McpServerController {

    private final McpServerService service;

    @GetMapping
    public ApiResponse<List<McpServerVO>> list() {
        return ApiResponse.ok(service.list());
    }

    @RequirePerm("tool:mcp")
    @PostMapping
    public ApiResponse<McpServerVO> create(@RequestBody McpServerReq req) {
        return ApiResponse.ok(service.create(req));
    }

    @RequirePerm("tool:mcp")
    @PutMapping("/{id}")
    public ApiResponse<McpServerVO> update(@PathVariable Long id, @RequestBody McpServerReq req) {
        return ApiResponse.ok(service.update(id, req));
    }

    @RequirePerm("tool:mcp")
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResponse.ok();
    }

    /** 测试草稿配置（不落库）；带 id 时复用已保存的认证信息 */
    @RequirePerm("tool:mcp")
    @PostMapping("/test")
    public ApiResponse<McpTestVO> test(@RequestBody McpServerReq req) {
        return ApiResponse.ok(service.test(req));
    }

    @RequirePerm("tool:mcp")
    @PostMapping("/{id}/test")
    public ApiResponse<McpTestVO> testById(@PathVariable Long id) {
        return ApiResponse.ok(service.testById(id));
    }

    /** 同步工具：tools/list 写入 tool_def（type=MCP），再次同步为幂等更新 */
    @RequirePerm("tool:mcp")
    @PostMapping("/{id}/sync")
    public ApiResponse<McpSyncVO> sync(@PathVariable Long id) {
        return ApiResponse.ok(service.sync(id));
    }
}
