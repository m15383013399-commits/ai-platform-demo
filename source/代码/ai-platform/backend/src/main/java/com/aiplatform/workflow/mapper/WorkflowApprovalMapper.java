package com.aiplatform.workflow.mapper;

import com.aiplatform.workflow.entity.WorkflowApproval;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface WorkflowApprovalMapper {

    @Insert("INSERT INTO workflow_approval(run_id, workflow_id, node_id, node_label, role_code, status) " +
            "VALUES(#{runId}, #{workflowId}, #{nodeId}, #{nodeLabel}, #{roleCode}, #{status})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(WorkflowApproval a);

    @Select("SELECT * FROM workflow_approval WHERE run_id = #{runId} ORDER BY id")
    List<WorkflowApproval> listByRun(Long runId);

    /** 待办：按审批角色 + 状态过滤 */
    @Select("<script>SELECT a.*, r.workflow_name AS workflowName, " +
            "u.real_name AS submitterName, " +
            "JSON_UNQUOTE(JSON_EXTRACT(r.input_json, '$.question')) AS question " +
            "FROM workflow_approval a " +
            "JOIN workflow_run r ON r.id = a.run_id " +
            "LEFT JOIN sys_user u ON u.id = r.submitter_id " +
            "WHERE a.status = #{status} " +
            "<if test='roleCodes != null and roleCodes.size() > 0'> AND a.role_code IN " +
            "<foreach collection='roleCodes' item='rc' open='(' separator=',' close=')'>#{rc}</foreach> " +
            "</if> " +
            "ORDER BY a.id DESC LIMIT #{limit}</script>")
    List<WorkflowApproval> listTodo(@Param("status") String status,
                                    @Param("roleCodes") List<String> roleCodes,
                                    @Param("limit") int limit);

    /** 全部审批记录（管理员视角） */
    @Select("<script>SELECT a.*, r.workflow_name AS workflowName, " +
            "u.real_name AS submitterName, " +
            "JSON_UNQUOTE(JSON_EXTRACT(r.input_json, '$.question')) AS question " +
            "FROM workflow_approval a " +
            "JOIN workflow_run r ON r.id = a.run_id " +
            "LEFT JOIN sys_user u ON u.id = r.submitter_id " +
            "WHERE 1=1 " +
            "<if test='status != null and status != \"\"'> AND a.status = #{status} </if> " +
            "ORDER BY a.id DESC LIMIT #{limit}</script>")
    List<WorkflowApproval> listAll(@Param("status") String status, @Param("limit") int limit);

    @Select("SELECT * FROM workflow_approval WHERE id = #{id}")
    WorkflowApproval get(Long id);

    @Update("UPDATE workflow_approval SET status=#{status}, comment=#{comment}, approver_id=#{approverId}, " +
            "approver_name=#{approverName}, decided_at=NOW() WHERE id=#{id}")
    int decide(WorkflowApproval a);

    /** 运行取消时把该 run 的所有 PENDING 任务置 CANCELED */
    @Update("UPDATE workflow_approval SET status='CANCELED', decided_at=NOW() WHERE run_id=#{runId} AND status='PENDING'")
    int cancelByRun(Long runId);

    @Delete("DELETE FROM workflow_approval WHERE workflow_id = #{workflowId}")
    int deleteByWorkflow(Long workflowId);
}
