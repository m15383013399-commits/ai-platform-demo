package com.aiplatform.system.mapper;

import com.aiplatform.system.entity.SysPermission;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface SysPermissionMapper {

    @Select("SELECT * FROM sys_permission ORDER BY sort, id")
    List<SysPermission> listAll();

    @Select("SELECT * FROM sys_permission WHERE code = #{code}")
    SysPermission getByCode(String code);

    @Select("SELECT COUNT(*) FROM sys_permission")
    int countAll();

    @Insert("INSERT INTO sys_permission(code, name, module, type, sort) VALUES(#{code}, #{name}, #{module}, #{type}, #{sort})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(SysPermission p);
}
