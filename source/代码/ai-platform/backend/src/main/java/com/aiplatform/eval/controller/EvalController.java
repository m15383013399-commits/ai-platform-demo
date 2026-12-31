package com.aiplatform.eval.controller;

import com.aiplatform.auth.RequirePerm;
import com.aiplatform.common.ApiResponse;
import com.aiplatform.eval.dto.AnnotateReq;
import com.aiplatform.eval.dto.ChunkBriefVO;
import com.aiplatform.eval.dto.DatasetReq;
import com.aiplatform.eval.entity.*;
import com.aiplatform.eval.service.EvalService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** M5 效果评测：评测集 / 用例 / 批量运行 / 指标结果 */
@RestController
@RequestMapping("/api/eval")
@RequiredArgsConstructor
@RequirePerm("eval:view")
public class EvalController {

    private final EvalService service;

    @GetMapping("/datasets")
    public ApiResponse<List<EvalDataset>> datasets() {
        return ApiResponse.ok(service.listDatasets());
    }

    @GetMapping("/options")
    public ApiResponse<Map<String, Object>> options() {
        return ApiResponse.ok(service.options());
    }

    @RequirePerm("eval:edit")
    @PostMapping("/datasets")
    public ApiResponse<EvalDataset> create(@RequestBody DatasetReq req) {
        return ApiResponse.ok(service.create(req));
    }

    @RequirePerm("eval:edit")
    @PutMapping("/datasets/{id}")
    public ApiResponse<EvalDataset> update(@PathVariable Long id, @RequestBody DatasetReq req) {
        return ApiResponse.ok(service.update(id, req));
    }

    @RequirePerm("eval:edit")
    @DeleteMapping("/datasets/{id}")
    public ApiResponse<Void> deleteDataset(@PathVariable Long id) {
        service.deleteDataset(id);
        return ApiResponse.ok();
    }

    @GetMapping("/datasets/{id}/cases")
    public ApiResponse<List<EvalCase>> cases(@PathVariable Long id) {
        return ApiResponse.ok(service.listCases(id));
    }

    /** 期望切片解析：ids=169,171 → 文档名 / 序号 / 内容（不存在或已失效的 ID 不返回） */
    @GetMapping("/chunks/resolve")
    public ApiResponse<List<ChunkBriefVO>> resolveChunks(@RequestParam(required = false) String ids) {
        return ApiResponse.ok(service.resolveChunks(ids));
    }

    /** 知识库切片候选（选择期望切片用，keyword 可按文档名 / 章节 / 内容搜索） */
    @GetMapping("/chunks")
    public ApiResponse<List<ChunkBriefVO>> chunks(@RequestParam(required = false) Long kbId,
                                                  @RequestParam(required = false) String keyword) {
        return ApiResponse.ok(service.listChunks(kbId, keyword));
    }

    /** 启动评测（异步执行，返回 RUNNING 记录；用 /runs/{id} 轮询结果） */
    @RequirePerm("eval:edit")
    @PostMapping("/datasets/{id}/run")
    public ApiResponse<EvalRun> run(@PathVariable Long id) {
        return ApiResponse.ok(service.startRun(id));
    }

    @GetMapping("/runs")
    public ApiResponse<List<EvalRun>> runs() {
        return ApiResponse.ok(service.listRuns());
    }

    @GetMapping("/runs/{id}")
    public ApiResponse<EvalRun> runDetail(@PathVariable Long id) {
        return ApiResponse.ok(service.runDetail(id));
    }

    @RequirePerm("eval:edit")
    @DeleteMapping("/runs/{id}")
    public ApiResponse<Void> deleteRun(@PathVariable Long id) {
        service.deleteRun(id);
        return ApiResponse.ok();
    }

    /** 人工标注单条评测结果 */
    @RequirePerm("eval:edit")
    @PutMapping("/results/{id}/annotate")
    public ApiResponse<EvalResult> annotate(@PathVariable Long id, @RequestBody AnnotateReq req) {
        return ApiResponse.ok(service.annotate(id, req.getHumanScore(), req.getHumanComment()));
    }
}
