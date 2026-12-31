package com.aiplatform.auth;

import com.aiplatform.common.BizException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 极简 JWT（HS256）：自签自验，不引第三方 JWT 库。
 * 密钥与过期时间来自 app.jwt.*；typ=access 为访问令牌，typ=refresh 为刷新令牌（仅用于 /api/auth/refresh，不能当访问令牌用）。
 */
@Service
public class TokenService {

    public static final String TYPE_ACCESS = "access";
    public static final String TYPE_REFRESH = "refresh";

    private static final Base64.Encoder B64_ENC = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64_DEC = Base64.getUrlDecoder();

    private final ObjectMapper om;
    private final byte[] secret;
    private final long expireSeconds;
    private final long refreshExpireSeconds;

    public TokenService(ObjectMapper om,
                        @Value("${app.jwt.secret}") String secret,
                        @Value("${app.jwt.expire-hours:12}") long expireHours,
                        @Value("${app.jwt.refresh-expire-days:7}") long refreshExpireDays) {
        this.om = om;
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        this.expireSeconds = expireHours * 3600;
        this.refreshExpireSeconds = refreshExpireDays * 86400;
    }

    /** 访问令牌（默认 typ=access，兼容旧 token：旧 token 无 typ 字段按 access 处理） */
    public String create(Long userId, String username) {
        return build(userId, username, TYPE_ACCESS, expireSeconds);
    }

    /** 刷新令牌（typ=refresh，有效期 app.jwt.refresh-expire-days 天） */
    public String createRefresh(Long userId, String username) {
        return build(userId, username, TYPE_REFRESH, refreshExpireSeconds);
    }

    private String build(Long userId, String username, String type, long ttlSeconds) {
        long now = System.currentTimeMillis() / 1000;
        Map<String, Object> header = new LinkedHashMap<>();
        header.put("alg", "HS256");
        header.put("typ", "JWT");
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sub", userId);
        payload.put("username", username);
        payload.put("typ", type);
        payload.put("jti", java.util.UUID.randomUUID().toString().replace("-", ""));
        payload.put("iat", now);
        payload.put("exp", now + ttlSeconds);
        try {
            String h = B64_ENC.encodeToString(om.writeValueAsBytes(header));
            String p = B64_ENC.encodeToString(om.writeValueAsBytes(payload));
            return h + "." + p + "." + sign(h + "." + p);
        } catch (Exception e) {
            throw new IllegalStateException("token create failed", e);
        }
    }

    public Payload parse(String token) {
        if (token == null || token.isBlank()) {
            throw new BizException("token 格式错误");
        }
        String[] parts = token.split("\\.");
        if (parts.length != 3) {
            throw new BizException("token 格式错误");
        }
        String expected = sign(parts[0] + "." + parts[1]);
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                parts[2].getBytes(StandardCharsets.UTF_8))) {
            throw new BizException("token 签名无效");
        }
        try {
            Map<?, ?> body = om.readValue(B64_DEC.decode(parts[1]), Map.class);
            long exp = ((Number) body.get("exp")).longValue();
            if (exp * 1000 < System.currentTimeMillis()) {
                throw new BizException("token 已过期");
            }
            Object typ = body.get("typ");
            String type = typ == null ? TYPE_ACCESS : String.valueOf(typ);
            return new Payload(((Number) body.get("sub")).longValue(),
                    String.valueOf(body.get("username")),
                    String.valueOf(body.get("jti")),
                    exp,
                    type);
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException("token 解析失败");
        }
    }

    private String sign(String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return B64_ENC.encodeToString(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("token sign failed", e);
        }
    }

    public record Payload(Long userId, String username, String jti, long exp, String type) {
        public boolean isRefresh() {
            return TYPE_REFRESH.equals(type);
        }
    }
}
