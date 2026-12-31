package com.aiplatform.knowledge.entity;

import lombok.Data;

/** kb_chunk 的向量列投影（避免列表查询把大字段带出来） */
@Data
public class KbChunkVector {
    private Long id;
    private byte[] embedding;
    private Integer embeddingDim;
}
