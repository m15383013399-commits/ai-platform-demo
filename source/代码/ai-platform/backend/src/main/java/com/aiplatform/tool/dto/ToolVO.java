package com.aiplatform.tool.dto;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/** 工具配置返回（不暴露内部实现细节，仅页面需要的配置） */
@Data
public class ToolVO {
    private Long id;
    private Long orgId;
    private String orgName;
    private String code;
    private String name;
    private String description;
    private String type;
    private String url;
    private String method;
    private List<ToolHeader> headers;
    private List<ToolParam> params;
    private Integer status;
    private Boolean builtin;
    /** MCP 工具：所属 MCP 服务 id / 名称 / 服务端原始工具名 */
    private Long serverId;
    private String serverName;
    private String remoteName;
    /** AGENT 工具：绑定的目标智能体 id / 名称 */
    private Long agentId;
    private String agentName;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
