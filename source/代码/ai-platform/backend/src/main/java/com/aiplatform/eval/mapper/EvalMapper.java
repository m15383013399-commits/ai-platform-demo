package com.aiplatform.eval.mapper;

import com.aiplatform.eval.dto.ChunkBriefVO;
import com.aiplatform.eval.entity.*;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface EvalMapper {

    // ---------- 评测集 ----------
    @Insert("INSERT INTO eval_dataset(name, scene, kb_id, agent_id, top_k, description, status, created_by) " +
            "VALUES(#{name}, #{scene}, #{kbId}, #{agentId}, #{topK}, #{description}, #{status}, #{createdBy})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertDataset(EvalDataset d);

    @Update("UPDATE eval_dataset SET name=#{name}, kb_id=#{kbId}, agent_id=#{agentId}, top_k=#{topK}, " +
            "description=#{description}, status=#{status} WHERE id=#{id}")
    int updateDataset(EvalDataset d);

    @Delete("DELETE FROM eval_dataset WHERE id=#{id}")
    int deleteDataset(Long id);

    @Select("SELECT * FROM eval_dataset ORDER BY id DESC")
    List<EvalDataset> listDatasets();

    @Select("SELECT COUNT(*) FROM eval_dataset")
    int countDatasets();

    @Select("SELECT * FROM eval_dataset WHERE id=#{id}")
    EvalDataset getDataset(Long id);

    // ---------- 用例 ----------
    @Insert("INSERT INTO eval_case(dataset_id, question, expected_answer, keywords, expected_chunk_ids, sort) " +
            "VALUES(#{datasetId}, #{question}, #{expectedAnswer}, #{keywords}, #{expectedChunkIds}, #{sort})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertCase(EvalCase c);

    @Update("UPDATE eval_case SET question=#{question}, expected_answer=#{expectedAnswer}, keywords=#{keywords}, " +
            "expected_chunk_ids=#{expectedChunkIds}, sort=#{sort} WHERE id=#{id}")
    int updateCase(EvalCase c);

    @Delete("DELETE FROM eval_case WHERE id=#{id}")
    int deleteCase(Long id);

    @Delete("DELETE FROM eval_case WHERE dataset_id=#{datasetId}")
    int deleteCasesByDataset(Long datasetId);

    @Select("SELECT * FROM eval_case WHERE dataset_id=#{datasetId} ORDER BY sort ASC, id ASC")
    List<EvalCase> listCases(@Param("datasetId") Long datasetId);

    @Select("SELECT * FROM eval_case WHERE id=#{id}")
    EvalCase getCase(Long id);

    @Select("SELECT COUNT(*) FROM eval_case WHERE dataset_id=#{datasetId}")
    int countCases(@Param("datasetId") Long datasetId);

    /** 期望切片解析：按切片 ID 取文档名 / 序号 / 内容（不存在的 ID 不返回） */
    @Select("<script>SELECT c.id, c.doc_id AS docId, d.name AS docName, c.seq, c.section, " +
            "c.chunk_type AS chunkType, c.content " +
            "FROM kb_chunk c JOIN kb_document d ON d.id = c.doc_id WHERE c.id IN " +
            "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach>" +
            " ORDER BY c.doc_id, c.seq</script>")
    List<ChunkBriefVO> listChunkBriefsByIds(@Param("ids") List<Long> ids);

    /** 知识库切片候选：供评测集选择期望切片（按文档 / 序号排序，可按文档名 / 章节 / 内容模糊搜索） */
    @Select("<script>SELECT c.id, c.doc_id AS docId, d.name AS docName, c.seq, c.section, " +
            "c.chunk_type AS chunkType, c.content " +
            "FROM kb_chunk c JOIN kb_document d ON d.id = c.doc_id WHERE c.kb_id = #{kbId} " +
            "<if test=\"keyword != null and keyword != ''\">AND (c.content LIKE CONCAT('%', #{keyword}, '%') " +
            "OR d.name LIKE CONCAT('%', #{keyword}, '%') OR c.section LIKE CONCAT('%', #{keyword}, '%'))</if> " +
            "ORDER BY c.doc_id, c.seq LIMIT #{limit}</script>")
    List<ChunkBriefVO> listChunkBriefsByKb(@Param("kbId") Long kbId, @Param("keyword") String keyword, @Param("limit") int limit);

    // ---------- 运行 ----------
    @Insert("INSERT INTO eval_run(dataset_id, dataset_name, scene, status, total_cases, user_id, username) " +
            "VALUES(#{datasetId}, #{datasetName}, #{scene}, #{status}, #{totalCases}, #{userId}, #{username})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertRun(EvalRun run);

    @Update("UPDATE eval_run SET status=#{status}, success_cases=#{successCases}, " +
            "avg_keyword_coverage=#{avgKeywordCoverage}, citation_valid_rate=#{citationValidRate}, " +
            "recall_at_k=#{recallAtK}, no_answer_rate=#{noAnswerRate}, avg_duration_ms=#{avgDurationMs}, " +
            "p95_duration_ms=#{p95DurationMs}, avg_prompt_tokens=#{avgPromptTokens}, " +
            "avg_completion_tokens=#{avgCompletionTokens}, avg_judge_score=#{avgJudgeScore}, " +
            "judge_count=#{judgeCount}, human_reviewed=#{humanReviewed}, " +
            "error_msg=#{errorMsg}, finished_at=NOW() WHERE id=#{id}")
    int finishRun(EvalRun run);

    @Select("SELECT * FROM eval_run ORDER BY id DESC LIMIT #{limit}")
    List<EvalRun> listRuns(@Param("limit") int limit);

    @Select("SELECT COUNT(*) FROM eval_run")
    int countRuns();

    @Select("SELECT * FROM eval_run WHERE dataset_id=#{datasetId} ORDER BY id DESC LIMIT #{limit}")
    List<EvalRun> listRunsByDataset(@Param("datasetId") Long datasetId, @Param("limit") int limit);

    @Select("SELECT * FROM eval_run WHERE id=#{id}")
    EvalRun getRun(Long id);

    @Delete("DELETE FROM eval_run WHERE id=#{id}")
    int deleteRun(Long id);

    @Delete("DELETE FROM eval_result WHERE run_id=#{runId}")
    int deleteResultsByRun(Long runId);

    // ---------- 结果 ----------
    @Insert("INSERT INTO eval_result(run_id, case_id, question, answer, expected_answer, model, status, error_msg, " +
            "keyword_coverage, keywords_hit, citation_valid, recall_at_k, hit_chunk_ids, duration_ms, " +
            "prompt_tokens, completion_tokens, judge_score, judge_reason, judge_model, human_score, human_comment, trace_id) " +
            "VALUES(#{runId}, #{caseId}, #{question}, #{answer}, #{expectedAnswer}, #{model}, #{status}, #{errorMsg}, " +
            "#{keywordCoverage}, #{keywordsHit}, #{citationValid}, #{recallAtK}, #{hitChunkIds}, #{durationMs}, " +
            "#{promptTokens}, #{completionTokens}, #{judgeScore}, #{judgeReason}, #{judgeModel}, " +
            "#{humanScore}, #{humanComment}, #{traceId})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertResult(EvalResult r);

    @Select("SELECT * FROM eval_result WHERE run_id=#{runId} ORDER BY id ASC")
    List<EvalResult> listResults(@Param("runId") Long runId);

    @Select("SELECT * FROM eval_result WHERE id=#{id}")
    EvalResult getResult(Long id);

    /** 人工标注单条结果（仅更新标注字段，其余指标不动） */
    @Update("UPDATE eval_result SET human_score=#{humanScore}, human_comment=#{humanComment} WHERE id=#{id}")
    int updateHumanAnnotation(EvalResult r);

    /** 重算某次运行的已人工标注用例数 */
    @Update("UPDATE eval_run SET human_reviewed=(SELECT COUNT(*) FROM eval_result " +
            "WHERE run_id=#{runId} AND human_score IS NOT NULL) WHERE id=#{runId}")
    int refreshHumanReviewed(@Param("runId") Long runId);
}
