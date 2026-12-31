package com.aiplatform.agent.mapper;

import com.aiplatform.agent.entity.Agent;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface AgentMapper {

    @Select("SELECT * FROM agent ORDER BY id")
    List<Agent> listAll();

    @Select("SELECT * FROM agent WHERE id = #{id}")
    Agent get(Long id);

    @Select("SELECT COUNT(*) FROM agent")
    int countAll();

    @Select("SELECT * FROM agent WHERE org_id = #{orgId} AND name = #{name} LIMIT 1")
    Agent getByOrgAndName(@Param("orgId") Long orgId, @Param("name") String name);

    @Insert("INSERT INTO agent(org_id, name, description, system_prompt, model_id, kb_ids, domain_id, domain_ids, tool_ids, tool_mode, workflow_id, top_k, ont_top_k, status, created_by) " +
            "VALUES(#{orgId}, #{name}, #{description}, #{systemPrompt}, #{modelId}, #{kbIds}, #{domainId}, #{domainIds}, #{toolIds}, #{toolMode}, #{workflowId}, #{topK}, #{ontTopK}, #{status}, #{createdBy})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(Agent a);

    @Update("UPDATE agent SET name=#{name}, description=#{description}, system_prompt=#{systemPrompt}, model_id=#{modelId}, " +
            "kb_ids=#{kbIds}, domain_id=#{domainId}, domain_ids=#{domainIds}, tool_ids=#{toolIds}, tool_mode=#{toolMode}, " +
            "workflow_id=#{workflowId}, top_k=#{topK}, ont_top_k=#{ontTopK}, status=#{status} WHERE id=#{id}")
    int update(Agent a);

    @Update("UPDATE agent SET tool_ids = #{toolIds} WHERE id = #{id}")
    int updateToolIds(@Param("id") Long id, @Param("toolIds") String toolIds);

    @Delete("DELETE FROM agent WHERE id = #{id}")
    int delete(Long id);
}
