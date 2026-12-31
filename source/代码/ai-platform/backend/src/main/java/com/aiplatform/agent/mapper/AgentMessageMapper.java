package com.aiplatform.agent.mapper;

import com.aiplatform.agent.entity.AgentMessage;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface AgentMessageMapper {

    @Select("SELECT * FROM agent_message WHERE conversation_id = #{conversationId} ORDER BY id")
    List<AgentMessage> listByConversation(Long conversationId);

    /** 最近 limit 条（按时间正序返回），用于组装多轮上下文 */
    @Select("SELECT * FROM (SELECT * FROM agent_message WHERE conversation_id = #{conversationId} ORDER BY id DESC LIMIT #{limit}) t ORDER BY id")
    List<AgentMessage> listRecent(@Param("conversationId") Long conversationId, @Param("limit") int limit);

    @Select("SELECT COUNT(*) FROM agent_message WHERE conversation_id = #{conversationId}")
    int countByConversation(@Param("conversationId") Long conversationId);

    /** 取较早的 limit 条消息（按 id 正序），用于会话摘要压缩 */
    @Select("SELECT * FROM (SELECT * FROM agent_message WHERE conversation_id = #{conversationId} AND id < #{beforeId} ORDER BY id DESC LIMIT #{limit}) t ORDER BY id")
    List<AgentMessage> listBefore(@Param("conversationId") Long conversationId, @Param("beforeId") Long beforeId, @Param("limit") int limit);

    @Insert("INSERT INTO agent_message(conversation_id, role, content, refs_json, facts_json, tool_calls_json, ref_tool_ids, model, model_name, prompt_tokens, completion_tokens) " +
            "VALUES(#{conversationId}, #{role}, #{content}, #{refsJson}, #{factsJson}, #{toolCallsJson}, #{refToolIds}, #{model}, #{modelName}, #{promptTokens}, #{completionTokens})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(AgentMessage m);

    @Delete("DELETE FROM agent_message WHERE conversation_id = #{conversationId}")
    int deleteByConversation(Long conversationId);

    @Delete("DELETE FROM agent_message WHERE conversation_id IN (SELECT id FROM agent_conversation WHERE agent_id = #{agentId})")
    int deleteByAgent(Long agentId);
}
