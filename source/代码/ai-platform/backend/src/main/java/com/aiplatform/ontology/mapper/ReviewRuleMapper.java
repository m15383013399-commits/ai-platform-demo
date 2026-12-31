package com.aiplatform.ontology.mapper;

import com.aiplatform.ontology.entity.ReviewRule;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface ReviewRuleMapper {

    @Select("SELECT * FROM review_rule WHERE domain_id = #{domainId} ORDER BY id")
    List<ReviewRule> listByDomain(Long domainId);

    @Select("SELECT * FROM review_rule WHERE id = #{id}")
    ReviewRule get(Long id);

    @Select("SELECT * FROM review_rule WHERE domain_id = #{domainId} AND code = #{code}")
    ReviewRule getByDomainAndCode(@Param("domainId") Long domainId, @Param("code") String code);

    @Select("SELECT COUNT(*) FROM review_rule WHERE domain_id = #{domainId}")
    int countByDomain(Long domainId);

    @Insert("INSERT INTO review_rule(domain_id, code, name, object_type_id, field_key, value_type, operator, threshold, threshold2, " +
            "text_value, compare_field, fix_field, fix_value, " +
            "severity, anomaly_name, anomaly_desc, policy_code, status, created_by) " +
            "VALUES(#{domainId}, #{code}, #{name}, #{objectTypeId}, #{fieldKey}, #{valueType}, #{operator}, #{threshold}, #{threshold2}, " +
            "#{textValue}, #{compareField}, #{fixField}, #{fixValue}, " +
            "#{severity}, #{anomalyName}, #{anomalyDesc}, #{policyCode}, #{status}, #{createdBy})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(ReviewRule rule);

    @Update("UPDATE review_rule SET name = #{name}, object_type_id = #{objectTypeId}, field_key = #{fieldKey}, " +
            "value_type = #{valueType}, operator = #{operator}, threshold = #{threshold}, threshold2 = #{threshold2}, " +
            "text_value = #{textValue}, compare_field = #{compareField}, fix_field = #{fixField}, fix_value = #{fixValue}, " +
            "severity = #{severity}, anomaly_name = #{anomalyName}, anomaly_desc = #{anomalyDesc}, " +
            "policy_code = #{policyCode}, status = #{status} WHERE id = #{id}")
    int update(ReviewRule rule);

    @Update("UPDATE review_rule SET last_run_at = NOW(), last_hit_count = #{hitCount} WHERE id = #{id}")
    int updateRunStats(@Param("id") Long id, @Param("hitCount") int hitCount);

    @Delete("DELETE FROM review_rule WHERE id = #{id}")
    int delete(Long id);

    @Delete("DELETE FROM review_rule WHERE domain_id = #{domainId}")
    int deleteByDomain(Long domainId);
}
