package com.aiplatform.mcp.dto;

import com.aiplatform.tool.dto.ToolHeader;
import lombok.Data;

import java.util.List;

/** MCP 服务新建 / 编辑入参；测试连接时带上 id 可复用已保存的认证信息 */
@Data
public class McpServerReq {
    private Long id;
    private Long orgId;
    private String name;
    /** Streamable HTTP 端点，如 https://host/mcp */
    private String endpoint;
    /** NONE / BEARER / HEADER */
    private String authType;
    /** BEARER 令牌明文；编辑时留空表示保持原值 */
    private String token;
    /** HEADER 自定义请求头；value 留空表示保持原值（按 name 匹配） */
    private List<ToolHeader> headers;
    private Integer status;
}
