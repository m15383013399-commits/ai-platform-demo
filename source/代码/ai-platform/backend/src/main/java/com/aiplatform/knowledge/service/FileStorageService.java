package com.aiplatform.knowledge.service;

import com.aiplatform.common.BizException;
import com.aiplatform.knowledge.config.StorageProperties;
import io.minio.BucketExistsArgs;
import io.minio.GetObjectArgs;
import io.minio.GetObjectResponse;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.errors.ErrorResponseException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import okhttp3.OkHttpClient;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.ByteArrayInputStream;
import java.time.Duration;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * 源文件对象存储（MinIO）。只负责字节的存取，元数据仍由 kb_document 维护。
 * bucket 私有，浏览器不直连 MinIO，下载走后端鉴权接口。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FileStorageService {

    private final StorageProperties props;

    private volatile MinioClient client;
    private volatile boolean bucketReady;

    public boolean enabled() {
        return props.isEnabled()
                && StringUtils.hasText(props.getEndpoint())
                && StringUtils.hasText(props.getAccessKey())
                && StringUtils.hasText(props.getSecretKey())
                && StringUtils.hasText(props.getBucket());
    }

    public String endpoint() {
        return props.getEndpoint();
    }

    public String bucket() {
        return props.getBucket();
    }

    private MinioClient client() {
        MinioClient c = client;
        if (c == null) {
            synchronized (this) {
                c = client;
                if (c == null) {
                    int timeout = Math.max(2, props.getTimeoutSeconds());
                    OkHttpClient http = new OkHttpClient.Builder()
                            .connectTimeout(Duration.ofSeconds(timeout))
                            .readTimeout(Duration.ofSeconds(timeout))
                            .writeTimeout(Duration.ofSeconds(timeout))
                            .build();
                    c = MinioClient.builder()
                            .endpoint(props.getEndpoint())
                            .credentials(props.getAccessKey(), props.getSecretKey())
                            .httpClient(http)
                            .build();
                    client = c;
                }
            }
        }
        return c;
    }

    private void ensureBucket() throws Exception {
        if (bucketReady) {
            return;
        }
        synchronized (this) {
            if (bucketReady) {
                return;
            }
            MinioClient c = client();
            boolean exists = c.bucketExists(BucketExistsArgs.builder().bucket(props.getBucket()).build());
            if (!exists) {
                c.makeBucket(MakeBucketArgs.builder().bucket(props.getBucket()).region(props.getRegion()).build());
                log.info("minio bucket created: {}", props.getBucket());
            }
            bucketReady = true;
        }
    }

    /** 生成对象 key：kb/{kbId}/{yyyyMM}/{uuid}.{ext}（不用原始文件名，规避中文/路径穿越/重名） */
    public String newKey(Long kbId, String ext) {
        String month = YearMonth.now().format(DateTimeFormatter.ofPattern("yyyyMM"));
        return "kb/" + kbId + "/" + month + "/" + UUID.randomUUID().toString().replace("-", "") + "." + ext;
    }

    /** 上传字节；失败抛 BizException（调用方决定是否降级） */
    public void put(String key, byte[] bytes, String contentType) {
        if (!enabled()) {
            throw new BizException("源文件存储未启用（app.storage.enabled=false）");
        }
        try {
            ensureBucket();
            client().putObject(PutObjectArgs.builder()
                    .bucket(props.getBucket())
                    .object(key)
                    .stream(new ByteArrayInputStream(bytes), bytes.length, -1)
                    .contentType(StringUtils.hasText(contentType) ? contentType : "application/octet-stream")
                    .build());
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException("源文件存储失败（MinIO " + props.getEndpoint() + "）：" + rootMessage(e));
        }
    }

    /** 下载字节；对象不存在/服务不可用抛 BizException */
    public byte[] get(String key) {
        if (!enabled()) {
            throw new BizException("源文件存储未启用（app.storage.enabled=false）");
        }
        if (!StringUtils.hasText(key)) {
            throw new BizException("该文档没有保存源文件");
        }
        try (GetObjectResponse resp = client().getObject(GetObjectArgs.builder()
                .bucket(props.getBucket())
                .object(key)
                .build())) {
            return resp.readAllBytes();
        } catch (ErrorResponseException e) {
            String code = e.errorResponse() == null ? "" : e.errorResponse().code();
            if ("NoSuchKey".equals(code) || "NoSuchObject".equals(code)) {
                throw new BizException("源文件不存在（可能已被清理），仅可查看解析文本");
            }
            throw new BizException("读取源文件失败：" + rootMessage(e));
        } catch (Exception e) {
            throw new BizException("读取源文件失败（MinIO " + props.getEndpoint() + "）：" + rootMessage(e));
        }
    }

    /** 删除对象：不存在视为成功；其他失败只记日志由调用方决定 */
    public void deleteQuietly(String key) {
        if (!enabled() || !StringUtils.hasText(key)) {
            return;
        }
        try {
            ensureBucket();
            client().removeObject(RemoveObjectArgs.builder()
                    .bucket(props.getBucket())
                    .object(key)
                    .build());
        } catch (Exception e) {
            log.warn("minio remove object failed (key={}): {}", key, rootMessage(e));
        }
    }

    private static String rootMessage(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        String msg = t.getMessage();
        return StringUtils.hasText(msg) ? msg : t.getClass().getSimpleName();
    }
}
