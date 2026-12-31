package com.aiplatform.ontology.mapper;

import com.aiplatform.ontology.entity.OntInstance;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface OntInstanceMapper {

    @Select("<script>" +
            "SELECT * FROM ont_instance WHERE domain_id = #{domainId} " +
            "<if test='typeId != null'> AND object_type_id = #{typeId} </if>" +
            "ORDER BY id" +
            "</script>")
    List<OntInstance> list(@Param("domainId") Long domainId, @Param("typeId") Long typeId);

    /** 多域查询（子树召回用） */
    @Select("<script>" +
            "SELECT * FROM ont_instance WHERE domain_id IN " +
            "<foreach item='d' collection='domainIds' open='(' separator=',' close=')'>#{d}</foreach> " +
            "<if test='typeId != null'> AND object_type_id = #{typeId} </if>" +
            "ORDER BY id" +
            "</script>")
    List<OntInstance> listByDomains(@Param("domainIds") List<Long> domainIds, @Param("typeId") Long typeId);

    @Select("SELECT * FROM ont_instance WHERE id = #{id}")
    OntInstance get(Long id);

    @Select("SELECT COUNT(*) FROM ont_instance")
    int countAll();

    @Select("SELECT COUNT(*) FROM ont_instance WHERE object_type_id = #{typeId}")
    int countByType(Long typeId);

    @Select("SELECT EXISTS(SELECT 1 FROM ont_instance WHERE object_type_id = #{typeId} " +
            "AND JSON_CONTAINS_PATH(props_json, 'one', CONCAT('$.', JSON_QUOTE(#{code}))))")
    boolean hasProperty(@Param("typeId") Long typeId, @Param("code") String code);

    @Insert("INSERT INTO ont_instance(domain_id, object_type_id, name, props_json, external_key, mapping_id) " +
            "VALUES(#{domainId}, #{objectTypeId}, #{name}, #{propsJson}, #{externalKey}, #{mappingId})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(OntInstance instance);

    @Select("SELECT * FROM ont_instance WHERE object_type_id = #{typeId} AND external_key = #{externalKey}")
    OntInstance getByExternalKey(@Param("typeId") Long typeId, @Param("externalKey") String externalKey);

    @Update("UPDATE ont_instance SET name = #{name}, props_json = #{propsJson}, mapping_id = #{mappingId} WHERE id = #{id}")
    int update(OntInstance instance);

    @Delete("DELETE FROM ont_instance WHERE id = #{id}")
    int delete(Long id);

    @Delete("DELETE FROM ont_instance WHERE object_type_id = #{typeId}")
    int deleteByType(Long typeId);

    @Delete("DELETE FROM ont_instance WHERE domain_id = #{domainId}")
    int deleteByDomain(Long domainId);
}
