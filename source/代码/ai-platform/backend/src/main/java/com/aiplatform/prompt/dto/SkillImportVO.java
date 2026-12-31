package com.aiplatform.prompt.dto;

import lombok.Data;

/** Skill 包导入结果：编码冲突时自动追加后缀并标记 codeRenamed */
@Data
public class SkillImportVO {
    private PromptVO prompt;
    private boolean codeRenamed;
    private String originalCode;
}
