package com.aiplatform.tool.mapper;

import com.aiplatform.tool.dto.ToolCallLogVO;
import com.aiplatform.tool.entity.ToolCallLog;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface ToolCallLogMapper {

    @Insert("INSERT INTO tool_call_log(tool_id, tool_code, tool_name, agent_id, conversation_id, trigger_source, user_id, args_json, " +
            "result_text, status, error_msg, duration_ms) VALUES(#{toolId}, #{toolCode}, #{toolName}, #{agentId}, " +
            "#{conversationId}, #{triggerSource}, #{userId}, #{argsJson}, #{resultText}, #{status}, #{errorMsg}, #{durationMs})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(ToolCallLog log);

    @Select("<script>" +
            "SELECT l.id, l.tool_id, l.tool_code, l.tool_name, l.agent_id, a.name AS agent_name, l.conversation_id, l.trigger_source, " +
            "l.user_id, u.real_name AS user_name, l.args_json, l.result_text, l.status, l.error_msg, l.duration_ms, l.created_at " +
            "FROM tool_call_log l " +
            "LEFT JOIN sys_user u ON u.id = l.user_id " +
            "LEFT JOIN agent a ON a.id = l.agent_id " +
            "<where><if test='toolId != null'> l.tool_id = #{toolId} </if></where>" +
            " ORDER BY l.id DESC LIMIT #{limit}" +
            "</script>")
    List<ToolCallLogVO> listLogs(@Param("toolId") Long toolId, @Param("limit") int limit);

    @Delete("DELETE FROM tool_call_log WHERE conversation_id = #{conversationId}")
    int deleteByConversation(Long conversationId);

    @Delete("DELETE FROM tool_call_log WHERE agent_id = #{agentId}")
    int deleteByAgent(Long agentId);

    @Delete("DELETE FROM tool_call_log WHERE tool_id = #{toolId}")
    int deleteByTool(Long toolId);
}
