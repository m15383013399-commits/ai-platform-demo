package com.aiplatform.prompt.entity;

import lombok.Data;

import java.time.LocalDateTime;

/** 提示词版本快照（ai_prompt_version）：每次内容变更 / 回滚新增一条，不覆盖历史 */
@Data
public class PromptVersion {
    private Long id;
    private Long promptId;
    private Integer version;
    private String content;
    private String changeNote;
    private Long createdBy;
    private String createdByName;
    private LocalDateTime createdAt;
}
