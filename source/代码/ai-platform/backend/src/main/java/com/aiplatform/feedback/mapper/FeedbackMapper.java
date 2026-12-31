package com.aiplatform.feedback.mapper;

import com.aiplatform.feedback.entity.AiFeedback;
import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Map;

@Mapper
public interface FeedbackMapper {

    /** 每条回答每人唯一（uk_feedback_user），存在则更新：实现「可改」 */
    @Insert("INSERT INTO ai_feedback(biz_type, ref_id, user_id, username, score, comment, question) " +
            "VALUES(#{f.bizType}, #{f.refId}, #{f.userId}, #{f.username}, #{f.score}, #{f.comment}, #{f.question}) " +
            "ON DUPLICATE KEY UPDATE score=VALUES(score), comment=VALUES(comment), " +
            "question=VALUES(question), username=VALUES(username), updated_at=NOW()")
    int upsert(@Param("f") AiFeedback f);

    @Select("SELECT * FROM ai_feedback WHERE biz_type=#{bizType} AND ref_id=#{refId} AND user_id=#{userId}")
    AiFeedback findMine(@Param("bizType") String bizType, @Param("refId") String refId, @Param("userId") Long userId);

    /** 某条回答的赞/踩统计 */
    @Select("SELECT COALESCE(SUM(CASE WHEN score=1 THEN 1 ELSE 0 END),0) AS up, " +
            "COALESCE(SUM(CASE WHEN score=-1 THEN 1 ELSE 0 END),0) AS down " +
            "FROM ai_feedback WHERE biz_type=#{bizType} AND ref_id=#{refId} AND score<>0")
    Map<String, Object> countByRef(@Param("bizType") String bizType, @Param("refId") String refId);

    /** 全局赞/踩统计（可按业务类型过滤） */
    @Select("SELECT COALESCE(SUM(CASE WHEN score=1 THEN 1 ELSE 0 END),0) AS up, " +
            "COALESCE(SUM(CASE WHEN score=-1 THEN 1 ELSE 0 END),0) AS down, " +
            "COUNT(*) AS total FROM ai_feedback WHERE score<>0 " +
            "AND (#{bizType} IS NULL OR biz_type=#{bizType})")
    Map<String, Object> countAll(@Param("bizType") String bizType);

    @Select("SELECT * FROM ai_feedback WHERE biz_type=#{bizType} ORDER BY updated_at DESC LIMIT #{limit}")
    List<AiFeedback> listRecent(@Param("bizType") String bizType, @Param("limit") int limit);

    /** 反馈明细列表：只列有效赞/踩（排除已撤销 score=0），可按业务类型与赞/踩过滤 */
    @Select("<script>SELECT * FROM ai_feedback WHERE score &lt;&gt; 0 " +
            "<if test='bizType != null'> AND biz_type = #{bizType}</if> " +
            "<if test='score != null'> AND score = #{score}</if> " +
            "ORDER BY updated_at DESC, id DESC LIMIT #{limit}</script>")
    List<AiFeedback> listFiltered(@Param("bizType") String bizType, @Param("score") Integer score, @Param("limit") int limit);
}
