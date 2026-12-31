package com.aiplatform.tool.controller;

import com.aiplatform.auth.RequirePerm;
import com.aiplatform.common.ApiResponse;
import com.aiplatform.tool.dto.ToolCallFact;
import com.aiplatform.tool.dto.ToolCallLogVO;
import com.aiplatform.tool.dto.ToolReq;
import com.aiplatform.tool.dto.ToolTestReq;
import com.aiplatform.tool.dto.ToolVO;
import com.aiplatform.tool.service.ToolService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * M3 工具管理：工具配置 + 页面测试调用 + 调用日志。
 * 读接口 tool:view；写接口与测试调用 tool:edit。
 */
@RestController
@RequestMapping("/api/tools")
@RequiredArgsConstructor
@RequirePerm("tool:view")
public class ToolController {

    private final ToolService toolService;

    @GetMapping
    public ApiResponse<List<ToolVO>> list() {
        return ApiResponse.ok(toolService.list());
    }

    @RequirePerm("tool:edit")
    @PostMapping
    public ApiResponse<ToolVO> create(@RequestBody ToolReq req) {
        return ApiResponse.ok(toolService.create(req));
    }

    @RequirePerm("tool:edit")
    @PutMapping("/{id}")
    public ApiResponse<ToolVO> update(@PathVariable Long id, @RequestBody ToolReq req) {
        return ApiResponse.ok(toolService.update(id, req));
    }

    @RequirePerm("tool:edit")
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        toolService.delete(id);
        return ApiResponse.ok();
    }

    /** 页面测试调用：按工具参数定义传 args，结果同时写入调用日志 */
    @RequirePerm("tool:edit")
    @PostMapping("/{id}/test")
    public ApiResponse<ToolCallFact> test(@PathVariable Long id, @RequestBody(required = false) ToolTestReq req) {
        return ApiResponse.ok(toolService.test(id, req));
    }

    @GetMapping("/logs")
    public ApiResponse<List<ToolCallLogVO>> logs(@RequestParam(required = false) Long toolId,
                                                @RequestParam(required = false) Integer limit) {
        return ApiResponse.ok(toolService.listLogs(toolId, limit));
    }
}
