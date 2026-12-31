package com.aiplatform.prompt.mapper;

import com.aiplatform.prompt.entity.PromptTemplate;
import org.apache.ibatis.annotations.*;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface PromptMapper {

    @Select("<script>SELECT * FROM ai_prompt " +
            "<where>" +
            "<if test='keyword != null and keyword != \"\"'> AND (code LIKE CONCAT('%', #{keyword}, '%') OR name LIKE CONCAT('%', #{keyword}, '%') OR description LIKE CONCAT('%', #{keyword}, '%'))</if>" +
            "<if test='scene != null and scene != \"\"'> AND scene = #{scene}</if>" +
            "<if test='status != null'> AND status = #{status}</if>" +
            "</where>" +
            " ORDER BY updated_at DESC, id DESC</script>")
    List<PromptTemplate> search(@Param("keyword") String keyword,
                                @Param("scene") String scene,
                                @Param("status") Integer status);

    @Select("SELECT * FROM ai_prompt WHERE id = #{id}")
    PromptTemplate get(Long id);

    @Select("SELECT * FROM ai_prompt WHERE code = #{code} LIMIT 1")
    PromptTemplate getByCode(String code);

    @Select("SELECT COUNT(*) FROM ai_prompt")
    int countAll();

    @Select("SELECT MAX(updated_at) FROM ai_prompt")
    LocalDateTime latestUpdatedAt();

    @Insert("INSERT INTO ai_prompt(org_id, code, name, scene, description, content, version, status, created_by, updated_by) " +
            "VALUES(#{orgId}, #{code}, #{name}, #{scene}, #{description}, #{content}, #{version}, #{status}, #{createdBy}, #{updatedBy})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(PromptTemplate p);

    @Update("UPDATE ai_prompt SET name=#{name}, scene=#{scene}, description=#{description}, content=#{content}, " +
            "version=#{version}, status=#{status}, updated_by=#{updatedBy} WHERE id=#{id}")
    int update(PromptTemplate p);

    @Delete("DELETE FROM ai_prompt WHERE id = #{id}")
    int delete(Long id);
}
