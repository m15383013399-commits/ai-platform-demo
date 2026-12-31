package com.aiplatform.tool.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 工具定义：BUILTIN 为代码内置工具（知识库检索 / 本体检索），HTTP 为可配置的外部接口工具。
 * org_id = 0 表示全局工具（内置工具），对所有组织可见。
 */
@Data
public class ToolDef {
    private Long id;
    private Long orgId;
    private String code;
    private String name;
    private String description;
    /** BUILTIN 内置 / HTTP 接口 / MCP（同步自 MCP 服务） */
    private String type;
    /** HTTP 配置 JSON：{url, method, headers:[{name,value}]} */
    private String configJson;
    /** 参数定义 JSON 数组：[{name,type,description,required}] */
    private String paramsJson;
    /** MCP 工具：所属 MCP 服务 id / 服务端原始工具名（非 MCP 为空） */
    private Long serverId;
    private String remoteName;
    private Integer status;
    private Long createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
