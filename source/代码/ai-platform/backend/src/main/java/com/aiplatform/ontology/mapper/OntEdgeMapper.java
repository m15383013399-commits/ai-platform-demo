package com.aiplatform.ontology.mapper;

import com.aiplatform.ontology.entity.OntEdge;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface OntEdgeMapper {

    @Select("SELECT * FROM ont_edge WHERE domain_id = #{domainId} ORDER BY id")
    List<OntEdge> listByDomain(Long domainId);

    /** 多域查询（子树召回用） */
    @Select("<script>" +
            "SELECT * FROM ont_edge WHERE domain_id IN " +
            "<foreach item='d' collection='domainIds' open='(' separator=',' close=')'>#{d}</foreach> " +
            " ORDER BY id" +
            "</script>")
    List<OntEdge> listByDomains(@Param("domainIds") List<Long> domainIds);

    @Select("SELECT * FROM ont_edge WHERE relation_type_id = #{relationTypeId}")
    List<OntEdge> listByRelationType(Long relationTypeId);

    @Select("SELECT COUNT(*) FROM ont_edge WHERE relation_type_id = #{id}")
    int countByRelationType(Long id);

    @Select("SELECT * FROM ont_edge WHERE src_instance_id = #{instanceId} OR dst_instance_id = #{instanceId}")
    List<OntEdge> listByInstance(Long instanceId);

    @Select("SELECT COUNT(*) FROM ont_edge")
    int countAll();

    @Select("SELECT * FROM ont_edge WHERE id = #{id}")
    OntEdge get(Long id);

    @Insert("INSERT INTO ont_edge(domain_id, relation_type_id, src_instance_id, dst_instance_id, props_json, external_key, mapping_id) " +
            "VALUES(#{domainId}, #{relationTypeId}, #{srcInstanceId}, #{dstInstanceId}, #{propsJson}, #{externalKey}, #{mappingId})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(OntEdge edge);

    @Select("SELECT * FROM ont_edge WHERE relation_type_id = #{relationTypeId} AND external_key = #{externalKey}")
    OntEdge getByExternalKey(@Param("relationTypeId") Long relationTypeId, @Param("externalKey") String externalKey);

    @Update("UPDATE ont_edge SET props_json = #{propsJson}, mapping_id = #{mappingId} WHERE id = #{id}")
    int update(OntEdge edge);

    @Delete("DELETE FROM ont_edge WHERE id = #{id}")
    int delete(Long id);

    @Delete("DELETE FROM ont_edge WHERE domain_id = #{domainId}")
    int deleteByDomain(Long domainId);

    @Delete("DELETE FROM ont_edge WHERE relation_type_id = #{relationTypeId}")
    int deleteByRelationType(Long relationTypeId);

    @Delete("DELETE FROM ont_edge WHERE src_instance_id = #{instanceId} OR dst_instance_id = #{instanceId}")
    int deleteByInstance(Long instanceId);
}
