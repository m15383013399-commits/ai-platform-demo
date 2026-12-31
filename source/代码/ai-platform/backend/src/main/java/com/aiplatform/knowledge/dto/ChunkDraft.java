package com.aiplatform.knowledge.dto;

/** 切片草稿：块类型 TEXT / TABLE，section 为章节路径 */
public record ChunkDraft(String section, String chunkType, String content) {
}
