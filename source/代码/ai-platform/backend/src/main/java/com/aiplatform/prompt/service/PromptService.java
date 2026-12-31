package com.aiplatform.prompt.service;

import com.aiplatform.auth.LoginUser;
import com.aiplatform.auth.UserContext;
import com.aiplatform.common.BizException;
import com.aiplatform.prompt.dto.*;
import com.aiplatform.prompt.entity.PromptTemplate;
import com.aiplatform.prompt.entity.PromptVersion;
import com.aiplatform.prompt.mapper.PromptMapper;
import com.aiplatform.prompt.mapper.PromptVersionMapper;
import com.aiplatform.prompt.support.PromptTextUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * P4 提示词管理 + Skill 打包：
 * - 模板 CRUD，内容变更自动递增版本并写入 ai_prompt_version 快照，支持回滚（生成新版本，不丢历史）
 * - {{变量}} 渲染（未提供值的变量保留占位符并列入 missing）
 * - Skill 包导出（.skill.zip：skill.json + SKILL.md）/ 导入（zip / json / md），编码冲突自动追加 _2/_3 后缀
 */
@Service
@RequiredArgsConstructor
public class PromptService {

    public static final List<String> SCENES = List.of("AGENT", "QA", "WORKFLOW", "JUDGE", "OTHER");
    public static final String DEFAULT_SCENE = "AGENT";
    public static final String SKILL_FORMAT = "ai-platform-skill";
    public static final int SKILL_FORMAT_VERSION = 1;

    private static final int MAX_NAME = 64;
    private static final int MAX_DESC = 255;
    private static final int MAX_CONTENT = 8000;
    private static final int MAX_CHANGE_NOTE = 255;
    private static final long MAX_SKILL_BYTES = 2L * 1024 * 1024;
    private static final long MAX_ZIP_ENTRY_BYTES = 1024L * 1024;
    private static final int MAX_ZIP_ENTRIES = 64;
    private static final Pattern CODE_PATTERN = Pattern.compile("^[A-Za-z][A-Za-z0-9_-]{1,63}$");

    private final PromptMapper promptMapper;
    private final PromptVersionMapper versionMapper;
    private final ObjectMapper om;

    /** 导出的 Skill 包文件 */
    public record SkillFile(String filename, byte[] bytes) {
    }

    // ---------- 模板查询 / CRUD ----------

    public List<PromptVO> list(String keyword, String scene, Integer status) {
        String kw = StringUtils.hasText(keyword) ? keyword.trim() : null;
        if (kw != null && kw.length() > 100) {
            kw = kw.substring(0, 100);
        }
        String sc = StringUtils.hasText(scene) ? scene.trim().toUpperCase(Locale.ROOT) : null;
        List<PromptTemplate> rows = promptMapper.search(kw, sc, status);
        List<PromptVO> out = new ArrayList<>(rows.size());
        for (PromptTemplate p : rows) {
            out.add(toVO(p));
        }
        return out;
    }

    public PromptVO get(Long id) {
        return toVO(require(id));
    }

    @Transactional
    public PromptVO create(PromptReq req) {
        LoginUser user = UserContext.require();
        String code = req.getCode() == null ? "" : req.getCode().trim();
        if (!CODE_PATTERN.matcher(code).matches()) {
            throw new BizException("编码需以字母开头，仅支持字母、数字、下划线和短横线，2~64 位");
        }
        if (promptMapper.getByCode(code) != null) {
            throw new BizException("提示词编码已存在：" + code);
        }
        String name = requireName(req.getName());
        String scene = normalizeScene(req.getScene(), DEFAULT_SCENE);
        String desc = normalizeDesc(req.getDescription());
        String content = requireContent(req.getContent());
        String note = noteOrDefault(req.getChangeNote(), "初始版本");

        PromptTemplate p = new PromptTemplate();
        p.setOrgId(user.getOrgId() == null ? 0L : user.getOrgId());
        p.setCode(code);
        p.setName(name);
        p.setScene(scene);
        p.setDescription(desc);
        p.setContent(content);
        p.setVersion(1);
        p.setStatus(normalizeStatus(req.getStatus(), 1));
        p.setCreatedBy(user.getUserId());
        p.setUpdatedBy(user.getUserId());
        promptMapper.insert(p);
        addVersion(p.getId(), 1, content, note, user);
        return get(p.getId());
    }

    @Transactional
    public PromptVO update(Long id, PromptReq req) {
        LoginUser user = UserContext.require();
        PromptTemplate old = require(id);
        String name = requireName(req.getName());
        String scene = normalizeScene(req.getScene(), old.getScene());
        String desc = normalizeDesc(req.getDescription());
        String content = requireContent(req.getContent());

        int currentVersion = old.getVersion() == null ? 1 : old.getVersion();
        boolean contentChanged = !Objects.equals(old.getContent(), content);
        int newVersion = contentChanged ? currentVersion + 1 : currentVersion;
        String note = contentChanged ? noteOrDefault(req.getChangeNote(), "更新提示词内容") : null;

        old.setName(name);
        old.setScene(scene);
        old.setDescription(desc);
        old.setContent(content);
        old.setVersion(newVersion);
        old.setStatus(normalizeStatus(req.getStatus(), old.getStatus() == null ? 1 : old.getStatus()));
        old.setUpdatedBy(user.getUserId());
        promptMapper.update(old);
        if (contentChanged) {
            addVersion(id, newVersion, content, note, user);
        }
        return get(id);
    }

    @Transactional
    public void delete(Long id) {
        require(id);
        versionMapper.deleteByPrompt(id);
        promptMapper.delete(id);
    }

    // ---------- 版本历史 / 回滚 ----------

    public List<PromptVersionVO> versions(Long id) {
        PromptTemplate p = require(id);
        List<PromptVersion> rows = versionMapper.listByPrompt(id);
        List<PromptVersionVO> out = new ArrayList<>(rows.size());
        for (PromptVersion v : rows) {
            PromptVersionVO vo = new PromptVersionVO();
            vo.setId(v.getId());
            vo.setVersion(v.getVersion());
            vo.setContent(v.getContent());
            vo.setChangeNote(v.getChangeNote());
            vo.setCreatedByName(v.getCreatedByName());
            vo.setCreatedAt(v.getCreatedAt());
            vo.setCurrent(Objects.equals(v.getVersion(), p.getVersion()));
            out.add(vo);
        }
        return out;
    }

    @Transactional
    public PromptVO rollback(Long id, Integer version) {
        LoginUser user = UserContext.require();
        if (version == null) {
            throw new BizException("版本号不能为空");
        }
        PromptTemplate p = require(id);
        PromptVersion target = versionMapper.getByVersion(id, version);
        if (target == null) {
            throw new BizException("版本 v" + version + " 不存在");
        }
        if (Objects.equals(target.getContent(), p.getContent())) {
            throw new BizException("当前内容已与 v" + version + " 一致，无需回滚");
        }
        int nextVersion = (p.getVersion() == null ? 1 : p.getVersion()) + 1;
        p.setContent(target.getContent());
        p.setVersion(nextVersion);
        p.setUpdatedBy(user.getUserId());
        promptMapper.update(p);
        addVersion(id, nextVersion, target.getContent(), "回滚至 v" + version, user);
        return get(id);
    }

    // ---------- 渲染 ----------

    public PromptRenderVO render(PromptRenderReq req) {
        String content = null;
        if (StringUtils.hasText(req.getContent())) {
            content = req.getContent();
        } else if (req.getId() != null) {
            PromptTemplate p = require(req.getId());
            if (req.getVersion() != null && !Objects.equals(req.getVersion(), p.getVersion())) {
                PromptVersion v = versionMapper.getByVersion(req.getId(), req.getVersion());
                if (v == null) {
                    throw new BizException("版本 v" + req.getVersion() + " 不存在");
                }
                content = v.getContent();
            } else {
                content = p.getContent();
            }
        }
        if (content == null) {
            throw new BizException("请提供提示词内容或模板 ID");
        }
        if (content.length() > MAX_CONTENT * 2) {
            content = content.substring(0, MAX_CONTENT * 2);
        }
        return PromptTextUtils.render(content, req.getVariables());
    }

    // ---------- Skill 打包导出 ----------

    public SkillFile exportSkill(Long id) {
        LoginUser user = UserContext.get();
        PromptTemplate p = require(id);
        SkillManifest m = new SkillManifest();
        m.setFormat(SKILL_FORMAT);
        m.setFormatVersion(SKILL_FORMAT_VERSION);
        m.setCode(p.getCode());
        m.setName(p.getName());
        m.setScene(p.getScene());
        m.setDescription(p.getDescription() == null ? "" : p.getDescription());
        m.setVersion(p.getVersion() == null ? 1 : p.getVersion());
        m.setContent(p.getContent());
        m.setVariables(PromptTextUtils.extractVariables(p.getContent()));
        m.setExportedAt(LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
        m.setExporter(user == null ? null : actorName(user));

        String json;
        try {
            json = om.writerWithDefaultPrettyPrinter().writeValueAsString(m);
        } catch (Exception e) {
            throw new BizException("生成 skill.json 失败：" + e.getMessage());
        }
        String md = buildSkillMarkdown(m);
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("skill.json", json);
        entries.put("SKILL.md", md);
        byte[] zip = buildZip(entries);
        return new SkillFile(p.getCode() + "-v" + m.getVersion() + ".skill.zip", zip);
    }

    // ---------- Skill 导入 ----------

    @Transactional
    public SkillImportVO importSkill(byte[] bytes, String filename) {
        LoginUser user = UserContext.require();
        if (bytes == null || bytes.length == 0) {
            throw new BizException("请选择要导入的 Skill 包");
        }
        if (bytes.length > MAX_SKILL_BYTES) {
            throw new BizException("Skill 包不能超过 2MB");
        }
        SkillManifest manifest = parseSkillPackage(bytes, filename);
        String format = manifest.getFormat();
        if (StringUtils.hasText(format) && !SKILL_FORMAT.equals(format.trim())) {
            throw new BizException("不是有效的 Skill 包：format 应为 " + SKILL_FORMAT);
        }
        String name = requireName(manifest.getName());
        String content = requireContent(manifest.getContent());
        String desc = normalizeDesc(manifest.getDescription());
        String scene = normalizeScene(manifest.getScene(), DEFAULT_SCENE);
        int sourceVersion = manifest.getVersion() == null || manifest.getVersion() < 1 ? 1 : manifest.getVersion();
        String rawCode = manifest.getCode() == null ? null : manifest.getCode().trim();
        String baseCode = normalizeImportedCode(rawCode, name);
        String code = uniqueCode(baseCode);
        boolean renamed = StringUtils.hasText(rawCode) && !rawCode.equals(code);

        PromptTemplate p = new PromptTemplate();
        p.setOrgId(user.getOrgId() == null ? 0L : user.getOrgId());
        p.setCode(code);
        p.setName(name);
        p.setScene(scene);
        p.setDescription(desc);
        p.setContent(content);
        p.setVersion(1);
        p.setStatus(1);
        p.setCreatedBy(user.getUserId());
        p.setUpdatedBy(user.getUserId());
        promptMapper.insert(p);
        addVersion(p.getId(), 1, content, "从 Skill 包导入（原始版本 v" + sourceVersion + "）", user);

        SkillImportVO vo = new SkillImportVO();
        vo.setPrompt(get(p.getId()));
        vo.setCodeRenamed(renamed);
        vo.setOriginalCode(rawCode);
        return vo;
    }

    // ---------- 内部工具 ----------

    private PromptTemplate require(Long id) {
        if (id == null) {
            throw new BizException("提示词 ID 不能为空");
        }
        PromptTemplate p = promptMapper.get(id);
        if (p == null) {
            throw new BizException("提示词模板不存在");
        }
        return p;
    }

    private PromptVO toVO(PromptTemplate p) {
        PromptVO vo = new PromptVO();
        vo.setId(p.getId());
        vo.setOrgId(p.getOrgId());
        vo.setCode(p.getCode());
        vo.setName(p.getName());
        vo.setScene(p.getScene());
        vo.setDescription(p.getDescription());
        vo.setContent(p.getContent());
        vo.setVersion(p.getVersion());
        vo.setStatus(p.getStatus());
        vo.setVariables(PromptTextUtils.extractVariables(p.getContent()));
        vo.setCreatedBy(p.getCreatedBy());
        vo.setUpdatedBy(p.getUpdatedBy());
        vo.setCreatedAt(p.getCreatedAt());
        vo.setUpdatedAt(p.getUpdatedAt());
        return vo;
    }

    private void addVersion(Long promptId, int version, String content, String note, LoginUser user) {
        PromptVersion v = new PromptVersion();
        v.setPromptId(promptId);
        v.setVersion(version);
        v.setContent(content);
        v.setChangeNote(note);
        v.setCreatedBy(user.getUserId());
        v.setCreatedByName(actorName(user));
        versionMapper.insert(v);
    }

    private String actorName(LoginUser user) {
        return StringUtils.hasText(user.getRealName()) ? user.getRealName() : user.getUsername();
    }

    private String requireName(String raw) {
        String v = raw == null ? "" : raw.trim();
        if (v.isEmpty()) {
            throw new BizException("提示词名称不能为空");
        }
        if (v.length() > MAX_NAME) {
            throw new BizException("提示词名称不能超过 " + MAX_NAME + " 字");
        }
        return v;
    }

    private String requireContent(String raw) {
        String v = raw == null ? "" : raw.trim();
        if (v.isEmpty()) {
            throw new BizException("提示词内容不能为空");
        }
        if (v.length() > MAX_CONTENT) {
            throw new BizException("提示词内容不能超过 " + MAX_CONTENT + " 字");
        }
        return v;
    }

    private String normalizeDesc(String raw) {
        String v = raw == null ? "" : raw.trim();
        if (v.isEmpty()) {
            return null;
        }
        if (v.length() > MAX_DESC) {
            throw new BizException("说明不能超过 " + MAX_DESC + " 字");
        }
        return v;
    }

    private String normalizeScene(String raw, String fallback) {
        if (!StringUtils.hasText(raw)) {
            return StringUtils.hasText(fallback) ? fallback : DEFAULT_SCENE;
        }
        String v = raw.trim().toUpperCase(Locale.ROOT);
        if (!SCENES.contains(v)) {
            throw new BizException("场景只能是 " + String.join(" / ", SCENES));
        }
        return v;
    }

    private int normalizeStatus(Integer raw, int fallback) {
        if (raw == null) {
            return fallback;
        }
        return raw == 1 ? 1 : 0;
    }

    private String noteOrDefault(String raw, String def) {
        String v = raw == null ? "" : raw.trim();
        if (v.isEmpty()) {
            return def;
        }
        if (v.length() > MAX_CHANGE_NOTE) {
            throw new BizException("变更说明不能超过 " + MAX_CHANGE_NOTE + " 字");
        }
        return v;
    }

    private String normalizeImportedCode(String rawCode, String name) {
        if (StringUtils.hasText(rawCode)) {
            String s = rawCode.trim().replaceAll("[^A-Za-z0-9_-]", "-").replaceAll("-{2,}", "-");
            s = s.replaceAll("^-+|-+$", "");
            if (!s.isEmpty() && !Character.isLetter(s.charAt(0))) {
                s = "skill-" + s;
            }
            if (s.length() > 56) {
                s = s.substring(0, 56).replaceAll("-+$", "");
            }
            if (CODE_PATTERN.matcher(s).matches()) {
                return s;
            }
        }
        String slug = name == null ? "" : name.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        if (slug.length() >= 2 && Character.isLetter(slug.charAt(0))) {
            return slug.length() > 56 ? slug.substring(0, 56) : slug;
        }
        return "skill-" + (System.currentTimeMillis() / 1000 % 1000000);
    }

    private String uniqueCode(String base) {
        if (promptMapper.getByCode(base) == null) {
            return base;
        }
        for (int i = 2; i < 1000; i++) {
            String suffix = "_" + i;
            String stem = base.length() + suffix.length() > 64 ? base.substring(0, 64 - suffix.length()) : base;
            String candidate = stem + suffix;
            if (promptMapper.getByCode(candidate) == null) {
                return candidate;
            }
        }
        throw new BizException("无法生成唯一编码，请修改 Skill 包中的 code 后重试");
    }

    // ---------- Skill 文件构建 / 解析 ----------

    private byte[] buildZip(Map<String, String> entries) {
        try (ByteArrayOutputStream bos = new ByteArrayOutputStream(); ZipOutputStream zos = new ZipOutputStream(bos, StandardCharsets.UTF_8)) {
            for (Map.Entry<String, String> e : entries.entrySet()) {
                zos.putNextEntry(new ZipEntry(e.getKey()));
                zos.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }
            zos.finish();
            return bos.toByteArray();
        } catch (IOException e) {
            throw new BizException("生成 Skill 压缩包失败：" + e.getMessage());
        }
    }

    private String buildSkillMarkdown(SkillManifest m) {
        StringBuilder sb = new StringBuilder();
        sb.append("---\n");
        sb.append("name: ").append(yamlQuote(m.getName())).append('\n');
        sb.append("code: ").append(yamlQuote(m.getCode())).append('\n');
        sb.append("scene: ").append(yamlQuote(m.getScene())).append('\n');
        sb.append("version: ").append(m.getVersion()).append('\n');
        sb.append("description: ").append(yamlQuote(m.getDescription() == null ? "" : m.getDescription())).append('\n');
        sb.append("variables: [");
        List<String> vars = m.getVariables() == null ? List.of() : m.getVariables();
        for (int i = 0; i < vars.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(yamlQuote(vars.get(i)));
        }
        sb.append("]\n");
        sb.append("---\n\n");
        sb.append("# ").append(m.getName()).append("\n\n");
        if (StringUtils.hasText(m.getDescription())) {
            sb.append("> ").append(m.getDescription().replace('\n', ' ').trim()).append("\n\n");
        }
        sb.append("## 系统提示词\n\n").append(m.getContent()).append('\n');
        if (!vars.isEmpty()) {
            sb.append("\n## 变量\n\n");
            for (String v : vars) {
                sb.append("- `{{").append(v).append("}}`\n");
            }
        }
        return sb.toString();
    }

    private String yamlQuote(String s) {
        String v = s == null ? "" : s;
        String esc = v.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "");
        return "\"" + esc + "\"";
    }

    private SkillManifest parseSkillPackage(byte[] bytes, String filename) {
        String fn = filename == null ? "" : filename.toLowerCase(Locale.ROOT);
        boolean zipMagic = bytes.length >= 4 && bytes[0] == 'P' && bytes[1] == 'K'
                && (bytes[2] == 3 || bytes[2] == 5 || bytes[2] == 7)
                && (bytes[3] == 4 || bytes[3] == 6 || bytes[3] == 8);
        if (zipMagic) {
            Map<String, byte[]> entries = readZipEntries(bytes);
            String jsonName = null;
            byte[] json = null;
            byte[] md = null;
            for (Map.Entry<String, byte[]> e : entries.entrySet()) {
                String n = e.getKey().replace('\\', '/');
                String base = n.substring(n.lastIndexOf('/') + 1);
                if (base.equalsIgnoreCase("skill.json")) {
                    if (json == null || n.length() < jsonName.length()) {
                        json = e.getValue();
                        jsonName = n;
                    }
                } else if (base.equalsIgnoreCase("SKILL.md")) {
                    md = e.getValue();
                }
            }
            if (json != null) {
                return parseJsonManifest(new String(json, StandardCharsets.UTF_8));
            }
            if (md != null) {
                return parseMarkdownManifest(new String(md, StandardCharsets.UTF_8));
            }
            throw new BizException("压缩包内缺少 skill.json（或 SKILL.md）");
        }
        if (fn.endsWith(".zip")) {
            throw new BizException("压缩包格式无效或已损坏");
        }
        String text = stripBom(new String(bytes, StandardCharsets.UTF_8)).trim();
        if (text.startsWith("{")) {
            return parseJsonManifest(text);
        }
        if (text.startsWith("---") || text.contains("## 系统提示词")) {
            return parseMarkdownManifest(text);
        }
        throw new BizException("无法识别文件格式：请上传平台导出的 .skill.zip、skill.json 或 SKILL.md");
    }

    private Map<String, byte[]> readZipEntries(byte[] bytes) {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        long total = 0;
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                if (entries.size() >= MAX_ZIP_ENTRIES) {
                    throw new BizException("压缩包内文件数量过多");
                }
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                long size = 0;
                while ((n = zis.read(buf)) > 0) {
                    size += n;
                    total += n;
                    if (size > MAX_ZIP_ENTRY_BYTES || total > MAX_SKILL_BYTES) {
                        throw new BizException("Skill 包解压后内容过大");
                    }
                    bos.write(buf, 0, n);
                }
                entries.put(entry.getName(), bos.toByteArray());
            }
        } catch (BizException e) {
            throw e;
        } catch (IOException e) {
            throw new BizException("压缩包解析失败：" + e.getMessage());
        }
        return entries;
    }

    private SkillManifest parseJsonManifest(String text) {
        try {
            SkillManifest m = om.readValue(stripBom(text).trim(), SkillManifest.class);
            if (m == null) {
                throw new BizException("skill.json 内容为空");
            }
            return m;
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException("skill.json 解析失败：不是有效的 JSON");
        }
    }

    private SkillManifest parseMarkdownManifest(String raw) {
        String s = stripBom(raw).replace("\r\n", "\n").replace('\r', '\n');
        String[] all = s.split("\n", -1);
        SkillManifest m = new SkillManifest();
        int start = 0;
        if (all.length > 0 && all[0].trim().equals("---")) {
            int close = -1;
            for (int i = 1; i < all.length; i++) {
                if (all[i].trim().equals("---")) {
                    close = i;
                    break;
                }
            }
            if (close > 0) {
                for (int i = 1; i < close; i++) {
                    String line = all[i];
                    int idx = line.indexOf(':');
                    if (idx <= 0) {
                        continue;
                    }
                    String key = line.substring(0, idx).trim().toLowerCase(Locale.ROOT);
                    String val = unquoteYaml(line.substring(idx + 1).trim());
                    switch (key) {
                        case "name" -> m.setName(val);
                        case "code" -> m.setCode(val);
                        case "scene" -> m.setScene(val);
                        case "format" -> m.setFormat(val);
                        case "description" -> m.setDescription(val);
                        case "version" -> {
                            try {
                                m.setVersion(Integer.parseInt(val));
                            } catch (NumberFormatException ignored) {
                                // 忽略非法版本号
                            }
                        }
                        default -> {
                            // 其它字段忽略
                        }
                    }
                }
                start = close + 1;
            }
        }
        String[] lines = Arrays.copyOfRange(all, start, all.length);
        int head = -1;
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            if (t.equals("## 系统提示词") || t.equals("## System Prompt")) {
                head = i;
                break;
            }
        }
        if (head < 0) {
            throw new BizException("SKILL.md 缺少「## 系统提示词」章节");
        }
        int tail = lines.length;
        for (int i = head + 1; i < lines.length; i++) {
            if (lines[i].trim().equals("## 变量")) {
                tail = i;
                break;
            }
        }
        String content = String.join("\n", Arrays.copyOfRange(lines, head + 1, tail)).trim();
        m.setContent(content);
        if (m.getVersion() == null) {
            m.setVersion(1);
        }
        return m;
    }

    private String unquoteYaml(String v) {
        if (v == null) {
            return null;
        }
        String s = v.trim();
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
            String inner = s.substring(1, s.length() - 1);
            return inner.replace("\\n", "\n").replace("\\\"", "\"").replace("\\\\", "\\");
        }
        if (s.length() >= 2 && s.startsWith("'") && s.endsWith("'")) {
            return s.substring(1, s.length() - 1).replace("''", "'");
        }
        return s;
    }

    private String stripBom(String s) {
        if (s != null && !s.isEmpty() && s.charAt(0) == '\uFEFF') {
            return s.substring(1);
        }
        return s == null ? "" : s;
    }
}
