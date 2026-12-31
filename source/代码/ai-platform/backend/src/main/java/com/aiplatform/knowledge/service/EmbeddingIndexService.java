package com.aiplatform.knowledge.service;

import com.aiplatform.common.BizException;
import com.aiplatform.knowledge.config.EmbeddingProperties;
import com.aiplatform.knowledge.entity.KbChunk;
import com.aiplatform.knowledge.entity.KbChunkVector;
import com.aiplatform.knowledge.mapper.KbChunkMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 切片向量索引：入库/补齐时批量生成向量写入 kb_chunk.embedding（float32 小端 BLOB），
 * 检索时把 query 向量化并与库内向量算余弦相似度（应用层计算，当前数据规模无需向量库）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmbeddingIndexService {

    private final EmbeddingProperties props;
    private final EmbeddingClient client;
    private final KbChunkMapper chunkMapper;

    public boolean enabled() {
        return client.enabled();
    }

    public String model() {
        return client.model();
    }

    /** 单条向量分数的检索结果（只含 chunkId 与余弦相似度） */
    public record VectorHit(Long chunkId, double score) {}

    /**
     * 为给定切片生成并写入向量（覆盖旧值）。返回成功写入条数。
     * 向量服务失败时抛出 BizException，由调用方决定是否降级。
     */
    public int embedAndStore(List<KbChunk> chunks) {
        if (!enabled() || chunks == null || chunks.isEmpty()) {
            return 0;
        }
        for (KbChunk c : chunks) {
            if (c.getId() == null) {
                throw new BizException("切片缺少 id，无法写入向量（需先落库并回查）");
            }
        }
        int batch = Math.max(1, props.getBatchSize());
        int total = 0;
        for (int i = 0; i < chunks.size(); i += batch) {
            List<KbChunk> part = chunks.subList(i, Math.min(chunks.size(), i + batch));
            List<String> texts = new ArrayList<>(part.size());
            for (KbChunk c : part) {
                String content = c.getContent() == null ? "" : c.getContent();
                texts.add(content.length() > 4000 ? content.substring(0, 4000) : content);
            }
            List<float[]> vectors = client.embedBatch(texts);
            for (int k = 0; k < part.size(); k++) {
                KbChunk c = part.get(k);
                float[] vec = vectors.get(k);
                chunkMapper.updateEmbedding(c.getId(), pack(vec), client.model(), vec.length);
                total++;
            }
        }
        return total;
    }

    /** 知识库向量检索：query 向量化 → 与库内同模型向量算余弦 → 取 topN */
    public List<VectorHit> search(Long kbId, String query, int topN) {
        if (!enabled()) {
            return List.of();
        }
        List<KbChunkVector> vectors = chunkMapper.listVectors(kbId, client.model());
        if (vectors == null || vectors.isEmpty()) {
            return List.of();
        }
        float[] q = client.embed(query);
        double qNorm = norm(q);
        if (qNorm == 0) {
            return List.of();
        }
        List<VectorHit> hits = new ArrayList<>(vectors.size());
        for (KbChunkVector v : vectors) {
            if (v.getEmbedding() == null || v.getEmbedding().length == 0) {
                continue;
            }
            float[] vec = unpack(v.getEmbedding());
            if (vec.length != q.length) {
                continue;
            }
            double vNorm = norm(vec);
            if (vNorm == 0) {
                continue;
            }
            double dot = 0;
            for (int i = 0; i < vec.length; i++) {
                dot += vec[i] * q[i];
            }
            double cos = dot / (qNorm * vNorm);
            if (cos < props.getMinScore()) {
                continue;
            }
            hits.add(new VectorHit(v.getId(), cos));
        }
        hits.sort((a, b) -> Double.compare(b.score(), a.score()));
        return hits.size() > topN ? new ArrayList<>(hits.subList(0, topN)) : hits;
    }

    /** 为缺少当前模型向量的切片补齐向量（启动时后台执行；失败抛异常由调用方记录） */
    public int backfill() {
        if (!enabled()) {
            return 0;
        }
        int total = 0;
        int guard = 0;
        while (guard++ < 1000) {
            List<KbChunk> missing = chunkMapper.listMissingVectors(client.model(), 50);
            if (missing == null || missing.isEmpty()) {
                break;
            }
            total += embedAndStore(missing);
        }
        return total;
    }

    /** 为指定知识库全部切片重新生成向量（返回切片总数，失败抛异常） */
    public int reindexKb(Long kbId) {
        if (!enabled()) {
            throw new BizException("向量服务未启用，请检查 app.embedding 配置");
        }
        List<KbChunk> chunks = chunkMapper.listByKb(kbId);
        if (chunks == null || chunks.isEmpty()) {
            return 0;
        }
        // 先清空该库旧模型向量，避免切换模型后新旧混杂（新向量写回后模型名一致）
        chunkMapper.clearVectorsByKb(kbId);
        return embedAndStore(chunks);
    }

    public int countMissing() {
        if (!enabled()) {
            return 0;
        }
        return chunkMapper.countMissing(client.model());
    }

    public Map<String, Object> status() {
        Map<String, Object> m = new HashMap<>();
        m.put("enabled", enabled());
        m.put("model", client.model());
        m.put("dim", 0);
        return m;
    }

    // ---------------- 向量字节编解码（float32 小端） ----------------

    static byte[] pack(float[] vec) {
        ByteBuffer buf = ByteBuffer.allocate(vec.length * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (float f : vec) {
            buf.putFloat(f);
        }
        return buf.array();
    }

    static float[] unpack(byte[] bytes) {
        int n = bytes.length / 4;
        float[] vec = new float[n];
        ByteBuffer buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < n; i++) {
            vec[i] = buf.getFloat();
        }
        return vec;
    }

    private static double norm(float[] vec) {
        double s = 0;
        for (float f : vec) {
            s += (double) f * f;
        }
        return Math.sqrt(s);
    }
}
