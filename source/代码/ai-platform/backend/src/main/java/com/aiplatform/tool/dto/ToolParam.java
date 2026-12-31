package com.aiplatform.tool.dto;

import lombok.Data;

/** 工具参数定义（生成模型可见的 JSON Schema） */
@Data
public class ToolParam {
    private String name;
    /** string / integer / number / boolean */
    private String type;
    private String description;
    private Boolean required;
}
