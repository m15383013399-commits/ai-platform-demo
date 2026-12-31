package com.aiplatform.tool.dto;

import lombok.Data;

import java.util.LinkedHashMap;
import java.util.Map;

/** 一次工具调用的结果快照（对话返回 / 消息保存 / 页面测试共用） */
@Data
public class ToolCallFact {
    private Long toolId;
    private String toolCode;
    private String toolName;
    private Map<String, Object> args = new LinkedHashMap<>();
    private String result;
    private String status;
    private String errorMsg;
    private Integer durationMs;
    /** 触发来源：AUTO 模型自动 / MANUAL 人工引用 / TEST 页面测试 */
    private String triggerSource;
}
