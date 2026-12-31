package com.aiplatform.workflow.mapper;

import com.aiplatform.workflow.entity.WorkflowDef;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface WorkflowDefMapper {

    @Select("SELECT * FROM workflow_def ORDER BY updated_at DESC, id DESC")
    List<WorkflowDef> listAll();

    @Select("SELECT * FROM workflow_def WHERE id = #{id}")
    WorkflowDef get(Long id);

    @Select("SELECT * FROM workflow_def WHERE code = #{code}")
    WorkflowDef getByCode(String code);

    @Select("SELECT COUNT(*) FROM workflow_def")
    int countAll();

    @Insert("INSERT INTO workflow_def(org_id, code, name, description, graph_json, status, api_key, created_by) " +
            "VALUES(#{orgId}, #{code}, #{name}, #{description}, #{graphJson}, #{status}, #{apiKey}, #{createdBy})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(WorkflowDef wf);

    @Update("UPDATE workflow_def SET name = #{name}, description = #{description}, graph_json = #{graphJson} " +
            "WHERE id = #{id}")
    int update(WorkflowDef wf);

    @Update("UPDATE workflow_def SET status = #{status} WHERE id = #{id}")
    int updateStatus(@Param("id") Long id, @Param("status") Integer status);

    @Update("UPDATE workflow_def SET api_key = #{apiKey} WHERE id = #{id}")
    int updateApiKey(@Param("id") Long id, @Param("apiKey") String apiKey);

    @Delete("DELETE FROM workflow_def WHERE id = #{id}")
    int delete(Long id);
}
