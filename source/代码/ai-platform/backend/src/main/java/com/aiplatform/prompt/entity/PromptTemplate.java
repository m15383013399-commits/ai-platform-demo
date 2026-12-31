package com.aiplatform.prompt.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 提示词模板（P4 提示词管理）：支持 {{变量}}、版本历史、Skill 打包导出 / 导入。
 * 内容每次变更都会在 ai_prompt_version 留一份快照。
 */
@Data
public class PromptTemplate {
    private Long id;
    private Long orgId;
    private String code;
    private String name;
    /** 适用场景：AGENT / QA / WORKFLOW / JUDGE / OTHER */
    private String scene;
    private String description;
    private String content;
    /** 当前版本号，从 1 开始，内容变更时 +1 */
    private Integer version;
    /** 1 启用 / 0 停用 */
    private Integer status;
    private Long createdBy;
    private Long updatedBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
