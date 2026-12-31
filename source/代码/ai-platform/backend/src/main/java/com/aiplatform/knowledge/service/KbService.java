package com.aiplatform.knowledge.service;

import com.aiplatform.auth.LoginUser;
import com.aiplatform.auth.UserContext;
import com.aiplatform.common.BizException;
import com.aiplatform.knowledge.config.SearchProperties;
import com.aiplatform.knowledge.dto.*;
import com.aiplatform.knowledge.entity.KbBase;
import com.aiplatform.knowledge.entity.KbChunk;
import com.aiplatform.knowledge.entity.KbDocument;
import com.aiplatform.knowledge.mapper.KbBaseMapper;
import com.aiplatform.knowledge.mapper.KbChunkMapper;
import com.aiplatform.knowledge.mapper.KbDocumentMapper;
import com.aiplatform.knowledge.parser.DocumentParser;
import com.aiplatform.knowledge.parser.ParsedDocument;
import com.aiplatform.knowledge.parser.StructureChunker;
import com.aiplatform.system.service.SysOrgService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.util.*;

/**
 * 知识库管理：库 / 文档（上传→解析→结构感知切片）/ 切片查看 / BM25 检索。
 * 数据范围沿用 RBAC 的 data_scope：ALL 全部 / ORG_AND_CHILD 本组织及下级 / ORG 本组织 / SELF 仅自己创建。
 */
@Service
@RequiredArgsConstructor
public class KbService {

    private static final long MAX_FILE_BYTES = 10L * 1024 * 1024;
    private static final Set<String> ALLOWED_EXT = Set.of("docx", "pdf", "txt", "md");
    private static final int RAW_TEXT_LIMIT = 500_000;
    private static final int CHUNK_BATCH = 100;

    private final KbBaseMapper baseMapper;
    private final KbDocumentMapper docMapper;
    private final KbChunkMapper chunkMapper;
    private final SysOrgService orgService;
    private final DocumentParser parser;
    private final StructureChunker chunker;
    private final Bm25Searcher searcher;
    private final EmbeddingIndexService embeddingIndex;
    private final RerankClient rerankClient;
    private final QueryRewriteService queryRewrite;
    private final FileStorageService fileStorage;
    private final SearchProperties searchProps;
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(KbService.class);

    // ---------------- 知识库 ----------------

    public List<KbBase> listBases() {
        LoginUser cur = UserContext.require();
        List<KbBase> all = baseMapper.listAll();
        Set<Long> visible = visibleOrgIds(cur);
        if (visible == null) {
            return all;
        }
        return all.stream()
                .filter(b -> visible.contains(b.getOrgId()) || Objects.equals(cur.getUserId(), b.getCreatedBy()))
                .toList();
    }

    @Transactional
    public KbBase createBase(BaseReq req) {
        LoginUser cur = UserContext.require();
        if (!StringUtils.hasText(req.getCode()) || !StringUtils.hasText(req.getName())) {
            throw new BizException("知识库编码和名称不能为空");
        }
        String code = req.getCode().trim();
        if (!code.matches("[A-Za-z0-9_.-]{2,64}")) {
            throw new BizException("编码只能包含字母、数字、下划线、点和短横线（2~64 位）");
        }
        String name = req.getName().trim();
        if (name.length() > 128) {
            throw new BizException("知识库名称不能超过 128 字");
        }
        if (baseMapper.getByCode(code) != null) {
            throw new BizException("知识库编码已存在");
        }
        Long orgId = req.getOrgId() != null ? req.getOrgId() : cur.getOrgId();
        if (orgId == null) {
            throw new BizException("请选择所属组织");
        }
        Set<Long> visible = visibleOrgIds(cur);
        if (visible != null && !visible.contains(orgId)) {
            throw new BizException("只能把知识库建在自己的组织范围内");
        }
        KbBase b = new KbBase();
        b.setOrgId(orgId);
        b.setCode(code);
        b.setName(name);
        b.setDescription(req.getDescription());
        b.setStatus(req.getStatus() == null ? 1 : req.getStatus());
        b.setCreatedBy(cur.getUserId());
        baseMapper.insert(b);
        return baseMapper.get(b.getId());
    }

    public void updateBase(Long id, BaseReq req) {
        KbBase old = requireVisibleBase(id);
        if (!StringUtils.hasText(req.getName())) {
            throw new BizException("知识库名称不能为空");
        }
        String name = req.getName().trim();
        if (name.length() > 128) {
            throw new BizException("知识库名称不能超过 128 字");
        }
        KbBase b = new KbBase();
        b.setId(id);
        b.setName(name);
        b.setDescription(req.getDescription());
        b.setStatus(req.getStatus() == null ? old.getStatus() : req.getStatus());
        baseMapper.update(b);
    }

    @Transactional
    public void deleteBase(Long id) {
        requireVisibleBase(id);
        if (docMapper.countByKb(id) > 0) {
            throw new BizException("知识库下还有文档，请先删除文档");
        }
        chunkMapper.deleteByKb(id);
        baseMapper.delete(id);
    }

    // ---------------- 文档 ----------------

    public List<KbDocument> listDocuments(Long kbId) {
        requireVisibleBase(kbId);
        return docMapper.listByKb(kbId);
    }

    @Transactional
    public KbDocument upload(Long kbId, MultipartFile file) {
        LoginUser cur = UserContext.require();
        KbBase base = requireVisibleBase(kbId);
        if (file == null || file.isEmpty()) {
            throw new BizException("请选择要上传的文件");
        }
        if (file.getSize() > MAX_FILE_BYTES) {
            throw new BizException("文件不能超过 10MB");
        }
        String name = cleanFilename(file.getOriginalFilename());
        if (!ALLOWED_EXT.contains(extOf(name))) {
            String ext = extOf(name);
            throw new BizException("不支持的文件类型：" + (ext.isEmpty() ? "无扩展名" : ext)
                    + "（支持 docx / pdf / txt / md）");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (Exception e) {
            throw new BizException("读取上传文件失败");
        }
        return saveDocument(base, name, bytes, cur.getUserId());
    }

    /** 解析 + 切片 + 落库；upload 校验权限后调用，演示数据初始化也可直接调用 */
    @Transactional
    public KbDocument saveDocument(KbBase base, String name, byte[] bytes, Long operatorId) {
        if (bytes == null || bytes.length == 0) {
            throw new BizException("文件内容为空");
        }
        if (bytes.length > MAX_FILE_BYTES) {
            throw new BizException("文件不能超过 10MB");
        }
        String ext = extOf(name);
        if (!ALLOWED_EXT.contains(ext)) {
            throw new BizException("不支持的文件类型：" + (ext.isEmpty() ? "无扩展名" : ext)
                    + "（支持 docx / pdf / txt / md）");
        }

        ParsedDocument pd = parser.parse(name, bytes);
        List<ChunkDraft> drafts = chunker.split(pd.getBlocks());
        if (drafts.isEmpty()) {
            throw new BizException("未从文档中切出有效片段");
        }

        String raw = pd.getRawText();
        // 源文件存 MinIO（失败不阻断上传：记日志，响应里 storageKey 为空，页面提示并隐藏下载）
        String storageKey = null;
        if (fileStorage.enabled()) {
            String key = fileStorage.newKey(base.getId(), ext);
            try {
                fileStorage.put(key, bytes, contentTypeOf(ext));
                storageKey = key;
            } catch (Exception e) {
                log.warn("store source file failed (kbId={}, name={}): {}", base.getId(), name, e.getMessage());
            }
        }
        String fileHash = sha256Hex(bytes);

        KbDocument doc = new KbDocument();
        doc.setKbId(base.getId());
        doc.setOrgId(base.getOrgId());
        doc.setName(name);
        doc.setFileType(ext);
        doc.setFileSize((long) bytes.length);
        doc.setCharCount(raw.length());
        doc.setChunkCount(drafts.size());
        doc.setRawText(raw.length() > RAW_TEXT_LIMIT ? raw.substring(0, RAW_TEXT_LIMIT) : raw);
        doc.setStorageKey(storageKey);
        doc.setFileHash(fileHash);
        doc.setStatus(1);
        doc.setCreatedBy(operatorId);
        try {
            docMapper.insert(doc);

            List<KbChunk> chunks = new ArrayList<>(drafts.size());
            int seq = 1;
            for (ChunkDraft d : drafts) {
                KbChunk c = new KbChunk();
                c.setDocId(doc.getId());
                c.setKbId(base.getId());
                c.setOrgId(base.getOrgId());
                c.setSeq(seq++);
                c.setSection(d.section() == null || d.section().isEmpty() ? null : d.section());
                c.setChunkType(d.chunkType());
                c.setContent(d.content());
                c.setCharCount(d.content().length());
                chunks.add(c);
            }
            for (int i = 0; i < chunks.size(); i += CHUNK_BATCH) {
                chunkMapper.insertBatch(chunks.subList(i, Math.min(chunks.size(), i + CHUNK_BATCH)));
            }
            // 批量 INSERT 不回填自增 id，必须查库拿到带 id 的切片再写向量（否则 updateEmbedding 的 WHERE id=NULL 会静默更新 0 行）
            List<KbChunk> savedChunks = chunkMapper.listByDoc(doc.getId());
            // 入库即生成向量（失败不阻断上传：记录日志，启动补齐或「重建向量」可补）
            if (embeddingIndex.enabled()) {
                try {
                    embeddingIndex.embedAndStore(savedChunks);
                } catch (Exception e) {
                    log.warn("embed chunks on upload failed (docId={}): {}", doc.getId(), e.getMessage());
                }
            }
        } catch (RuntimeException e) {
            // 落库失败时清理已上传的源文件，避免 MinIO 里留孤儿对象
            fileStorage.deleteQuietly(storageKey);
            throw e;
        }
        return docMapper.get(doc.getId());
    }

    /** 源文件下载结果：文档元数据（文件名/类型）+ 原始字节 */
    public record SourceFile(KbDocument doc, byte[] bytes) {}

    /** 下载文档源文件（从 MinIO 取；校验知识库可见性） */
    public SourceFile downloadSource(Long docId) {
        KbDocument doc = docMapper.get(docId);
        if (doc == null) {
            throw new BizException("文档不存在");
        }
        requireVisibleBase(doc.getKbId());
        if (!fileStorage.enabled()) {
            throw new BizException("源文件存储未启用（app.storage.enabled=false）");
        }
        if (!StringUtils.hasText(doc.getStorageKey())) {
            throw new BizException("该文档没有保存源文件（历史文档或上传时 MinIO 不可用），仅可查看解析文本与切片");
        }
        return new SourceFile(doc, fileStorage.get(doc.getStorageKey()));
    }

    private static String contentTypeOf(String ext) {
        return switch (ext) {
            case "pdf" -> "application/pdf";
            case "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            case "md", "txt" -> "text/plain; charset=utf-8";
            default -> "application/octet-stream";
        };
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public List<KbChunk> listChunks(Long docId) {
        KbDocument doc = docMapper.get(docId);
        if (doc == null) {
            throw new BizException("文档不存在");
        }
        requireVisibleBase(doc.getKbId());
        return chunkMapper.listByDoc(docId);
    }

    @Transactional
    public void deleteDocument(Long docId) {
        KbDocument doc = docMapper.get(docId);
        if (doc == null) {
            throw new BizException("文档不存在");
        }
        requireVisibleBase(doc.getKbId());
        chunkMapper.deleteByDoc(docId);
        docMapper.delete(docId);
        // 事务提交前尽力删对象；失败只记日志（孤儿对象不影响功能）
        fileStorage.deleteQuietly(doc.getStorageKey());
    }

    // ---------------- 检索 ----------------

    /** 兼容旧调用：只返回命中列表（混合检索 BM25 + 向量，向量不可用时自动回退 BM25） */
    public List<SearchHitVO> search(SearchReq req) {
        return searchDetailed(req).getHits();
    }

    /**
     * 知识库检索：BM25 关键词召回 + 向量语义召回 → 归一化加权融合。
     * 向量服务未启用 / 未启动 / 库内无向量时自动回退 BM25，并在 vectorNote 说明原因。
     */
    public SearchResultVO searchDetailed(SearchReq req) {
        if (req == null || req.getKbId() == null) {
            throw new BizException("请先选择知识库");
        }
        if (!StringUtils.hasText(req.getQuery())) {
            throw new BizException("请输入检索关键词");
        }
        long t0 = System.currentTimeMillis();
        KbBase base = requireVisibleBase(req.getKbId());
        SearchResultVO out = new SearchResultVO();
        out.setMode("bm25");
        out.setHits(List.of());
        SearchDebugVO debug = new SearchDebugVO();
        out.setDebug(debug);

        double[] weights = weights(req);
        int limit = req.getTopK() == null || req.getTopK() <= 0 ? 5 : Math.min(req.getTopK(), 20);
        boolean vectorOn = vectorOn(req);
        boolean rewriteOn = rewriteOn(req);
        boolean rerankOn = rerankOn(req);
        int rerankCandidates = rerankCandidates(req);
        // 启用重排时扩大初始召回，给精排留候选池
        int candidateLimit = candidateLimit(req);
        int candidateSize = Math.min(limit * 2, candidateLimit);
        if (rerankOn && rerankClient.enabled()) {
            candidateSize = Math.min(Math.max(candidateSize, Math.max(limit, rerankCandidates)), candidateLimit);
        }
        debug.getParams().put("bm25Weight", round4(weights[0]));
        debug.getParams().put("vectorWeight", round4(weights[1]));
        debug.getParams().put("candidates", candidateSize);
        debug.getParams().put("topK", limit);
        debug.getParams().put("vector", vectorOn);
        debug.getParams().put("rewrite", rewriteOn);
        debug.getParams().put("rerank", rerankOn);
        debug.getParams().put("rerankCandidates", rerankCandidates);

        List<KbChunk> chunks = chunkMapper.listByKb(base.getId());
        Map<Long, String> docNames = new HashMap<>();
        for (KbDocument d : docMapper.listByKb(base.getId())) {
            docNames.put(d.getId(), d.getName());
        }
        Map<String, Object> prep = new LinkedHashMap<>();
        prep.put("kbId", base.getId());
        prep.put("chunks", chunks.size());
        prep.put("documents", docNames.size());
        debug.stage("prepare", "加载索引", true, System.currentTimeMillis() - t0, prep);
        if (chunks.isEmpty()) {
            debug.stage("final", "最终结果", false, 0, Map.of("hits", 0, "note", "知识库下没有切片"));
            finishDebug(debug, t0);
            return out;
        }
        String query = req.getQuery().trim();

        // 单轮查询改写：原问题 + 模型改写问题多路召回、合并去重；模型不可用或超时降级为原问题
        long t = System.currentTimeMillis();
        QueryRewriteService.RewriteResult rw = rewriteOn
                ? queryRewrite.rewrite(query)
                : QueryRewriteService.RewriteResult.skipped("本次请求已关闭查询改写");
        out.setRewrite(rw.applied());
        out.setRewriteModel(rw.applied() ? rw.model() : null);
        out.setRewriteNote(rw.note());
        out.setRewrittenQueries(rw.queries());
        Map<String, Object> rwDetail = new LinkedHashMap<>();
        rwDetail.put("original", query);
        rwDetail.put("queries", rw.queries());
        rwDetail.put("model", rw.model());
        if (rw.note() != null) {
            rwDetail.put("note", rw.note());
        }
        debug.stage("rewrite", "查询改写", rw.applied(), System.currentTimeMillis() - t, rwDetail);
        List<String> queries = new ArrayList<>(1 + rw.queries().size());
        queries.add(query);
        queries.addAll(rw.queries());

        // BM25：多路召回按 chunkId 合并，保留最高原始分
        t = System.currentTimeMillis();
        Map<Long, SearchHitVO> bm25Map = new LinkedHashMap<>();
        BizException bm25Err = null;
        for (String q : queries) {
            try {
                for (SearchHitVO h : searcher.search(chunks, docNames, q, candidateSize)) {
                    SearchHitVO old = bm25Map.get(h.getChunkId());
                    double s = h.getScore() == null ? 0 : h.getScore();
                    double oldS = old == null || old.getScore() == null ? -1 : old.getScore();
                    if (old == null || s > oldS) {
                        bm25Map.put(h.getChunkId(), h);
                    }
                }
            } catch (BizException e) {
                if (bm25Err == null) {
                    bm25Err = e;
                }
            }
        }
        List<SearchHitVO> bm25 = new ArrayList<>(bm25Map.values());
        bm25.sort((a, b) -> Double.compare(b.getScore() == null ? 0 : b.getScore(), a.getScore() == null ? 0 : a.getScore()));
        Map<String, Object> bmDetail = new LinkedHashMap<>();
        bmDetail.put("queries", queries.size());
        bmDetail.put("candidateLimit", candidateSize);
        bmDetail.put("hits", bm25.size());
        bmDetail.put("topScore", bm25.isEmpty() ? null : round4(bm25.get(0).getScore() == null ? 0 : bm25.get(0).getScore()));
        if (bm25Err != null) {
            bmDetail.put("note", bm25Err.getMessage());
        }
        debug.stage("bm25", "BM25 关键词召回", bm25Err == null && !bm25.isEmpty(), System.currentTimeMillis() - t, bmDetail);

        out.setVectorModel(embeddingIndex.model());
        // 向量：多路召回按 chunkId 合并，保留最高余弦
        t = System.currentTimeMillis();
        Map<Long, Double> vecScore = new LinkedHashMap<>();
        String vectorNote = null;
        if (!vectorOn) {
            vectorNote = req.getVector() != null && !req.getVector()
                    ? "本次请求已关闭向量召回"
                    : "向量检索未启用（app.embedding.enabled=false），当前仅 BM25";
        } else {
            String vecErr = null;
            for (String q : queries) {
                try {
                    List<EmbeddingIndexService.VectorHit> one = embeddingIndex.search(base.getId(), q, candidateSize);
                    for (EmbeddingIndexService.VectorHit vh : one) {
                        vecScore.merge(vh.chunkId(), vh.score(), Math::max);
                    }
                } catch (Exception e) {
                    vecErr = e.getMessage();
                    log.warn("vector search fallback to bm25 (kbId={}): {}", base.getId(), e.getMessage());
                }
            }
            if (vecScore.isEmpty()) {
                vectorNote = vecErr != null
                        ? "向量服务不可用，已回退 BM25：" + vecErr
                        : "库内尚无切片向量，当前仅 BM25；重启后端后会自动补齐（或在知识库页点「重建向量」）";
            }
        }
        Map<String, Object> vecDetail = new LinkedHashMap<>();
        vecDetail.put("enabled", vectorOn);
        vecDetail.put("model", embeddingIndex.model());
        vecDetail.put("queries", vectorOn ? queries.size() : 0);
        vecDetail.put("hits", vecScore.size());
        if (vectorNote != null) {
            vecDetail.put("note", vectorNote);
        }
        debug.stage("vector", "向量语义召回", !vecScore.isEmpty(), System.currentTimeMillis() - t, vecDetail);

        if (vecScore.isEmpty()) {
            out.setVectorNote(vectorNote);
            if (bm25.isEmpty()) {
                if (bm25Err != null) {
                    throw bm25Err;
                }
                out.setHits(List.of());
                debug.stage("final", "最终结果", false, 0, Map.of("hits", 0, "note", "BM25 与向量均无命中"));
                finishDebug(debug, t0);
                return out;
            }
            t = System.currentTimeMillis();
            out.setHits(rerankAndLimit(query, bm25, limit, out, rerankOn, rerankCandidates));
            recordRerankStage(debug, t, out, rerankOn, rerankCandidates, bm25.size());
            debug.stage("final", "最终结果", true, System.currentTimeMillis() - t0, Map.of("hits", out.getHits().size(), "topK", limit));
            finishDebug(debug, t0);
            return out;
        }

        // 混合融合：BM25 按候选内最高分归一化，向量取余弦（下限 0），加权求和
        t = System.currentTimeMillis();
        Map<Long, Double> bm25Score = new HashMap<>();
        double maxBm25 = 0;
        Map<Long, SearchHitVO> bm25ById = new HashMap<>();
        for (SearchHitVO h : bm25) {
            double s = h.getScore() == null ? 0 : h.getScore();
            bm25Score.put(h.getChunkId(), s);
            bm25ById.put(h.getChunkId(), h);
            if (s > maxBm25) {
                maxBm25 = s;
            }
        }
        Map<Long, KbChunk> chunkById = new HashMap<>();
        for (KbChunk c : chunks) {
            chunkById.put(c.getId(), c);
        }

        LinkedHashSet<Long> candidateIds = new LinkedHashSet<>();
        for (SearchHitVO h : bm25) {
            candidateIds.add(h.getChunkId());
        }
        candidateIds.addAll(vecScore.keySet());

        List<SearchHitVO> merged = new ArrayList<>();
        for (Long cid : candidateIds) {
            SearchHitVO baseHit = bm25ById.get(cid);
            KbChunk c = chunkById.get(cid);
            if (baseHit == null) {
                if (c == null) {
                    continue;
                }
                baseHit = toHit(c, docNames);
            }
            boolean inBm25 = bm25Score.containsKey(cid);
            boolean inVec = vecScore.containsKey(cid);
            Double raw = bm25Score.get(cid);
            Double cos = vecScore.get(cid);
            double bm25Norm = inBm25 && maxBm25 > 0 ? (raw == null ? 0 : raw) / maxBm25 : 0;
            double vecNorm = inVec && cos != null ? Math.max(0, cos) : 0;
            double fused = weights[0] * bm25Norm + weights[1] * vecNorm;
            SearchHitVO hit = new SearchHitVO();
            hit.setChunkId(baseHit.getChunkId());
            hit.setDocId(baseHit.getDocId());
            hit.setDocName(baseHit.getDocName());
            hit.setSeq(baseHit.getSeq());
            hit.setSection(baseHit.getSection());
            hit.setChunkType(baseHit.getChunkType());
            hit.setContent(baseHit.getContent());
            hit.setBm25Score(inBm25 ? round4(raw == null ? 0 : raw) : null);
            hit.setVectorScore(inVec ? round4(cos == null ? 0 : cos) : null);
            hit.setMatchType(inBm25 && inVec ? "BOTH" : inVec ? "VECTOR" : "BM25");
            hit.setScore(round4(fused));
            merged.add(hit);
        }
        merged.sort((a, b) -> {
            int cmp = Double.compare(b.getScore() == null ? 0 : b.getScore(), a.getScore() == null ? 0 : a.getScore());
            if (cmp != 0) {
                return cmp;
            }
            return Double.compare(b.getVectorScore() == null ? 0 : b.getVectorScore(), a.getVectorScore() == null ? 0 : a.getVectorScore());
        });
        out.setMode("hybrid");
        Map<String, Object> fuseDetail = new LinkedHashMap<>();
        fuseDetail.put("bm25Weight", round4(weights[0]));
        fuseDetail.put("vectorWeight", round4(weights[1]));
        fuseDetail.put("bm25Hits", bm25.size());
        fuseDetail.put("vectorHits", vecScore.size());
        fuseDetail.put("merged", merged.size());
        fuseDetail.put("maxBm25", round4(maxBm25));
        debug.stage("fusion", "加权融合", true, System.currentTimeMillis() - t, fuseDetail);
        t = System.currentTimeMillis();
        out.setHits(rerankAndLimit(query, merged, limit, out, rerankOn, rerankCandidates));
        recordRerankStage(debug, t, out, rerankOn, rerankCandidates, merged.size());
        debug.stage("final", "最终结果", true, System.currentTimeMillis() - t0, Map.of("hits", out.getHits().size(), "topK", limit));
        finishDebug(debug, t0);
        return out;
    }

    /**
     * 对候选切片做交叉编码重排（query × 切片），返回最终 TopN 并回填 rerankScore / fusedScore / score。
     * 重排未启用或候选不足 2 条时直接按原排序截断；重排失败自动降级为原排序并写 rerankNote，不阻断检索。
     */
    private List<SearchHitVO> rerankAndLimit(String query, List<SearchHitVO> candidates, int limit, SearchResultVO out,
                                             boolean rerankOn, int rerankCandidates) {
        int trunc = Math.min(limit, candidates.size());
        List<SearchHitVO> baseTop = new ArrayList<>(candidates.subList(0, trunc));
        out.setRerank(false);
        if (!rerankOn || !rerankClient.enabled() || candidates.size() < 2) {
            return baseTop;
        }
        int poolSize = Math.min(Math.max(trunc, rerankCandidates), candidates.size());
        List<SearchHitVO> pool = new ArrayList<>(candidates.subList(0, poolSize));
        List<String> docs = new ArrayList<>(pool.size());
        for (SearchHitVO h : pool) {
            docs.add(h.getContent() == null ? "" : h.getContent());
        }
        try {
            List<RerankClient.RerankHit> ranked = rerankClient.rerank(query, docs, limit);
            List<SearchHitVO> reranked = new ArrayList<>(Math.min(limit, ranked.size()));
            for (RerankClient.RerankHit rh : ranked) {
                if (rh.index() < 0 || rh.index() >= pool.size()) {
                    continue;
                }
                SearchHitVO h = pool.get(rh.index());
                if (h.getFusedScore() == null) {
                    h.setFusedScore(h.getScore());
                }
                h.setRerankScore(round4(rh.score()));
                h.setScore(round4(rh.score()));
                reranked.add(h);
            }
            if (reranked.isEmpty()) {
                throw new BizException("重排结果无有效下标");
            }
            out.setRerank(true);
            out.setRerankModel(rerankClient.model());
            return reranked.size() > limit ? new ArrayList<>(reranked.subList(0, limit)) : reranked;
        } catch (Exception e) {
            log.warn("rerank failed, fallback to base order (queryLen={}): {}", query == null ? 0 : query.length(), e.getMessage());
            out.setRerank(false);
            out.setRerankModel(null);
            out.setRerankNote("重排服务不可用，已回退" + ("bm25".equals(out.getMode()) ? " BM25 " : "混合") + "排序：" + e.getMessage());
            return baseTop;
        }
    }

    /** 检索调试参数：权重按和归一化（和 <= 0 / 非法值回退默认），候选上限 5~40 */
    private double[] weights(SearchReq req) {
        double b = req.getBm25Weight() == null ? searchProps.getBm25Weight() : req.getBm25Weight();
        double v = req.getVectorWeight() == null ? searchProps.getVectorWeight() : req.getVectorWeight();
        if (!Double.isFinite(b) || !Double.isFinite(v) || b < 0 || v < 0 || b + v <= 0) {
            b = searchProps.getBm25Weight();
            v = searchProps.getVectorWeight();
        }
        double sum = b + v;
        return new double[]{b / sum, v / sum};
    }

    private int candidateLimit(SearchReq req) {
        int n = req.getCandidates() == null ? searchProps.getCandidateLimit() : req.getCandidates();
        return Math.max(5, Math.min(40, n));
    }

    private boolean vectorOn(SearchReq req) {
        return req.getVector() == null ? embeddingIndex.enabled() : req.getVector();
    }

    private boolean rewriteOn(SearchReq req) {
        return req.getRewrite() == null ? queryRewrite.enabled() : req.getRewrite();
    }

    private boolean rerankOn(SearchReq req) {
        return req.getRerank() == null ? rerankClient.enabled() : req.getRerank();
    }

    private int rerankCandidates(SearchReq req) {
        int n = req.getCandidates() == null ? rerankClient.candidates() : req.getCandidates();
        return Math.max(2, Math.min(candidateLimit(req), n));
    }

    private void finishDebug(SearchDebugVO debug, long t0) {
        debug.setTotalMs(System.currentTimeMillis() - t0);
    }

    private void recordRerankStage(SearchDebugVO debug, long t, SearchResultVO out,
                                   boolean requested, int rerankCandidates, int candidateCount) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("requested", requested);
        d.put("serviceEnabled", rerankClient.enabled());
        d.put("inputCandidates", candidateCount);
        d.put("rerankCandidates", rerankCandidates);
        d.put("model", rerankClient.model());
        if (out.getRerankNote() != null) {
            d.put("note", out.getRerankNote());
        }
        debug.stage("rerank", "交叉编码重排", Boolean.TRUE.equals(out.getRerank()), System.currentTimeMillis() - t, d);
    }

    /** 检索调试面板的默认值：全局参数与各开关当前状态 */
    public Map<String, Object> searchConfig() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("bm25Weight", searchProps.getBm25Weight());
        m.put("vectorWeight", searchProps.getVectorWeight());
        m.put("candidateLimit", searchProps.getCandidateLimit());
        m.put("vectorEnabled", embeddingIndex.enabled());
        m.put("vectorModel", embeddingIndex.model());
        m.put("rewriteEnabled", queryRewrite.enabled());
        m.put("rerankEnabled", rerankClient.enabled());
        m.put("rerankModel", rerankClient.enabled() ? rerankClient.model() : "");
        return m;
    }

    /** 为知识库下全部切片重建向量（切换 embedding 模型或补历史数据时用） */
    public Map<String, Object> reindexVectors(Long kbId) {
        KbBase base = requireVisibleBase(kbId);
        int chunks = embeddingIndex.reindexKb(base.getId());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("kbId", base.getId());
        m.put("chunks", chunks);
        m.put("model", embeddingIndex.model());
        return m;
    }

    /** 向量索引状态（给页面展示/排查用） */
    public Map<String, Object> vectorStatus() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("enabled", embeddingIndex.enabled());
        m.put("model", embeddingIndex.model());
        m.put("missingChunks", embeddingIndex.enabled() ? embeddingIndex.countMissing() : 0);
        m.put("rerankEnabled", rerankClient.enabled());
        m.put("rerankModel", rerankClient.enabled() ? rerankClient.model() : "");
        m.put("rewriteEnabled", queryRewrite.enabled());
        return m;
    }

    private static SearchHitVO toHit(KbChunk c, Map<Long, String> docNames) {
        SearchHitVO h = new SearchHitVO();
        h.setChunkId(c.getId());
        h.setDocId(c.getDocId());
        h.setDocName(docNames.getOrDefault(c.getDocId(), "未知文档"));
        h.setSeq(c.getSeq());
        h.setSection(c.getSection());
        h.setChunkType(c.getChunkType());
        h.setContent(c.getContent());
        return h;
    }

    private static double round4(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }

    // ---------------- 权限 / 数据范围 ----------------

    public KbBase requireVisibleBase(Long kbId) {
        LoginUser cur = UserContext.require();
        if (kbId == null) {
            throw new BizException("请先选择知识库");
        }
        KbBase b = baseMapper.get(kbId);
        if (b == null) {
            throw new BizException("知识库不存在");
        }
        Set<Long> visible = visibleOrgIds(cur);
        boolean ok = visible == null || visible.contains(b.getOrgId()) || Objects.equals(cur.getUserId(), b.getCreatedBy());
        if (!ok) {
            throw new BizException("无权访问该知识库");
        }
        return b;
    }

    /** null 表示不限（ADMIN 或 ALL 数据范围）；否则为可见组织 id 集合，SELF 返回空集（只看自己创建的） */
    private Set<Long> visibleOrgIds(LoginUser cur) {
        if (cur.isAdmin() || "ALL".equals(cur.getDataScope())) {
            return null;
        }
        if (cur.getOrgId() == null || "SELF".equals(cur.getDataScope())) {
            return Set.of();
        }
        if ("ORG_AND_CHILD".equals(cur.getDataScope())) {
            return orgService.subtreeIds(cur.getOrgId());
        }
        return Set.of(cur.getOrgId());
    }

    private static String cleanFilename(String raw) {
        if (raw == null) {
            return "未命名";
        }
        String s = raw.replace('\\', '/');
        int i = s.lastIndexOf('/');
        if (i >= 0) {
            s = s.substring(i + 1);
        }
        s = s.replaceAll("[\\p{Cntrl}]", "").trim();
        if (s.isEmpty()) {
            return "未命名";
        }
        return s.length() > 200 ? s.substring(0, 200) : s;
    }

    private static String extOf(String filename) {
        int i = filename.lastIndexOf('.');
        return i < 0 ? "" : filename.substring(i + 1).toLowerCase(Locale.ROOT);
    }
}
