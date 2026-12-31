package com.aiplatform.ai.service;

import com.aiplatform.ai.dto.AiModelReq;
import com.aiplatform.ai.dto.AiModelVO;
import com.aiplatform.ai.entity.AiModel;
import com.aiplatform.ai.mapper.AiModelMapper;
import com.aiplatform.auth.LoginUser;
import com.aiplatform.auth.UserContext;
import com.aiplatform.common.BizException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 对话模型配置：页面增删改、脱敏返回、测试连接、默认模型。
 * API Key 存库明文（页面只拿脱敏值）；请勿把生产 key 提交到公共仓库。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiModelService {

    private static final String DEFAULT_BASE_URL = "https://api.deepseek.com";

    private final AiModelMapper mapper;
    private final AiClient aiClient;

    // ---------------- 查询 ----------------

    public List<AiModelVO> list() {
        List<AiModelVO> list = new ArrayList<>();
        for (AiModel m : mapper.listAll()) {
            list.add(toVO(m));
        }
        return list;
    }

    /** 供 RAG 问答使用：取已启用的默认配置，没有则给出明确提示 */
    public AiModel requireDefault() {
        AiModel m = mapper.getDefault();
        if (m == null) {
            throw new BizException("尚未配置可用的对话模型，请管理员到「系统管理 → 模型配置」添加并设为默认");
        }
        if (!StringUtils.hasText(m.getApiKey())) {
            throw new BizException("默认模型的 API Key 为空，请到「系统管理 → 模型配置」补充");
        }
        return m;
    }

    /** 供 RAG 问答按指定模型生成：校验存在、启用、有 Key */
    public AiModel requireUsable(Long id) {
        AiModel m = mapper.get(id);
        if (m == null) {
            throw new BizException("所选对话模型不存在，请重新选择");
        }
        if (!Integer.valueOf(1).equals(m.getStatus())) {
            throw new BizException("所选对话模型已停用，请重新选择");
        }
        if (!StringUtils.hasText(m.getApiKey())) {
            throw new BizException("所选对话模型的 API Key 为空，请到「系统管理 → 模型配置」补充");
        }
        return m;
    }

    /** 问答可选模型（只列启用且有 Key 的配置，仅返回基本信息，不暴露 Key） */
    public List<Map<String, Object>> qaModelOptions() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (AiModel m : mapper.listAll()) {
            if (!Integer.valueOf(1).equals(m.getStatus()) || !StringUtils.hasText(m.getApiKey())) {
                continue;
            }
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("id", m.getId());
            o.put("name", m.getName());
            o.put("model", m.getModel());
            o.put("provider", m.getProvider());
            o.put("isDefault", Integer.valueOf(1).equals(m.getIsDefault()));
            out.add(o);
        }
        return out;
    }

    // ---------------- 增改删 ----------------

    @Transactional
    public AiModelVO create(AiModelReq req) {
        LoginUser cur = UserContext.require();
        AiModel m = new AiModel();
        applyAndValidate(m, req, null);
        if (mapper.getByName(m.getName()) != null) {
            throw new BizException("配置名称已存在，请换一个");
        }
        if (mapper.countAll() == 0) {
            m.setIsDefault(1);
        }
        boolean makeDefault = Integer.valueOf(1).equals(m.getIsDefault());
        if (makeDefault) {
            mapper.clearDefault();
        }
        m.setCreatedBy(cur.getUserId());
        try {
            mapper.insert(m);
        } catch (DuplicateKeyException e) {
            throw new BizException("配置名称已存在，请换一个");
        }
        return toVO(mapper.get(m.getId()));
    }

    @Transactional
    public AiModelVO update(Long id, AiModelReq req) {
        AiModel old = mapper.get(id);
        if (old == null) {
            throw new BizException("模型配置不存在");
        }
        AiModel m = new AiModel();
        applyAndValidate(m, req, old);
        AiModel sameName = mapper.getByName(m.getName());
        if (sameName != null && !sameName.getId().equals(id)) {
            throw new BizException("配置名称已存在，请换一个");
        }
        m.setId(id);
        boolean makeDefault = Integer.valueOf(1).equals(m.getIsDefault());
        if (makeDefault) {
            mapper.clearDefault();
        } else if (Integer.valueOf(1).equals(old.getIsDefault())) {
            // 不允许直接把唯一的默认项关掉：保持默认，改默认请切换另一条
            m.setIsDefault(1);
        }
        try {
            mapper.update(m);
        } catch (DuplicateKeyException e) {
            throw new BizException("配置名称已存在，请换一个");
        }
        ensureDefaultIfMissing();
        return toVO(mapper.get(id));
    }

    @Transactional
    public void delete(Long id) {
        AiModel old = mapper.get(id);
        if (old == null) {
            throw new BizException("模型配置不存在");
        }
        mapper.delete(id);
        ensureDefaultIfMissing();
    }

    /** 把某条配置设为默认（并启用） */
    @Transactional
    public void setDefault(Long id) {
        AiModel old = mapper.get(id);
        if (old == null) {
            throw new BizException("模型配置不存在");
        }
        mapper.clearDefault();
        old.setIsDefault(1);
        old.setStatus(1);
        mapper.update(old);
    }

    // ---------------- 测试连接 ----------------

    /**
     * 测试连接：优先用入参里的 baseUrl/model/apiKey；
     * apiKey 留空且带 id 时沿用库里的 key（编辑页不用重新输入 key）。
     */
    public Map<String, Object> test(AiModelReq req) {
        if (req == null) {
            throw new BizException("缺少配置参数");
        }
        AiModel cfg = new AiModel();
        AiModel saved = req.getId() != null ? mapper.get(req.getId()) : null;
        String baseUrl = StringUtils.hasText(req.getBaseUrl()) ? req.getBaseUrl() : (saved != null ? saved.getBaseUrl() : "");
        String model = StringUtils.hasText(req.getModel()) ? req.getModel() : (saved != null ? saved.getModel() : "");
        String apiKey = StringUtils.hasText(req.getApiKey()) ? req.getApiKey() : (saved != null ? saved.getApiKey() : "");
        cfg.setBaseUrl(cleanBaseUrl(baseUrl));
        cfg.setModel(model == null ? "" : model.trim());
        cfg.setApiKey(apiKey == null ? "" : apiKey.trim());
        validateFields(cfg.getBaseUrl(), cfg.getModel(), cfg.getApiKey());

        long start = System.currentTimeMillis();
        AiClient.ChatResult res;
        try {
            res = aiClient.ping(cfg);
        } catch (BizException e) {
            long cost = System.currentTimeMillis() - start;
            Map<String, Object> fail = new LinkedHashMap<>();
            fail.put("ok", false);
            fail.put("latencyMs", cost);
            fail.put("error", e.getMessage());
            return fail;
        }
        long cost = System.currentTimeMillis() - start;
        Map<String, Object> ok = new LinkedHashMap<>();
        ok.put("ok", true);
        ok.put("latencyMs", cost);
        ok.put("reply", res.content());
        ok.put("model", res.model());
        return ok;
    }

    // ---------------- 校验 / 工具 ----------------

    private void applyAndValidate(AiModel m, AiModelReq req, AiModel old) {
        if (req == null) {
            throw new BizException("缺少配置参数");
        }
        String name = req.getName() == null ? "" : req.getName().trim();
        if (name.isEmpty()) {
            throw new BizException("请填写配置名称");
        }
        if (name.length() > 64) {
            throw new BizException("配置名称不能超过 64 字");
        }
        String provider = req.getProvider() == null || req.getProvider().isBlank() ? "custom" : req.getProvider().trim();
        if (provider.length() > 32) {
            throw new BizException("供应商名称不能超过 32 字");
        }
        String baseUrl = cleanBaseUrl(req.getBaseUrl());
        String model = req.getModel() == null ? "" : req.getModel().trim();
        if (model.length() > 128) {
            throw new BizException("模型名不能超过 128 字");
        }
        String apiKey;
        if (StringUtils.hasText(req.getApiKey())) {
            apiKey = req.getApiKey().trim();
        } else if (old != null) {
            apiKey = old.getApiKey();
        } else {
            apiKey = "";
        }
        if (apiKey.length() > 255) {
            throw new BizException("API Key 过长");
        }
        validateFields(baseUrl, model, apiKey);

        double temperature = req.getTemperature() == null ? (old != null && old.getTemperature() != null ? old.getTemperature() : 0.3)
                : req.getTemperature();
        if (temperature < 0 || temperature > 2) {
            throw new BizException("temperature 需在 0~2 之间");
        }
        int maxTokens = req.getMaxTokens() == null ? (old != null && old.getMaxTokens() != null ? old.getMaxTokens() : 1024)
                : req.getMaxTokens();
        if (maxTokens < 64 || maxTokens > 16384) {
            throw new BizException("max_tokens 需在 64~16384 之间");
        }
        int status = req.getStatus() == null ? (old != null && old.getStatus() != null ? old.getStatus() : 1) : req.getStatus();
        if (status != 0 && status != 1) {
            throw new BizException("状态只能是 1（启用）或 0（停用）");
        }
        int isDefault = req.getIsDefault() == null ? 0 : (Integer.valueOf(1).equals(req.getIsDefault()) ? 1 : 0);

        m.setName(name);
        m.setProvider(provider);
        m.setBaseUrl(baseUrl);
        m.setModel(model);
        m.setApiKey(apiKey);
        m.setTemperature(temperature);
        m.setMaxTokens(maxTokens);
        m.setIsDefault(isDefault);
        m.setStatus(status);
    }

    private void validateFields(String baseUrl, String model, String apiKey) {
        if (!StringUtils.hasText(baseUrl)) {
            throw new BizException("请填写接口地址（baseUrl）");
        }
        if (!baseUrl.startsWith("http://") && !baseUrl.startsWith("https://")) {
            throw new BizException("接口地址需以 http:// 或 https:// 开头");
        }
        if (baseUrl.length() > 255) {
            throw new BizException("接口地址过长");
        }
        try {
            java.net.URI uri = java.net.URI.create(baseUrl);
            if (uri.getHost() == null || uri.getHost().isBlank()) {
                throw new BizException("接口地址不合法");
            }
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException("接口地址不合法");
        }
        if (!StringUtils.hasText(model)) {
            throw new BizException("请填写模型名");
        }
        if (!StringUtils.hasText(apiKey)) {
            throw new BizException("请填写 API Key");
        }
    }

    private String cleanBaseUrl(String raw) {
        String b = raw == null ? "" : raw.trim();
        if (b.isEmpty()) {
            return DEFAULT_BASE_URL;
        }
        while (b.endsWith("/")) {
            b = b.substring(0, b.length() - 1);
        }
        if (b.endsWith("/chat/completions")) {
            b = b.substring(0, b.length() - "/chat/completions".length());
        }
        return b;
    }

    private void ensureDefaultIfMissing() {
        if (mapper.getDefault() != null) {
            return;
        }
        for (AiModel m : mapper.listAll()) {
            if (Integer.valueOf(1).equals(m.getStatus())) {
                m.setIsDefault(1);
                mapper.update(m);
                return;
            }
        }
    }

    public AiModelVO toVO(AiModel m) {
        AiModelVO vo = new AiModelVO();
        vo.setId(m.getId());
        vo.setName(m.getName());
        vo.setProvider(m.getProvider());
        vo.setBaseUrl(m.getBaseUrl());
        vo.setModel(m.getModel());
        vo.setHasKey(StringUtils.hasText(m.getApiKey()));
        vo.setApiKeyMask(mask(m.getApiKey()));
        vo.setTemperature(m.getTemperature());
        vo.setMaxTokens(m.getMaxTokens());
        vo.setIsDefault(m.getIsDefault());
        vo.setStatus(m.getStatus());
        vo.setCreatedAt(m.getCreatedAt());
        vo.setUpdatedAt(m.getUpdatedAt());
        return vo;
    }

    /** sk-3497...ff31 → sk-****ff31；短 key 全部打码 */
    static String mask(String key) {
        if (key == null || key.isBlank()) {
            return "";
        }
        String k = key.trim();
        if (k.length() <= 8) {
            return "****";
        }
        return k.substring(0, Math.min(4, k.length())) + "****" + k.substring(k.length() - 4);
    }
}
