package com.aiplatform.prompt.dto;

import lombok.Data;

import java.time.LocalDateTime;

/** 提示词版本快照视图 */
@Data
public class PromptVersionVO {
    private Long id;
    private Integer version;
    private String content;
    private String changeNote;
    private String createdByName;
    private LocalDateTime createdAt;
    /** 是否为模板当前生效版本 */
    private Boolean current;
}
