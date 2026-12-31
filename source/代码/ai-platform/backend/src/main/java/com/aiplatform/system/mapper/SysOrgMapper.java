package com.aiplatform.system.mapper;

import com.aiplatform.system.entity.SysOrg;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface SysOrgMapper {

    @Select("SELECT * FROM sys_org ORDER BY sort, id")
    List<SysOrg> listAll();

    @Select("SELECT * FROM sys_org WHERE id = #{id}")
    SysOrg get(Long id);

    @Select("SELECT * FROM sys_org WHERE code = #{code}")
    SysOrg getByCode(String code);

    @Select("SELECT COUNT(*) FROM sys_org")
    int countAll();

    @Insert("INSERT INTO sys_org(parent_id, code, name, sort, status) VALUES(#{parentId}, #{code}, #{name}, #{sort}, #{status})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(SysOrg o);

    @Update("UPDATE sys_org SET parent_id=#{parentId}, code=#{code}, name=#{name}, sort=#{sort}, status=#{status} WHERE id=#{id}")
    int update(SysOrg o);

    @Delete("DELETE FROM sys_org WHERE id = #{id}")
    int delete(Long id);

    @Select("SELECT COUNT(*) FROM sys_org WHERE parent_id = #{id}")
    int countChildren(Long id);

    @Select("SELECT COUNT(*) FROM sys_user WHERE org_id = #{id}")
    int countUsers(Long id);
}
