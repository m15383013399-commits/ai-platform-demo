package com.aiplatform.prompt.mapper;

import com.aiplatform.prompt.entity.PromptVersion;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface PromptVersionMapper {

    @Select("SELECT * FROM ai_prompt_version WHERE prompt_id = #{promptId} ORDER BY version DESC")
    List<PromptVersion> listByPrompt(Long promptId);

    @Select("SELECT * FROM ai_prompt_version WHERE prompt_id = #{promptId} AND version = #{version}")
    PromptVersion getByVersion(@Param("promptId") Long promptId, @Param("version") Integer version);

    @Insert("INSERT INTO ai_prompt_version(prompt_id, version, content, change_note, created_by, created_by_name) " +
            "VALUES(#{promptId}, #{version}, #{content}, #{changeNote}, #{createdBy}, #{createdByName})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(PromptVersion v);

    @Delete("DELETE FROM ai_prompt_version WHERE prompt_id = #{promptId}")
    int deleteByPrompt(Long promptId);
}
