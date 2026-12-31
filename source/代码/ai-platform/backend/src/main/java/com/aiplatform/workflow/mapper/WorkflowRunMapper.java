package com.aiplatform.workflow.mapper;

import com.aiplatform.workflow.entity.WorkflowRun;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface WorkflowRunMapper {

    @Insert("INSERT INTO workflow_run(workflow_id, workflow_name, user_id, submitter_id, org_id, source, input_json, output_text, " +
            "status, error_msg, node_runs_json, resume_json, current_node, duration_ms, prompt_tokens, completion_tokens) " +
            "VALUES(#{workflowId}, #{workflowName}, #{userId}, #{submitterId}, #{orgId}, #{source}, #{inputJson}, #{outputText}, " +
            "#{status}, #{errorMsg}, #{nodeRunsJson}, #{resumeJson}, #{currentNode}, #{durationMs}, #{promptTokens}, #{completionTokens})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(WorkflowRun run);

    /** 审批恢复 / 再次暂停后回写运行结果（resumeJson / currentNode 为空表示最终完成） */
    @Update("UPDATE workflow_run SET output_text=#{outputText}, status=#{status}, error_msg=#{errorMsg}, " +
            "node_runs_json=#{nodeRunsJson}, resume_json=#{resumeJson}, current_node=#{currentNode}, duration_ms=#{durationMs}, " +
            "prompt_tokens=#{promptTokens}, completion_tokens=#{completionTokens} WHERE id=#{id}")
    int updateResume(WorkflowRun run);

    /** 暂停时保存断点快照 */
    @Update("UPDATE workflow_run SET status='WAITING', node_runs_json=#{nodeRunsJson}, resume_json=#{resumeJson}, " +
            "current_node=#{currentNode}, duration_ms=#{durationMs} WHERE id=#{id}")
    int markWaiting(WorkflowRun run);

    @Select("SELECT * FROM workflow_run WHERE workflow_id = #{workflowId} ORDER BY id DESC LIMIT #{limit}")
    List<WorkflowRun> listByWorkflow(@Param("workflowId") Long workflowId, @Param("limit") int limit);

    @Select("SELECT COUNT(*) FROM workflow_run")
    int countAll();

    @Select("SELECT * FROM workflow_run WHERE id = #{id}")
    WorkflowRun get(Long id);

    @Delete("DELETE FROM workflow_run WHERE workflow_id = #{workflowId}")
    int deleteByWorkflow(Long workflowId);
}
