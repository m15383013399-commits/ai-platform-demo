package com.aiplatform.mcp.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * MCP 服务（外部 Model Context Protocol 服务端）：按配置拉取工具列表（tools/list）并同步为 tool_def（type=MCP）。
 * 认证信息统一以 enc:v1: 前缀密文存于 auth_enc：BEARER 存令牌密文；HEADER 存请求头 JSON 数组密文。
 */
@Data
public class McpServer {
    private Long id;
    private Long orgId;
    private String name;
    /** 传输方式：HTTP = Streamable HTTP（MCP 2025+，当前唯一支持） */
    private String transport;
    /** MCP 端点（Streamable HTTP，如 https://host/mcp） */
    private String endpoint;
    /** 认证方式：NONE / BEARER / HEADER */
    private String authType;
    /** 认证密文（enc:v1: 前缀）：BEARER 存令牌；HEADER 存请求头 JSON 数组密文 */
    private String authEnc;
    private Integer status;
    private LocalDateTime lastSyncAt;
    private String lastError;
    private Long createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
