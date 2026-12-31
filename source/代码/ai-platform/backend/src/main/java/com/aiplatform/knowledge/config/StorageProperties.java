package com.aiplatform.knowledge.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 知识库源文件存储配置：MinIO（S3 兼容）。
 * 上传文档时原始文件存入 bucket，kb_document.storage_key 记录对象 key；
 * 未启用 / MinIO 不可用时降级为只存解析文本与切片（不阻断上传，响应 storageKey 为空）。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.storage")
public class StorageProperties {

    /** 是否启用源文件存储（关掉后只存解析文本与切片，不保存原文件） */
    private boolean enabled = true;

    /** MinIO S3 API 地址（后端调用用） */
    private String endpoint = "http://localhost:9000";

    /** MinIO Web 控制台地址（仅用于页面提示/运维，可留空） */
    private String consoleUrl = "http://localhost:9001";

    private String accessKey = "aiplatform";

    private String secretKey = "AiPlatform@2026";

    private String bucket = "ai-platform";

    private String region = "us-east-1";

    /** 连接 / 读写超时（秒） */
    private int timeoutSeconds = 15;

    /** 单文件上限（字节），与上传校验保持一致即可 */
    private long maxFileBytes = 10L * 1024 * 1024;
}
