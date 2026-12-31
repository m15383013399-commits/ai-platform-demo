package com.aiplatform.ontology.service;

import com.aiplatform.common.BizException;
import com.aiplatform.ontology.entity.*;
import com.aiplatform.ontology.mapper.DomainMapper;
import com.aiplatform.ontology.mapper.ObjectTypeMapper;
import com.aiplatform.ontology.mapper.OntologyVersionMapper;
import com.aiplatform.ontology.mapper.RelationTypeMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 本体版本与快照服务。
 *
 * 模型：草稿版本（version_id = 0 的活类型）+ 发布版本（冻结的快照）。
 * - 草稿：直接在 ont_object_type / ont_relation_type 上编辑，改动只影响草稿
 * - 发布：把当前草稿的「类型（含属性） + 关系类型」序列化进 snapshot_json 并冻结；
 *   冻结版本会把草稿类型复制成带 version_id 的历史行，之后编辑草稿不影响已发布版本
 * - 回滚：把目标历史版本的 schema 复制回草稿（不改已发布历史）
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OntologyVersionService {

    private final OntologyVersionMapper versionMapper;
    private final DomainMapper domainMapper;
    private final ObjectTypeMapper objectTypeMapper;
    private final RelationTypeMapper relationTypeMapper;
    private final ObjectMapper objectMapper;
    private final DefinitionGuard guard;
    private final GraphStore graphStore;

    // ==================== 查询 ====================

    public List<OntologyVersion> list(Long domainId) {
        requireDomain(domainId);
        List<OntologyVersion> list = versionMapper.listByDomain(domainId);
        for (OntologyVersion v : list) {
            Domain d = domainMapper.get(domainId);
            if (d != null) {
                v.setDomainName(d.getName());
                v.setDomainCode(d.getCode());
            }
        }
        return list;
    }

    public OntologyVersion detail(Long versionId) {
        OntologyVersion v = versionMapper.get(versionId);
        if (v == null) {
            throw new BizException("版本不存在");
        }
        Domain d = domainMapper.get(v.getDomainId());
        if (d != null) {
            v.setDomainName(d.getName());
            v.setDomainCode(d.getCode());
        }
        return v;
    }

    /** 某域当前已发布版本（无则返回 null） */
    public OntologyVersion published(Long domainId) {
        return versionMapper.getPublished(domainId);
    }

    // ==================== 发布 ====================

    /**
     * 发布当前草稿为新版本。
     * 复制草稿类型 → 生成带 version_id 的历史行（冻结），草稿保持不变可继续编辑。
     */
    @Transactional
    public OntologyVersion publish(Long domainId, String versionLabel, String changeNote, Long userId) {
        return publishSnapshot(domainId, versionLabel, changeNote, draftSnapshotJson(domainId), userId);
    }

    // ==================== 快照辅助 / 变更发布 ====================

    /** 当前草稿 schema 快照 JSON（对象类型（含属性） + 关系类型；供变更 diff / 提交冻结使用） */
    public String draftSnapshotJson(Long domainId) {
        List<ObjectType> types = objectTypeMapper.listByDomain(domainId);
        List<RelationType> rels = relationTypeMapper.listByDomain(domainId);
        return writeJson(buildSnapshot(types, rels));
    }

    /** 当前已发布基线快照 JSON（无已发布版本时返回空 schema） */
    public String publishedBaseSnapshotJson(Long domainId) {
        OntologyVersion pub = versionMapper.getPublished(domainId);
        if (pub != null && StringUtils.hasText(pub.getSnapshotJson())) {
            return pub.getSnapshotJson();
        }
        Map<String, Object> empty = new LinkedHashMap<>();
        empty.put("types", new ArrayList<>());
        empty.put("relations", new ArrayList<>());
        return writeJson(empty);
    }

    /** 下一个建议版本标签（V{max+1}） */
    public String nextVersionLabel(Long domainId) {
        return "V" + (versionMapper.maxVersionNo(domainId) + 1);
    }

    /**
     * 按给定快照发布新版本（变更审批通过时调用）。
     * 与 publish() 不同：发布内容严格取提交时冻结的快照，审批期间草稿继续编辑不影响本次发布。
     */
    @Transactional
    public OntologyVersion publishSnapshot(Long domainId, String versionLabel, String changeNote,
                                           String snapshotJson, Long userId) {
        requireDomain(domainId);
        Snapshot snap = parseSnapshot(snapshotJson);
        if (snap == null) {
            throw new BizException("变更快照缺失或不合法");
        }
        int nextNo = versionMapper.maxVersionNo(domainId) + 1;
        OntologyVersion v = new OntologyVersion();
        v.setDomainId(domainId);
        v.setVersionNo(nextNo);
        v.setVersionLabel(StringUtils.hasText(versionLabel) ? versionLabel.trim() : "V" + nextNo);
        v.setStatus(OntologyVersion.STATUS_PUBLISHED);
        v.setChangeNote(changeNote);
        v.setTypeCount(snap.types.size());
        v.setRelationCount(snap.relations.size());
        v.setPublishedBy(userId);
        v.setPublishedAt(LocalDateTime.now());
        v.setCreatedBy(userId);
        v.setSnapshotJson(snapshotJson);
        v.setSha256(sha256(snapshotJson));
        versionMapper.insert(v);
        writeTypes(v.getId(), domainId, snap);
        return detail(v.getId());
    }

    /** 发布写入新行。回滚只按编码合并草稿，保留实例、映射和规则持有的 ID。 */
    private void writeTypes(Long versionId, Long domainId, Snapshot snap) {
        Map<String, ObjectType> objects = new LinkedHashMap<>();
        Map<String, RelationType> relations = new LinkedHashMap<>();
        if (versionId == 0) {
            for (ObjectType t : objectTypeMapper.listByDomain(domainId)) objects.put(t.getCode(), t);
            for (RelationType r : relationTypeMapper.listByDomain(domainId)) relations.put(r.getCode(), r);
        }
        List<Runnable> relabel = new ArrayList<>();
        Map<String, Long> ids = new LinkedHashMap<>();
        for (SnapType t : snap.types) {
            ObjectType row = objects.remove(t.code);
            String color = StringUtils.hasText(t.color) ? t.color : "#4E7FFF";
            if (row == null) {
                row = new ObjectType();
                row.setDomainId(domainId);
                row.setVersionId(versionId);
                row.setCode(t.code);
            } else {
                checkProperties(row, t.properties);
                if (!Objects.equals(t.name, row.getName()) || !Objects.equals(color, row.getColor())) {
                    Long id = row.getId();
                    relabel.add(() -> graphStore.updateObjectLabel(domainId, id, t.name, color));
                }
            }
            row.setName(t.name);
            row.setColor(color);
            row.setDescription(t.description);
            row.setProperties(t.properties);
            if (row.getId() == null) objectTypeMapper.insert(row);
            else objectTypeMapper.update(row);
            ids.put(t.code, row.getId());
        }
        for (SnapRel r : snap.relations) {
            Long src = ids.get(r.srcCode), dst = ids.get(r.dstCode);
            if (src == null || dst == null) throw new BizException("关系「" + r.name + "」缺少端点，操作已取消");
            RelationType row = relations.remove(r.code);
            if (row == null) {
                row = new RelationType();
                row.setDomainId(domainId);
                row.setVersionId(versionId);
                row.setCode(r.code);
            } else {
                if (!src.equals(row.getSrcTypeId()) || !dst.equals(row.getDstTypeId())) guard.checkRelationChange(row);
                if (!Objects.equals(row.getName(), r.name)) {
                    Long id = row.getId();
                    relabel.add(() -> graphStore.updateRelationLabel(domainId, id, r.name));
                }
            }
            row.setName(r.name);
            row.setSrcTypeId(src);
            row.setDstTypeId(dst);
            row.setDescription(r.description);
            if (row.getId() == null) relationTypeMapper.insert(row);
            else relationTypeMapper.update(row);
        }
        for (RelationType r : relations.values()) {
            guard.checkRelationChange(r);
            relationTypeMapper.delete(r.getId());
        }
        for (ObjectType t : objects.values()) {
            guard.checkObjectRemoval(t);
            objectTypeMapper.delete(t.getId());
        }
        relabel.forEach(Runnable::run);
    }

    private void checkProperties(ObjectType object, List<PropertyDefinition> target) {
        Map<String, PropertyDefinition> byCode = target.stream()
                .collect(Collectors.toMap(PropertyDefinition::code, Function.identity()));
        for (PropertyDefinition p : object.getProperties()) {
            guard.checkPropertyChange(object, p, byCode.remove(p.code()));
        }
        for (PropertyDefinition p : byCode.values()) guard.checkPropertyChange(object, null, p);
    }

    @Transactional
    public OntologyVersion rollback(Long versionId, Long userId) {
        OntologyVersion v = detail(versionId);
        Snapshot snap = parseSnapshot(v.getSnapshotJson());
        if (snap == null || snap.types.size() != v.getTypeCount() || snap.relations.size() != v.getRelationCount()) {
            throw new BizException("版本快照不完整，无法回滚");
        }
        writeTypes(0L, v.getDomainId(), snap);
        log.info("user {} rolled back domain {} to version {}", userId, v.getDomainId(), v.getVersionNo());
        return v;
    }

    /** 删除草稿版本记录（仅草稿可删；已发布版本保留历史） */
    @Transactional
    public void deleteDraft(Long versionId) {
        OntologyVersion v = versionMapper.get(versionId);
        if (v == null) {
            return;
        }
        if (!OntologyVersion.STATUS_DRAFT.equals(v.getStatus())) {
            throw new BizException("只能删除草稿版本，已发布版本需先归档");
        }
        versionMapper.delete(versionId);
    }

    /** 归档已发布版本（保留快照，不再作为当前发布版本） */
    @Transactional
    public OntologyVersion archive(Long versionId) {
        OntologyVersion v = versionMapper.get(versionId);
        if (v == null) {
            throw new BizException("版本不存在");
        }
        if (!OntologyVersion.STATUS_PUBLISHED.equals(v.getStatus())) {
            throw new BizException("只能归档已发布版本");
        }
        v.setStatus(OntologyVersion.STATUS_ARCHIVED);
        versionMapper.update(v);
        return v;
    }

    /** 删除某域的全部版本记录（域删除时级联调用） */
    @Transactional
    public void deleteByDomain(Long domainId) {
        versionMapper.deleteByDomain(domainId);
    }

    // ==================== 内部 ====================

    private Domain requireDomain(Long domainId) {
        Domain d = domainMapper.get(domainId);
        if (d == null) {
            throw new BizException("本体域不存在");
        }
        return d;
    }

    private Map<String, Object> buildSnapshot(List<ObjectType> types, List<RelationType> rels) {
        List<Map<String, Object>> ts = new ArrayList<>();
        Map<Long, String> idToCode = new LinkedHashMap<>();
        for (ObjectType t : types) {
            idToCode.put(t.getId(), t.getCode());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", t.getCode());
            m.put("name", t.getName());
            m.put("color", t.getColor());
            m.put("description", t.getDescription());
            if (!t.getProperties().isEmpty()) m.put("properties", t.getProperties());
            ts.add(m);
        }
        List<Map<String, Object>> rs = new ArrayList<>();
        for (RelationType r : rels) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", r.getCode());
            m.put("name", r.getName());
            m.put("srcCode", idToCode.get(r.getSrcTypeId()));
            m.put("dstCode", idToCode.get(r.getDstTypeId()));
            m.put("description", r.getDescription());
            rs.add(m);
        }
        Map<String, Object> snap = new LinkedHashMap<>();
        snap.put("types", ts);
        snap.put("relations", rs);
        return snap;
    }

    private String writeJson(Object o) {
        try {
            return objectMapper.writeValueAsString(o);
        } catch (Exception e) {
            throw new BizException("生成版本快照失败");
        }
    }

    public Snapshot parseSnapshot(String json) {
        if (!StringUtils.hasText(json)) {
            return null;
        }
        try {
            Map<String, Object> map = objectMapper.readValue(json, Map.class);
            if (!(map.get("types") instanceof List) || !(map.get("relations") instanceof List)) return null;
            Snapshot s = new Snapshot();
            Object ts = map.get("types");
            if (ts instanceof List) {
                for (Object o : (List<?>) ts) {
                    Map<?, ?> m = (Map<?, ?>) o;
                    SnapType t = new SnapType();
                    t.setCode(str(m.get("code")));
                    t.setName(str(m.get("name")));
                    t.setColor(str(m.get("color")));
                    t.setDescription(str(m.get("description")));
                    if (m.containsKey("properties")) {
                        PropertyDefinition[] list = objectMapper.convertValue(m.get("properties"), PropertyDefinition[].class);
                        t.properties = DefinitionGuard.normalize(List.of(list));
                    }
                    s.types.add(t);
                }
            }
            Object rs = map.get("relations");
            if (rs instanceof List) {
                for (Object o : (List<?>) rs) {
                    Map<?, ?> m = (Map<?, ?>) o;
                    SnapRel r = new SnapRel();
                    r.setCode(str(m.get("code")));
                    r.setName(str(m.get("name")));
                    r.setSrcCode(str(m.get("srcCode")));
                    r.setDstCode(str(m.get("dstCode")));
                    r.setDescription(str(m.get("description")));
                    s.relations.add(r);
                }
            }
            return s;
        } catch (Exception e) {
            log.warn("parse ontology snapshot failed: {}", e.getMessage());
            return null;
        }
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    public static String sha256(String content) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(content.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new BizException("计算版本哈希失败");
        }
    }

    /** 快照解析结果 */
    public static class Snapshot {
        public final List<SnapType> types = new ArrayList<>();
        public final List<SnapRel> relations = new ArrayList<>();
    }

    public static class SnapType {
        public List<PropertyDefinition> properties = List.of();
        public String code;
        public String name;
        public String color;
        public String description;

        public String getCode() { return code; }
        public void setCode(String v) { code = v; }
        public String getName() { return name; }
        public void setName(String v) { name = v; }
        public String getColor() { return color; }
        public void setColor(String v) { color = v; }
        public String getDescription() { return description; }
        public void setDescription(String v) { description = v; }
    }

    public static class SnapRel {
        public String code;
        public String name;
        public String srcCode;
        public String dstCode;
        public String description;

        public String getCode() { return code; }
        public void setCode(String v) { code = v; }
        public String getName() { return name; }
        public void setName(String v) { name = v; }
        public String getSrcCode() { return srcCode; }
        public void setSrcCode(String v) { srcCode = v; }
        public String getDstCode() { return dstCode; }
        public void setDstCode(String v) { dstCode = v; }
        public String getDescription() { return description; }
        public void setDescription(String v) { description = v; }
    }
}
