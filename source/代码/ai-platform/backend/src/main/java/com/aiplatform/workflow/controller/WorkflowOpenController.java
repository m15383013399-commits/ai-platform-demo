package com.aiplatform.workflow.controller;

import com.aiplatform.common.ApiResponse;
import com.aiplatform.workflow.dto.WorkflowRunReq;
import com.aiplatform.workflow.dto.WorkflowRunVO;
import com.aiplatform.workflow.service.WorkflowService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 工作流开放 API（给第三方系统调用）：
 * POST /api/open/workflows/{code}/run，请求头 X-API-Key: 工作流密钥，body 同页面试运行 {question, inputs}。
 * 不走登录拦截器（WebConfig 放行 /api/open/**），只校验工作流编码 + 已发布状态 + API Key。
 */
@RestController
@RequestMapping("/api/open/workflows")
@RequiredArgsConstructor
public class WorkflowOpenController {

    private final WorkflowService service;

    @PostMapping("/{code}/run")
    public ApiResponse<WorkflowRunVO> run(@PathVariable String code,
                                          @RequestHeader(value = "X-API-Key", required = false) String apiKey,
                                          @RequestBody(required = false) WorkflowRunReq req) {
        return ApiResponse.ok(service.runOpen(code, apiKey, req));
    }
}
