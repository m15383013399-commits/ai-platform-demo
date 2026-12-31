package com.aiplatform.knowledge.mapper;

import com.aiplatform.knowledge.entity.KbDocument;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface KbDocumentMapper {

    /** 列表不查询 raw_text 大字段 */
    @Select("SELECT id, kb_id, org_id, name, file_type, file_size, char_count, chunk_count, storage_key, file_hash, " +
            "status, created_by, created_at, updated_at FROM kb_document WHERE kb_id = #{kbId} ORDER BY id DESC")
    List<KbDocument> listByKb(Long kbId);

    @Select("SELECT * FROM kb_document WHERE id = #{id}")
    KbDocument get(Long id);

    @Insert("INSERT INTO kb_document(kb_id, org_id, name, file_type, file_size, char_count, chunk_count, raw_text, " +
            "storage_key, file_hash, status, created_by) " +
            "VALUES(#{kbId}, #{orgId}, #{name}, #{fileType}, #{fileSize}, #{charCount}, #{chunkCount}, #{rawText}, " +
            "#{storageKey}, #{fileHash}, #{status}, #{createdBy})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(KbDocument d);

    @Delete("DELETE FROM kb_document WHERE id = #{id}")
    int delete(Long id);

    @Select("SELECT COUNT(*) FROM kb_document WHERE kb_id = #{kbId}")
    int countByKb(Long kbId);

    @Select("SELECT COUNT(*) FROM kb_document")
    int countAll();
}
