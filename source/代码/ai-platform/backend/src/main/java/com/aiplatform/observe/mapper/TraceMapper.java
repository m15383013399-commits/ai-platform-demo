package com.aiplatform.observe.mapper;

import com.aiplatform.observe.entity.TraceRun;
import com.aiplatform.observe.entity.TraceSpan;
import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Map;

@Mapper
public interface TraceMapper {

    @Insert("INSERT INTO trace_run(trace_id, scene, ref_id, ref_name, question, answer_preview, status, error_msg, " +
            "duration_ms, prompt_tokens, completion_tokens, span_count, user_id, username) " +
            "VALUES(#{traceId}, #{scene}, #{refId}, #{refName}, #{question}, #{answerPreview}, #{status}, #{errorMsg}, " +
            "#{durationMs}, #{promptTokens}, #{completionTokens}, #{spanCount}, #{userId}, #{username})")
    int insertRun(TraceRun run);

    @Insert("INSERT INTO trace_span(trace_id, span_id, parent_span, kind, name, status, start_ms, duration_ms, " +
            "detail_json, error_msg) VALUES(#{traceId}, #{spanId}, #{parentSpan}, #{kind}, #{name}, #{status}, " +
            "#{startMs}, #{durationMs}, #{detailJson}, #{errorMsg})")
    int insertSpan(TraceSpan span);

    @Select("SELECT * FROM trace_run WHERE trace_id = #{traceId}")
    TraceRun getRun(@Param("traceId") String traceId);

    @Select("SELECT * FROM trace_run ORDER BY id DESC LIMIT #{limit}")
    List<TraceRun> listRuns(@Param("limit") int limit);

    @Select("SELECT * FROM trace_run WHERE scene = #{scene} ORDER BY id DESC LIMIT #{limit}")
    List<TraceRun> listByScene(@Param("scene") String scene, @Param("limit") int limit);

    @Select("SELECT * FROM trace_span WHERE trace_id = #{traceId} ORDER BY start_ms ASC, id ASC")
    List<TraceSpan> listSpans(@Param("traceId") String traceId);

    @Select("SELECT COUNT(*) FROM trace_run")
    int countRuns();

    @Select("SELECT COUNT(*) FROM trace_run WHERE status = 'ERROR'")
    int countErrors();

    @Select("SELECT COUNT(*) FROM trace_run WHERE created_at >= DATE_SUB(NOW(), INTERVAL 24 HOUR)")
    int countLast24h();

    @Select("SELECT COALESCE(AVG(duration_ms),0) FROM trace_run")
    long avgDuration();

    @Select("SELECT scene, COUNT(*) cnt, COALESCE(AVG(duration_ms),0) avgMs " +
            "FROM trace_run GROUP BY scene")
    List<Map<String, Object>> sceneStats();

    @Delete("DELETE FROM trace_run WHERE created_at < DATE_SUB(NOW(), INTERVAL #{days} DAY)")
    int deleteOlderThan(@Param("days") int days);

    @Delete("DELETE FROM trace_span WHERE trace_id NOT IN (SELECT trace_id FROM trace_run)")
    int deleteOrphanSpans();
}
