package com.aiplatform.prompt.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

import java.util.List;

/** Skill 包清单（skill.json）：自描述格式，便于导出 / 导入与跨平台分享 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class SkillManifest {
    /** 固定标识：ai-platform-skill */
    private String format;
    private Integer formatVersion;
    private String code;
    private String name;
    /** AGENT / QA / WORKFLOW / JUDGE / OTHER */
    private String scene;
    private String description;
    /** 导出时模板的版本号（仅作参考） */
    private Integer version;
    private String content;
    private List<String> variables;
    private String exportedAt;
    private String exporter;
}
