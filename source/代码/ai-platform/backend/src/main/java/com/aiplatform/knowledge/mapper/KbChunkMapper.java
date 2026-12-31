package com.aiplatform.knowledge.mapper;

import com.aiplatform.knowledge.entity.KbChunk;
import com.aiplatform.knowledge.entity.KbChunkVector;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface KbChunkMapper {

    @Insert("<script>INSERT INTO kb_chunk(doc_id, kb_id, org_id, seq, section, chunk_type, content, char_count) VALUES " +
            "<foreach collection='list' item='c' separator=','>" +
            "(#{c.docId}, #{c.kbId}, #{c.orgId}, #{c.seq}, #{c.section}, #{c.chunkType}, #{c.content}, #{c.charCount})" +
            "</foreach></script>")
    int insertBatch(@Param("list") List<KbChunk> list);

    @Select("SELECT id, doc_id, kb_id, org_id, seq, section, chunk_type, content, char_count, created_at " +
            "FROM kb_chunk WHERE doc_id = #{docId} ORDER BY seq, id")
    List<KbChunk> listByDoc(Long docId);

    @Select("SELECT id, doc_id, kb_id, seq, section, chunk_type, content, char_count " +
            "FROM kb_chunk WHERE kb_id = #{kbId} ORDER BY doc_id, seq")
    List<KbChunk> listByKb(Long kbId);

    /** 某知识库下指定 embedding 模型生成的向量（只取 id 与向量字节） */
    @Select("SELECT id, embedding, embedding_dim FROM kb_chunk " +
            "WHERE kb_id = #{kbId} AND embedding_model = #{model} AND embedding IS NOT NULL")
    List<KbChunkVector> listVectors(@Param("kbId") Long kbId, @Param("model") String model);

    /** 缺少当前模型向量的切片（用于启动补齐 / 重建向量） */
    @Select("SELECT id, doc_id, kb_id, org_id, seq, section, chunk_type, content, char_count FROM kb_chunk " +
            "WHERE embedding IS NULL OR embedding_model IS NULL OR embedding_model <> #{model} " +
            "ORDER BY id LIMIT #{limit}")
    List<KbChunk> listMissingVectors(@Param("model") String model, @Param("limit") int limit);

    @Update("UPDATE kb_chunk SET embedding = #{embedding}, embedding_model = #{model}, embedding_dim = #{dim} WHERE id = #{id}")
    int updateEmbedding(@Param("id") Long id, @Param("embedding") byte[] embedding,
                        @Param("model") String model, @Param("dim") int dim);

    @Update("UPDATE kb_chunk SET embedding = NULL, embedding_model = NULL, embedding_dim = NULL WHERE kb_id = #{kbId}")
    int clearVectorsByKb(Long kbId);

    @Update("UPDATE kb_chunk SET embedding = NULL, embedding_model = NULL, embedding_dim = NULL WHERE doc_id = #{docId}")
    int clearVectorsByDoc(Long docId);

    @Delete("DELETE FROM kb_chunk WHERE doc_id = #{docId}")
    int deleteByDoc(Long docId);

    @Delete("DELETE FROM kb_chunk WHERE kb_id = #{kbId}")
    int deleteByKb(Long kbId);

    @Select("SELECT COUNT(*) FROM kb_chunk")
    int countAll();

    @Select("SELECT COUNT(*) FROM kb_chunk WHERE embedding IS NOT NULL AND embedding_model = #{model}")
    int countEmbedded(@Param("model") String model);

    @Select("SELECT COUNT(*) FROM kb_chunk WHERE embedding IS NULL OR embedding_model IS NULL OR embedding_model <> #{model}")
    int countMissing(@Param("model") String model);
}
