package com.aiplatform.ontology.service;

import com.aiplatform.common.BizException;
import com.aiplatform.ontology.entity.*;
import com.aiplatform.ontology.mapper.*;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Pattern;

/** 手工编辑和版本回滚共用的定义约束。以类型行判断域和版本，不信任客户端传来的归属。 */
@Component
@RequiredArgsConstructor
public class DefinitionGuard {
    private static final Pattern CODE = Pattern.compile("[\\p{IsHan}A-Za-z0-9_-]{1,64}");
    private static final Set<String> TYPES = Set.of("TEXT", "INTEGER", "DECIMAL", "DATE", "DATETIME", "BOOLEAN");
    private final OntInstanceMapper instances;
    private final OntEdgeMapper edges;
    private final OntMappingMapper mappings;
    private final ReviewRuleMapper rules;
    private final ObjectMapper json;

    static void draft(Long versionId) {
        if (versionId != null && versionId != 0) throw new BizException("历史版本只读，请切回草稿编辑");
    }

    static void sameDomain(Long actual, Long expected) {
        if (expected != null && !expected.equals(actual)) throw new BizException("所选定义不属于当前本体域");
    }

    static String code(String value) {
        if (value == null || !CODE.matcher(value.trim()).matches()
                || Set.of("__proto__", "constructor", "prototype").contains(value.trim())) {
            throw new BizException("编码请使用 1 至 64 个汉字、字母、数字、下划线或短横线，避免使用保留字");
        }
        return value.trim();
    }

    static String name(String value) {
        if (value == null || value.isBlank() || value.trim().length() > 128) {
            throw new BizException("请填写名称，最长 128 个字符");
        }
        return value.trim();
    }

    static String description(String value) {
        if (value != null && value.trim().length() > 512) throw new BizException("业务含义不能超过 512 个字符");
        return value == null ? null : value.trim();
    }

    static String color(String color) {
        if (color == null || color.isBlank()) return "#4E7FFF";
        if (!color.matches("#[0-9A-Fa-f]{6}")) throw new BizException("请使用六位十六进制颜色");
        return color;
    }

    static List<PropertyDefinition> normalize(List<PropertyDefinition> input) {
        if (input == null) return List.of();
        List<PropertyDefinition> result = new ArrayList<>();
        Set<String> codes = new HashSet<>();
        boolean hasIdentity = false;
        for (PropertyDefinition p : input) {
            if (p == null) throw new BizException("缺少属性定义");
            String key = code(p.code());
            if (!codes.add(key.toLowerCase(Locale.ROOT))) throw new BizException("属性编码「" + key + "」已存在");
            if (p.dataType() == null || !TYPES.contains(p.dataType())) throw new BizException("请选择有效的数据类型");
            if (!"NATIVE".equals(p.source()) && !p.derived()) throw new BizException("请选择原生或派生属性");
            String unit = p.unit() == null ? "" : p.unit().trim();
            if (unit.length() > 32) throw new BizException("单位不能超过 32 个字符");
            if (p.derived() && (p.required() || p.identity())) throw new BizException("未绑定的派生属性不能必填或用作身份标识");
            if (p.identity() && hasIdentity) throw new BizException("已有身份属性，请先取消原标识");
            hasIdentity |= p.identity();
            result.add(new PropertyDefinition(key, name(p.name()), description(p.description()), p.dataType(),
                    unit, p.required() || p.identity(), p.source(), p.identity()));
        }
        return result;
    }

    /** 值的校验限定于手工维护的已定义属性。未建模的历史键和值原样交给原有实例接口。 */
    static void validateValues(List<PropertyDefinition> properties, Map<String, Object> values, Map<String, Object> previous) {
        for (PropertyDefinition p : properties) {
            Object v = values.get(p.code());
            if (previous != null && previous.containsKey(p.code()) == values.containsKey(p.code())
                    && Objects.equals(previous.get(p.code()), v)) continue;
            if (p.derived()) {
                if (values.containsKey(p.code())) throw new BizException("「" + p.name() + "」是派生属性，不能手工填写");
                continue;
            }
            if (v == null || v.toString().isBlank()) {
                if (p.required()) throw new BizException("请填写「" + p.name() + "」");
                continue;
            }
            String s = v.toString().trim();
            try {
                boolean valid = switch (p.dataType()) {
                    case "TEXT" -> v instanceof String;
                    case "INTEGER" -> s.matches("[+-]?[0-9]+");
                    case "DECIMAL" -> { new BigDecimal(s); yield true; }
                    case "DATE" -> { LocalDate.parse(s); yield true; }
                    case "DATETIME" -> { LocalDateTime.parse(s.replace(' ', 'T')); yield true; }
                    case "BOOLEAN" -> "true".equalsIgnoreCase(s) || "false".equalsIgnoreCase(s);
                    default -> false;
                };
                if (!valid) throw new IllegalArgumentException();
            } catch (IllegalArgumentException | java.time.DateTimeException ex) {
                throw new BizException("「" + p.name() + "」的值不符合属性类型");
            }
        }
    }

    void checkPropertyChange(ObjectType type, PropertyDefinition old, PropertyDefinition next) {
        if (old != null && next != null && old.source().equals(next.source())
                && old.dataType().equals(next.dataType())) return;
        if (old == null && !next.derived()) return;
        String key = old == null ? next.code() : old.code();
        String prefix = "属性「" + key + "」";
        if (instances.hasProperty(type.getId(), key)) throw new BizException(prefix + "已有实例值，不能删除或改变类型、来源");
        for (ReviewRule r : rules.listByDomain(type.getDomainId())) {
            if (type.getId().equals(r.getObjectTypeId()) && (key.equals(r.getFieldKey())
                    || key.equals(r.getCompareField()) || key.equals(r.getFixField()))) {
                throw new BizException(prefix + "被指标规则「" + r.getName() + "」引用");
            }
        }
        for (OntMapping m : mappings.listByDomain(type.getDomainId())) {
            if (!"INSTANCE".equals(m.getKind()) || !type.getId().equals(m.getTargetTypeId()) || m.getPropsCols() == null) continue;
            try {
                if (json.readTree(m.getPropsCols()).has(key)) throw new BizException(prefix + "被映射「" + m.getName() + "」引用");
            } catch (JsonProcessingException e) {
                throw new BizException("无法检查映射「" + m.getName() + "」，请先检查字段配置");
            }
        }
    }

    void checkObjectRemoval(ObjectType type) {
        int count = instances.countByType(type.getId());
        if (count > 0) throw new BizException("「" + type.getName() + "」还有 " + count + " 个实例，不能删除");
        checkMapping(type.getDomainId(), "INSTANCE", type.getId());
        for (ReviewRule rule : rules.listByDomain(type.getDomainId())) {
            if (type.getId().equals(rule.getObjectTypeId())) throw new BizException("该对象被指标规则「" + rule.getName() + "」引用");
        }
    }

    void checkRelationChange(RelationType rel) {
        int count = edges.countByRelationType(rel.getId());
        if (count > 0) throw new BizException("「" + rel.getName() + "」已有 " + count + " 条实例关系，不能删除或更换端点");
        checkMapping(rel.getDomainId(), "EDGE", rel.getId());
    }

    void checkRelationRemoval(RelationType rel, int confirmedEdges) {
        checkMapping(rel.getDomainId(), "EDGE", rel.getId());
        int actual = edges.countByRelationType(rel.getId());
        if (actual != confirmedEdges) {
            throw new BizException("该关系类型下有 " + actual + " 条实例关系，请刷新后确认删除范围");
        }
    }

    private void checkMapping(Long domain, String kind, Long id) {
        for (OntMapping m : mappings.listByDomain(domain)) {
            if (kind.equals(m.getKind()) && id.equals(m.getTargetTypeId())) {
                throw new BizException("请先解除映射「" + m.getName() + "」的引用");
            }
        }
    }
}
