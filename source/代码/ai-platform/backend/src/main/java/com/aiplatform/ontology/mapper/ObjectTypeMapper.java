package com.aiplatform.ontology.mapper;

import com.aiplatform.ontology.entity.ObjectType;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface ObjectTypeMapper {
    String PROPERTIES = "#{properties,typeHandler=com.aiplatform.ontology.mapper.PropertyListTypeHandler}";

    /** 草稿类型（version_id = 0）——编辑中的活定义 */
    @Select("SELECT * FROM ont_object_type WHERE domain_id = #{domainId} AND version_id = 0 ORDER BY id")
    @Results(id = "typeDetails", value = @Result(column = "properties_json", property = "properties",
            typeHandler = PropertyListTypeHandler.class))
    List<ObjectType> listByDomain(Long domainId);

    /** 指定版本下的类型（读历史快照） */
    @Select("SELECT * FROM ont_object_type WHERE version_id = #{versionId} ORDER BY id")
    @ResultMap("typeDetails")
    List<ObjectType> listByVersion(@Param("versionId") Long versionId);

    /** 多域查询（子树召回用） */
    @Select("<script>" +
            "SELECT * FROM ont_object_type WHERE domain_id IN " +
            "<foreach item='d' collection='domainIds' open='(' separator=',' close=')'>#{d}</foreach> " +
            " AND version_id = 0 ORDER BY id" +
            "</script>")
    @ResultMap("typeDetails")
    List<ObjectType> listByDomains(@Param("domainIds") List<Long> domainIds);

    @Select("SELECT COUNT(*) FROM ont_object_type")
    int countAll();

    @Select("SELECT * FROM ont_object_type WHERE id = #{id}")
    @ResultMap("typeDetails")
    ObjectType get(Long id);

    @Select("SELECT * FROM ont_object_type WHERE id = #{id} FOR UPDATE")
    @ResultMap("typeDetails")
    ObjectType lock(Long id);

    @Insert("INSERT INTO ont_object_type(domain_id, version_id, code, name, color, description, properties_json) " +
            "VALUES(#{domainId}, #{versionId}, #{code}, #{name}, #{color}, #{description}, " + PROPERTIES + ")")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(ObjectType type);

    @Update("UPDATE ont_object_type SET name = #{name}, color = #{color}, description = #{description}, " +
            "properties_json = " + PROPERTIES + " WHERE id = #{id} AND version_id = 0")
    int update(ObjectType type);

    @Delete("DELETE FROM ont_object_type WHERE id = #{id}")
    int delete(Long id);

    @Delete("DELETE FROM ont_object_type WHERE domain_id = #{domainId}")
    int deleteByDomain(Long domainId);

    @Delete("DELETE FROM ont_object_type WHERE version_id = #{versionId}")
    int deleteByVersion(@Param("versionId") Long versionId);
}
