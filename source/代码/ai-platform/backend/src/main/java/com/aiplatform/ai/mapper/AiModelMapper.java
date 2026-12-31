package com.aiplatform.ai.mapper;

import com.aiplatform.ai.entity.AiModel;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface AiModelMapper {

    @Select("SELECT * FROM ai_model ORDER BY is_default DESC, id")
    List<AiModel> listAll();

    @Select("SELECT * FROM ai_model WHERE id = #{id}")
    AiModel get(Long id);

    @Select("SELECT * FROM ai_model WHERE name = #{name}")
    AiModel getByName(String name);

    @Select("SELECT * FROM ai_model WHERE is_default = 1 AND status = 1 ORDER BY id LIMIT 1")
    AiModel getDefault();

    @Select("SELECT COUNT(*) FROM ai_model")
    int countAll();

    @Update("UPDATE ai_model SET is_default = 0 WHERE is_default = 1")
    int clearDefault();

    @Insert("INSERT INTO ai_model(name, provider, base_url, model, api_key, temperature, max_tokens, is_default, status, created_by) " +
            "VALUES(#{name}, #{provider}, #{baseUrl}, #{model}, #{apiKey}, #{temperature}, #{maxTokens}, #{isDefault}, #{status}, #{createdBy})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(AiModel m);

    @Update("UPDATE ai_model SET name=#{name}, provider=#{provider}, base_url=#{baseUrl}, model=#{model}, " +
            "api_key=#{apiKey}, temperature=#{temperature}, max_tokens=#{maxTokens}, is_default=#{isDefault}, status=#{status} " +
            "WHERE id=#{id}")
    int update(AiModel m);

    @Delete("DELETE FROM ai_model WHERE id = #{id}")
    int delete(Long id);
}
