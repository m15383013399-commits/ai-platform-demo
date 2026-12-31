package com.aiplatform.prompt.dto;

import lombok.Data;

import java.util.List;

/** 提示词渲染结果：未提供值的变量保留占位符并列在 missing 中 */
@Data
public class PromptRenderVO {
    private String rendered;
    private List<String> variables;
    private List<String> missing;
}
