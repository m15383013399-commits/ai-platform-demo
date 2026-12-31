package com.aiplatform.eval.dto;

import lombok.Data;

/** 评测用例「期望切片」展示/选择用的切片摘要（kb_chunk + kb_document） */
@Data
public class ChunkBriefVO {
    private Long id;
    private Long docId;
    private String docName;
    private Integer seq;
    private String section;
    private String chunkType;
    private String content;
}
