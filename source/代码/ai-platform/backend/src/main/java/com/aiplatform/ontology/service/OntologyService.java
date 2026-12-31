package com.aiplatform.ontology.service;

import com.aiplatform.common.BizException;
import com.aiplatform.ontology.dto.EdgeReq;
import com.aiplatform.ontology.dto.GraphVO;
import com.aiplatform.ontology.dto.InstanceReq;
import com.aiplatform.ontology.entity.*;
import com.aiplatform.ontology.mapper.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.aiplatform.ontology.service.DefinitionGuard.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class OntologyService {

    private final DefinitionGuard guard;
    private final DomainMapper domainMapper;
    private final ObjectTypeMapper objectTypeMapper;
    private final RelationTypeMapper relationTypeMapper;
    private final OntInstanceMapper instanceMapper;
    private final OntEdgeMapper edgeMapper;
    private final OntMappingMapper mappingMapper;
    private final OntSyncLogMapper syncLogMapper;
    private final ReviewRuleMapper reviewRuleMapper;
    private final OntologyNamespaceService namespaceService;
    private final OntologyVersionService versionService;
    private final OntChangeMapper changeMapper;
    private final GraphStore graphStore;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;

    @Value("${app.graph.cache-ttl-seconds:300}")
    private long cacheTtlSeconds;

    // ==================== 域 ====================

    public List<Domain> listDomains() {
        return namespaceService.listTree();
    }

    @Transactional
    public Domain createDomain(Domain d) {
        return namespaceService.create(d);
    }

    @Transactional
    public void updateDomain(Long id, Domain d) {
        namespaceService.update(id, d);
    }

    /** 删除域及其整棵子树（级联清理各域的数据与版本） */
    @Transactional
    public void deleteDomain(Long id) {
        Domain old = domainMapper.get(id);
        if (old == null) return;
        List<Long> ids = namespaceService.collectSubtreeIds(id);
        for (Long did : ids) {
            graphStore.clearDomain(did);
            reviewRuleMapper.deleteByDomain(did);
            mappingMapper.deleteByDomain(did);
            syncLogMapper.deleteByDomain(did);
            edgeMapper.deleteByDomain(did);
            instanceMapper.deleteByDomain(did);
            relationTypeMapper.deleteByDomain(did);
            objectTypeMapper.deleteByDomain(did);
            versionService.deleteByDomain(did);
            changeMapper.deleteByDomain(did);
            evict(did);
        }
        domainMapper.deleteBatch(ids);
    }

    public OntologyVersion rollback(Long id, Long userId) {
        OntologyVersion restored = versionService.rollback(id, userId);
        evict(restored.getDomainId());
        return restored;
    }

    // ==================== 对象类型 ====================

    private void requireDomain(Long domainId) {
        if (domainId == null || domainMapper.get(domainId) == null) throw new BizException("本体域不存在");
    }

    private boolean historical(Long domainId, Long versionId) {
        requireDomain(domainId);
        if (versionId == null || versionId == 0) return false;
        sameDomain(versionService.detail(versionId).getDomainId(), domainId);
        return true;
    }

    public List<ObjectType> listObjectTypes(Long domainId, Long versionId) {
        return historical(domainId, versionId) ? objectTypeMapper.listByVersion(versionId)
                : objectTypeMapper.listByDomain(domainId);
    }

    @Transactional
    public ObjectType createObjectType(ObjectType t) {
        requireDomain(t.getDomainId());
        draft(t.getVersionId());
        t.setVersionId(0L);
        t.setCode(code(t.getCode()));
        t.setName(name(t.getName()));
        t.setColor(color(t.getColor()));
        t.setDescription(description(t.getDescription()));
        t.setProperties(normalize(t.getProperties()));
        objectTypeMapper.insert(t);
        return objectTypeMapper.get(t.getId());
    }

    private ObjectType draftObject(Long id, Long domainId) {
        ObjectType type = objectTypeMapper.lock(id);
        if (type == null) throw new BizException("对象类型不存在");
        draft(type.getVersionId());
        sameDomain(type.getDomainId(), domainId);
        return type;
    }

    @Transactional
    public void updateObjectType(Long id, ObjectType t) {
        ObjectType old = draftObject(id, t.getDomainId());
        draft(t.getVersionId());
        if (t.getCode() != null && !old.getCode().equals(t.getCode())) throw new BizException("对象编码不可修改");
        String nextName = name(t.getName());
        String nextColor = StringUtils.hasText(t.getColor()) ? color(t.getColor()) : old.getColor();
        boolean relabel = !old.getName().equals(nextName) || !Objects.equals(old.getColor(), nextColor);
        old.setName(nextName);
        old.setColor(nextColor);
        old.setDescription(description(t.getDescription()));
        objectTypeMapper.update(old);
        if (relabel && instanceMapper.countByType(id) > 0) {
            graphStore.updateObjectLabel(old.getDomainId(), id, nextName, nextColor);
            evict(old.getDomainId());
        }
    }

    /** 锁定所属类型后按编码增量修改，避免不同属性的编辑相互覆盖。 */
    @Transactional
    public void changeProperty(Long domainId, Long id, String key, PropertyDefinition input) {
        if (domainId == null) throw new BizException("请选择本体域");
        ObjectType type = draftObject(id, domainId);
        List<PropertyDefinition> items = new ArrayList<>(type.getProperties());
        PropertyDefinition next = input == null ? null : normalize(List.of(input)).get(0);
        if (key == null) {
            guard.checkPropertyChange(type, null, next);
            items.add(next);
        } else {
            PropertyDefinition old = items.stream().filter(p -> key.equals(p.code())).findFirst()
                    .orElseThrow(() -> new BizException("属性已不存在，请刷新后重试"));
            if (next != null && !key.equals(next.code())) throw new BizException("属性编码不可修改");
            guard.checkPropertyChange(type, old, next);
            if (next == null) items.remove(old);
            else items.set(items.indexOf(old), next);
        }
        type.setProperties(normalize(items));
        objectTypeMapper.update(type);
    }

    @Transactional
    public void deleteObjectType(Long id, Long domainId) {
        ObjectType old = draftObject(id, domainId);
        for (RelationType r : relationTypeMapper.listByDomain(old.getDomainId())) {
            if (id.equals(r.getSrcTypeId()) || id.equals(r.getDstTypeId())) {
                throw new BizException("请先解除关系类型「" + r.getName() + "」的引用");
            }
        }
        guard.checkObjectRemoval(old);
        objectTypeMapper.delete(id);
    }

    // ==================== 关系类型 ====================

    public List<RelationType> listRelationTypes(Long domainId, Long versionId) {
        return historical(domainId, versionId) ? relationTypeMapper.listByVersion(versionId)
                : relationTypeMapper.listByDomain(domainId);
    }

    private void checkEndpoints(RelationType t) {
        Long src = t.getSrcTypeId(), dst = t.getDstTypeId();
        if (src == null || dst == null) throw new BizException("请选择源类型和目标类型");
        draftObject(Math.min(src, dst), t.getDomainId());
        if (!src.equals(dst)) draftObject(Math.max(src, dst), t.getDomainId());
    }

    @Transactional
    public RelationType createRelationType(RelationType t) {
        requireDomain(t.getDomainId());
        draft(t.getVersionId());
        checkEndpoints(t);
        t.setCode(code(t.getCode()));
        t.setName(name(t.getName()));
        t.setDescription(description(t.getDescription()));
        t.setVersionId(0L);
        relationTypeMapper.insert(t);
        return relationTypeMapper.get(t.getId());
    }

    @Transactional
    public void updateRelationType(Long id, RelationType t) {
        RelationType old = relationTypeMapper.lock(id);
        if (old == null) throw new BizException("关系类型不存在");
        draft(old.getVersionId());
        draft(t.getVersionId());
        sameDomain(old.getDomainId(), t.getDomainId());
        if (t.getCode() != null && !old.getCode().equals(t.getCode())) throw new BizException("关系编码不可修改");
        Long src = t.getSrcTypeId() == null ? old.getSrcTypeId() : t.getSrcTypeId();
        Long dst = t.getDstTypeId() == null ? old.getDstTypeId() : t.getDstTypeId();
        if (!src.equals(old.getSrcTypeId()) || !dst.equals(old.getDstTypeId())) {
            guard.checkRelationChange(old);
            old.setSrcTypeId(src);
            old.setDstTypeId(dst);
        }
        checkEndpoints(old);
        String nextName = name(t.getName());
        boolean relabel = !old.getName().equals(nextName);
        old.setName(nextName);
        old.setDescription(description(t.getDescription()));
        relationTypeMapper.update(old);
        if (relabel && edgeMapper.countByRelationType(id) > 0) {
            graphStore.updateRelationLabel(old.getDomainId(), id, nextName);
            evict(old.getDomainId());
        }
    }

    @Transactional
    public void deleteRelationType(Long id, Long domainId, int confirmedEdges) {
        RelationType old = relationTypeMapper.lock(id);
        if (old == null) return;
        draft(old.getVersionId());
        sameDomain(old.getDomainId(), domainId);
        guard.checkRelationRemoval(old, confirmedEdges);
        if (confirmedEdges > 0) {
            for (OntEdge edge : edgeMapper.listByRelationType(id)) graphStore.deleteEdge(edge.getId());
            edgeMapper.deleteByRelationType(id);
            evict(old.getDomainId());
        }
        relationTypeMapper.delete(id);
    }

    // ==================== 实例 ====================

    public List<OntInstance> listInstances(Long domainId, Long typeId) {
        return instanceMapper.list(domainId, typeId);
    }

    @Transactional
    public OntInstance createInstance(InstanceReq req) {
        if (req.getDomainId() == null || req.getObjectTypeId() == null) {
            throw new BizException("domainId / objectTypeId 必填");
        }
        if (!StringUtils.hasText(req.getName())) throw new BizException("实例名称必填");
        ObjectType type = draftObject(req.getObjectTypeId(), req.getDomainId());
        validateValues(type.getProperties(), req.getProps() == null ? Map.of() : req.getProps(), null);

        OntInstance inst = new OntInstance();
        inst.setDomainId(req.getDomainId());
        inst.setObjectTypeId(req.getObjectTypeId());
        inst.setName(req.getName().trim());
        inst.setPropsJson(toJson(req.getProps()));
        instanceMapper.insert(inst);

        graphStore.syncInstance(inst.getId(), inst.getDomainId(), type.getId(), type.getCode(),
                type.getName(), inst.getName(), type.getColor(), inst.getPropsJson());
        evict(inst.getDomainId());
        return instanceMapper.get(inst.getId());
    }

    @Transactional
    public OntInstance updateInstance(Long id, InstanceReq req) {
        OntInstance old = instanceMapper.get(id);
        if (old == null) throw new BizException("实例不存在");
        if (StringUtils.hasText(req.getName())) old.setName(req.getName().trim());
        sameDomain(old.getDomainId(), req.getDomainId());
        if (req.getObjectTypeId() != null && !req.getObjectTypeId().equals(old.getObjectTypeId())) {
            throw new BizException("不能更换实例所属类型");
        }
        ObjectType type = draftObject(old.getObjectTypeId(), old.getDomainId());
        if (req.getProps() != null) {
            Map<String, Object> previous;
            try {
                previous = old.getPropsJson() == null ? Map.of() : objectMapper.readValue(old.getPropsJson(),
                        new com.fasterxml.jackson.core.type.TypeReference<>() {});
            } catch (java.io.IOException ex) {
                throw new BizException("无法读取原有实例属性");
            }
            validateValues(type.getProperties(), req.getProps(), previous);
            old.setPropsJson(toJson(req.getProps()));
        }
        instanceMapper.update(old);

        graphStore.syncInstance(old.getId(), old.getDomainId(), type.getId(), type.getCode(),
                type.getName(), old.getName(), type.getColor(), old.getPropsJson());
        evict(old.getDomainId());
        return instanceMapper.get(id);
    }

    @Transactional
    public void deleteInstance(Long id) {
        OntInstance old = instanceMapper.get(id);
        if (old == null) return;
        List<OntEdge> edges = edgeMapper.listByInstance(id);
        for (OntEdge e : edges) {
            graphStore.deleteEdge(e.getId());
        }
        edgeMapper.deleteByInstance(id);
        instanceMapper.delete(id);
        graphStore.deleteInstance(id);
        evict(old.getDomainId());
    }

    // ==================== 边 ====================

    public List<OntEdge> listEdges(Long domainId) {
        return edgeMapper.listByDomain(domainId);
    }

    @Transactional
    public OntEdge createEdge(EdgeReq req) {
        if (req.getRelationTypeId() == null || req.getSrcInstanceId() == null || req.getDstInstanceId() == null) {
            throw new BizException("relationTypeId / srcInstanceId / dstInstanceId 必填");
        }
        if (req.getSrcInstanceId().equals(req.getDstInstanceId())) {
            throw new BizException("不能自连");
        }
        RelationType rel = relationTypeMapper.lock(req.getRelationTypeId());
        if (rel == null) throw new BizException("关系类型不存在");
        draft(rel.getVersionId());
        sameDomain(rel.getDomainId(), req.getDomainId());
        checkEndpoints(rel);
        OntInstance src = instanceMapper.get(req.getSrcInstanceId());
        OntInstance dst = instanceMapper.get(req.getDstInstanceId());
        if (src == null || dst == null) throw new BizException("源实例或目标实例不存在");

        sameDomain(src.getDomainId(), rel.getDomainId());
        sameDomain(dst.getDomainId(), rel.getDomainId());
        ObjectType srcType = objectTypeMapper.get(rel.getSrcTypeId());
        ObjectType dstType = objectTypeMapper.get(rel.getDstTypeId());
        if (!src.getObjectTypeId().equals(rel.getSrcTypeId())) {
            throw new BizException("关系「" + rel.getName() + "」要求源类型为「" + srcType.getName() + "」");
        }
        if (!dst.getObjectTypeId().equals(rel.getDstTypeId())) {
            throw new BizException("关系「" + rel.getName() + "」要求目标类型为「" + dstType.getName() + "」");
        }

        OntEdge edge = new OntEdge();
        edge.setDomainId(rel.getDomainId());
        edge.setRelationTypeId(rel.getId());
        edge.setSrcInstanceId(src.getId());
        edge.setDstInstanceId(dst.getId());
        edge.setPropsJson(toJson(req.getProps()));
        edgeMapper.insert(edge);

        graphStore.syncEdge(edge.getId(), edge.getDomainId(), rel.getId(), rel.getCode(), rel.getName(),
                edge.getSrcInstanceId(), edge.getDstInstanceId(), edge.getPropsJson());
        evict(edge.getDomainId());
        return edgeMapper.get(edge.getId());
    }

    @Transactional
    public void deleteEdge(Long id) {
        OntEdge old = edgeMapper.get(id);
        if (old == null) return;
        edgeMapper.delete(id);
        graphStore.deleteEdge(id);
        evict(old.getDomainId());
    }

    // ==================== 图 ====================

    public GraphVO getGraph(Long domainId) {
        String key = cacheKey(domainId);
        try {
            String json = redis.opsForValue().get(key);
            if (json != null) {
                return objectMapper.readValue(json, GraphVO.class);
            }
        } catch (Exception e) {
            log.warn("redis read failed, fallback to neo4j: {}", e.getMessage());
        }
        GraphVO vo = graphStore.fetch(domainId);
        try {
            redis.opsForValue().set(key, objectMapper.writeValueAsString(vo), Duration.ofSeconds(cacheTtlSeconds));
        } catch (Exception e) {
            log.warn("redis write failed: {}", e.getMessage());
        }
        return vo;
    }

    /** 从 MySQL 全量重建 Neo4j 图（对账修复用） */
    @Transactional
    public GraphVO reindex(Long domainId) {
        graphStore.clearDomain(domainId);

        List<ObjectType> types = objectTypeMapper.listByDomain(domainId);
        for (ObjectType t : types) {
            List<OntInstance> instances = instanceMapper.list(domainId, t.getId());
            for (OntInstance inst : instances) {
                graphStore.syncInstance(inst.getId(), inst.getDomainId(), t.getId(), t.getCode(),
                        t.getName(), inst.getName(), t.getColor(), inst.getPropsJson());
            }
        }

        List<RelationType> rels = relationTypeMapper.listByDomain(domainId);
        for (RelationType rel : rels) {
            List<OntEdge> edges = edgeMapper.listByRelationType(rel.getId());
            for (OntEdge e : edges) {
                graphStore.syncEdge(e.getId(), e.getDomainId(), rel.getId(), rel.getCode(), rel.getName(),
                        e.getSrcInstanceId(), e.getDstInstanceId(), e.getPropsJson());
            }
        }
        evict(domainId);
        return graphStore.fetch(domainId);
    }

    // ==================== 工具 ====================

    private void evict(Long domainId) {
        try {
            redis.delete(cacheKey(domainId));
        } catch (Exception e) {
            log.warn("redis evict failed: {}", e.getMessage());
        }
    }

    private static String cacheKey(Long domainId) {
        return "ont:graph:" + domainId;
    }

    private String toJson(Map<String, Object> props) {
        if (props == null || props.isEmpty()) return "{}";
        try {
            return objectMapper.writeValueAsString(props);
        } catch (Exception e) {
            throw new BizException("属性不是合法 JSON");
        }
    }
}
