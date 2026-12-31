package com.aiplatform.ontology.service;

import com.aiplatform.auth.LoginUser;
import com.aiplatform.auth.UserContext;
import com.aiplatform.common.BizException;
import com.aiplatform.ontology.dto.MappingReq;
import com.aiplatform.ontology.dto.MappingVO;
import com.aiplatform.ontology.dto.SyncResultVO;
import com.aiplatform.ontology.entity.*;
import com.aiplatform.ontology.mapper.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.*;

/**
 * 本体映射（A 方案：SQL 映射 + 手动/接口同步）。
 * INSTANCE：查询行 -> 实例（key_col 为外部业务主键，按 (object_type_id, external_key) 幂等 upsert）
 * EDGE：查询行 -> 边（src_key_col / dst_key_col 引用实例外部主键，先查同域实例再按 (relation_type_id, external_key) 幂等 upsert）
 * 同步写 MySQL + Neo4j，并清 Redis 图缓存。
 * 清理策略（cleanupMissing=1 时生效）：查询成功后，只清理「本映射写入（mapping_id=当前映射）、
 * 本次结果里没出现、external_key 非空」的同类型记录；手工创建的实例/边 external_key/mapping_id 为 NULL，
 * 其它映射同步的记录也不会被误删。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OntologyMappingService {

    private static final int MAX_ERRORS = 20;

    private final OntMappingMapper mappingMapper;
    private final OntSyncLogMapper syncLogMapper;
    private final OntDatasourceMapper dsMapper;
    private final DomainMapper domainMapper;
    private final ObjectTypeMapper objectTypeMapper;
    private final RelationTypeMapper relationTypeMapper;
    private final OntInstanceMapper instanceMapper;
    private final OntEdgeMapper edgeMapper;
    private final OntologyDatasourceService dsService;
    private final ReviewRuleService reviewRuleService;
    private final GraphStore graphStore;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;

    @Value("${app.ont-sync.max-rows:50000}")
    private int maxRows;

    @Value("${app.ont-sync.query-timeout-seconds:30}")
    private int queryTimeoutSeconds;

    // ==================== 映射 CRUD ====================

    public List<MappingVO> listByDomain(Long domainId) {
        List<OntMapping> list = mappingMapper.listByDomain(domainId);
        Map<Long, OntDatasource> dsMap = new HashMap<>();
        for (OntDatasource ds : dsMapper.list()) dsMap.put(ds.getId(), ds);
        Map<Long, ObjectType> typeMap = new HashMap<>();
        for (ObjectType t : objectTypeMapper.listByDomain(domainId)) typeMap.put(t.getId(), t);
        Map<Long, RelationType> relMap = new HashMap<>();
        for (RelationType r : relationTypeMapper.listByDomain(domainId)) relMap.put(r.getId(), r);

        List<MappingVO> out = new ArrayList<>(list.size());
        for (OntMapping m : list) {
            MappingVO vo = baseVO(m);
            OntDatasource ds = dsMap.get(m.getDatasourceId());
            if (ds != null) vo.setDatasourceName(ds.getName());
            fillTarget(vo, m, typeMap, relMap);
            out.add(vo);
        }
        return out;
    }

    @Transactional
    public MappingVO create(MappingReq req) {
        LoginUser cur = UserContext.require();
        OntMapping m = build(req);
        if (m.getDomainId() == null) throw new BizException("domainId 必填");
        validate(m);
        if (mappingMapper.getByDomainAndName(m.getDomainId(), m.getName()) != null) {
            throw new BizException("该域下映射名称已存在");
        }
        m.setCreatedBy(cur.getUserId());
        mappingMapper.insert(m);
        return toVO(mappingMapper.get(m.getId()));
    }

    @Transactional
    public MappingVO update(Long id, MappingReq req) {
        OntMapping old = mappingMapper.get(id);
        if (old == null) throw new BizException("映射不存在");
        OntMapping m = build(req);
        m.setId(id);
        m.setDomainId(old.getDomainId());
        validate(m);
        OntMapping sameName = mappingMapper.getByDomainAndName(old.getDomainId(), m.getName());
        if (sameName != null && !sameName.getId().equals(id)) {
            throw new BizException("该域下映射名称已存在");
        }
        mappingMapper.update(m);
        return toVO(mappingMapper.get(id));
    }

    @Transactional
    public void delete(Long id) {
        OntMapping old = mappingMapper.get(id);
        if (old == null) return;
        mappingMapper.delete(id);
    }

    // ==================== 同步 ====================

    public SyncResultVO sync(Long id) {
        OntMapping m = mappingMapper.get(id);
        if (m == null) throw new BizException("映射不存在");
        if (m.getStatus() != null && m.getStatus() == 0) throw new BizException("映射已停用，先启用再同步");
        Domain domain = domainMapper.get(m.getDomainId());
        if (domain == null) throw new BizException("映射所属域不存在");
        OntDatasource ds = dsMapper.get(m.getDatasourceId());
        if (ds == null) throw new BizException("数据源不存在");
        if (ds.getStatus() != null && ds.getStatus() == 0) throw new BizException("数据源已停用，先启用再同步");

        long t0 = System.currentTimeMillis();
        SyncResultVO vo = new SyncResultVO();
        vo.setMappingId(id);
        int total = 0, created = 0, updated = 0, skipped = 0, deleted = 0, deletedEdges = 0;
        boolean cleanup = m.getCleanupMissing() != null && m.getCleanupMissing() == 1;
        List<String> errors = new ArrayList<>();
        try {
            List<Map<String, Object>> rows = runQuery(ds, m.getQuerySql());
            total = rows.size();
            if ("INSTANCE".equals(m.getKind())) {
                ObjectType type = objectTypeMapper.get(m.getTargetTypeId());
                if (type == null || !domain.getId().equals(type.getDomainId())) {
                    throw new BizException("目标对象类型不存在或不属于该域");
                }
                DefinitionGuard.draft(type.getVersionId());
                Map<String, String> propMap = parsePropsCols(m.getPropsCols());
                Map<String, OntInstance> existing = new HashMap<>();
                for (OntInstance i : instanceMapper.list(domain.getId(), type.getId())) {
                    if (i.getExternalKey() != null) existing.put(i.getExternalKey(), i);
                }
                Set<String> seenKeys = new HashSet<>();
                int rowNo = 0;
                for (Map<String, Object> row : rows) {
                    rowNo++;
                    String key = asText(cell(row, m.getKeyCol()));
                    if (!StringUtils.hasText(key)) {
                        skipped++;
                        addError(errors, "第 " + rowNo + " 行主键列 " + m.getKeyCol() + " 为空，已跳过");
                        continue;
                    }
                    seenKeys.add(key);
                    String name = StringUtils.hasText(m.getNameCol()) ? asText(cell(row, m.getNameCol())) : null;
                    if (!StringUtils.hasText(name)) name = key;
                    String propsJson = toPropsJson(row, propMap);
                    OntInstance old = existing.get(key);
                    if (old == null) {
                        OntInstance inst = new OntInstance();
                        inst.setDomainId(domain.getId());
                        inst.setObjectTypeId(type.getId());
                        inst.setName(name);
                        inst.setPropsJson(propsJson);
                        inst.setExternalKey(key);
                        inst.setMappingId(m.getId());
                        instanceMapper.insert(inst);
                        existing.put(key, inst);
                        created++;
                        graphStore.syncInstance(inst.getId(), inst.getDomainId(), type.getId(), type.getCode(),
                                type.getName(), inst.getName(), type.getColor(), inst.getPropsJson());
                    } else {
                        boolean contentChanged = !name.equals(old.getName()) || !sameJson(propsJson, old.getPropsJson());
                        boolean ownerChanged = !Objects.equals(old.getMappingId(), m.getId());
                        if (contentChanged) {
                            old.setName(name);
                            old.setPropsJson(propsJson);
                            old.setMappingId(m.getId());
                            instanceMapper.update(old);
                            updated++;
                            graphStore.syncInstance(old.getId(), old.getDomainId(), type.getId(), type.getCode(),
                                    type.getName(), old.getName(), type.getColor(), old.getPropsJson());
                        } else if (ownerChanged) {
                            // 内容一致但归属换了映射：只更新归属，不算更新
                            old.setMappingId(m.getId());
                            instanceMapper.update(old);
                            skipped++;
                        } else {
                            skipped++;
                        }
                    }
                }
                if (cleanup && errors.isEmpty()) {
                    for (Map.Entry<String, OntInstance> en : existing.entrySet()) {
                        if (seenKeys.contains(en.getKey())) continue;
                        // 只清理「本映射同步写入」的记录：external_key 非空且 mapping_id=当前映射；
                        // 手工实例 mapping_id/external_key 为 NULL，其它映射的记录也不会动
                        OntInstance old = en.getValue();
                        if (!Objects.equals(old.getMappingId(), m.getId())) continue;
                        List<OntEdge> relEdges = new ArrayList<>(edgeMapper.listByInstance(old.getId()));
                        for (OntEdge e : relEdges) {
                            edgeMapper.delete(e.getId());
                            graphStore.deleteEdge(e.getId());
                            deletedEdges++;
                        }
                        instanceMapper.delete(old.getId());
                        graphStore.deleteInstance(old.getId());
                        deleted++;
                    }
                }
            } else {
                RelationType rel = relationTypeMapper.get(m.getTargetTypeId());
                if (rel == null || !domain.getId().equals(rel.getDomainId())) {
                    throw new BizException("目标关系类型不存在或不属于该域");
                }
                DefinitionGuard.draft(rel.getVersionId());
                ObjectType srcType = objectTypeMapper.get(rel.getSrcTypeId());
                ObjectType dstType = objectTypeMapper.get(rel.getDstTypeId());
                if (srcType == null || dstType == null) throw new BizException("关系类型的源/目标类型不存在");

                Map<String, OntInstance> instByKey = new HashMap<>();
                for (OntInstance i : instanceMapper.list(domain.getId(), null)) {
                    if (i.getExternalKey() != null) {
                        instByKey.put(i.getObjectTypeId() + ":" + i.getExternalKey(), i);
                    }
                }
                Map<String, OntEdge> existing = new HashMap<>();
                for (OntEdge e : edgeMapper.listByDomain(domain.getId())) {
                    if (rel.getId().equals(e.getRelationTypeId()) && e.getExternalKey() != null) {
                        existing.put(e.getExternalKey(), e);
                    }
                }
                Map<String, String> propMap = parsePropsCols(m.getPropsCols());
                Set<String> seenKeys = new HashSet<>();
                int rowNo = 0;
                for (Map<String, Object> row : rows) {
                    rowNo++;
                    String srcKey = asText(cell(row, m.getSrcKeyCol()));
                    String dstKey = asText(cell(row, m.getDstKeyCol()));
                    if (!StringUtils.hasText(srcKey) || !StringUtils.hasText(dstKey)) {
                        skipped++;
                        addError(errors, "第 " + rowNo + " 行缺少源/目标主键值（" + m.getSrcKeyCol()
                                + " / " + m.getDstKeyCol() + "），已跳过");
                        continue;
                    }
                    OntInstance src = instByKey.get(rel.getSrcTypeId() + ":" + srcKey);
                    OntInstance dst = instByKey.get(rel.getDstTypeId() + ":" + dstKey);
                    if (src == null || dst == null) {
                        skipped++;
                        addError(errors, "第 " + rowNo + " 行找不到" + (src == null ? "源实例(" + srcKey + ")" : "目标实例(" + dstKey + ")")
                                + "，请先同步对应的实例映射");
                        continue;
                    }
                    if (src.getId().equals(dst.getId())) {
                        skipped++;
                        addError(errors, "第 " + rowNo + " 行源与目标相同，已跳过自连");
                        continue;
                    }
                    String ext = srcKey + "->" + dstKey;
                    seenKeys.add(ext);
                    String propsJson = toPropsJson(row, propMap);
                    OntEdge old = existing.get(ext);
                    if (old == null) {
                        OntEdge edge = new OntEdge();
                        edge.setDomainId(domain.getId());
                        edge.setRelationTypeId(rel.getId());
                        edge.setSrcInstanceId(src.getId());
                        edge.setDstInstanceId(dst.getId());
                        edge.setPropsJson(propsJson);
                        edge.setExternalKey(ext);
                        edge.setMappingId(m.getId());
                        edgeMapper.insert(edge);
                        existing.put(ext, edge);
                        created++;
                        graphStore.syncEdge(edge.getId(), edge.getDomainId(), rel.getId(), rel.getCode(), rel.getName(),
                                edge.getSrcInstanceId(), edge.getDstInstanceId(), edge.getPropsJson());
                    } else {
                        boolean contentChanged = !sameJson(propsJson, old.getPropsJson());
                        boolean ownerChanged = !Objects.equals(old.getMappingId(), m.getId());
                        if (contentChanged) {
                            old.setPropsJson(propsJson);
                            old.setMappingId(m.getId());
                            edgeMapper.update(old);
                            updated++;
                            graphStore.syncEdge(old.getId(), old.getDomainId(), rel.getId(), rel.getCode(), rel.getName(),
                                    old.getSrcInstanceId(), old.getDstInstanceId(), old.getPropsJson());
                        } else if (ownerChanged) {
                            old.setMappingId(m.getId());
                            edgeMapper.update(old);
                            skipped++;
                        } else {
                            skipped++;
                        }
                    }
                }
                if (cleanup && errors.isEmpty()) {
                    for (Map.Entry<String, OntEdge> en : existing.entrySet()) {
                        if (seenKeys.contains(en.getKey())) continue;
                        // 只清理「本映射同步写入」的边：external_key 非空且 mapping_id=当前映射，手工边不受影响
                        if (!Objects.equals(en.getValue().getMappingId(), m.getId())) continue;
                        edgeMapper.delete(en.getValue().getId());
                        graphStore.deleteEdge(en.getValue().getId());
                        deleted++;
                    }
                }
            }
            evict(domain.getId());
            long dur = System.currentTimeMillis() - t0;
            vo.setStatus("SUCCESS");
            vo.setTotal(total);
            vo.setCreated(created);
            vo.setUpdated(updated);
            vo.setSkipped(skipped);
            vo.setDeleted(deleted);
            vo.setDeletedEdges(deletedEdges);
            vo.setDurationMs(dur);
            vo.setErrors(errors);
            StringBuilder msg = new StringBuilder("共 " + total + " 行：新增 " + created + "，更新 " + updated + "，跳过 " + skipped);
            if (cleanup && !errors.isEmpty()) {
                msg.append("，有记录无法识别，本次未清理缺失数据");
            } else if (cleanup) {
                msg.append("，清理 ").append(deleted);
                if (deletedEdges > 0) msg.append("（连带删除关联边 ").append(deletedEdges).append(" 条）");
            }
            vo.setMessage(msg.toString());
            recordResult(m, "SUCCESS", total, created, updated, skipped, deleted, vo.getMessage(), dur);
            // 同步后自动按本域启用的指标规则重新判定异常（幂等；无规则或出错不影响同步结果）
            reviewRuleService.runDomainQuietly(domain.getId());
            return vo;
        } catch (Exception e) {
            String msg = rootMsg(e);
            long dur = System.currentTimeMillis() - t0;
            recordResult(m, "FAILED", total, created, updated, skipped, 0, msg, dur);
            if (e instanceof BizException be) throw be;
            throw new BizException("同步失败：" + msg);
        }
    }

    public List<OntSyncLog> logs(Long mappingId, int limit) {
        int n = Math.max(1, Math.min(limit, 100));
        return syncLogMapper.listByMapping(mappingId, n);
    }

    // ==================== 查询执行 ====================

    private List<Map<String, Object>> runQuery(OntDatasource ds, String sql) {
        String safeSql = validateQuery(sql);
        List<Map<String, Object>> rows = new ArrayList<>();
        try (Connection conn = dsService.openConnection(ds);
             Statement st = conn.createStatement()) {
            try {
                conn.setReadOnly(true);
            } catch (Exception ignore) {
            }
            st.setQueryTimeout(queryTimeoutSeconds);
            // 多取一行识别被 JDBC 截断的结果，禁止把不完整的集合当作完整来源进行覆盖或清理。
            if (maxRows > 0 && maxRows < Integer.MAX_VALUE) st.setMaxRows(maxRows + 1);
            try (ResultSet rs = st.executeQuery(safeSql)) {
                ResultSetMetaData md = rs.getMetaData();
                int cols = md.getColumnCount();
                while (rs.next()) {
                    if (maxRows > 0 && rows.size() >= maxRows) {
                        throw new BizException("查询结果超过 " + maxRows + " 行，已停止同步，未写入或清理数据");
                    }
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 1; i <= cols; i++) {
                        String label = md.getColumnLabel(i);
                        Object v = rs.getObject(i);
                        if (v instanceof java.sql.Timestamp ts) v = ts.toLocalDateTime().toString();
                        else if (v instanceof java.sql.Date d) v = d.toLocalDate().toString();
                        else if (v instanceof java.sql.Time t) v = t.toLocalTime().toString();
                        else if (v instanceof byte[]) v = "[binary]";
                        row.put(label, v);
                    }
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            throw new BizException("执行查询失败：" + e.getMessage());
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException("连接数据源失败：" + rootMsg(e));
        }
        return rows;
    }

    private String validateQuery(String raw) {
        if (!StringUtils.hasText(raw)) throw new BizException("查询 SQL 必填");
        String sql = raw.trim();
        while (sql.endsWith(";")) sql = sql.substring(0, sql.length() - 1).trim();
        if (sql.isEmpty()) throw new BizException("查询 SQL 必填");
        if (sql.contains(";")) throw new BizException("只允许单条 SELECT 查询，SQL 中不能包含分号");
        String lower = sql.toLowerCase(Locale.ROOT);
        if (!lower.matches("(?s)^(select|with)\\b.*")) {
            throw new BizException("只允许只读 SELECT 查询（可用 WITH）");
        }
        if (lower.contains(" into outfile") || lower.contains(" into dumpfile")
                || lower.contains(" for update") || lower.contains(" lock in share mode")) {
            throw new BizException("查询不允许写文件或加锁（INTO OUTFILE / FOR UPDATE 等）");
        }
        return sql;
    }

    // ==================== 校验与转换 ====================

    private OntMapping build(MappingReq req) {
        OntMapping m = new OntMapping();
        m.setDomainId(req.getDomainId());
        m.setDatasourceId(req.getDatasourceId());
        m.setName(req.getName() == null ? null : req.getName().trim());
        m.setKind(req.getKind() == null ? "" : req.getKind().trim().toUpperCase(Locale.ROOT));
        m.setTargetTypeId(req.getTargetTypeId());
        m.setQuerySql(req.getQuerySql() == null ? null : req.getQuerySql().trim());
        m.setKeyCol(trimToNull(req.getKeyCol()));
        m.setNameCol(trimToNull(req.getNameCol()));
        m.setSrcKeyCol(trimToNull(req.getSrcKeyCol()));
        m.setDstKeyCol(trimToNull(req.getDstKeyCol()));
        m.setPropsCols(writeProps(req.getPropsCols()));
        m.setStatus(req.getStatus() == null ? 1 : req.getStatus());
        m.setCleanupMissing(Boolean.TRUE.equals(req.getCleanupMissing()) ? 1 : 0);
        return m;
    }

    private void validate(OntMapping m) {
        if (!StringUtils.hasText(m.getName())) throw new BizException("映射名称必填");
        if (m.getDomainId() == null) throw new BizException("domainId 必填");
        if (domainMapper.get(m.getDomainId()) == null) throw new BizException("域不存在");
        if (m.getDatasourceId() == null || dsMapper.get(m.getDatasourceId()) == null) {
            throw new BizException("数据源不存在");
        }
        if (!"INSTANCE".equals(m.getKind()) && !"EDGE".equals(m.getKind())) {
            throw new BizException("kind 只能是 INSTANCE 或 EDGE");
        }
        if (m.getTargetTypeId() == null) {
            throw new BizException("targetTypeId 必填（INSTANCE 填对象类型 id，EDGE 填关系类型 id）");
        }
        if ("INSTANCE".equals(m.getKind())) {
            ObjectType t = objectTypeMapper.get(m.getTargetTypeId());
            if (t == null || !m.getDomainId().equals(t.getDomainId())) {
                throw new BizException("目标对象类型不存在或不属于该域");
            }
            DefinitionGuard.draft(t.getVersionId());
            Map<String, String> fields = parsePropsCols(m.getPropsCols());
            for (PropertyDefinition p : t.getProperties()) {
                if (p.derived() && fields.containsKey(p.code())) throw new BizException("派生属性不能绑定来源字段");
            }
            if (!StringUtils.hasText(m.getKeyCol())) throw new BizException("INSTANCE 映射必填 keyCol（业务主键列）");
            if (!StringUtils.hasText(m.getNameCol())) throw new BizException("INSTANCE 映射必填 nameCol（名称列）");
        } else {
            RelationType r = relationTypeMapper.get(m.getTargetTypeId());
            if (r == null || !m.getDomainId().equals(r.getDomainId())) {
                throw new BizException("目标关系类型不存在或不属于该域");
            }
            DefinitionGuard.draft(r.getVersionId());
            if (!StringUtils.hasText(m.getSrcKeyCol()) || !StringUtils.hasText(m.getDstKeyCol())) {
                throw new BizException("EDGE 映射必填 srcKeyCol 和 dstKeyCol（源/目标实例业务主键列）");
            }
        }
        m.setQuerySql(validateQuery(m.getQuerySql()));
    }

    private String writeProps(Map<String, String> map) {
        if (map == null || map.isEmpty()) return null;
        Map<String, String> clean = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : map.entrySet()) {
            String k = e.getKey() == null ? "" : e.getKey().trim();
            String v = e.getValue() == null ? "" : e.getValue().trim();
            if (k.isEmpty() && v.isEmpty()) continue;
            if (k.isEmpty() || v.isEmpty()) throw new BizException("属性映射需同时填写属性名和列名");
            clean.put(k, v);
        }
        if (clean.isEmpty()) return null;
        try {
            return objectMapper.writeValueAsString(clean);
        } catch (Exception e) {
            throw new BizException("属性映射格式不合法");
        }
    }

    private Map<String, String> parsePropsCols(String json) {
        if (!StringUtils.hasText(json)) return Collections.emptyMap();
        try {
            Map<String, String> map = objectMapper.readValue(json, new TypeReference<LinkedHashMap<String, String>>() {});
            return map == null ? Collections.emptyMap() : map;
        } catch (Exception e) {
            return Collections.emptyMap();
        }
    }

    private String toPropsJson(Map<String, Object> row, Map<String, String> propMap) {
        if (propMap.isEmpty()) return "{}";
        Map<String, Object> props = new LinkedHashMap<>();
        for (Map.Entry<String, String> en : propMap.entrySet()) {
            Object v = cell(row, en.getValue());
            if (v != null) props.put(en.getKey(), v);
        }
        if (props.isEmpty()) return "{}";
        try {
            return objectMapper.writeValueAsString(props);
        } catch (Exception e) {
            throw new BizException("属性序列化失败");
        }
    }

    private MappingVO toVO(OntMapping m) {
        MappingVO vo = baseVO(m);
        OntDatasource ds = dsMapper.get(m.getDatasourceId());
        if (ds != null) vo.setDatasourceName(ds.getName());
        fillTarget(vo, m, null, null);
        return vo;
    }

    private void fillTarget(MappingVO vo, OntMapping m, Map<Long, ObjectType> typeMap, Map<Long, RelationType> relMap) {
        if ("INSTANCE".equals(m.getKind())) {
            ObjectType t = typeMap != null ? typeMap.get(m.getTargetTypeId()) : objectTypeMapper.get(m.getTargetTypeId());
            if (t != null) {
                vo.setTargetTypeName(t.getName());
                vo.setTargetTypeCode(t.getCode());
            }
        } else {
            RelationType r = relMap != null ? relMap.get(m.getTargetTypeId()) : relationTypeMapper.get(m.getTargetTypeId());
            if (r != null) {
                vo.setTargetTypeName(r.getName());
                vo.setTargetTypeCode(r.getCode());
            }
        }
    }

    private MappingVO baseVO(OntMapping m) {
        MappingVO vo = new MappingVO();
        vo.setId(m.getId());
        vo.setDomainId(m.getDomainId());
        vo.setDatasourceId(m.getDatasourceId());
        vo.setName(m.getName());
        vo.setKind(m.getKind());
        vo.setTargetTypeId(m.getTargetTypeId());
        vo.setQuerySql(m.getQuerySql());
        vo.setKeyCol(m.getKeyCol());
        vo.setNameCol(m.getNameCol());
        vo.setSrcKeyCol(m.getSrcKeyCol());
        vo.setDstKeyCol(m.getDstKeyCol());
        vo.setPropsCols(parsePropsCols(m.getPropsCols()));
        vo.setStatus(m.getStatus());
        vo.setCleanupMissing(m.getCleanupMissing() != null && m.getCleanupMissing() == 1);
        vo.setLastSyncAt(m.getLastSyncAt());
        vo.setLastSyncStatus(m.getLastSyncStatus());
        vo.setLastSyncMsg(m.getLastSyncMsg());
        vo.setCreatedAt(m.getCreatedAt());
        vo.setUpdatedAt(m.getUpdatedAt());
        return vo;
    }

    private void recordResult(OntMapping m, String status, int total, int created, int updated, int skipped,
                              int deleted, String msg, long dur) {
        String shortMsg = msg == null ? null : (msg.length() > 500 ? msg.substring(0, 500) : msg);
        try {
            OntSyncLog l = new OntSyncLog();
            l.setMappingId(m.getId());
            l.setDomainId(m.getDomainId());
            l.setStatus(status);
            l.setTotalRows(total);
            l.setCreatedCnt(created);
            l.setUpdatedCnt(updated);
            l.setSkippedCnt(skipped);
            l.setDeletedCnt(deleted);
            l.setErrorMsg(shortMsg);
            l.setDurationMs(dur);
            syncLogMapper.insert(l);
        } catch (Exception e) {
            log.warn("save sync log failed: {}", e.getMessage());
        }
        try {
            mappingMapper.updateSyncResult(m.getId(), status, shortMsg);
        } catch (Exception e) {
            log.warn("update mapping sync result failed: {}", e.getMessage());
        }
    }

    private void evict(Long domainId) {
        try {
            redis.delete("ont:graph:" + domainId);
        } catch (Exception e) {
            log.warn("redis evict failed: {}", e.getMessage());
        }
    }

    private static Object cell(Map<String, Object> row, String col) {
        if (col == null) return null;
        if (row.containsKey(col)) return row.get(col);
        for (Map.Entry<String, Object> en : row.entrySet()) {
            if (en.getKey().equalsIgnoreCase(col)) return en.getValue();
        }
        return null;
    }

    private static String asText(Object v) {
        if (v == null) return null;
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? null : s;
    }

    private static String trimToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    /** MySQL JSON 列读回会带空格（{"a": "b"}），与写入时的紧凑 JSON 做语义比较，避免每次同步误判为更新 */
    private boolean sameJson(String a, String b) {
        if (Objects.equals(a, b)) return true;
        if (a == null || b == null) return false;
        try {
            return objectMapper.readTree(a).equals(objectMapper.readTree(b));
        } catch (Exception e) {
            return false;
        }
    }

    private static void addError(List<String> errors, String msg) {
        if (errors.size() < MAX_ERRORS) errors.add(msg);
    }

    private static String rootMsg(Throwable e) {
        return OntologyDatasourceService.rootMsg(e);
    }
}
