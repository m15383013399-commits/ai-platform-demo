package com.aiplatform.ontology.mapper;

import com.aiplatform.ontology.entity.OntDatasource;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface OntDatasourceMapper {

    @Select("SELECT * FROM ont_datasource ORDER BY id")
    List<OntDatasource> list();

    @Select("SELECT * FROM ont_datasource WHERE id = #{id}")
    OntDatasource get(Long id);

    @Select("SELECT * FROM ont_datasource WHERE code = #{code}")
    OntDatasource getByCode(String code);

    @Select("SELECT COUNT(*) FROM ont_datasource")
    int countAll();

    @Insert("INSERT INTO ont_datasource(code, name, db_type, jdbc_url, username, password_enc, status, created_by) " +
            "VALUES(#{code}, #{name}, #{dbType}, #{jdbcUrl}, #{username}, #{passwordEnc}, #{status}, #{createdBy})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(OntDatasource ds);

    @Update("UPDATE ont_datasource SET name = #{name}, db_type = #{dbType}, jdbc_url = #{jdbcUrl}, " +
            "username = #{username}, password_enc = #{passwordEnc}, status = #{status} WHERE id = #{id}")
    int update(OntDatasource ds);

    @Delete("DELETE FROM ont_datasource WHERE id = #{id}")
    int delete(Long id);
}
