package com.aiplatform.ontology.mapper;

import com.aiplatform.ontology.entity.OntChange;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface OntChangeMapper {

    @Insert("INSERT INTO ont_change(domain_id, version_label, change_note, role_code, status, " +
            "change_type, source_type, source_instance_id, source_instance_name, source_snapshot_json, " +
            "fix_json, suggestion_text, agent_id, agent_name, conversation_id, " +
            "before_json, after_json, diff_json, snapshot_sha256, summary, " +
            "type_added, type_updated, type_removed, rel_added, rel_updated, rel_removed, " +
            "submitter_id, submitter_name) VALUES(" +
            "#{domainId}, #{versionLabel}, #{changeNote}, #{roleCode}, #{status}, " +
            "#{changeType}, #{sourceType}, #{sourceInstanceId}, #{sourceInstanceName}, #{sourceSnapshotJson}, " +
            "#{fixJson}, #{suggestionText}, #{agentId}, #{agentName}, #{conversationId}, " +
            "#{beforeJson}, #{afterJson}, #{diffJson}, #{snapshotSha256}, #{summary}, " +
            "#{typeAdded}, #{typeUpdated}, #{typeRemoved}, #{relAdded}, #{relUpdated}, #{relRemoved}, " +
            "#{submitterId}, #{submitterName})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(OntChange change);

    @Select("SELECT * FROM ont_change WHERE id = #{id}")
    OntChange get(Long id);

    @Select("<script>" +
            "SELECT c.*, d.name AS domain_name, d.code AS domain_code FROM ont_change c " +
            "LEFT JOIN ont_domain d ON d.id = c.domain_id " +
            "<where>" +
            "  <if test='domainId != null'> AND c.domain_id = #{domainId}</if>" +
            "  <if test='status != null and status != \"\"'> AND c.status = #{status}</if>" +
            "</where>" +
            " ORDER BY c.id DESC LIMIT #{limit}" +
            "</script>")
    List<OntChange> list(@Param("domainId") Long domainId, @Param("status") String status, @Param("limit") int limit);

    /** 模型变更待审批数（不含数据修复单：两类审批互不阻塞） */
    @Select("SELECT COUNT(*) FROM ont_change WHERE domain_id = #{domainId} AND change_type = 'SCHEMA' " +
            "AND status IN ('PENDING', 'APPROVING')")
    int countPending(@Param("domainId") Long domainId);

    /** 同一异常实例尚未结束的修复草稿 / 待审批修复单（草稿或待审批） */
    @Select("SELECT * FROM ont_change WHERE domain_id = #{domainId} AND change_type = 'DATA_FIX' " +
            "AND source_instance_id = #{sourceInstanceId} AND status IN ('DRAFT', 'PENDING') " +
            "ORDER BY id DESC LIMIT 1")
    OntChange getOpenFix(@Param("domainId") Long domainId, @Param("sourceInstanceId") Long sourceInstanceId);

    /** 并发认领：只有 PENDING 才能流转到下一状态，返回受影响行数（0 表示已被处理） */
    @Update("UPDATE ont_change SET status = #{nextStatus} WHERE id = #{id} AND status = 'PENDING'")
    int claim(@Param("id") Long id, @Param("nextStatus") String nextStatus);

    /** 保存修复草稿（仅 DRAFT 状态可改） */
    @Update("UPDATE ont_change SET change_note = #{changeNote}, role_code = #{roleCode}, fix_json = #{fixJson}, " +
            "after_json = #{afterJson}, summary = #{summary}, agent_id = #{agentId}, agent_name = #{agentName}, " +
            "conversation_id = #{conversationId}, suggestion_text = #{suggestionText} " +
            "WHERE id = #{id} AND status = 'DRAFT' AND change_type = 'DATA_FIX'")
    int updateFixDraft(OntChange change);

    /** 提交修复草稿：DRAFT → PENDING，冻结 after_json 快照与 sha256 */
    @Update("UPDATE ont_change SET status = 'PENDING', role_code = #{roleCode}, change_note = #{changeNote}, " +
            "after_json = #{afterJson}, snapshot_sha256 = #{snapshotSha256}, summary = #{summary} " +
            "WHERE id = #{id} AND status = 'DRAFT' AND change_type = 'DATA_FIX'")
    int submitFixDraft(OntChange change);

    @Update("UPDATE ont_change SET status = #{status}, approver_id = #{approverId}, approver_name = #{approverName}, " +
            "decision_comment = #{decisionComment}, decided_at = #{decidedAt}, version_id = #{versionId}, " +
            "version_tag = #{versionTag} WHERE id = #{id}")
    int finish(OntChange change);

    @Delete("DELETE FROM ont_change WHERE id = #{id} AND status = 'DRAFT' AND change_type = 'DATA_FIX'")
    int deleteDraft(@Param("id") Long id);

    @Delete("DELETE FROM ont_change WHERE domain_id = #{domainId}")
    int deleteByDomain(@Param("domainId") Long domainId);
}
