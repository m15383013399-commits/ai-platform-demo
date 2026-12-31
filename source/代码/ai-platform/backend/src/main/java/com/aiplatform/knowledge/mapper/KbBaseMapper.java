package com.aiplatform.knowledge.mapper;

import com.aiplatform.knowledge.entity.KbBase;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface KbBaseMapper {

    @Select("SELECT * FROM kb_base ORDER BY id")
    List<KbBase> listAll();

    @Select("SELECT * FROM kb_base WHERE id = #{id}")
    KbBase get(Long id);

    @Select("SELECT * FROM kb_base WHERE code = #{code}")
    KbBase getByCode(String code);

    @Insert("INSERT INTO kb_base(org_id, code, name, description, status, created_by) " +
            "VALUES(#{orgId}, #{code}, #{name}, #{description}, #{status}, #{createdBy})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(KbBase b);

    @Update("UPDATE kb_base SET name=#{name}, description=#{description}, status=#{status} WHERE id=#{id}")
    int update(KbBase b);

    @Delete("DELETE FROM kb_base WHERE id = #{id}")
    int delete(Long id);

    @Select("SELECT COUNT(*) FROM kb_base")
    int countAll();
}
