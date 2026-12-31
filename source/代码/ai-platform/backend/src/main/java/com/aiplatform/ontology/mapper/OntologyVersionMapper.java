package com.aiplatform.ontology.mapper;

import com.aiplatform.ontology.entity.OntologyVersion;
import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Map;

@Mapper
public interface OntologyVersionMapper {

    @Insert("INSERT INTO ont_version(domain_id, version_no, version_label, status, snapshot_json, sha256, " +
            "type_count, relation_count, change_note, published_by, published_at, created_by) " +
            "VALUES(#{domainId}, #{versionNo}, #{versionLabel}, #{status}, #{snapshotJson}, #{sha256}, " +
            "#{typeCount}, #{relationCount}, #{changeNote}, #{publishedBy}, #{publishedAt}, #{createdBy})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(OntologyVersion version);

    @Select("SELECT * FROM ont_version WHERE id = #{id}")
    OntologyVersion get(Long id);

    @Select("SELECT * FROM ont_version WHERE domain_id = #{domainId} ORDER BY version_no DESC")
    List<OntologyVersion> listByDomain(@Param("domainId") Long domainId);

    @Select("SELECT COALESCE(MAX(version_no), 0) FROM ont_version WHERE domain_id = #{domainId}")
    int maxVersionNo(@Param("domainId") Long domainId);

    /** 当前域已发布的最新版本（用于前端默认展示） */
    @Select("SELECT * FROM ont_version WHERE domain_id = #{domainId} AND status = 'PUBLISHED' " +
            "ORDER BY version_no DESC LIMIT 1")
    OntologyVersion getPublished(@Param("domainId") Long domainId);

    /** 当前域的草稿版本（未发布） */
    @Select("SELECT * FROM ont_version WHERE domain_id = #{domainId} AND status = 'DRAFT' " +
            "ORDER BY version_no DESC LIMIT 1")
    OntologyVersion getDraft(@Param("domainId") Long domainId);

    @Update("UPDATE ont_version SET status = #{status}, snapshot_json = #{snapshotJson}, sha256 = #{sha256}, " +
            "type_count = #{typeCount}, relation_count = #{relationCount}, change_note = #{changeNote}, " +
            "published_by = #{publishedBy}, published_at = #{publishedAt}, version_label = #{versionLabel} " +
            "WHERE id = #{id}")
    int update(OntologyVersion version);

    @Delete("DELETE FROM ont_version WHERE id = #{id}")
    int delete(Long id);

    @Delete("DELETE FROM ont_version WHERE domain_id = #{domainId}")
    int deleteByDomain(@Param("domainId") Long domainId);

    /** 各域已发布版本号（列表接口填充） */
    @Select("SELECT domain_id, MAX(version_no) v FROM ont_version WHERE status = 'PUBLISHED' GROUP BY domain_id")
    List<Map<String, Object>> publishedVersionMap();
}
