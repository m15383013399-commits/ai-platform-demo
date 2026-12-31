package com.aiplatform.knowledge.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class KbDocument {
    private Long id;
    private Long kbId;
    private Long orgId;
    private String name;
    private String fileType;
    private Long fileSize;
    private Integer charCount;
    private Integer chunkCount;
    /** 解析后的纯文本，仅详情接口返回 */
    private String rawText;
    /** MinIO 源文件对象 key；为空表示未保存源文件（存储未启用或上传时存储失败） */
    private String storageKey;
    /** 源文件 SHA-256（hex），用于完整性校验 */
    private String fileHash;
    private Integer status;
    private Long createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
