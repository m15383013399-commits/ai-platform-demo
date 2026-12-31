package com.aiplatform.knowledge.controller;

import com.aiplatform.ai.service.AiModelService;
import com.aiplatform.auth.LoginUser;
import com.aiplatform.auth.RequirePerm;
import com.aiplatform.auth.UserContext;
import com.aiplatform.common.ApiResponse;
import com.aiplatform.common.BizException;
import com.aiplatform.common.SseEvents;
import com.aiplatform.knowledge.dto.BaseReq;
import com.aiplatform.knowledge.dto.QaReq;
import com.aiplatform.knowledge.dto.QaVO;
import com.aiplatform.knowledge.dto.SearchReq;
import com.aiplatform.knowledge.dto.SearchResultVO;
import com.aiplatform.knowledge.entity.KbBase;
import com.aiplatform.knowledge.entity.KbChunk;
import com.aiplatform.knowledge.entity.KbDocument;
import com.aiplatform.knowledge.service.KbService;
import com.aiplatform.knowledge.service.RagQaService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/knowledge")
@RequiredArgsConstructor
@RequirePerm("knowledge:view")
public class KnowledgeController {

    private final KbService kbService;
    private final RagQaService ragQaService;
    private final AiModelService aiModelService;
    private final ThreadPoolTaskExecutor streamExecutor;
    private final ObjectMapper om;

    // ---------- 知识库 ----------

    @GetMapping("/bases")
    public ApiResponse<List<KbBase>> listBases() {
        return ApiResponse.ok(kbService.listBases());
    }

    @RequirePerm("knowledge:edit")
    @PostMapping("/bases")
    public ApiResponse<KbBase> createBase(@RequestBody BaseReq req) {
        return ApiResponse.ok(kbService.createBase(req));
    }

    @RequirePerm("knowledge:edit")
    @PutMapping("/bases/{id}")
    public ApiResponse<Void> updateBase(@PathVariable Long id, @RequestBody BaseReq req) {
        kbService.updateBase(id, req);
        return ApiResponse.ok();
    }

    @RequirePerm("knowledge:edit")
    @DeleteMapping("/bases/{id}")
    public ApiResponse<Void> deleteBase(@PathVariable Long id) {
        kbService.deleteBase(id);
        return ApiResponse.ok();
    }

    // ---------- 文档 ----------

    @GetMapping("/bases/{kbId}/documents")
    public ApiResponse<List<KbDocument>> listDocuments(@PathVariable Long kbId) {
        return ApiResponse.ok(kbService.listDocuments(kbId));
    }

    @RequirePerm("knowledge:edit")
    @PostMapping("/bases/{kbId}/documents")
    public ApiResponse<KbDocument> upload(@PathVariable Long kbId, @RequestParam("file") MultipartFile file) {
        return ApiResponse.ok(kbService.upload(kbId, file));
    }

    @RequirePerm("knowledge:edit")
    @DeleteMapping("/documents/{docId}")
    public ApiResponse<Void> deleteDocument(@PathVariable Long docId) {
        kbService.deleteDocument(docId);
        return ApiResponse.ok();
    }

    @GetMapping("/documents/{docId}/chunks")
    public ApiResponse<List<KbChunk>> listChunks(@PathVariable Long docId) {
        return ApiResponse.ok(kbService.listChunks(docId));
    }

    /** 下载源文件（MinIO 原始字节，后台鉴权 + 数据范围校验后流回浏览器） */
    @GetMapping("/documents/{docId}/download")
    public ResponseEntity<byte[]> download(@PathVariable Long docId) {
        KbService.SourceFile sf = kbService.downloadSource(docId);
        ContentDisposition cd = ContentDisposition.attachment()
                .filename(sf.doc().getName(), java.nio.charset.StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .contentLength(sf.bytes().length)
                .header(HttpHeaders.CONTENT_DISPOSITION, cd.toString())
                .body(sf.bytes());
    }

    // ---------- 检索 ----------

    /** 混合检索：BM25 + 向量（向量不可用时自动回退 BM25，vectorNote 给出原因） */
    @PostMapping("/search")
    public ApiResponse<Map<String, Object>> search(@RequestBody SearchReq req) {
        SearchResultVO result = kbService.searchDetailed(req);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("mode", result.getMode());
        data.put("vectorModel", result.getVectorModel());
        data.put("vectorNote", result.getVectorNote());
        data.put("rerank", result.getRerank());
        data.put("rerankModel", result.getRerankModel());
        data.put("rerankNote", result.getRerankNote());
        data.put("rewrite", result.getRewrite());
        data.put("rewriteModel", result.getRewriteModel());
        data.put("rewriteNote", result.getRewriteNote());
        data.put("rewrittenQueries", result.getRewrittenQueries());
        data.put("debug", result.getDebug());
        data.put("hits", result.getHits());
        return ApiResponse.ok(data);
    }

    /** 检索调试面板默认值：全局权重 / 候选上限 / 各阶段开关状态 */
    @GetMapping("/search/config")
    public ApiResponse<Map<String, Object>> searchConfig() {
        return ApiResponse.ok(kbService.searchConfig());
    }

    /** 为知识库全部切片重建向量（切换 embedding 模型或补齐历史数据时使用） */
    @RequirePerm("knowledge:edit")
    @PostMapping("/bases/{kbId}/vectors/rebuild")
    public ApiResponse<Map<String, Object>> rebuildVectors(@PathVariable Long kbId) {
        return ApiResponse.ok(kbService.reindexVectors(kbId));
    }

    /** 向量索引状态（启用 / 模型 / 待补齐切片数） */
    @GetMapping("/vectors/status")
    public ApiResponse<Map<String, Object>> vectorStatus() {
        return ApiResponse.ok(kbService.vectorStatus());
    }

    // ---------- RAG 问答（混合召回 + 对话模型生成，模型可在「系统管理 → 模型配置」配，问答时可选） ----------

    /** RAG 问答可选模型：只返回启用且有 Key 的配置基本信息（不暴露 Key），供 knowledge:view 用户选择 */
    @GetMapping("/qa-models")
    public ApiResponse<List<Map<String, Object>>> qaModels() {
        return ApiResponse.ok(aiModelService.qaModelOptions());
    }

    @PostMapping("/qa")
    public ApiResponse<QaVO> qa(@RequestBody QaReq req) {
        return ApiResponse.ok(ragQaService.qa(req));
    }

    /**
     * 流式 RAG 问答（SSE）：事件 refs（引用片段 + 检索模式 + 模型）→ delta（文本增量，可多次）→ done（完整 QaVO，含引用校验）；
     * 出错时发送 error（{msg}）。
     */
    @PostMapping(value = "/qa/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter qaStream(@RequestBody QaReq req) {
        LoginUser cur = UserContext.require();
        SseEmitter emitter = new SseEmitter(180_000L);
        streamExecutor.execute(() -> {
            UserContext.set(cur);
            try {
                RagQaService.QaSink sink = new RagQaService.QaSink() {
                    @Override
                    public void refs(QaVO meta) {
                        Map<String, Object> data = new LinkedHashMap<>();
                        data.put("references", meta.getReferences() == null ? List.of() : meta.getReferences());
                        data.put("searchMode", meta.getSearchMode());
                        data.put("vectorModel", meta.getVectorModel());
                        data.put("vectorNote", meta.getVectorNote());
                        data.put("rerank", meta.getRerank());
                        data.put("rerankModel", meta.getRerankModel());
                        data.put("rerankNote", meta.getRerankNote());
                        data.put("rewrite", meta.getRewrite());
                        data.put("rewriteModel", meta.getRewriteModel());
                        data.put("rewriteNote", meta.getRewriteNote());
                        data.put("rewrittenQueries", meta.getRewrittenQueries());
                        data.put("model", meta.getModel());
                        data.put("modelName", meta.getModelName());
                        SseEvents.send(emitter, om, "refs", data);
                    }

                    @Override
                    public void delta(String text) {
                        SseEvents.send(emitter, om, "delta", Map.of("content", text == null ? "" : text));
                    }
                };
                QaVO vo = ragQaService.qaStream(req, sink);
                if (SseEvents.send(emitter, om, "done", vo)) {
                    emitter.complete();
                }
            } catch (BizException e) {
                SseEvents.fail(emitter, om, e.getMessage());
            } catch (Exception e) {
                log.error("qa stream failed", e);
                SseEvents.fail(emitter, om, "服务器异常：" + e.getMessage());
            } finally {
                UserContext.clear();
            }
        });
        return emitter;
    }
}
