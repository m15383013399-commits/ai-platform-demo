package com.aiplatform.prompt.dto;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/** 提示词模板视图：附带从 content 中解析出的变量名列表 */
@Data
public class PromptVO {
    private Long id;
    private Long orgId;
    private String code;
    private String name;
    private String scene;
    private String description;
    private String content;
    private Integer version;
    private Integer status;
    private List<String> variables;
    private Long createdBy;
    private Long updatedBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
