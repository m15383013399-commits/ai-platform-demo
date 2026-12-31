package com.aiplatform.ontology.service;

import com.aiplatform.auth.LoginUser;
import com.aiplatform.auth.UserContext;
import com.aiplatform.common.BizException;
import com.aiplatform.ontology.dto.*;
import com.aiplatform.ontology.entity.*;
import com.aiplatform.ontology.mapper.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Pattern;

/**
 * 审查指标规则（第一期）：按对象属性阈值判定异常。
 * 规则：domain_id + code（唯一）+ 检测对象类型 + 属性名 + 比较符 + 阈值 → 命中时在该域「异常 ANOMALY」对象下生成异常实例，
 * 并建立「检测对象 --HIT_ANOMALY--> 异常」「异常 --VIOLATES--> 制度」关系（按 ANOMALY / HIT_ANOMALY / VIOLATES 编码约定）。
 * 规则生成的异常实例/边以 external_key = RULE:{code}:{itemKey}[->{dstKey}] 标识，mapping_id 为空，
 * 与数据源同步写入的异常互不干扰；规则删除或再次检测未命中时自动清理其生成的异常及关联边。
 * value_type=NUMERIC（默认）按属性与阈值做数值比较；TEXT 按文本比较（EQ/NE/CONTAINS/NOT_CONTAINS/IN/EMPTY/NOT_EMPTY）；
 * CROSS_FIELD 比较同一实例的两个数值属性。文本 / 跨字段规则同样需要配置合规值，供审批通过后的数据修复写入。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReviewRuleService {

    public static final String TYPE_CODE_ANOMALY = "ANOMALY";
    public static final String REL_CODE_HIT_ANOMALY = "HIT_ANOMALY";
    public static final String REL_CODE_VIOLATES = "VIOLATES";
    private static final String EXTERNAL_PREFIX = "RULE:";

    public static final String VALUE_NUMERIC = "NUMERIC";
    public static final String VALUE_TEXT = "TEXT";
    public static final String VALUE_CROSS_FIELD = "CROSS_FIELD";

    private static final Set<String> NUM_OPERATORS = Set.of("GT", "GTE", "LT", "LTE", "EQ", "BETWEEN");
    /** 跨字段：与数值比较同语义，但不带 BETWEEN（两侧都是实例属性） */
    private static final Set<String> CROSS_OPERATORS = Set.of("GT", "GTE", "LT", "LTE", "EQ");
    /** 文本：等于/不等于/包含/不包含/属于列表/为空/非空 */
    private static final Set<String> TEXT_OPERATORS =
            Set.of("EQ", "NE", "CONTAINS", "NOT_CONTAINS", "IN", "EMPTY", "NOT_EMPTY");
    private static final Set<String> OPERATORS = Set.of(
            "GT", "GTE", "LT", "LTE", "EQ", "BETWEEN", "NE", "CONTAINS", "NOT_CONTAINS", "IN", "EMPTY", "NOT_EMPTY");
    private static final Set<String> SEVERITIES = Set.of("高", "中", "低");
    private static final Pattern CODE_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");

    /** 兼容历史 rule（value_type 为空）：一律按数值处理 */
    public static String valueTypeOf(ReviewRule rule) {
        String vt = rule == null || rule.getValueType() == null
                ? "" : rule.getValueType().trim().toUpperCase(Locale.ROOT);
        if (VALUE_TEXT.equals(vt)) return VALUE_TEXT;
        if (VALUE_CROSS_FIELD.equals(vt)) return VALUE_CROSS_FIELD;
        return VALUE_NUMERIC;
    }

    private static String normalizeValueType(String vt) {
        String s = vt == null ? "" : vt.trim().toUpperCase(Locale.ROOT);
        return VALUE_TEXT.equals(s) || VALUE_CROSS_FIELD.equals(s) ? s : VALUE_NUMERIC;
    }

    private final ReviewRuleMapper reviewRuleMapper;
    private final DomainMapper domainMapper;
    private final ObjectTypeMapper objectTypeMapper;
    private final RelationTypeMapper relationTypeMapper;
    private final OntInstanceMapper instanceMapper;
    private final OntEdgeMapper edgeMapper;
    private final GraphStore graphStore;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;

    // ==================== 规则 CRUD ====================

    public List<ReviewRuleVO> list(Long domainId) {
        if (domainId == null) throw new BizException("domainId 必填");
        Domain domain = domainMapper.get(domainId);
        if (domain == null) throw new BizException("域不存在");
        Map<Long, ObjectType> typeMap = new HashMap<>();
        for (ObjectType t : objectTypeMapper.listByDomain(domainId)) typeMap.put(t.getId(), t);
        Map<String, String> policyNames = policyNameMap(domainId);
        List<ReviewRuleVO> out = new ArrayList<>();
        for (ReviewRule r : reviewRuleMapper.listByDomain(domainId)) {
            out.add(toVO(r, typeMap, policyNames));
        }
        return out;
    }

    /** 合并已定义的原生属性与旧实例字段。类型以定义为准，派生属性绑定前不参与检测。 */
    public List<RuleFieldVO> fields(Long domainId, Long objectTypeId) {
        if (domainId == null || objectTypeId == null) throw new BizException("domainId / objectTypeId 必填");
        ObjectType type = objectTypeMapper.get(objectTypeId);
        if (type == null || !domainId.equals(type.getDomainId())) throw new BizException("对象类型不存在");
        DefinitionGuard.draft(type.getVersionId());
        Map<String, RuleFieldVO> map = new LinkedHashMap<>();
        Set<String> defined = new HashSet<>();
        for (PropertyDefinition p : type.getProperties()) {
            defined.add(p.code());
            if (p.derived()) continue;
            RuleFieldVO field = new RuleFieldVO();
            field.setKey(p.code());
            field.setNumeric(p.numeric());
            map.put(p.code(), field);
        }
        for (OntInstance inst : instanceMapper.list(domainId, objectTypeId)) {
            Map<String, Object> props = parseProps(inst.getPropsJson());
            for (Map.Entry<String, Object> en : props.entrySet()) {
                String key = en.getKey();
                if (!StringUtils.hasText(key) || (defined.contains(key) && !map.containsKey(key))) continue;
                RuleFieldVO vo = map.computeIfAbsent(key, k -> {
                    RuleFieldVO f = new RuleFieldVO();
                    f.setKey(k);
                    return f;
                });
                Object v = en.getValue();
                if (vo.getSample() == null && v != null) {
                    vo.setSample(String.valueOf(v));
                }
                if (!defined.contains(key) && toNumber(v) != null) vo.setNumeric(true);
            }
        }
        List<RuleFieldVO> out = new ArrayList<>(map.values());
        out.sort(Comparator.comparing(RuleFieldVO::isNumeric).reversed());
        return out;
    }

    @Transactional
    public ReviewRuleVO create(ReviewRuleReq req) {
        if (req == null) throw new BizException("参数不能为空");
        ReviewRule rule = new ReviewRule();
        rule.setDomainId(req.getDomainId());
        rule.setCode(req.getCode() == null ? null : req.getCode().trim());
        rule.setName(req.getName() == null ? null : req.getName().trim());
        rule.setObjectTypeId(req.getObjectTypeId());
        rule.setFieldKey(req.getFieldKey() == null ? null : req.getFieldKey().trim());
        rule.setValueType(normalizeValueType(req.getValueType()));
        rule.setOperator(req.getOperator() == null ? null : req.getOperator().trim().toUpperCase(Locale.ROOT));
        rule.setThreshold(req.getThreshold());
        rule.setThreshold2(req.getThreshold2());
        rule.setTextValue(trimToNull(req.getTextValue()));
        rule.setCompareField(trimToNull(req.getCompareField()));
        rule.setFixField(trimToNull(req.getFixField()));
        rule.setFixValue(trimToNull(req.getFixValue()));
        rule.setSeverity(StringUtils.hasText(req.getSeverity()) ? req.getSeverity().trim() : "中");
        rule.setAnomalyName(trimToNull(req.getAnomalyName()));
        rule.setAnomalyDesc(trimToNull(req.getAnomalyDesc()));
        rule.setPolicyCode(trimToNull(req.getPolicyCode()));
        rule.setStatus(req.getStatus() == null ? 1 : req.getStatus());
        validate(rule, null);
        LoginUser u = UserContext.get();
        rule.setCreatedBy(u == null ? null : u.getUserId());
        reviewRuleMapper.insert(rule);
        return getVO(rule.getId());
    }

    @Transactional
    public ReviewRuleVO update(Long id, ReviewRuleReq req) {
        ReviewRule old = reviewRuleMapper.get(id);
        if (old == null) throw new BizException("规则不存在");
        if (req == null) throw new BizException("参数不能为空");
        if (StringUtils.hasText(req.getCode()) && !req.getCode().trim().equals(old.getCode())) {
            throw new BizException("规则编码不可修改（它是已生成异常的标识前缀），如需更换请删除后重建");
        }
        ReviewRule rule = new ReviewRule();
        rule.setId(old.getId());
        rule.setDomainId(old.getDomainId());
        rule.setCode(old.getCode());
        rule.setName(req.getName() == null ? old.getName() : req.getName().trim());
        rule.setObjectTypeId(req.getObjectTypeId() == null ? old.getObjectTypeId() : req.getObjectTypeId());
        rule.setFieldKey(req.getFieldKey() == null ? old.getFieldKey() : req.getFieldKey().trim());
        rule.setValueType(req.getValueType() == null ? valueTypeOf(old) : normalizeValueType(req.getValueType()));
        rule.setOperator(req.getOperator() == null ? old.getOperator()
                : req.getOperator().trim().toUpperCase(Locale.ROOT));
        rule.setThreshold(req.getThreshold() == null ? old.getThreshold() : req.getThreshold());
        rule.setThreshold2(req.getThreshold2());
        rule.setTextValue(trimToNull(req.getTextValue()));
        rule.setCompareField(trimToNull(req.getCompareField()));
        rule.setFixField(trimToNull(req.getFixField()));
        rule.setFixValue(trimToNull(req.getFixValue()));
        if (!VALUE_NUMERIC.equals(rule.getValueType()) || !"BETWEEN".equals(rule.getOperator())) {
            rule.setThreshold2(null);
        } else if (rule.getThreshold2() == null) {
            throw new BizException("区间比较（BETWEEN）需填写上限");
        }
        rule.setSeverity(StringUtils.hasText(req.getSeverity()) ? req.getSeverity().trim()
                : (StringUtils.hasText(old.getSeverity()) ? old.getSeverity() : "中"));
        rule.setAnomalyName(req.getAnomalyName() == null ? old.getAnomalyName() : trimToNull(req.getAnomalyName()));
        rule.setAnomalyDesc(req.getAnomalyDesc() == null ? old.getAnomalyDesc() : trimToNull(req.getAnomalyDesc()));
        rule.setPolicyCode(req.getPolicyCode() == null ? old.getPolicyCode() : trimToNull(req.getPolicyCode()));
        rule.setStatus(req.getStatus() == null ? old.getStatus() : req.getStatus());
        validate(rule, old.getId());
        reviewRuleMapper.update(rule);
        return getVO(id);
    }

    @Transactional
    public void delete(Long id) {
        ReviewRule rule = reviewRuleMapper.get(id);
        if (rule == null) return;
        cleanupRuleAnomalies(rule);
        reviewRuleMapper.delete(id);
        evict(rule.getDomainId());
    }

    // ==================== 检测 ====================

    /** 执行本域全部启用规则的检测（幂等） */
    @Transactional
    public RuleRunSummaryVO runDomain(Long domainId) {
        if (domainId == null) throw new BizException("domainId 必填");
        Domain domain = domainMapper.get(domainId);
        if (domain == null) throw new BizException("域不存在");
        List<ReviewRule> rules = new ArrayList<>();
        for (ReviewRule r : reviewRuleMapper.listByDomain(domainId)) {
            if (r.getStatus() != null && r.getStatus() == 1) rules.add(r);
        }
        return runRules(rules);
    }

    /** 自动触发（同步/启动后调用）：无启用规则或异常时静默跳过，不影响调用方 */
    @Transactional
    public void runDomainQuietly(Long domainId) {
        try {
            List<ReviewRule> rules = new ArrayList<>();
            for (ReviewRule r : reviewRuleMapper.listByDomain(domainId)) {
                if (r.getStatus() != null && r.getStatus() == 1) rules.add(r);
            }
            if (rules.isEmpty()) return;
            RuleRunSummaryVO s = runRules(rules);
            log.info("review rules auto-run domain={} rules={} hit={} created={} updated={} removed={}",
                    domainId, s.getRuleCount(), s.getTotalHit(), s.getTotalCreated(), s.getTotalUpdated(), s.getTotalRemoved());
        } catch (Exception e) {
            log.warn("review rules auto-run skipped: {}", e.getMessage());
        }
    }

    @Transactional
    public RuleRunSummaryVO runRule(Long id) {
        ReviewRule rule = reviewRuleMapper.get(id);
        if (rule == null) throw new BizException("规则不存在");
        if (rule.getStatus() == null || rule.getStatus() == 0) {
            throw new BizException("规则已停用，先启用再检测");
        }
        return runRules(List.of(rule));
    }

    private RuleRunSummaryVO runRules(List<ReviewRule> rules) {
        RuleRunSummaryVO summary = new RuleRunSummaryVO();
        summary.setRanAt(LocalDateTime.now());
        summary.setRuleCount(rules.size());
        int scanned = 0, hit = 0, created = 0, updated = 0, removed = 0;
        for (ReviewRule r : rules) {
            RuleRunVO vo = runOne(r);
            summary.getResults().add(vo);
            scanned += vo.getScanned();
            hit += vo.getHit();
            created += vo.getCreated();
            updated += vo.getUpdated();
            removed += vo.getRemoved();
        }
        summary.setTotalScanned(scanned);
        summary.setTotalHit(hit);
        summary.setTotalCreated(created);
        summary.setTotalUpdated(updated);
        summary.setTotalRemoved(removed);
        return summary;
    }

    private RuleRunVO runOne(ReviewRule rule) {
        RuleRunVO vo = new RuleRunVO();
        vo.setRuleId(rule.getId());
        vo.setRuleCode(rule.getCode());
        vo.setRuleName(rule.getName());
        Long domainId = rule.getDomainId();

        ObjectType type = objectTypeMapper.get(rule.getObjectTypeId());
        if (type == null || !domainId.equals(type.getDomainId())) {
            throw new BizException("规则「" + rule.getName() + "」的检测对象类型不存在");
        }
        DefinitionGuard.draft(type.getVersionId());
        ObjectType anomalyType = findTypeByCode(domainId, TYPE_CODE_ANOMALY);
        if (anomalyType == null) {
            throw new BizException("域中缺少编码为 " + TYPE_CODE_ANOMALY + " 的对象类型（用于承载检测出的异常）");
        }
        RelationType hitRel = findRelation(domainId, REL_CODE_HIT_ANOMALY, type.getId(), anomalyType.getId());
        if (hitRel == null) {
            throw new BizException("域中缺少关系 " + REL_CODE_HIT_ANOMALY + "（" + type.getName() + " → " + anomalyType.getName() + "）");
        }
        ObjectType policyType = findTypeByCode(domainId, "POLICY");
        RelationType violatesRel = policyType == null ? null
                : findRelation(domainId, REL_CODE_VIOLATES, anomalyType.getId(), policyType.getId());

        OntInstance policyInst = null;
        if (StringUtils.hasText(rule.getPolicyCode())) {
            if (policyType != null) {
                policyInst = instanceMapper.getByExternalKey(policyType.getId(), rule.getPolicyCode().trim());
            }
            if (policyInst == null) {
                vo.getWarnings().add("未找到制度实例（external_key=" + rule.getPolicyCode() + "），本次不生成「违反制度」关系");
            } else if (violatesRel == null) {
                vo.getWarnings().add("域中缺少关系 " + REL_CODE_VIOLATES + "（" + anomalyType.getName() + " → " + policyType.getName() + "），本次不生成「违反制度」关系");
            }
        }

        List<OntInstance> items = instanceMapper.list(domainId, type.getId());
        List<RuleRunVO.HitVO> hits = new ArrayList<>();
        Set<String> hitAnomalyKeys = new HashSet<>();
        int scanned = 0, noValue = 0, created = 0, updated = 0, unchanged = 0;

        String ruleValueType = valueTypeOf(rule);
        for (OntInstance item : items) {
            scanned++;
            Map<String, Object> props = parseProps(item.getPropsJson());
            String fmtVal;
            boolean hit;
            if (VALUE_TEXT.equals(ruleValueType)) {
                Object raw = props.get(rule.getFieldKey());
                if (raw == null) {
                    noValue++;
                    continue;
                }
                String text = String.valueOf(raw).trim();
                if (text.isEmpty() && !"EMPTY".equals(rule.getOperator())) {
                    noValue++;
                    continue;
                }
                fmtVal = text;
                hit = matchesText(text, rule);
            } else if (VALUE_CROSS_FIELD.equals(ruleValueType)) {
                BigDecimal a = toNumber(props.get(rule.getFieldKey()));
                BigDecimal b = toNumber(props.get(rule.getCompareField()));
                if (a == null || b == null) {
                    noValue++;
                    continue;
                }
                fmtVal = fmt(a) + " / " + fmt(b) + "（对比 " + rule.getCompareField() + "）";
                hit = matchesCross(a, b, rule);
            } else {
                BigDecimal value = props.containsKey(rule.getFieldKey()) ? toNumber(props.get(rule.getFieldKey())) : null;
                if (value == null) {
                    noValue++;
                    continue;
                }
                fmtVal = fmt(value);
                hit = matches(value, rule);
            }
            if (!hit) continue;

            String itemKey = StringUtils.hasText(item.getExternalKey()) ? item.getExternalKey() : ("ID" + item.getId());
            String anomalyExtKey = EXTERNAL_PREFIX + rule.getCode() + ":" + itemKey;
            hitAnomalyKeys.add(anomalyExtKey);

            Map<String, String> vars = new HashMap<>();
            vars.put("name", item.getName() == null ? "" : item.getName());
            vars.put("field", rule.getFieldKey());
            vars.put("value", fmtVal);
            vars.put("threshold", fmt(rule.getThreshold()));
            vars.put("threshold2", fmt(rule.getThreshold2()));
            String nameTpl = StringUtils.hasText(rule.getAnomalyName()) ? rule.getAnomalyName() : rule.getName();
            String anomalyName = truncate(render(nameTpl, vars), 128);
            if (!StringUtils.hasText(anomalyName)) anomalyName = rule.getName();
            String desc = render(rule.getAnomalyDesc(), vars);
            if (!StringUtils.hasText(desc)) {
                desc = item.getName() + " 的「" + rule.getFieldKey() + "」为 " + fmtVal + "，" + rule.getName();
            }

            Map<String, Object> anomalyProps = new LinkedHashMap<>();
            anomalyProps.put("异常描述", desc);
            anomalyProps.put("严重程度", StringUtils.hasText(rule.getSeverity()) ? rule.getSeverity() : "中");
            anomalyProps.put("来源规则", rule.getName() + "（" + rule.getCode() + "）");
            anomalyProps.put("实测值", fmtVal);
            anomalyProps.put("阈值", compareText(rule));
            anomalyProps.put("命中对象", item.getName());
            String propsJson = toJson(anomalyProps);

            OntInstance anomaly = instanceMapper.getByExternalKey(anomalyType.getId(), anomalyExtKey);
            boolean isNew = anomaly == null;
            if (anomaly == null) {
                anomaly = new OntInstance();
                anomaly.setDomainId(domainId);
                anomaly.setObjectTypeId(anomalyType.getId());
                anomaly.setName(anomalyName);
                anomaly.setPropsJson(propsJson);
                anomaly.setExternalKey(anomalyExtKey);
                instanceMapper.insert(anomaly);
                created++;
            } else if (!Objects.equals(anomaly.getName(), anomalyName) || !sameJson(propsJson, anomaly.getPropsJson())) {
                anomaly.setName(anomalyName);
                anomaly.setPropsJson(propsJson);
                instanceMapper.update(anomaly);
                updated++;
            } else {
                unchanged++;
            }
            graphStore.syncInstance(anomaly.getId(), domainId, anomalyType.getId(), anomalyType.getCode(),
                    anomalyType.getName(), anomaly.getName(), anomalyType.getColor(), anomaly.getPropsJson());

            // 检测对象 -> 异常
            String baseKey = EXTERNAL_PREFIX + rule.getCode() + ":" + itemKey;
            ensureEdge(hitRel, domainId, item.getId(), anomaly.getId(), baseKey + "->" + itemKey);

            // 异常 -> 制度
            String keepViolEdgeKey = null;
            if (violatesRel != null && policyInst != null) {
                String policyKey = StringUtils.hasText(policyInst.getExternalKey())
                        ? policyInst.getExternalKey() : ("ID" + policyInst.getId());
                keepViolEdgeKey = baseKey + "->" + policyKey;
                ensureEdge(violatesRel, domainId, anomaly.getId(), policyInst.getId(), keepViolEdgeKey);
            }
            if (violatesRel != null) {
                // 制度依据被修改/清空时，移除该异常上旧的规则生成 VIOLATES 边
                for (OntEdge e : edgeMapper.listByInstance(anomaly.getId())) {
                    if (!violatesRel.getId().equals(e.getRelationTypeId())) continue;
                    if (e.getExternalKey() == null || !e.getExternalKey().startsWith(EXTERNAL_PREFIX)) continue;
                    if (keepViolEdgeKey != null && keepViolEdgeKey.equals(e.getExternalKey())) continue;
                    edgeMapper.delete(e.getId());
                    graphStore.deleteEdge(e.getId());
                }
            }

            RuleRunVO.HitVO h = new RuleRunVO.HitVO();
            h.setInstanceId(item.getId());
            h.setInstanceName(item.getName());
            h.setFieldValue(fmtVal);
            h.setAnomalyName(anomalyName);
            h.setAnomalyDesc(desc);
            h.setAnomalyInstanceId(anomaly.getId());
            h.setNewlyCreated(isNew);
            hits.add(h);
        }

        // 清理本规则此前生成、本次检测未命中的异常实例及其关联边
        int removed = 0;
        String rulePrefix = EXTERNAL_PREFIX + rule.getCode() + ":";
        for (OntInstance old : instanceMapper.list(domainId, anomalyType.getId())) {
            if (old.getExternalKey() == null || !old.getExternalKey().startsWith(rulePrefix)) continue;
            if (hitAnomalyKeys.contains(old.getExternalKey())) continue;
            deleteInstanceCascade(old);
            removed++;
        }

        reviewRuleMapper.updateRunStats(rule.getId(), hits.size());

        vo.setScanned(scanned);
        vo.setNoValue(noValue);
        vo.setHit(hits.size());
        vo.setCreated(created);
        vo.setUpdated(updated);
        vo.setUnchanged(unchanged);
        vo.setRemoved(removed);
        vo.setHits(hits);
        evict(domainId);
        return vo;
    }

    // ==================== 内部工具 ====================

    private void validate(ReviewRule rule, Long excludeId) {
        if (rule.getDomainId() == null) throw new BizException("domainId 必填");
        Domain domain = domainMapper.get(rule.getDomainId());
        if (domain == null) throw new BizException("域不存在");
        if (!StringUtils.hasText(rule.getCode()) || !CODE_PATTERN.matcher(rule.getCode()).matches()) {
            throw new BizException("规则编码必填，只能包含字母、数字、下划线和短横线（最长 64）");
        }
        if (!StringUtils.hasText(rule.getName())) throw new BizException("规则名称必填");
        if (rule.getObjectTypeId() == null) throw new BizException("请选择检测对象类型");
        ObjectType type = objectTypeMapper.get(rule.getObjectTypeId());
        if (type == null || !rule.getDomainId().equals(type.getDomainId())) {
            throw new BizException("检测对象类型不存在或不属于该域");
        }
        DefinitionGuard.draft(type.getVersionId());
        for (PropertyDefinition p : type.getProperties()) {
            if (p.derived() && (p.code().equals(rule.getFieldKey()) || p.code().equals(rule.getCompareField())
                    || p.code().equals(rule.getFixField()))) throw new BizException("派生属性尚未绑定，不能用于检测或修复");
        }
        if (!StringUtils.hasText(rule.getFieldKey())) throw new BizException("属性字段必填");
        String vt = valueTypeOf(rule);
        rule.setValueType(vt);
        String op = rule.getOperator();
        if (op == null || !OPERATORS.contains(op)) {
            throw new BizException("比较符不合法，可选：GT / GTE / LT / LTE / EQ / BETWEEN / NE / CONTAINS / NOT_CONTAINS / IN / EMPTY / NOT_EMPTY");
        }
        Set<String> allowed = VALUE_TEXT.equals(vt) ? TEXT_OPERATORS
                : VALUE_CROSS_FIELD.equals(vt) ? CROSS_OPERATORS : NUM_OPERATORS;
        if (!allowed.contains(op)) {
            throw new BizException("比较符「" + op + "」不适用于" + typeLabel(vt) + "规则，可选：" + String.join(" / ", allowed));
        }
        if (VALUE_TEXT.equals(vt)) {
            if (!"EMPTY".equals(op) && !"NOT_EMPTY".equals(op) && !StringUtils.hasText(rule.getTextValue())) {
                throw new BizException("文本规则需填写比较目标值");
            }
            if (!StringUtils.hasText(rule.getFixValue())) {
                throw new BizException("文本规则需填写合规值（审批通过后写入的值）");
            }
            if (matchesText(rule.getFixValue().trim(), rule)) {
                throw new BizException("合规值仍会命中该规则，请换一个值");
            }
        } else if (VALUE_CROSS_FIELD.equals(vt)) {
            if (!StringUtils.hasText(rule.getCompareField())) {
                throw new BizException("跨字段规则需填写对比属性名");
            }
            if (rule.getCompareField().trim().equals(rule.getFieldKey().trim())) {
                throw new BizException("对比属性不能与检测属性相同");
            }
        } else {
            if (rule.getThreshold() == null) throw new BizException("阈值必填");
            if ("BETWEEN".equals(op)) {
                if (rule.getThreshold2() == null) throw new BizException("区间比较（BETWEEN）需填写上限");
                if (rule.getThreshold().compareTo(rule.getThreshold2()) > 0) {
                    throw new BizException("阈值下限不能大于上限");
                }
            }
        }
        // threshold 列历史为 NOT NULL：文本 / 跨字段规则用 0 占位，判定不依赖它
        if (rule.getThreshold() == null) rule.setThreshold(BigDecimal.ZERO);
        rule.setFixField(StringUtils.hasText(rule.getFixField())
                ? rule.getFixField().trim() : rule.getFieldKey());
        if (rule.getSeverity() == null || !SEVERITIES.contains(rule.getSeverity())) {
            throw new BizException("严重程度可选：高 / 中 / 低");
        }
        if (rule.getStatus() == null || (rule.getStatus() != 0 && rule.getStatus() != 1)) {
            throw new BizException("状态不合法");
        }
        ReviewRule dup = reviewRuleMapper.getByDomainAndCode(rule.getDomainId(), rule.getCode());
        if (dup != null && (excludeId == null || !dup.getId().equals(excludeId))) {
            throw new BizException("规则编码「" + rule.getCode() + "」已存在");
        }
    }

    private ReviewRuleVO getVO(Long id) {
        ReviewRule r = reviewRuleMapper.get(id);
        if (r == null) throw new BizException("规则不存在");
        Map<Long, ObjectType> typeMap = new HashMap<>();
        for (ObjectType t : objectTypeMapper.listByDomain(r.getDomainId())) typeMap.put(t.getId(), t);
        return toVO(r, typeMap, policyNameMap(r.getDomainId()));
    }

    private ReviewRuleVO toVO(ReviewRule r, Map<Long, ObjectType> typeMap, Map<String, String> policyNames) {
        ReviewRuleVO vo = new ReviewRuleVO();
        vo.setId(r.getId());
        vo.setDomainId(r.getDomainId());
        vo.setCode(r.getCode());
        vo.setName(r.getName());
        vo.setObjectTypeId(r.getObjectTypeId());
        ObjectType t = typeMap.get(r.getObjectTypeId());
        vo.setObjectTypeName(t == null ? null : t.getName());
        vo.setFieldKey(r.getFieldKey());
        vo.setValueType(valueTypeOf(r));
        vo.setOperator(r.getOperator());
        vo.setThreshold(trimNumber(r.getThreshold()));
        vo.setThreshold2(trimNumber(r.getThreshold2()));
        vo.setTextValue(r.getTextValue());
        vo.setCompareField(r.getCompareField());
        vo.setFixField(r.getFixField());
        vo.setFixValue(r.getFixValue());
        vo.setSeverity(r.getSeverity());
        vo.setAnomalyName(r.getAnomalyName());
        vo.setAnomalyDesc(r.getAnomalyDesc());
        vo.setPolicyCode(r.getPolicyCode());
        if (StringUtils.hasText(r.getPolicyCode())) {
            vo.setPolicyName(policyNames.get(r.getPolicyCode().trim()));
        }
        vo.setStatus(r.getStatus());
        vo.setLastRunAt(r.getLastRunAt());
        vo.setLastHitCount(r.getLastHitCount());
        vo.setCreatedAt(r.getCreatedAt());
        vo.setUpdatedAt(r.getUpdatedAt());
        return vo;
    }

    private Map<String, String> policyNameMap(Long domainId) {
        Map<String, String> out = new HashMap<>();
        ObjectType policyType = findTypeByCode(domainId, "POLICY");
        if (policyType == null) return out;
        for (OntInstance i : instanceMapper.list(domainId, policyType.getId())) {
            if (i.getExternalKey() != null) out.put(i.getExternalKey(), i.getName());
        }
        return out;
    }

    private ObjectType findTypeByCode(Long domainId, String code) {
        for (ObjectType t : objectTypeMapper.listByDomain(domainId)) {
            if (code.equalsIgnoreCase(t.getCode())) return t;
        }
        return null;
    }

    private RelationType findRelation(Long domainId, String code, Long srcTypeId, Long dstTypeId) {
        for (RelationType r : relationTypeMapper.listByDomain(domainId)) {
            if (code.equalsIgnoreCase(r.getCode())
                    && Objects.equals(r.getSrcTypeId(), srcTypeId)
                    && Objects.equals(r.getDstTypeId(), dstTypeId)) {
                return r;
            }
        }
        return null;
    }

    private void ensureEdge(RelationType rel, Long domainId, Long srcId, Long dstId, String extKey) {
        if (srcId == null || dstId == null || srcId.equals(dstId)) return;
        OntEdge old = edgeMapper.getByExternalKey(rel.getId(), extKey);
        if (old != null) {
            if (!Objects.equals(old.getSrcInstanceId(), srcId) || !Objects.equals(old.getDstInstanceId(), dstId)) {
                edgeMapper.delete(old.getId());
                graphStore.deleteEdge(old.getId());
                old = null;
            } else {
                return;
            }
        }
        OntEdge e = new OntEdge();
        e.setDomainId(domainId);
        e.setRelationTypeId(rel.getId());
        e.setSrcInstanceId(srcId);
        e.setDstInstanceId(dstId);
        e.setPropsJson("{}");
        e.setExternalKey(extKey);
        edgeMapper.insert(e);
        graphStore.syncEdge(e.getId(), domainId, rel.getId(), rel.getCode(), rel.getName(),
                e.getSrcInstanceId(), e.getDstInstanceId(), e.getPropsJson());
    }

    private void cleanupRuleAnomalies(ReviewRule rule) {
        ObjectType anomalyType = findTypeByCode(rule.getDomainId(), TYPE_CODE_ANOMALY);
        if (anomalyType == null) return;
        String prefix = EXTERNAL_PREFIX + rule.getCode() + ":";
        for (OntInstance old : instanceMapper.list(rule.getDomainId(), anomalyType.getId())) {
            if (old.getExternalKey() == null || !old.getExternalKey().startsWith(prefix)) continue;
            deleteInstanceCascade(old);
        }
    }

    private void deleteInstanceCascade(OntInstance inst) {
        for (OntEdge e : edgeMapper.listByInstance(inst.getId())) {
            edgeMapper.delete(e.getId());
            graphStore.deleteEdge(e.getId());
        }
        instanceMapper.delete(inst.getId());
        graphStore.deleteInstance(inst.getId());
    }

    /** 数值规则：value 与规则阈值比较（供检测与修复推导共用） */
    static boolean matches(BigDecimal v, ReviewRule rule) {
        if (v == null) return false;
        BigDecimal t = rule.getThreshold();
        if (t == null) return false;
        return switch (rule.getOperator()) {
            case "GT" -> v.compareTo(t) > 0;
            case "GTE" -> v.compareTo(t) >= 0;
            case "LT" -> v.compareTo(t) < 0;
            case "LTE" -> v.compareTo(t) <= 0;
            case "EQ" -> v.compareTo(t) == 0;
            case "BETWEEN" -> rule.getThreshold2() != null
                    && v.compareTo(t) >= 0 && v.compareTo(rule.getThreshold2()) <= 0;
            default -> false;
        };
    }

    /** 跨字段规则：a = fieldKey 值，b = compareField 值 */
    static boolean matchesCross(BigDecimal a, BigDecimal b, ReviewRule rule) {
        if (a == null || b == null) return false;
        return switch (rule.getOperator()) {
            case "GT" -> a.compareTo(b) > 0;
            case "GTE" -> a.compareTo(b) >= 0;
            case "LT" -> a.compareTo(b) < 0;
            case "LTE" -> a.compareTo(b) <= 0;
            case "EQ" -> a.compareTo(b) == 0;
            default -> false;
        };
    }

    /** 文本规则：value 与 text_value 比较；IN 用中英文逗号/分号分隔 */
    static boolean matchesText(String value, ReviewRule rule) {
        String v = value == null ? "" : value.trim();
        String t = rule.getTextValue() == null ? "" : rule.getTextValue().trim();
        return switch (rule.getOperator()) {
            case "EQ" -> v.equals(t);
            case "NE" -> !v.equals(t);
            case "CONTAINS" -> t.isEmpty() || v.contains(t);
            case "NOT_CONTAINS" -> !t.isEmpty() && !v.contains(t);
            case "IN" -> Arrays.stream(t.split("[,，;；]"))
                    .map(String::trim).filter(s -> !s.isEmpty()).anyMatch(s -> s.equals(v));
            case "EMPTY" -> v.isEmpty();
            case "NOT_EMPTY" -> !v.isEmpty();
            default -> false;
        };
    }

    private static String typeLabel(String vt) {
        return VALUE_TEXT.equals(vt) ? "文本" : VALUE_CROSS_FIELD.equals(vt) ? "跨字段" : "数值";
    }

    private static String compareText(ReviewRule rule) {
        String vt = valueTypeOf(rule);
        if (VALUE_TEXT.equals(vt)) {
            return switch (rule.getOperator()) {
                case "EQ" -> "= " + rule.getTextValue();
                case "NE" -> "≠ " + rule.getTextValue();
                case "CONTAINS" -> "包含 " + rule.getTextValue();
                case "NOT_CONTAINS" -> "不包含 " + rule.getTextValue();
                case "IN" -> "属于 [" + rule.getTextValue() + "]";
                case "EMPTY" -> "为空";
                case "NOT_EMPTY" -> "非空";
                default -> rule.getOperator();
            };
        }
        if (VALUE_CROSS_FIELD.equals(vt)) {
            return switch (rule.getOperator()) {
                case "GT" -> "A > B";
                case "GTE" -> "A ≥ B";
                case "LT" -> "A < B";
                case "LTE" -> "A ≤ B";
                case "EQ" -> "A = B";
                default -> rule.getOperator();
            };
        }
        return switch (rule.getOperator()) {
            case "GT" -> "> " + fmt(rule.getThreshold());
            case "GTE" -> "≥ " + fmt(rule.getThreshold());
            case "LT" -> "< " + fmt(rule.getThreshold());
            case "LTE" -> "≤ " + fmt(rule.getThreshold());
            case "EQ" -> "= " + fmt(rule.getThreshold());
            case "BETWEEN" -> fmt(rule.getThreshold()) + " ~ " + fmt(rule.getThreshold2());
            default -> rule.getOperator();
        };
    }

    private static String render(String tpl, Map<String, String> vars) {
        if (!StringUtils.hasText(tpl)) return tpl;
        String s = tpl;
        for (Map.Entry<String, String> en : vars.entrySet()) {
            s = s.replace("{" + en.getKey() + "}", en.getValue() == null ? "" : en.getValue());
        }
        return s;
    }

    private static BigDecimal trimNumber(BigDecimal v) {
        if (v == null) return null;
        BigDecimal s = v.stripTrailingZeros();
        if (s.scale() < 0) s = s.setScale(0);
        return s;
    }

    private static String fmt(BigDecimal v) {
        if (v == null) return "";
        BigDecimal s = v.stripTrailingZeros();
        if (s.scale() < 0) s = s.setScale(0);
        return s.toPlainString();
    }

    /** 数值解析：Number 或纯数字字符串；含单位/百分号等文本字段不参与比较（返回 null） */
    private static BigDecimal toNumber(Object v) {
        if (v == null) return null;
        if (v instanceof BigDecimal b) return b;
        if (v instanceof Number n) {
            try {
                return new BigDecimal(n.toString());
            } catch (Exception e) {
                return null;
            }
        }
        String s = v.toString().trim();
        if (s.isEmpty()) return null;
        try {
            return new BigDecimal(s);
        } catch (Exception e) {
            return null;
        }
    }

    private Map<String, Object> parseProps(String json) {
        if (!StringUtils.hasText(json)) return Collections.emptyMap();
        try {
            return objectMapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {});
        } catch (Exception e) {
            return Collections.emptyMap();
        }
    }

    private boolean sameJson(String a, String b) {
        if (Objects.equals(a, b)) return true;
        if (a == null || b == null) return false;
        try {
            Object ao = objectMapper.readValue(a, Object.class);
            Object bo = objectMapper.readValue(b, Object.class);
            return Objects.equals(ao, bo);
        } catch (Exception e) {
            return false;
        }
    }

    private String toJson(Map<String, Object> props) {
        try {
            return objectMapper.writeValueAsString(props);
        } catch (Exception e) {
            throw new BizException("属性序列化失败");
        }
    }

    private static String trimToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }

    private void evict(Long domainId) {
        try {
            redis.delete("ont:graph:" + domainId);
        } catch (Exception e) {
            log.warn("redis evict failed: {}", e.getMessage());
        }
    }
}
