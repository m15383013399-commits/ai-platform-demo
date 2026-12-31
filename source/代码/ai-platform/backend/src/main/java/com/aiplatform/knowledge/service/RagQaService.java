package com.aiplatform.knowledge.service;

import com.aiplatform.ai.entity.AiModel;
import com.aiplatform.ai.service.AiClient;
import com.aiplatform.ai.service.AiModelService;
import com.aiplatform.common.BizException;
import com.aiplatform.knowledge.dto.QaReq;
import com.aiplatform.knowledge.dto.QaVO;
import com.aiplatform.knowledge.dto.SearchHitVO;
import com.aiplatform.knowledge.dto.SearchReq;
import com.aiplatform.knowledge.dto.SearchResultVO;
import com.aiplatform.knowledge.entity.KbBase;
import com.aiplatform.knowledge.mapper.KbBaseMapper;
import com.aiplatform.observe.context.TraceContext;
import com.aiplatform.observe.service.TraceService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;

/**
 * RAG 问答：混合检索（BM25 + 向量）召回 TopK 切片 → 拼上下文 → 调对话模型生成答案并标注引用编号。
 * 模型可用请求里的 modelId 指定（须启用且有 Key），缺省使用默认模型；支持 SSE 流式输出。
 * 检索范围与可见性复用 KbService（组织数据范围）。
 */
@Service
@RequiredArgsConstructor
public class RagQaService {

    private static final int DEFAULT_TOP_K = 4;
    private static final int MAX_TOP_K = 8;
    private static final int MAX_CHUNK_CHARS = 1500;
    private static final int MAX_QUERY_CHARS = 1000;

    /** 流式问答回调：先给引用与模型信息，再逐段给答案增量 */
    public interface QaSink {
        void refs(QaVO meta);

        void delta(String text);
    }

    /** 通用问答规则（不绑定具体业务领域；角色按知识库名称动态生成，兼容风险 / 合同等任意域） */
    private static final String QA_RULES = """
            请严格依据用户提供的「参考资料」回答问题：
            1. 只使用参考资料中的信息，不要编造资料之外的事实；资料没提到就明确说明「知识库中未找到相关内容」；
            2. 引用资料时在相应句末标注编号，如 [1]、[2]，编号必须与参考资料一一对应；
            3. 表格类资料请转换成清晰的要点或小表格说明；
            4. 输出纯文本：不要使用 Markdown 标题、加粗（**）、代码块等标记，分条用「1. 2.」或「- 」开头即可；
            5. 使用简体中文作答，结构清晰、简洁准确。
            """;

    private final KbService kbService;
    private final AiClient aiClient;
    private final AiModelService aiModelService;
    private final KbBaseMapper kbBaseMapper;
    private final TraceService traceService;

    public QaVO qa(QaReq req) {
        return qa(req, null);
    }

    public QaVO qaStream(QaReq req, QaSink sink) {
        return qa(req, sink);
    }

    public QaVO qa(QaReq req, QaSink sink) {
        TraceContext.Ctx ctx = TraceContext.begin(TraceContext.SCENE_QA,
                req == null ? null : req.getKbId(), null,
                req == null ? null : req.getQuery());
        try {
            QaVO vo = doQa(req, sink);
            if (vo != null) {
                vo.setTraceId(ctx.traceId);
                ctx.setAnswerPreview(vo.getAnswer());
            }
            return vo;
        } catch (Exception e) {
            ctx.markError(e.getMessage());
            throw e;
        } finally {
            traceService.finish(ctx);
        }
    }

    private QaVO doQa(QaReq req, QaSink sink) {
        if (req == null || req.getKbId() == null) {
            throw new BizException("请先选择知识库");
        }
        if (!StringUtils.hasText(req.getQuery())) {
            throw new BizException("请输入要提问的内容");
        }
        String query = req.getQuery().trim();
        if (query.length() > MAX_QUERY_CHARS) {
            throw new BizException("问题不能超过 " + MAX_QUERY_CHARS + " 字");
        }
        int topK = req.getTopK() == null ? DEFAULT_TOP_K : req.getTopK();
        if (topK < 1) {
            topK = DEFAULT_TOP_K;
        }
        topK = Math.min(topK, MAX_TOP_K);

        SearchReq sr = new SearchReq();
        sr.setKbId(req.getKbId());
        sr.setQuery(query);
        sr.setTopK(topK);
        // 回填追踪对象名称（知识库名），便于在运行追踪里区分是哪本库产生的问答
        KbBase kbBase = kbBaseMapper.get(req.getKbId());
        TraceContext.Ctx kbCtx = TraceContext.current();
        if (kbCtx != null && kbBase != null) {
            kbCtx.setRefName(kbBase.getName());
        }
        SearchResultVO result;
        try (TraceContext.Span sp = TraceContext.span("KB_SEARCH", "知识库检索")) {
            result = kbService.searchDetailed(sr);
            List<SearchHitVO> hs = result.getHits() == null ? List.of() : result.getHits();
            java.util.Map<String, Object> detail = new java.util.LinkedHashMap<>();
            detail.put("kbId", req.getKbId());
            detail.put("mode", result.getMode());
            detail.put("hits", hs.size());
            detail.put("topK", topK);
            detail.put("rerank", Boolean.TRUE.equals(result.getRerank()));
            detail.put("rewrite", Boolean.TRUE.equals(result.getRewrite()));
            detail.put("rewrittenQueries", result.getRewrittenQueries() == null ? List.of() : result.getRewrittenQueries());
            sp.detail(detail);
        }
        List<SearchHitVO> hits = result.getHits() == null ? List.of() : result.getHits();

        QaVO vo = new QaVO();
        vo.setSearchMode(result.getMode());
        vo.setVectorModel(result.getVectorModel());
        vo.setVectorNote(result.getVectorNote());
        vo.setRerank(result.getRerank());
        vo.setRerankModel(result.getRerankModel());
        vo.setRerankNote(result.getRerankNote());
        vo.setRewrite(result.getRewrite());
        vo.setRewriteModel(result.getRewriteModel());
        vo.setRewriteNote(result.getRewriteNote());
        vo.setRewrittenQueries(result.getRewrittenQueries());
        if (hits.isEmpty()) {
            vo.setAnswer("知识库中未检索到与「" + query + "」相关的内容，请换个问法或先上传相关文档。");
            vo.setModel("none");
            vo.setReferences(List.of());
            if (sink != null) {
                sink.refs(vo);
                sink.delta(vo.getAnswer());
            }
            return vo;
        }

        AiModel cfg = req.getModelId() != null
                ? aiModelService.requireUsable(req.getModelId())
                : aiModelService.requireDefault();
        String userPrompt = buildPrompt(hits, query);
        List<Map<String, String>> messages = AiClient.messages(buildSystemPrompt(req.getKbId()), userPrompt);
        if (sink != null) {
            vo.setModelName(cfg.getName());
            vo.setModel(cfg.getModel());
            vo.setReferences(hits);
            sink.refs(vo);
        }
        AiClient.ChatResult res;
        try (TraceContext.Span sp = TraceContext.span("LLM", "RAG 问答模型调用")) {
            res = sink != null
                    ? aiClient.chatStream(cfg, copyMessages(messages), null, null, null, null, sink::delta)
                    : aiClient.chat(cfg, messages, null, null);
            sp.detail(Map.of("model", res.model(), "promptTokens", res.promptTokens(),
                    "completionTokens", res.completionTokens()));
            TraceContext.Ctx tctx = TraceContext.current();
            if (tctx != null) {
                tctx.addTokens(res.promptTokens(), res.completionTokens());
            }
        }
        vo.setModelName(cfg.getName());
        vo.setReferences(hits);
        return fill(vo, res, hits);
    }

    private QaVO fill(QaVO vo, AiClient.ChatResult res, List<SearchHitVO> hits) {
        vo.setAnswer(res.content());
        vo.setModel(res.model());
        // 流式先给了模型名，非流式补上配置名
        if (!StringUtils.hasText(vo.getModelName())) {
            vo.setModelName(res.model());
        }
        vo.setPromptTokens(res.promptTokens());
        vo.setCompletionTokens(res.completionTokens());
        vo.setReferences(hits);
        vo.setCitationCheck(CitationChecker.check(res.content(), hits.size()));
        return vo;
    }

    private List<Map<String, Object>> copyMessages(List<Map<String, String>> messages) {
        List<Map<String, Object>> out = new java.util.ArrayList<>();
        for (Map<String, String> m : messages) {
            out.add(new java.util.LinkedHashMap<>(m));
        }
        return out;
    }

    private String buildSystemPrompt(Long kbId) {
        KbBase base = kbId == null ? null : kbBaseMapper.get(kbId);
        if (base != null && StringUtils.hasText(base.getName())) {
            return "你是企业知识库「" + base.getName() + "」的问答助手。" + QA_RULES;
        }
        return "你是企业知识库的问答助手。" + QA_RULES;
    }

    private String buildPrompt(List<SearchHitVO> hits, String query) {
        StringBuilder sb = new StringBuilder();
        sb.append("【参考资料】\n");
        for (int i = 0; i < hits.size(); i++) {
            SearchHitVO h = hits.get(i);
            String content = h.getContent() == null ? "" : h.getContent();
            if (content.length() > MAX_CHUNK_CHARS) {
                content = content.substring(0, MAX_CHUNK_CHARS) + "…（后文略）";
            }
            sb.append('[').append(i + 1).append("]");
            if (StringUtils.hasText(h.getDocName())) {
                sb.append("《").append(h.getDocName()).append("》");
            }
            if (StringUtils.hasText(h.getSection())) {
                sb.append(" · ").append(h.getSection());
            }
            sb.append("（第 ").append(h.getSeq() == null ? "?" : h.getSeq()).append(" 片");
            if ("TABLE".equals(h.getChunkType())) {
                sb.append("，表格");
            }
            sb.append("）\n");
            sb.append(content).append("\n\n");
        }
        sb.append("【问题】\n").append(query).append("\n");
        return sb.toString();
    }
}
