package com.aiplatform.knowledge.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class KbChunk {
    private Long id;
    private Long docId;
    private Long kbId;
    private Long orgId;
    private Integer seq;
    private String section;
    private String chunkType;
    private String content;
    private Integer charCount;
    private LocalDateTime createdAt;
}
