package com.aiplatform.tool.dto;

import lombok.Data;

import java.util.List;

/** 工具新建 / 编辑入参 */
@Data
public class ToolReq {
    private Long orgId;
    private String code;
    private String name;
    private String description;
    /** HTTP（默认）/ BUILTIN（内置工具仅允许改名称、说明、状态）/ AGENT（智能体作为工具） */
    private String type;
    /** AGENT 工具：绑定的目标智能体 id */
    private Long agentId;
    private String url;
    private String method;
    private List<ToolHeader> headers;
    private List<ToolParam> params;
    private Integer status;
}
