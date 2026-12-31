package com.aiplatform.ontology.service;

import com.aiplatform.common.BizException;
import com.aiplatform.ontology.dto.OntFixItem;
import com.aiplatform.ontology.entity.*;
import com.aiplatform.ontology.mapper.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 异常 → 数据修复建议：推导与落地（P1 采纳为修复建议）。
 *
 * 推导（只读）：源异常实例 → 来源规则（external_key = RULE:{ruleCode}:...）→ 规则命中的对象实例（HIT_ANOMALY 边）
 *              → 取该实例上触发规则的字段值，计算满足规则的合规值作为建议修复值。
 * 落地（审批通过后）：更新目标实例属性 → 同步图存储 → 重跑来源规则（不满足即自动清理异常实例）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OntologyFixService {

    private static final String REL_CODE_HIT_ANOMALY = "HIT_ANOMALY";
    private static final String EXTERNAL_PREFIX = "RULE:";
    private static final Pattern CODE_IN_PAREN = Pattern.compile("[（(]([A-Za-z0-9_-]+)[）)]");

    private final DomainMapper domainMapper;
    private final ObjectTypeMapper objectTypeMapper;
    private final RelationTypeMapper relationTypeMapper;
    private final OntInstanceMapper instanceMapper;
    private final OntEdgeMapper edgeMapper;
    private final ReviewRuleMapper reviewRuleMapper;
    private final GraphStore graphStore;
    private final ReviewRuleService reviewRuleService;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;

    // ==================== 推导 ====================

    /**
     * 根据异常实例推导建议修复项（至少 1 项，否则抛出 BizException 说明原因）。
     */
    public List<OntFixItem> derive(Long domainId, Long anomalyInstanceId) {
        if (domainId == null || anomalyInstanceId == null) {
            throw new BizException("domainId / anomalyInstanceId 必填");
        }
        Domain domain = domainMapper.get(domainId);
        if (domain == null) {
            throw new BizException("本体域不存在");
        }
        OntInstance anomaly = instanceMapper.get(anomalyInstanceId);
        if (anomaly == null || !domainId.equals(anomaly.getDomainId())) {
            throw new BizException("异常实例不存在或不属于该本体域");
        }
        ObjectType anomalyType = objectTypeMapper.get(anomaly.getObjectTypeId());
        if (anomalyType == null || !ReviewRuleService.TYPE_CODE_ANOMALY.equalsIgnoreCase(anomalyType.getCode())) {
            throw new BizException("只有异常实例可以采纳为修复建议");
        }

        Map<String, Object> anomalyProps = parseProps(anomaly.getPropsJson());
        String ruleCode = resolveRuleCode(anomaly, anomalyProps);
        if (!StringUtils.hasText(ruleCode)) {
            throw new BizException("无法自动推导修复项：该异常没有来源规则（可能为手工创建）");
        }
        ReviewRule rule = reviewRuleMapper.getByDomainAndCode(domainId, ruleCode);
        if (rule == null) {
            throw new BizException("无法自动推导修复项：来源规则「" + ruleCode + "」不存在或已删除");
        }

        // 规则命中的对象实例：HIT_ANOMALY 边 命中对象 → 异常
        OntInstance target = findHitTarget(domainId, anomaly.getId());
        if (target == null) {
            throw new BizException("无法自动推导修复项：未找到规则命中的对象实例（命中异常关系缺失）");
        }
        ObjectType targetType = objectTypeMapper.get(target.getObjectTypeId());
        String typeName = targetType == null ? "实例" : targetType.getName();

        Map<String, Object> props = parseProps(target.getPropsJson());
        String vt = ReviewRuleService.valueTypeOf(rule);
        String field = StringUtils.hasText(rule.getFixField()) ? rule.getFixField() : rule.getFieldKey();
        String before;
        String after;
        if (ReviewRuleService.VALUE_TEXT.equals(vt)) {
            Object raw = props.get(rule.getFieldKey());
            before = raw == null ? "" : String.valueOf(raw).trim();
            String compliant = rule.getFixValue() == null ? "" : rule.getFixValue().trim();
            if (!StringUtils.hasText(compliant)) {
                throw new BizException("无法自动推导修复项：规则「" + rule.getName() + "」未配置合规值");
            }
            if (ReviewRuleService.matchesText(compliant, rule)) {
                throw new BizException("无法自动推导修复项：规则「" + rule.getName() + "」配置的合规值仍会命中该规则");
            }
            after = compliant;
        } else if (ReviewRuleService.VALUE_CROSS_FIELD.equals(vt)) {
            BigDecimal a = toNumber(props.get(rule.getFieldKey()));
            BigDecimal b = toNumber(props.get(rule.getCompareField()));
            if (a == null || b == null) {
                throw new BizException("无法自动推导修复项：" + target.getName() + " 的「" + rule.getFieldKey()
                        + "」或「" + rule.getCompareField() + "」不是可比较的数值");
            }
            BigDecimal suggested = compliantCrossValue(rule, a, b, field);
            if (StringUtils.hasText(rule.getFixValue())) {
                BigDecimal override = toNumber(rule.getFixValue());
                if (override == null) {
                    throw new BizException("无法自动推导修复项：跨字段规则的合规值必须是数值");
                }
                suggested = override;
            }
            if (suggested == null) {
                throw new BizException("无法自动推导修复项：规则「" + rule.getName() + "」的比较方式不支持自动修复");
            }
            BigDecimal cur = field.equals(rule.getFieldKey()) ? a : b;
            before = fmt(cur);
            after = fmt(suggested);
        } else {
            BigDecimal current = toNumber(props.get(rule.getFieldKey()));
            if (current == null) {
                throw new BizException("无法自动推导修复项：" + target.getName() + " 的「" + rule.getFieldKey()
                        + "」不是可比较的数值");
            }
            BigDecimal suggested = compliantValue(rule, current);
            if (suggested == null) {
                throw new BizException("无法自动推导修复项：规则「" + rule.getName() + "」的比较方式不支持自动修复");
            }
            before = fmt(current);
            after = fmt(suggested);
        }
        String label = thresholdLabel(rule);

        OntFixItem item = new OntFixItem();
        item.setInstanceId(target.getId());
        item.setInstanceName(target.getName());
        item.setTypeName(typeName);
        item.setField(field);
        item.setBefore(before);
        item.setAfter(after);
        item.setRuleId(rule.getId());
        item.setRuleCode(rule.getCode());
        item.setRuleName(rule.getName());
        item.setThresholdLabel(label);
        item.setReason("规则「" + rule.getName() + "（" + rule.getCode() + "）」判定条件为 " + ruleCondition(rule)
                + "，合规要求「" + field + "」满足 " + label + "；" + target.getName() + " 当前为 " + before
                + "，建议调整为 " + after);
        List<OntFixItem> out = new ArrayList<>();
        out.add(item);
        return out;
    }

    /** 从异常 external_key（RULE:{code}:{itemKey}）或属性「来源规则」中解析规则编码 */
    private String resolveRuleCode(OntInstance anomaly, Map<String, Object> props) {
        String ek = anomaly.getExternalKey();
        if (StringUtils.hasText(ek) && ek.startsWith(EXTERNAL_PREFIX)) {
            String rest = ek.substring(EXTERNAL_PREFIX.length());
            int i = rest.indexOf(':');
            if (i > 0) return rest.substring(0, i);
        }
        Object src = props.get("来源规则");
        if (src != null) {
            Matcher m = CODE_IN_PAREN.matcher(String.valueOf(src));
            if (m.find()) return m.group(1);
        }
        return null;
    }

    /** 规则命中对象：类型为规则检测对象、且存在 命中对象 → 异常 的 HIT_ANOMALY 边 */
    private OntInstance findHitTarget(Long domainId, Long anomalyId) {
        RelationType hitRel = null;
        for (RelationType rt : relationTypeMapper.listByDomain(domainId)) {
            if (REL_CODE_HIT_ANOMALY.equalsIgnoreCase(rt.getCode())) {
                hitRel = rt;
                break;
            }
        }
        if (hitRel == null) return null;
        OntInstance target = null;
        for (OntEdge e : edgeMapper.listByInstance(anomalyId)) {
            if (!hitRel.getId().equals(e.getRelationTypeId())) continue;
            if (!Objects.equals(anomalyId, e.getDstInstanceId())) continue;
            OntInstance src = instanceMapper.get(e.getSrcInstanceId());
            if (src != null && domainId.equals(src.getDomainId())) {
                target = src;
                break;
            }
        }
        return target;
    }

    // ==================== 应用修复（审批通过） ====================

    /**
     * 应用修复项：更新目标实例属性 → 同步图存储 → 重跑涉及的审查规则（命中消失的异常会被自动清理）。
     *
     * @return 实际修改的实例属性条数
     */
    public int applyFixes(Long domainId, List<OntFixItem> fixes) {
        if (fixes == null || fixes.isEmpty()) {
            throw new BizException("修复单没有可执行的修复项");
        }
        Set<Long> ruleIds = new LinkedHashSet<>();
        int applied = 0;
        for (OntFixItem f : fixes) {
            if (f == null || f.getInstanceId() == null || !StringUtils.hasText(f.getField())
                    || !StringUtils.hasText(f.getAfter())) {
                throw new BizException("修复项不完整（需要实例、字段与修复值）");
            }
            OntInstance inst = instanceMapper.get(f.getInstanceId());
            if (inst == null || !domainId.equals(inst.getDomainId())) {
                throw new BizException("修复目标实例不存在或不属于该本体域（实例 #" + f.getInstanceId() + "）");
            }
            ObjectType type = objectTypeMapper.get(inst.getObjectTypeId());
            if (type == null) {
                throw new BizException("修复目标实例的对象类型不存在（实例 #" + f.getInstanceId() + "）");
            }
            Map<String, Object> props = parseProps(inst.getPropsJson());
            props.put(f.getField(), parseFixValue(f.getAfter()));
            String propsJson = writeJson(props);
            inst.setPropsJson(propsJson);
            instanceMapper.update(inst);
            graphStore.syncInstance(inst.getId(), inst.getDomainId(), type.getId(), type.getCode(),
                    type.getName(), inst.getName(), type.getColor(), propsJson);
            applied++;
            if (f.getRuleId() != null) ruleIds.add(f.getRuleId());
        }
        // 重跑来源规则：不满足阈值的异常会被清理，满足的保持/更新
        for (Long ruleId : ruleIds) {
            try {
                reviewRuleService.runRule(ruleId);
            } catch (Exception e) {
                log.warn("re-run review rule #{} after data fix failed: {}", ruleId, e.getMessage());
            }
        }
        evict(domainId);
        return applied;
    }

    // ==================== 内部辅助 ====================

    /** 计算满足规则的合规值（边界值） */
    static BigDecimal compliantValue(ReviewRule rule, BigDecimal current) {
        BigDecimal t = rule.getThreshold();
        if (t == null || rule.getOperator() == null) return null;
        BigDecimal step = stepOf(t);
        BigDecimal v;
        switch (rule.getOperator().toUpperCase()) {
            case "GT" -> v = t;                          // 需 <= 阈值
            case "GTE" -> v = t.subtract(step);          // 需 < 阈值
            case "LT" -> v = t;                          // 需 >= 阈值
            case "LTE" -> v = t.add(step);               // 需 > 阈值
            case "EQ" -> v = t.add(step);                // 等于阈值判为异常 → 调到阈值之外
            case "BETWEEN" -> {
                BigDecimal t2 = rule.getThreshold2();
                if (t2 == null || t2.compareTo(t) < 0) return null;
                if (current.compareTo(t) < 0) v = t;
                else if (current.compareTo(t2) > 0) v = t2;
                else v = t.subtract(step);               // 区间内仍判为异常：调到下限之外
            }
            default -> {
                return null;
            }
        }
        //  sanity：推导结果必须已不命中规则，否则再往合规方向推一步
        if (stillMatches(rule, v)) {
            v = switch (rule.getOperator().toUpperCase()) {
                case "GT", "GTE" -> t.subtract(step);
                case "LT", "LTE" -> t.add(step);
                default -> v;
            };
        }
        return v;
    }

    /**
     * 跨字段规则的合规边界：a = fieldKey 当前值，b = compareField 当前值。
     * 修复 fieldKey 时对齐 b；修复 compareField 时对齐 a；严格不等式再退一步。
     */
    static BigDecimal compliantCrossValue(ReviewRule rule, BigDecimal a, BigDecimal b, String fixField) {
        if (a == null || b == null || rule.getOperator() == null) return null;
        boolean fixLeft = fixField == null || fixField.equals(rule.getFieldKey());
        BigDecimal base = fixLeft ? b : a;
        BigDecimal step = stepOf(base.abs().compareTo(BigDecimal.ZERO) == 0 ? BigDecimal.ONE : base);
        return switch (rule.getOperator().toUpperCase()) {
            case "GT", "LT" -> base;
            case "GTE" -> fixLeft ? base.subtract(step) : base.add(step);
            case "LTE", "EQ" -> fixLeft ? base.add(step) : base.subtract(step);
            default -> null;
        };
    }

    /** 规则判定条件文案，如「> 30」「文本包含 待整改」「预付款比例 > 质保金比例」 */
    static String ruleCondition(ReviewRule rule) {
        String vt = ReviewRuleService.valueTypeOf(rule);
        String op = rule.getOperator() == null ? "" : rule.getOperator().toUpperCase();
        if (ReviewRuleService.VALUE_TEXT.equals(vt)) {
            String t = rule.getTextValue() == null ? "" : rule.getTextValue();
            return "文本" + switch (op) {
                case "EQ" -> " = " + t;
                case "NE" -> " ≠ " + t;
                case "CONTAINS" -> " 包含 " + t;
                case "NOT_CONTAINS" -> " 不包含 " + t;
                case "IN" -> " 属于 [" + t + "]";
                case "EMPTY" -> "为空";
                case "NOT_EMPTY" -> "非空";
                default -> " " + op;
            };
        }
        if (ReviewRuleService.VALUE_CROSS_FIELD.equals(vt)) {
            String sym = switch (op) {
                case "GT" -> ">";
                case "GTE" -> "≥";
                case "LT" -> "<";
                case "LTE" -> "≤";
                case "EQ" -> "=";
                default -> op;
            };
            return "跨字段「" + rule.getFieldKey() + "」" + sym + "「" + rule.getCompareField() + "」";
        }
        if (rule.getThreshold() == null) return "";
        return switch (op) {
            case "GT" -> "> " + fmt(rule.getThreshold());
            case "GTE" -> "≥ " + fmt(rule.getThreshold());
            case "LT" -> "< " + fmt(rule.getThreshold());
            case "LTE" -> "≤ " + fmt(rule.getThreshold());
            case "EQ" -> "= " + fmt(rule.getThreshold());
            case "BETWEEN" -> fmt(rule.getThreshold()) + " ~ " + fmt(rule.getThreshold2());
            default -> "";
        };
    }

    /** 满足严格不等式所需的调整步长：整数阈值用 1，小数阈值用其最小精度（如 0.05 → 0.01） */
    private static BigDecimal stepOf(BigDecimal t) {
        if (t.scale() <= 0) return BigDecimal.ONE;
        return BigDecimal.ONE.movePointLeft(t.stripTrailingZeros().scale());
    }

    private static boolean stillMatches(ReviewRule rule, BigDecimal v) {
        BigDecimal t = rule.getThreshold();
        if (t == null || v == null) return false;
        return switch (rule.getOperator().toUpperCase()) {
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

    static String thresholdLabel(ReviewRule rule) {
        String vt = ReviewRuleService.valueTypeOf(rule);
        if (ReviewRuleService.VALUE_TEXT.equals(vt)) {
            return "合规值「" + (rule.getFixValue() == null ? "" : rule.getFixValue()) + "」";
        }
        if (ReviewRuleService.VALUE_CROSS_FIELD.equals(vt)) {
            String op = rule.getOperator() == null ? "" : rule.getOperator().toUpperCase();
            String inv = switch (op) {
                case "GT" -> "≤";
                case "GTE" -> "<";
                case "LT" -> "≥";
                case "LTE" -> ">";
                case "EQ" -> "≠";
                default -> op;
            };
            String target = StringUtils.hasText(rule.getFixField()) ? rule.getFixField() : rule.getFieldKey();
            return "「" + target + "」" + inv + "「"
                    + (target.equals(rule.getFieldKey()) ? rule.getCompareField() : rule.getFieldKey()) + "」";
        }
        if (rule.getOperator() == null || rule.getThreshold() == null) return "";
        return switch (rule.getOperator().toUpperCase()) {
            case "GT" -> "≤ " + fmt(rule.getThreshold());
            case "GTE" -> "< " + fmt(rule.getThreshold());
            case "LT" -> "≥ " + fmt(rule.getThreshold());
            case "LTE" -> "> " + fmt(rule.getThreshold());
            case "EQ" -> "≠ " + fmt(rule.getThreshold());
            case "BETWEEN" -> fmt(rule.getThreshold()) + " ~ " + fmt(rule.getThreshold2());
            default -> "";
        };
    }
    // 数值 EQ 的合规目标是「不等于阈值」，标签沿用 ≠ 表达

    /** 修复值写入实例属性：纯数字转数值，否则保留文本 */
    static Object parseFixValue(String after) {
        String s = after == null ? "" : after.trim();
        if (s.matches("^[+-]?\\d+(\\.\\d+)?$")) {
            try {
                return new BigDecimal(s).stripTrailingZeros();
            } catch (Exception ignore) {
                return s;
            }
        }
        return s;
    }

    static String fmt(BigDecimal v) {
        if (v == null) return "";
        BigDecimal s = v.stripTrailingZeros();
        if (s.scale() < 0) s = s.setScale(0);
        return s.toPlainString();
    }

    static BigDecimal toNumber(Object v) {
        if (v == null) return null;
        if (v instanceof BigDecimal bd) return bd;
        if (v instanceof Number n) {
            try {
                return new BigDecimal(n.toString());
            } catch (Exception ignore) {
                return null;
            }
        }
        if (v instanceof String s) {
            String t = s.trim();
            if (t.matches("^[+-]?\\d+(\\.\\d+)?$")) {
                try {
                    return new BigDecimal(t);
                } catch (Exception ignore) {
                    return null;
                }
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseProps(String json) {
        if (!StringUtils.hasText(json)) return new LinkedHashMap<>();
        try {
            Map<String, Object> m = objectMapper.readValue(json, LinkedHashMap.class);
            return m == null ? new LinkedHashMap<>() : m;
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    private String writeJson(Object o) {
        try {
            return objectMapper.writeValueAsString(o);
        } catch (Exception e) {
            throw new BizException("序列化实例属性失败");
        }
    }

    private void evict(Long domainId) {
        try {
            redis.delete("ont:graph:" + domainId);
        } catch (Exception e) {
            log.warn("redis evict failed: {}", e.getMessage());
        }
    }
}
