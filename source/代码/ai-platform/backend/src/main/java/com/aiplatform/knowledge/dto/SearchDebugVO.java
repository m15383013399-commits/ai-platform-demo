package com.aiplatform.knowledge.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 检索调试信息：本次生效参数 + 各阶段耗时与明细（检索测试页「调试面板」用）。
 * stage: {name, label, ok, ms, detail:{...}}；ok=true 正常，false 表示该阶段关闭或降级。
 */
@Data
public class SearchDebugVO {
    private Map<String, Object> params = new LinkedHashMap<>();
    private List<Map<String, Object>> stages = new ArrayList<>();
    private long totalMs;

    public void stage(String name, String label, boolean ok, long ms, Map<String, Object> detail) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("name", name);
        s.put("label", label);
        s.put("ok", ok);
        s.put("ms", ms);
        s.put("detail", detail == null ? new LinkedHashMap<>() : detail);
        stages.add(s);
    }
}
