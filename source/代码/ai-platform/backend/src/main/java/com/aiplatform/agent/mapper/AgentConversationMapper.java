package com.aiplatform.agent.mapper;

import com.aiplatform.agent.entity.AgentConversation;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface AgentConversationMapper {

    @Select("SELECT * FROM agent_conversation WHERE agent_id = #{agentId} AND user_id = #{userId} ORDER BY updated_at DESC, id DESC")
    List<AgentConversation> listByAgentAndUser(@Param("agentId") Long agentId, @Param("userId") Long userId);

    @Select("SELECT * FROM agent_conversation WHERE id = #{id}")
    AgentConversation get(Long id);

    @Insert("INSERT INTO agent_conversation(agent_id, org_id, user_id, title) VALUES(#{agentId}, #{orgId}, #{userId}, #{title})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(AgentConversation c);

    @Update("UPDATE agent_conversation SET title = #{title}, updated_at = NOW() WHERE id = #{id}")
    int updateTitle(@Param("id") Long id, @Param("title") String title);

    @Update("UPDATE agent_conversation SET updated_at = NOW() WHERE id = #{id}")
    int touch(Long id);

    @Update("UPDATE agent_conversation SET summary = #{summary}, summary_msg_count = #{msgCount} WHERE id = #{id}")
    int updateSummary(@Param("id") Long id, @Param("summary") String summary, @Param("msgCount") int msgCount);

    @Delete("DELETE FROM agent_conversation WHERE id = #{id}")
    int delete(Long id);

    @Delete("DELETE FROM agent_conversation WHERE agent_id = #{agentId}")
    int deleteByAgent(Long agentId);
}
