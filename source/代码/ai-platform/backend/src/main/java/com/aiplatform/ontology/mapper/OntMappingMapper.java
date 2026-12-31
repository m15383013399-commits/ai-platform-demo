package com.aiplatform.ontology.mapper;

import com.aiplatform.ontology.entity.OntMapping;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface OntMappingMapper {

    @Select("SELECT * FROM ont_mapping WHERE domain_id = #{domainId} ORDER BY id")
    List<OntMapping> listByDomain(Long domainId);

    @Select("SELECT * FROM ont_mapping WHERE id = #{id}")
    OntMapping get(Long id);

    @Select("SELECT * FROM ont_mapping WHERE domain_id = #{domainId} AND name = #{name}")
    OntMapping getByDomainAndName(@Param("domainId") Long domainId, @Param("name") String name);

    @Select("SELECT COUNT(*) FROM ont_mapping WHERE datasource_id = #{datasourceId}")
    int countByDatasource(Long datasourceId);

    @Insert("INSERT INTO ont_mapping(domain_id, datasource_id, name, kind, target_type_id, query_sql, " +
            "key_col, name_col, src_key_col, dst_key_col, props_cols, status, cleanup_missing, created_by) " +
            "VALUES(#{domainId}, #{datasourceId}, #{name}, #{kind}, #{targetTypeId}, #{querySql}, " +
            "#{keyCol}, #{nameCol}, #{srcKeyCol}, #{dstKeyCol}, #{propsCols}, #{status}, #{cleanupMissing}, #{createdBy})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(OntMapping m);

    @Update("UPDATE ont_mapping SET datasource_id = #{datasourceId}, name = #{name}, kind = #{kind}, " +
            "target_type_id = #{targetTypeId}, query_sql = #{querySql}, key_col = #{keyCol}, name_col = #{nameCol}, " +
            "src_key_col = #{srcKeyCol}, dst_key_col = #{dstKeyCol}, props_cols = #{propsCols}, status = #{status}, " +
            "cleanup_missing = #{cleanupMissing} WHERE id = #{id}")
    int update(OntMapping m);

    @Update("UPDATE ont_mapping SET last_sync_at = NOW(), last_sync_status = #{status}, last_sync_msg = #{msg} WHERE id = #{id}")
    int updateSyncResult(@Param("id") Long id, @Param("status") String status, @Param("msg") String msg);

    @Delete("DELETE FROM ont_mapping WHERE id = #{id}")
    int delete(Long id);

    @Delete("DELETE FROM ont_mapping WHERE domain_id = #{domainId}")
    int deleteByDomain(Long domainId);
}
