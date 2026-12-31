package com.aiplatform.ontology.service;

import com.aiplatform.ontology.dto.GraphVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Record;
import org.neo4j.driver.Session;
import org.neo4j.driver.Value;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Neo4j 图存储：节点 = OntInstance，边 = ONT_EDGE 关系。
 * MySQL 是权威数据，Neo4j 是图查询/可视化索引，由 OntologyService 负责双写。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GraphStore {

    private final Driver driver;

    public void syncInstance(long id, long domainId, long typeId, String typeCode, String typeName,
                             String name, String color, String propsJson) {
        Map<String, Object> p = new HashMap<>();
        p.put("id", id);
        p.put("domainId", domainId);
        p.put("typeId", typeId);
        p.put("typeCode", typeCode);
        p.put("typeName", typeName);
        p.put("name", name);
        p.put("color", color);
        p.put("props", propsJson == null ? "{}" : propsJson);
        try (Session session = driver.session()) {
            session.run("MERGE (n:OntInstance {id: $id}) " +
                            "SET n.domainId = $domainId, n.typeId = $typeId, n.typeCode = $typeCode, " +
                            "    n.typeName = $typeName, n.name = $name, n.color = $color, n.props = $props",
                    p);
        }
    }

    /** 变更类型名称或颜色时只更新图索引的显示字段，不重写实例数据。 */
    public void updateObjectLabel(long domainId, long typeId, String name, String color) {
        try (Session session = driver.session()) {
            session.run("MATCH (n:OntInstance {domainId:$domain, typeId:$type}) SET n.typeName=$name, n.color=$color",
                    Map.of("domain", domainId, "type", typeId, "name", name, "color", color)).consume();
        }
    }

    public void updateRelationLabel(long domainId, long typeId, String name) {
        try (Session session = driver.session()) {
            session.run("MATCH ()-[r:ONT_EDGE {domainId:$domain, relationTypeId:$type}]->() SET r.relationName=$name",
                    Map.of("domain", domainId, "type", typeId, "name", name)).consume();
        }
    }

    public void deleteInstance(long id) {
        try (Session session = driver.session()) {
            session.run("MATCH (n:OntInstance {id: $id}) DETACH DELETE n", Map.of("id", id));
        }
    }

    public void syncEdge(long id, long domainId, long relationTypeId, String relationCode, String relationName,
                         long srcId, long dstId, String propsJson) {
        Map<String, Object> p = new HashMap<>();
        p.put("id", id);
        p.put("domainId", domainId);
        p.put("relationTypeId", relationTypeId);
        p.put("relationCode", relationCode);
        p.put("relationName", relationName);
        p.put("srcId", srcId);
        p.put("dstId", dstId);
        p.put("props", propsJson == null ? "{}" : propsJson);
        try (Session session = driver.session()) {
            session.run("MATCH (a:OntInstance {id: $srcId}), (b:OntInstance {id: $dstId}) " +
                            "MERGE (a)-[r:ONT_EDGE {id: $id}]->(b) " +
                            "SET r.domainId = $domainId, r.relationTypeId = $relationTypeId, " +
                            "    r.relationCode = $relationCode, r.relationName = $relationName, r.props = $props",
                    p);
        }
    }

    public void deleteEdge(long id) {
        try (Session session = driver.session()) {
            session.run("MATCH ()-[r:ONT_EDGE {id: $id}]->() DELETE r", Map.of("id", id));
        }
    }

    public void clearDomain(long domainId) {
        try (Session session = driver.session()) {
            session.run("MATCH (n:OntInstance {domainId: $d}) DETACH DELETE n", Map.of("d", domainId));
        }
    }

    public GraphVO fetch(long domainId) {
        GraphVO vo = new GraphVO();
        try (Session session = driver.session()) {
            List<Record> nodeRecords = session.run(
                    "MATCH (n:OntInstance {domainId: $d}) " +
                            "RETURN n.id AS id, n.name AS name, n.typeId AS typeId, n.typeCode AS typeCode, " +
                            "       n.typeName AS typeName, n.color AS color, n.props AS props " +
                            "ORDER BY n.id",
                    Map.of("d", domainId)).list();
            for (Record r : nodeRecords) {
                GraphVO.GraphNode n = new GraphVO.GraphNode();
                n.setId(longVal(r, "id"));
                n.setName(strVal(r, "name"));
                n.setTypeId(longVal(r, "typeId"));
                n.setTypeCode(strVal(r, "typeCode"));
                n.setTypeName(strVal(r, "typeName"));
                n.setColor(strVal(r, "color"));
                n.setProps(strVal(r, "props"));
                vo.getNodes().add(n);
            }
            List<Record> edgeRecords = session.run(
                    "MATCH (a:OntInstance {domainId: $d})-[r:ONT_EDGE]->(b:OntInstance {domainId: $d}) " +
                            "RETURN r.id AS id, a.id AS source, b.id AS target, r.relationTypeId AS relationTypeId, " +
                            "       r.relationCode AS relationCode, r.relationName AS relationName, r.props AS props " +
                            "ORDER BY r.id",
                    Map.of("d", domainId)).list();
            for (Record r : edgeRecords) {
                GraphVO.GraphEdge e = new GraphVO.GraphEdge();
                e.setId(longVal(r, "id"));
                e.setSource(longVal(r, "source"));
                e.setTarget(longVal(r, "target"));
                e.setRelationTypeId(longVal(r, "relationTypeId"));
                e.setRelationCode(strVal(r, "relationCode"));
                e.setRelationName(strVal(r, "relationName"));
                e.setProps(strVal(r, "props"));
                vo.getEdges().add(e);
            }
        }
        return vo;
    }

    public boolean ping() {
        try (Session session = driver.session()) {
            session.run("RETURN 1").consume();
            return true;
        } catch (Exception e) {
            log.warn("neo4j ping failed: {}", e.getMessage());
            return false;
        }
    }

    private static Long longVal(Record r, String key) {
        Value v = r.get(key);
        return v.isNull() ? null : v.asLong();
    }

    private static String strVal(Record r, String key) {
        Value v = r.get(key);
        return v.isNull() ? null : v.asString();
    }
}
