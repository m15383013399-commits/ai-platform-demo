package com.aiplatform.tool.service;

import com.aiplatform.common.BizException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * HTTP 工具出网守卫（SSRF 防护）。
 *
 * 规则：
 * 1. 仅允许 http / https（调用方已校验）；
 * 2. app.tool.http.allowed-hosts 非空时，仅允许白名单主机（逗号分隔，支持精确主机、*.example.com、.example.com）；
 *    白名单中的主机视为显式信任，可访问内网 / 本机地址（用于企业内网接口或联调）；
 * 3. 未配置白名单且 app.tool.http.block-private=true（默认）时，保存配置阶段拦截 localhost / 内网字面量 IP，
 *    请求前解析 DNS 并拦截任何解析到内网 / 回环 / 链路本地 / 保留地址的结果。
 *
 * 说明：DNS 校验与真正建连之间仍存在 DNS Rebinding 的理论窗口；不跟随重定向由 HttpClient 保证。
 */
@Slf4j
@Component
public class ToolHttpGuard {

    private final boolean blockPrivate;
    private final List<String> allowedHosts;

    public ToolHttpGuard(@Value("${app.tool.http.block-private:true}") boolean blockPrivate,
                         @Value("${app.tool.http.allowed-hosts:}") String allowedHosts) {
        this.blockPrivate = blockPrivate;
        this.allowedHosts = parseAllowedHosts(allowedHosts);
    }

    /** 保存配置时的静态校验（不做 DNS 解析）：白名单 + 主机名字面量 / 本地主机名 */
    public void validateConfigUrl(URI uri) {
        String host = cleanHost(uri.getHost());
        if (!StringUtils.hasText(host)) {
            throw new BizException("请求地址缺少主机名");
        }
        if (!allowedHosts.isEmpty()) {
            if (!matchesWhitelist(host)) {
                throw new BizException("请求主机不在出网白名单内：" + host + "（app.tool.http.allowed-hosts）");
            }
            // 白名单主机显式信任
            return;
        }
        if (!blockPrivate) {
            return;
        }
        if (isInternalHostname(host)) {
            throw new BizException("禁止访问内网或本地地址：" + host);
        }
        InetAddress literal = parseLiteral(host);
        if (literal != null && isBlockedAddress(literal)) {
            throw new BizException("禁止访问内网或本地地址：" + host);
        }
    }

    /** 请求前校验：白名单 + DNS 解析后逐个地址检查（防止域名指向内网 / 回环） */
    public void checkBeforeRequest(URI uri) {
        String host = cleanHost(uri.getHost());
        if (!StringUtils.hasText(host)) {
            throw new BizException("请求地址缺少主机名");
        }
        if (!allowedHosts.isEmpty()) {
            if (!matchesWhitelist(host)) {
                throw new BizException("请求主机不在出网白名单内：" + host + "（app.tool.http.allowed-hosts）");
            }
            // 白名单主机显式信任，跳过内网地址检查
            return;
        }
        if (!blockPrivate) {
            return;
        }
        InetAddress[] addrs;
        try {
            addrs = InetAddress.getAllByName(host);
        } catch (UnknownHostException e) {
            throw new BizException("无法解析请求主机：" + host);
        }
        if (addrs == null || addrs.length == 0) {
            throw new BizException("无法解析请求主机：" + host);
        }
        for (InetAddress addr : addrs) {
            if (isBlockedAddress(addr)) {
                throw new BizException("禁止访问内网或本地地址：" + host + "（解析到 " + addr.getHostAddress() + "）");
            }
        }
    }

    /** 是否为内网 / 回环 / 链路本地 / 保留地址 */
    public boolean isBlockedAddress(InetAddress addr) {
        if (addr == null) {
            return true;
        }
        if (addr.isAnyLocalAddress() || addr.isLoopbackAddress() || addr.isLinkLocalAddress()
                || addr.isSiteLocalAddress() || addr.isMulticastAddress()) {
            return true;
        }
        byte[] b = addr.getAddress();
        if (addr instanceof Inet4Address) {
            return isBlockedV4(b);
        }
        if (addr instanceof Inet6Address) {
            // fc00::/7 唯一本地地址（ULA）
            if ((b[0] & 0xFE) == 0xFC) {
                return true;
            }
            // IPv4-mapped IPv6：::ffff:a.b.c.d
            if (isMappedV4(b, 0)) {
                return isBlockedV4(new byte[]{b[12], b[13], b[14], b[15]});
            }
            // NAT64：64:ff9b::/96
            if (isNat64(b)) {
                return isBlockedV4(new byte[]{b[12], b[13], b[14], b[15]});
            }
            // 2001:db8::/32 文档保留
            if ((b[0] & 0xFF) == 0x20 && (b[1] & 0xFF) == 0x01 && (b[2] & 0xFF) == 0x0D && (b[3] & 0xFF) == 0xB8) {
                return true;
            }
            return false;
        }
        return false;
    }

    private boolean isBlockedV4(byte[] b) {
        int a0 = b[0] & 0xFF;
        int a1 = b[1] & 0xFF;
        int a2 = b[2] & 0xFF;
        if (a0 == 0 || a0 == 10 || a0 == 127) {
            return true; // 0.0.0.0/8、10/8、127/8
        }
        if (a0 == 100 && a1 >= 64 && a1 <= 127) {
            return true; // 100.64/10 CGNAT
        }
        if (a0 == 169 && a1 == 254) {
            return true; // 169.254/16 链路本地（含云元数据地址）
        }
        if (a0 == 172 && a1 >= 16 && a1 <= 31) {
            return true; // 172.16/12
        }
        if (a0 == 192 && a1 == 168) {
            return true; // 192.168/16
        }
        if (a0 == 192 && a1 == 0 && (a2 == 0 || a2 == 2)) {
            return true; // 192.0.0.0/24、192.0.2.0/24
        }
        if (a0 == 198 && (a1 == 18 || a1 == 19)) {
            return true; // 198.18/15 基准测试
        }
        if (a0 == 198 && a1 == 51 && a2 == 100) {
            return true; // TEST-NET-2
        }
        if (a0 == 203 && a1 == 0 && a2 == 113) {
            return true; // TEST-NET-3
        }
        return a0 >= 224; // 组播 + 保留（224/4、240/4）
    }

    private boolean isMappedV4(byte[] b, int offset) {
        if (b.length < offset + 16) {
            return false;
        }
        for (int i = 0; i < 10; i++) {
            if (b[offset + i] != 0) {
                return false;
            }
        }
        return (b[offset + 10] & 0xFF) == 0xFF && (b[offset + 11] & 0xFF) == 0xFF;
    }

    private boolean isNat64(byte[] b) {
        if ((b[0] & 0xFF) != 0x00 || (b[1] & 0xFF) != 0x64 || (b[2] & 0xFF) != 0xFF || (b[3] & 0xFF) != 0x9B) {
            return false;
        }
        for (int i = 4; i < 12; i++) {
            if (b[i] != 0) {
                return false;
            }
        }
        return true;
    }

    private List<String> parseAllowedHosts(String raw) {
        List<String> out = new ArrayList<>();
        if (!StringUtils.hasText(raw)) {
            return out;
        }
        for (String s : raw.split(",")) {
            String h = cleanHost(s);
            if (!h.isEmpty() && !out.contains(h)) {
                out.add(h);
            }
        }
        return out;
    }

    private boolean matchesWhitelist(String host) {
        for (String p : allowedHosts) {
            if (p.equals(host)) {
                return true;
            }
            if (p.startsWith("*.")) {
                String suffix = p.substring(1); // ".example.com"
                if (host.endsWith(suffix) && host.length() > suffix.length()) {
                    return true;
                }
            } else if (p.startsWith(".")) {
                if (host.endsWith(p) && host.length() > p.length()) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isInternalHostname(String host) {
        return host.equals("localhost")
                || host.equals("localhost.localdomain")
                || host.equals("ip6-localhost")
                || host.equals("metadata.google.internal")
                || host.endsWith(".localhost")
                || host.endsWith(".local")
                || host.endsWith(".internal");
    }

    /** 仅解析字面量 IP（IPv4 点分 / IPv6），不做 DNS 解析 */
    private InetAddress parseLiteral(String host) {
        boolean v4 = host.matches("^\\d{1,3}(\\.\\d{1,3}){3}$");
        boolean v6 = host.contains(":");
        if (!v4 && !v6) {
            return null;
        }
        try {
            return InetAddress.getByName(host);
        } catch (Exception e) {
            return null;
        }
    }

    private String cleanHost(String h) {
        if (h == null) {
            return "";
        }
        String s = h.trim();
        if (s.startsWith("[") && s.endsWith("]")) {
            s = s.substring(1, s.length() - 1);
        }
        while (s.endsWith(".")) {
            s = s.substring(0, s.length() - 1);
        }
        return s.toLowerCase(Locale.ROOT);
    }
}
