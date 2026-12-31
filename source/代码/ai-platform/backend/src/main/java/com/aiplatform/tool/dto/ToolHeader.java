package com.aiplatform.tool.dto;

import lombok.Data;

/** HTTP 工具请求头：存储时 value 为密文（enc:v1: 开头）；VO 返回时 value 为空并附带 hasValue / maskedValue */
@Data
public class ToolHeader {
    private String name;
    private String value;
    /** 仅返回给前端：是否已保存过值（有值则编辑时留空表示保持原值） */
    private Boolean hasValue;
    /** 仅返回给前端：脱敏展示，不暴露明文 */
    private String maskedValue;
}
