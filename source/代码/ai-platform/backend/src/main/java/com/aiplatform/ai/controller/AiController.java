package com.aiplatform.ai.controller;

import com.aiplatform.ai.dto.AiModelReq;
import com.aiplatform.ai.dto.AiModelVO;
import com.aiplatform.ai.service.AiModelService;
import com.aiplatform.auth.RequirePerm;
import com.aiplatform.common.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** 模型配置（系统管理 → 模型配置），仅授权 system:ai 的角色可用 */
@RestController
@RequestMapping("/api/ai")
@RequiredArgsConstructor
@RequirePerm("system:ai")
public class AiController {

    private final AiModelService service;

    @GetMapping("/models")
    public ApiResponse<List<AiModelVO>> list() {
        return ApiResponse.ok(service.list());
    }

    @PostMapping("/models")
    public ApiResponse<AiModelVO> create(@RequestBody AiModelReq req) {
        return ApiResponse.ok(service.create(req));
    }

    @PutMapping("/models/{id}")
    public ApiResponse<AiModelVO> update(@PathVariable Long id, @RequestBody AiModelReq req) {
        return ApiResponse.ok(service.update(id, req));
    }

    @DeleteMapping("/models/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResponse.ok();
    }

    @PostMapping("/models/{id}/default")
    public ApiResponse<Void> setDefault(@PathVariable Long id) {
        service.setDefault(id);
        return ApiResponse.ok();
    }

    /** 测试连接：可用未保存的表单参数，编辑已有配置时 apiKey 留空沿用库里的 key */
    @PostMapping("/models/test")
    public ApiResponse<Map<String, Object>> test(@RequestBody AiModelReq req) {
        return ApiResponse.ok(service.test(req));
    }
}
