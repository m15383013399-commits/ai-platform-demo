package com.aiplatform.ontology.mapper;

import com.aiplatform.ontology.entity.OntSyncLog;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface OntSyncLogMapper {

    @Insert("INSERT INTO ont_sync_log(mapping_id, domain_id, status, total_rows, created_cnt, updated_cnt, " +
            "skipped_cnt, deleted_cnt, error_msg, duration_ms) VALUES(#{mappingId}, #{domainId}, #{status}, #{totalRows}, " +
            "#{createdCnt}, #{updatedCnt}, #{skippedCnt}, #{deletedCnt}, #{errorMsg}, #{durationMs})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(OntSyncLog log);

    @Select("SELECT * FROM ont_sync_log WHERE mapping_id = #{mappingId} ORDER BY id DESC LIMIT #{limit}")
    List<OntSyncLog> listByMapping(@Param("mappingId") Long mappingId, @Param("limit") int limit);

    @Delete("DELETE FROM ont_sync_log WHERE mapping_id = #{mappingId}")
    int deleteByMapping(Long mappingId);

    @Delete("DELETE FROM ont_sync_log WHERE domain_id = #{domainId}")
    int deleteByDomain(Long domainId);
}
