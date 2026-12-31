package com.aiplatform.mcp.dto;

import lombok.Data;

/** MCP 连接测试结果 */
@Data
public class McpTestVO {
    private Boolean ok;
    private String serverName;
    private String protocolVersion;
    private Integer toolCount;
    private Integer durationMs;
    private String message;
}
