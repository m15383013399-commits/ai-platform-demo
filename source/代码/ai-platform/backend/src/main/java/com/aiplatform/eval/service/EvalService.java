package com.aiplatform.eval.service;

import com.aiplatform.agent.dto.ChatReq;
import com.aiplatform.agent.dto.ChatVO;
import com.aiplatform.agent.service.AgentChatService;
import com.aiplatform.auth.LoginUser;
import com.aiplatform.auth.UserContext;
import com.aiplatform.common.BizException;
import com.aiplatform.eval.dto.ChunkBriefVO;
import com.aiplatform.eval.dto.DatasetReq;
import com.aiplatform.eval.entity.*;
import com.aiplatform.eval.mapper.EvalMapper;
import com.aiplatform.knowledge.dto.QaReq;
import com.aiplatform.knowledge.dto.QaVO;
import com.aiplatform.knowledge.service.RagQaService;
import com.aiplatform.observe.context.TraceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/** 效果评测：评测集 CRUD + 批量运行 + 指标计算（关键词覆盖 / 引用有效率 / 召回@K / 延迟 / token） */
@Slf4j
@Service
@RequiredArgsConstructor
public class EvalService {

    public static final String SCENE_QA = "QA";
    public static final String SCENE_AGENT = "AGENT";
    private static final Set<String> SCENES = Set.of(SCENE_QA, SCENE_AGENT);
    private static final int MAX_CASES = 50;
    private static final int MAX_CHUNK_OPTIONS = 300;

    private final EvalMapper mapper;
    private final RagQaService ragQaService;
    private final AgentChatService agentChatService;
    private final com.aiplatform.knowledge.service.KbService kbService;
    private final com.aiplatform.agent.service.AgentService agentService;
    private final ThreadPoolTaskExecutor streamExecutor;
    private final JudgeService judgeService;

    // ---------------- 评测集 ----------------

    public List<EvalDataset> listDatasets() {
        return mapper.listDatasets();
    }

    public EvalDataset getDataset(Long id) {
        EvalDataset d = mapper.getDataset(id);
        if (d == null) {
            throw new BizException("评测集不存在");
        }
        return d;
    }

    @Transactional
    public EvalDataset create(DatasetReq req) {
        validateDataset(req);
        LoginUser cur = UserContext.require();
        EvalDataset d = new EvalDataset();
        apply(d, req);
        d.setStatus(req.getStatus() == null ? 1 : req.getStatus());
        d.setCreatedBy(cur.getUserId());
        mapper.insertDataset(d);
        replaceCases(d.getId(), req.getCases());
        return mapper.getDataset(d.getId());
    }

    @Transactional
    public EvalDataset update(Long id, DatasetReq req) {
        getDataset(id);
        validateDataset(req);
        EvalDataset d = new EvalDataset();
        d.setId(id);
        apply(d, req);
        d.setStatus(req.getStatus() == null ? 1 : req.getStatus());
        mapper.updateDataset(d);
        if (req.getCases() != null) {
            replaceCases(id, req.getCases());
        }
        return mapper.getDataset(id);
    }

    public List<EvalCase> listCases(Long datasetId) {
        getDataset(datasetId);
        return mapper.listCases(datasetId);
    }

    /** 解析期望切片 ID：返回文档名 / 序号 / 内容，供前端把裸 ID 显示成可读切片；已不存在的 ID 不返回 */
    public List<ChunkBriefVO> resolveChunks(String ids) {
        List<Long> idList = parseChunkIds(ids);
        if (idList.isEmpty()) {
            return List.of();
        }
        return mapper.listChunkBriefsByIds(idList);
    }

    /** 知识库切片候选列表（选择期望切片用） */
    public List<ChunkBriefVO> listChunks(Long kbId, String keyword) {
        if (kbId == null) {
            throw new BizException("缺少知识库 ID");
        }
        String kw = keyword == null ? null : keyword.trim();
        if (kw != null && kw.length() > 100) {
            kw = kw.substring(0, 100);
        }
        return mapper.listChunkBriefsByKb(kbId, kw, MAX_CHUNK_OPTIONS);
    }

    @Transactional
    public void deleteDataset(Long id) {
        getDataset(id);
        mapper.deleteCasesByDataset(id);
        mapper.deleteDataset(id);
    }

    // ---------------- 运行 ----------------

    /** 创建运行记录并异步跑（每次运行可能几十秒甚至更久，不阻塞 HTTP 请求） */
    public EvalRun startRun(Long datasetId) {
        EvalDataset ds = getDataset(datasetId);
        List<EvalCase> cases = mapper.listCases(datasetId);
        if (cases.isEmpty()) {
            throw new BizException("评测集还没有用例，请先添加用例");
        }
        if (cases.size() > MAX_CASES) {
            throw new BizException("单次评测最多 " + MAX_CASES + " 条用例");
        }
        LoginUser cur = UserContext.require();
        EvalRun run = new EvalRun();
        run.setDatasetId(ds.getId());
        run.setDatasetName(ds.getName());
        run.setScene(ds.getScene());
        run.setStatus("RUNNING");
        run.setTotalCases(cases.size());
        run.setUserId(cur.getUserId());
        run.setUsername(cur.getUsername());
        mapper.insertRun(run);
        Long runId = run.getId();
        streamExecutor.execute(() -> {
            UserContext.set(cur);
            try {
                execute(runId, ds, cases);
            } catch (Exception e) {
                log.error("eval run {} failed", runId, e);
                EvalRun failed = new EvalRun();
                failed.setId(runId);
                failed.setStatus("ERROR");
                failed.setErrorMsg(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
                try {
                    mapper.finishRun(failed);
                } catch (Exception ignored) {
                }
            } finally {
                UserContext.clear();
            }
        });
        return run;
    }

    private void execute(Long runId, EvalDataset ds, List<EvalCase> cases) {
        int success = 0;
        List<Double> keywordCov = new ArrayList<>();
        List<Double> recall = new ArrayList<>();
        List<Double> judgeScores = new ArrayList<>();
        List<Integer> durations = new ArrayList<>();
        List<Integer> promptTokens = new ArrayList<>();
        List<Integer> completionTokens = new ArrayList<>();
        int citationValid = 0;
        int citationCount = 0;
        int noAnswer = 0;

        for (EvalCase c : cases) {
            EvalResult r = new EvalResult();
            r.setRunId(runId);
            r.setCaseId(c.getId());
            r.setQuestion(c.getQuestion());
            r.setExpectedAnswer(c.getExpectedAnswer());
            long t0 = System.currentTimeMillis();
            try {
                if (SCENE_QA.equals(ds.getScene())) {
                    QaReq qreq = new QaReq();
                    qreq.setKbId(ds.getKbId());
                    qreq.setQuery(c.getQuestion());
                    qreq.setTopK(ds.getTopK());
                    QaVO vo = ragQaService.qa(qreq);
                    r.setAnswer(vo.getAnswer());
                    r.setModel(vo.getModel());
                    r.setTraceId(vo.getTraceId());
                    r.setPromptTokens(vo.getPromptTokens() == null ? 0 : vo.getPromptTokens());
                    r.setCompletionTokens(vo.getCompletionTokens() == null ? 0 : vo.getCompletionTokens());
                    List<Long> hitIds = new ArrayList<>();
                    if (vo.getReferences() != null) {
                        for (com.aiplatform.knowledge.dto.SearchHitVO h : vo.getReferences()) {
                            if (h.getChunkId() != null) {
                                hitIds.add(h.getChunkId());
                            }
                        }
                    }
                    computeRecall(r, c.getExpectedChunkIds(), hitIds);
                    if (vo.getCitationCheck() != null && vo.getCitationCheck().getValid() != null) {
                        r.setCitationValid(vo.getCitationCheck().getValid() ? 1 : 0);
                        citationCount++;
                        if (vo.getCitationCheck().getValid()) {
                            citationValid++;
                        }
                    }
                    if ("none".equals(vo.getModel())) {
                        noAnswer++;
                    }
                } else {
                    ChatReq creq = new ChatReq();
                    creq.setAgentId(ds.getAgentId());
                    creq.setQuestion(c.getQuestion());
                    ChatVO vo = agentChatService.chat(creq);
                    r.setAnswer(vo.getAnswer());
                    r.setModel(vo.getModel());
                    r.setTraceId(vo.getTraceId());
                    r.setPromptTokens(vo.getPromptTokens() == null ? 0 : vo.getPromptTokens());
                    r.setCompletionTokens(vo.getCompletionTokens() == null ? 0 : vo.getCompletionTokens());
                    List<Long> hitIds = new ArrayList<>();
                    if (vo.getKbHits() != null) {
                        for (com.aiplatform.knowledge.dto.SearchHitVO h : vo.getKbHits()) {
                            if (h.getChunkId() != null) {
                                hitIds.add(h.getChunkId());
                            }
                        }
                    }
                    computeRecall(r, c.getExpectedChunkIds(), hitIds);
                    if ("none".equals(vo.getModel())) {
                        noAnswer++;
                    }
                }
                computeKeywords(r, c.getKeywords(), r.getAnswer());
                // LLM-as-judge：失败返回 null，不影响上面的规则指标（验收：judge 失败原指标照常计算）
                JudgeService.JudgeResult judged = judgeService.judge(c.getQuestion(), c.getExpectedAnswer(), r.getAnswer());
                if (judged != null) {
                    r.setJudgeScore(judged.score);
                    r.setJudgeReason(judged.reason);
                    r.setJudgeModel(judged.model);
                    judgeScores.add(judged.score.doubleValue());
                }
                r.setStatus("OK");
                success++;
            } catch (Exception e) {
                r.setStatus("ERROR");
                String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                r.setErrorMsg(msg.length() > 480 ? msg.substring(0, 480) : msg);
                log.warn("eval case {} failed: {}", c.getId(), msg);
            }
            r.setDurationMs((int) Math.min(Integer.MAX_VALUE, System.currentTimeMillis() - t0));
            mapper.insertResult(r);

            durations.add(r.getDurationMs());
            promptTokens.add(r.getPromptTokens() == null ? 0 : r.getPromptTokens());
            completionTokens.add(r.getCompletionTokens() == null ? 0 : r.getCompletionTokens());
            if (r.getKeywordCoverage() != null) keywordCov.add(r.getKeywordCoverage().doubleValue());
            if (r.getRecallAtK() != null) recall.add(r.getRecallAtK().doubleValue());
        }

        EvalRun run = new EvalRun();
        run.setId(runId);
        run.setStatus("OK");
        run.setSuccessCases(success);
        run.setAvgKeywordCoverage(avg(keywordCov));
        run.setCitationValidRate(citationCount == 0 ? null : ratio(citationValid, citationCount));
        run.setRecallAtK(avg(recall));
        run.setNoAnswerRate(ratio(noAnswer, cases.size()));
        run.setAvgDurationMs(avgInt(durations));
        run.setP95DurationMs(percentile(durations, 95));
        run.setAvgPromptTokens(avgInt(promptTokens));
        run.setAvgCompletionTokens(avgInt(completionTokens));
        run.setAvgJudgeScore(avg(judgeScores));
        run.setJudgeCount(judgeScores.size());
        // 这两个字段在 DB 是 NOT NULL DEFAULT 0，实体默认 null，必须显式给值，否则 finishRun 违反非空约束
        run.setHumanReviewed(0);
        mapper.finishRun(run);
    }

    public List<EvalRun> listRuns() {
        return mapper.listRuns(100);
    }

    public EvalRun runDetail(Long id) {
        EvalRun run = mapper.getRun(id);
        if (run == null) {
            throw new BizException("评测运行不存在");
        }
        run.setResults(mapper.listResults(id));
        return run;
    }

    @Transactional
    public void deleteRun(Long id) {
        runDetail(id);
        mapper.deleteResultsByRun(id);
        mapper.deleteRun(id);
    }

    /** 人工标注单条结果：humanScore 1 赞 / 0 中 / -1 踩，null 表示清除；同步刷新运行的已标注数 */
    @Transactional
    public EvalResult annotate(Long resultId, Integer humanScore, String humanComment) {
        EvalResult r = mapper.getResult(resultId);
        if (r == null) {
            throw new BizException("评测结果不存在");
        }
        if (humanScore != null && humanScore != -1 && humanScore != 0 && humanScore != 1) {
            throw new BizException("人工标注只能是 1（赞）/ 0（中）/ -1（踩）");
        }
        if (humanComment != null && humanComment.length() > 500) {
            humanComment = humanComment.substring(0, 500);
        }
        r.setHumanScore(humanScore);
        r.setHumanComment(humanComment);
        mapper.updateHumanAnnotation(r);
        mapper.refreshHumanReviewed(r.getRunId());
        return mapper.getResult(resultId);
    }

    /** 评测可选目标：知识库 / 智能体下拉 */
    public Map<String, Object> options() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("bases", kbService.listBases());
        out.put("agents", agentService.listAgents());
        return out;
    }

    // ---------------- 指标 ----------------

    private static void computeKeywords(EvalResult r, String keywords, String answer) {
        if (!StringUtils.hasText(keywords) || !StringUtils.hasText(answer)) {
            return;
        }
        List<String> list = Arrays.stream(keywords.split("[,，、;；\\n]"))
                .map(String::trim).filter(s -> !s.isEmpty()).distinct().toList();
        if (list.isEmpty()) {
            return;
        }
        String lower = answer.toLowerCase(java.util.Locale.ROOT);
        List<String> hit = new ArrayList<>();
        for (String k : list) {
            if (lower.contains(k.toLowerCase(java.util.Locale.ROOT))) {
                hit.add(k);
            }
        }
        r.setKeywordCoverage(ratio(hit.size(), list.size()));
        r.setKeywordsHit(String.join("、", hit));
    }

    private static void computeRecall(EvalResult r, String expectedIds, List<Long> hitIds) {
        if (!StringUtils.hasText(expectedIds)) {
            return;
        }
        List<Long> expected = parseChunkIds(expectedIds);
        if (expected.isEmpty()) {
            return;
        }
        List<Long> hits = new ArrayList<>();
        for (Long id : hitIds) {
            if (expected.contains(id) && !hits.contains(id)) {
                hits.add(id);
            }
        }
        r.setRecallAtK(ratio(hits.size(), expected.size()));
        r.setHitChunkIds(hits.isEmpty() ? null : hits.stream().map(String::valueOf).reduce((a, b) -> a + "," + b).orElse(null));
    }

    /** 期望切片 ID 串（逗号 / 顿号 / 空白分隔）→ 去重 ID 列表 */
    private static List<Long> parseChunkIds(String ids) {
        if (!StringUtils.hasText(ids)) {
            return List.of();
        }
        Set<Long> out = new LinkedHashSet<>();
        for (String s : ids.split("[,，、\\s]+")) {
            try {
                out.add(Long.parseLong(s.trim()));
            } catch (NumberFormatException ignored) {
            }
        }
        return new ArrayList<>(out);
    }

    private static BigDecimal ratio(int numerator, int denominator) {
        if (denominator <= 0) {
            return null;
        }
        return BigDecimal.valueOf(numerator).divide(BigDecimal.valueOf(denominator), 4, RoundingMode.HALF_UP);
    }

    private static BigDecimal avg(List<Double> values) {
        if (values.isEmpty()) {
            return null;
        }
        double sum = 0;
        for (double v : values) {
            sum += v;
        }
        return BigDecimal.valueOf(sum / values.size()).setScale(4, RoundingMode.HALF_UP);
    }

    private static Integer avgInt(List<Integer> values) {
        if (values.isEmpty()) {
            return null;
        }
        long sum = 0;
        for (int v : values) {
            sum += v;
        }
        return (int) (sum / values.size());
    }

    private static Integer percentile(List<Integer> values, int p) {
        if (values.isEmpty()) {
            return null;
        }
        List<Integer> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        int idx = (int) Math.ceil(sorted.size() * p / 100.0) - 1;
        return sorted.get(Math.max(0, Math.min(idx, sorted.size() - 1)));
    }

    // ---------------- 校验 / 辅助 ----------------

    private static void apply(EvalDataset d, DatasetReq req) {
        d.setName(req.getName().trim());
        d.setScene(req.getScene());
        d.setKbId(req.getKbId());
        d.setAgentId(req.getAgentId());
        d.setTopK(req.getTopK() == null ? 4 : Math.max(1, Math.min(req.getTopK(), 8)));
        d.setDescription(req.getDescription());
    }

    private void validateDataset(DatasetReq req) {
        if (req == null || !StringUtils.hasText(req.getName())) {
            throw new BizException("评测集名称不能为空");
        }
        if (req.getName().length() > 128) {
            throw new BizException("评测集名称不能超过 128 字");
        }
        if (!SCENES.contains(req.getScene())) {
            throw new BizException("场景只能是 QA 或 AGENT");
        }
        if (SCENE_QA.equals(req.getScene()) && req.getKbId() == null) {
            throw new BizException("知识库问答场景需要选择知识库");
        }
        if (SCENE_AGENT.equals(req.getScene()) && req.getAgentId() == null) {
            throw new BizException("智能体场景需要选择智能体");
        }
        if (req.getCases() != null && req.getCases().size() > MAX_CASES) {
            throw new BizException("单个评测集最多 " + MAX_CASES + " 条用例");
        }
    }

    private void replaceCases(Long datasetId, List<DatasetReq.CaseReq> cases) {
        mapper.deleteCasesByDataset(datasetId);
        if (cases == null) {
            return;
        }
        int sort = 0;
        for (DatasetReq.CaseReq c : cases) {
            if (c == null || !StringUtils.hasText(c.getQuestion())) {
                continue;
            }
            EvalCase ec = new EvalCase();
            ec.setDatasetId(datasetId);
            ec.setQuestion(c.getQuestion().trim());
            ec.setExpectedAnswer(c.getExpectedAnswer());
            ec.setKeywords(c.getKeywords());
            ec.setExpectedChunkIds(c.getExpectedChunkIds());
            ec.setSort(c.getSort() == null ? sort++ : c.getSort());
            mapper.insertCase(ec);
        }
    }
}
