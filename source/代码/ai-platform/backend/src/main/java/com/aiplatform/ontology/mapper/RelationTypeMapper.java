package com.aiplatform.ontology.mapper;

import com.aiplatform.ontology.entity.RelationType;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface RelationTypeMapper {

    /** 草稿关系类型（version_id = 0）——编辑中的活定义 */
    @Select("SELECT * FROM ont_relation_type WHERE domain_id = #{domainId} AND version_id = 0 ORDER BY id")
    List<RelationType> listByDomain(Long domainId);

    /** 指定版本下的关系类型（读历史快照） */
    @Select("SELECT * FROM ont_relation_type WHERE version_id = #{versionId} ORDER BY id")
    List<RelationType> listByVersion(@Param("versionId") Long versionId);

    /** 多域查询（子树召回用） */
    @Select("<script>" +
            "SELECT * FROM ont_relation_type WHERE domain_id IN " +
            "<foreach item='d' collection='domainIds' open='(' separator=',' close=')'>#{d}</foreach> " +
            " AND version_id = 0 ORDER BY id" +
            "</script>")
    List<RelationType> listByDomains(@Param("domainIds") List<Long> domainIds);

    @Select("SELECT COUNT(*) FROM ont_relation_type")
    int countAll();

    @Select("SELECT * FROM ont_relation_type WHERE id = #{id}")
    RelationType get(Long id);

    @Select("SELECT * FROM ont_relation_type WHERE id = #{id} FOR UPDATE")
    RelationType lock(Long id);

    @Insert("INSERT INTO ont_relation_type(domain_id, version_id, code, name, src_type_id, dst_type_id, description) " +
            "VALUES(#{domainId}, #{versionId}, #{code}, #{name}, #{srcTypeId}, #{dstTypeId}, #{description})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(RelationType type);

    @Update("UPDATE ont_relation_type SET name = #{name}, src_type_id = #{srcTypeId}, dst_type_id = #{dstTypeId}, description = #{description} WHERE id = #{id} AND version_id = 0")
    int update(RelationType type);

    @Delete("DELETE FROM ont_relation_type WHERE id = #{id}")
    int delete(Long id);

    @Delete("DELETE FROM ont_relation_type WHERE domain_id = #{domainId}")
    int deleteByDomain(Long domainId);

    @Delete("DELETE FROM ont_relation_type WHERE version_id = #{versionId}")
    int deleteByVersion(@Param("versionId") Long versionId);
}
