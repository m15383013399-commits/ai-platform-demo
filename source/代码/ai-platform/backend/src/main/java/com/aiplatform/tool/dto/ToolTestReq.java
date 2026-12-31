package com.aiplatform.tool.dto;

import lombok.Data;

import java.util.Map;

/** 页面测试调用入参：按工具参数定义传值 */
@Data
public class ToolTestReq {
    private Map<String, Object> args;
}
