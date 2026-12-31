package com.aiplatform.ontology.mapper;

import com.aiplatform.ontology.entity.Domain;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface DomainMapper {

    @Select("SELECT * FROM ont_domain ORDER BY level, sort_no, id")
    List<Domain> list();

    /** 子树查询：path 前缀匹配（调用方传 path 时请去掉尾部斜杠，如 '/13'） */
    @Select("SELECT * FROM ont_domain WHERE path LIKE CONCAT(#{path}, '%') ORDER BY level, sort_no, id")
    List<Domain> listSubtree(@Param("path") String path);

    /** 直接子域 */
    @Select("SELECT * FROM ont_domain WHERE parent_id = #{parentId} ORDER BY sort_no, id")
    List<Domain> listChildren(@Param("parentId") Long parentId);

    @Select("SELECT COUNT(*) FROM ont_domain")
    int countAll();

    @Select("SELECT COUNT(*) FROM ont_domain WHERE parent_id = #{parentId}")
    int countChildren(@Param("parentId") Long parentId);

    @Select("SELECT * FROM ont_domain WHERE id = #{id}")
    Domain get(Long id);

    @Select("SELECT * FROM ont_domain WHERE code = #{code}")
    Domain getByCode(String code);

    @Insert("INSERT INTO ont_domain(code, name, description, parent_id, path, level, namespace_type, sort_no) " +
            "VALUES(#{code}, #{name}, #{description}, #{parentId}, #{path}, #{level}, #{namespaceType}, #{sortNo})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(Domain domain);

    @Update("UPDATE ont_domain SET name = #{name}, description = #{description}, parent_id = #{parentId}, " +
            "path = #{path}, level = #{level}, namespace_type = #{namespaceType}, sort_no = #{sortNo} WHERE id = #{id}")
    int update(Domain domain);

    /** 仅更新排序号 */
    @Update("UPDATE ont_domain SET sort_no = #{sortNo} WHERE id = #{id}")
    int updateSort(Domain domain);

    @Delete("DELETE FROM ont_domain WHERE id = #{id}")
    int delete(Long id);

    /** 批量删除（子树级联） */
    @Delete("<script>DELETE FROM ont_domain WHERE id IN <foreach item='i' collection='ids' open='(' separator=',' close=')'>#{i}</foreach></script>")
    int deleteBatch(@Param("ids") List<Long> ids);
}
