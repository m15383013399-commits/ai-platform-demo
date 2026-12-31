package com.aiplatform.prompt.dto;

import lombok.Data;

import java.util.Map;

/** 提示词渲染请求：content 直接给内容（编辑器预览），否则按 id + 可选 version 取模板内容 */
@Data
public class PromptRenderReq {
    private Long id;
    /** 指定历史版本；为空取模板当前版本 */
    private Integer version;
    private String content;
    private Map<String, String> variables;
}
