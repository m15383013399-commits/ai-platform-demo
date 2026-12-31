package com.aiplatform.prompt.dto;

import lombok.Data;

/** 提示词模板新建 / 编辑请求 */
@Data
public class PromptReq {
    private String code;
    private String name;
    private String scene;
    private String description;
    private String content;
    private Integer status;
    /** 本次变更说明（选填，写入版本历史） */
    private String changeNote;
}
