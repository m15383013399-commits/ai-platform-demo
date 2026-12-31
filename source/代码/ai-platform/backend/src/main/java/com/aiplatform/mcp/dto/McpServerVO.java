package com.aiplatform.mcp.dto;

import com.aiplatform.tool.dto.ToolHeader;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/** MCP 服务返回（不暴露令牌明文） */
@Data
public class McpServerVO {
    private Long id;
    private Long orgId;
    private String orgName;
    private String name;
    /** 传输方式：HTTP（Streamable HTTP） */
    private String transport;
    private String endpoint;
    private String authType;
    /** 是否已保存认证信息 */
    private Boolean hasToken;
    /** 请求头（仅 HEADER 认证时有值；value 恒为空，hasValue/maskedValue 表示是否已保存） */
    private List<ToolHeader> headers;
    private Integer status;
    private LocalDateTime lastSyncAt;
    private String lastError;
    private Integer toolCount;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
