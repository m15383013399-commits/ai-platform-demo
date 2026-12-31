package com.aiplatform.ontology.controller;

import com.aiplatform.auth.RequirePerm;
import com.aiplatform.common.ApiResponse;
import com.aiplatform.ontology.dto.*;
import com.aiplatform.ontology.service.ReviewRuleService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 审查指标规则：按对象属性阈值自动判定异常。
 * 权限沿用 ontology:view（读）/ ontology:edit（写、执行检测）。
 */
@RestController
@RequestMapping("/api/ontology/review-rules")
@RequiredArgsConstructor
@RequirePerm("ontology:view")
public class ReviewRuleController {

    private final ReviewRuleService service;

    @GetMapping
    public ApiResponse<List<ReviewRuleVO>> list(@RequestParam Long domainId) {
        return ApiResponse.ok(service.list(domainId));
    }

    @GetMapping("/fields")
    public ApiResponse<List<RuleFieldVO>> fields(@RequestParam Long domainId, @RequestParam Long objectTypeId) {
        return ApiResponse.ok(service.fields(domainId, objectTypeId));
    }

    @RequirePerm("ontology:edit")
    @PostMapping
    public ApiResponse<ReviewRuleVO> create(@RequestBody ReviewRuleReq req) {
        return ApiResponse.ok(service.create(req));
    }

    @RequirePerm("ontology:edit")
    @PutMapping("/{id}")
    public ApiResponse<ReviewRuleVO> update(@PathVariable Long id, @RequestBody ReviewRuleReq req) {
        return ApiResponse.ok(service.update(id, req));
    }

    @RequirePerm("ontology:edit")
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResponse.ok();
    }

    @RequirePerm("ontology:edit")
    @PostMapping("/{id}/run")
    public ApiResponse<RuleRunSummaryVO> runRule(@PathVariable Long id) {
        return ApiResponse.ok(service.runRule(id));
    }

    @RequirePerm("ontology:edit")
    @PostMapping("/run")
    public ApiResponse<RuleRunSummaryVO> runDomain(@RequestParam Long domainId) {
        return ApiResponse.ok(service.runDomain(domainId));
    }
}
