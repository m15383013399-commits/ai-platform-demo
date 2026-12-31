package com.aiplatform.mcp.dto;

import lombok.Data;

import java.util.List;
import java.util.Map;

/** MCP 工具同步结果 */
@Data
public class McpSyncVO {
    /** 服务端 tools/list 返回的工具数（超过上限时取上限） */
    private Integer total;
    /** 新增工具数 */
    private Integer created;
    /** 更新（已存在）工具数 */
    private Integer updated;
    /** 服务端已不存在的工具被停用数 */
    private Integer disabled;
    /** 同步后的工具简表（id / code / name / remoteName / status） */
    private List<Map<String, Object>> tools;
}
