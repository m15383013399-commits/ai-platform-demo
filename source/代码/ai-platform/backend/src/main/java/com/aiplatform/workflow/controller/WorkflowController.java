package com.aiplatform.workflow.controller;

import com.aiplatform.auth.RequirePerm;
import com.aiplatform.common.ApiResponse;
import com.aiplatform.workflow.dto.ApprovalReq;
import com.aiplatform.workflow.dto.ApprovalVO;
import com.aiplatform.workflow.dto.WorkflowReq;
import com.aiplatform.workflow.dto.WorkflowRunReq;
import com.aiplatform.workflow.dto.WorkflowRunVO;
import com.aiplatform.workflow.dto.WorkflowVO;
import com.aiplatform.workflow.service.WorkflowApprovalService;
import com.aiplatform.workflow.service.WorkflowService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 工作流编排：配置管理 + 画布试运行 + 运行记录 + 发布 / API Key。
 * 权限：读 / 试运行 workflow:view；新建 / 编辑 / 删除 / 发布 workflow:edit。
 */
@RestController
@RequestMapping("/api/workflows")
@RequiredArgsConstructor
@RequirePerm("workflow:view")
public class WorkflowController {

    private final WorkflowService service;
    private final WorkflowApprovalService approvalService;

    @GetMapping
    public ApiResponse<List<WorkflowVO>> list() {
        return ApiResponse.ok(service.list());
    }

    /** 画布配置下拉：模型 / 知识库 / 本体域 / 工具（含参数定义） */
    @GetMapping("/options")
    public ApiResponse<Map<String, Object>> options() {
        return ApiResponse.ok(service.options());
    }

    @GetMapping("/{id}")
    public ApiResponse<WorkflowVO> detail(@PathVariable Long id) {
        return ApiResponse.ok(service.detail(id));
    }

    @RequirePerm("workflow:edit")
    @PostMapping
    public ApiResponse<WorkflowVO> create(@RequestBody WorkflowReq req) {
        return ApiResponse.ok(service.create(req));
    }

    @RequirePerm("workflow:edit")
    @PutMapping("/{id}")
    public ApiResponse<WorkflowVO> update(@PathVariable Long id, @RequestBody WorkflowReq req) {
        return ApiResponse.ok(service.update(id, req));
    }

    @RequirePerm("workflow:edit")
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResponse.ok();
    }

    /** 试运行（草稿 / 已发布均可，需输入问题） */
    @PostMapping("/{id}/run")
    public ApiResponse<WorkflowRunVO> run(@PathVariable Long id, @RequestBody WorkflowRunReq req) {
        return ApiResponse.ok(service.run(id, req));
    }

    @GetMapping("/{id}/runs")
    public ApiResponse<List<WorkflowRunVO>> runs(@PathVariable Long id,
                                                 @RequestParam(required = false) Integer limit) {
        return ApiResponse.ok(service.listRuns(id, limit));
    }

    @GetMapping("/runs/{runId}")
    public ApiResponse<WorkflowRunVO> runDetail(@PathVariable Long runId) {
        return ApiResponse.ok(service.getRun(runId));
    }

    /** 发布：校验 DAG 后置为已发布，生成开放 API Key（已有则保留） */
    @RequirePerm("workflow:edit")
    @PostMapping("/{id}/publish")
    public ApiResponse<WorkflowVO> publish(@PathVariable Long id) {
        return ApiResponse.ok(service.publish(id));
    }

    @RequirePerm("workflow:edit")
    @PostMapping("/{id}/unpublish")
    public ApiResponse<WorkflowVO> unpublish(@PathVariable Long id) {
        return ApiResponse.ok(service.unpublish(id));
    }

    @RequirePerm("workflow:edit")
    @PostMapping("/{id}/reset-key")
    public ApiResponse<WorkflowVO> resetKey(@PathVariable Long id) {
        return ApiResponse.ok(service.resetKey(id));
    }

    // ==================== 人工审批（HITL） ====================

    /** 我的审批待办（按当前用户角色过滤），status 缺省 PENDING */
    @GetMapping("/approvals/todo")
    public ApiResponse<List<ApprovalVO>> approvalTodo(@RequestParam(required = false) String status) {
        return ApiResponse.ok(approvalService.todo(status));
    }

    /** 全部审批记录（管理员视角） */
    @GetMapping("/approvals")
    public ApiResponse<List<ApprovalVO>> approvals(@RequestParam(required = false) String status) {
        return ApiResponse.ok(approvalService.listAll(status));
    }

    /** 审批通过 / 驳回 */
    @RequirePerm("workflow:approve")
    @PostMapping("/approvals/{id}/decide")
    public ApiResponse<WorkflowRunVO> decide(@PathVariable Long id, @RequestBody ApprovalReq req) {
        return ApiResponse.ok(approvalService.decide(id, req));
    }
}
