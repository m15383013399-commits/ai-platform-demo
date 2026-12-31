package com.aiplatform.prompt.controller;

import com.aiplatform.auth.RequirePerm;
import com.aiplatform.common.ApiResponse;
import com.aiplatform.common.BizException;
import com.aiplatform.prompt.dto.*;
import com.aiplatform.prompt.service.PromptService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * P4 提示词管理与 Skill 打包：模板 CRUD / 版本历史 / 回滚 / 渲染 / Skill 导出与导入。
 * 读接口 prompt:view；写接口（含导入）prompt:edit。
 */
@RestController
@RequestMapping("/api/prompts")
@RequiredArgsConstructor
@RequirePerm("prompt:view")
public class PromptController {

    private final PromptService service;

    @GetMapping
    public ApiResponse<List<PromptVO>> list(@RequestParam(required = false) String keyword,
                                            @RequestParam(required = false) String scene,
                                            @RequestParam(required = false) Integer status) {
        return ApiResponse.ok(service.list(keyword, scene, status));
    }

    @GetMapping("/{id}")
    public ApiResponse<PromptVO> get(@PathVariable Long id) {
        return ApiResponse.ok(service.get(id));
    }

    @RequirePerm("prompt:edit")
    @PostMapping
    public ApiResponse<PromptVO> create(@RequestBody PromptReq req) {
        return ApiResponse.ok(service.create(req));
    }

    @RequirePerm("prompt:edit")
    @PutMapping("/{id}")
    public ApiResponse<PromptVO> update(@PathVariable Long id, @RequestBody PromptReq req) {
        return ApiResponse.ok(service.update(id, req));
    }

    @RequirePerm("prompt:edit")
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResponse.ok();
    }

    @GetMapping("/{id}/versions")
    public ApiResponse<List<PromptVersionVO>> versions(@PathVariable Long id) {
        return ApiResponse.ok(service.versions(id));
    }

    @RequirePerm("prompt:edit")
    @PostMapping("/{id}/versions/{version}/rollback")
    public ApiResponse<PromptVO> rollback(@PathVariable Long id, @PathVariable Integer version) {
        return ApiResponse.ok(service.rollback(id, version));
    }

    /** 渲染预览：可直接传 content（编辑器预览），也可按模板 id + 可选 version 取内容 */
    @PostMapping("/render")
    public ApiResponse<PromptRenderVO> render(@RequestBody PromptRenderReq req) {
        return ApiResponse.ok(service.render(req));
    }

    /** 导出 Skill 包（.skill.zip：skill.json 清单 + SKILL.md 可读说明） */
    @GetMapping("/{id}/export")
    public ResponseEntity<byte[]> exportSkill(@PathVariable Long id) {
        PromptService.SkillFile file = service.exportSkill(id);
        ContentDisposition cd = ContentDisposition.attachment()
                .filename(file.filename(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .contentLength(file.bytes().length)
                .header(HttpHeaders.CONTENT_DISPOSITION, cd.toString())
                .body(file.bytes());
    }

    /** 导入 Skill 包：支持 .skill.zip / skill.json / SKILL.md；编码冲突自动追加 _2/_3 后缀 */
    @RequirePerm("prompt:edit")
    @PostMapping("/import")
    public ApiResponse<SkillImportVO> importSkill(@RequestParam("file") MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BizException("请选择要导入的 Skill 包");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new BizException("读取上传文件失败：" + e.getMessage());
        }
        return ApiResponse.ok(service.importSkill(bytes, file.getOriginalFilename()));
    }
}
