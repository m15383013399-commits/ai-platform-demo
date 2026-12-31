package com.aiplatform.system.mapper;

import com.aiplatform.system.entity.SysRole;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface SysRoleMapper {

    @Select("SELECT * FROM sys_role ORDER BY id")
    List<SysRole> listAll();

    @Select("SELECT * FROM sys_role WHERE id = #{id}")
    SysRole get(Long id);

    @Select("SELECT * FROM sys_role WHERE code = #{code}")
    SysRole getByCode(String code);

    @Select("SELECT COUNT(*) FROM sys_role")
    int countAll();

    @Insert("INSERT INTO sys_role(code, name, description, data_scope, status) " +
            "VALUES(#{code}, #{name}, #{description}, #{dataScope}, #{status})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(SysRole r);

    @Update("UPDATE sys_role SET code=#{code}, name=#{name}, description=#{description}, " +
            "data_scope=#{dataScope}, status=#{status} WHERE id=#{id}")
    int update(SysRole r);

    @Delete("DELETE FROM sys_role WHERE id = #{id}")
    int delete(Long id);

    @Select("SELECT r.* FROM sys_role r JOIN sys_user_role ur ON ur.role_id = r.id WHERE ur.user_id = #{userId} ORDER BY r.id")
    List<SysRole> listByUserId(Long userId);

    @Select("SELECT COUNT(*) FROM sys_user_role WHERE role_id = #{roleId}")
    int countUsers(Long roleId);

    // ---- 角色-权限 ----

    @Select("SELECT permission_id FROM sys_role_permission WHERE role_id = #{roleId}")
    List<Long> listPermissionIds(Long roleId);

    @Delete("DELETE FROM sys_role_permission WHERE role_id = #{roleId}")
    int deleteRolePerms(Long roleId);

    @Insert("INSERT INTO sys_role_permission(role_id, permission_id) VALUES(#{roleId}, #{permissionId})")
    int insertRolePerm(@Param("roleId") Long roleId, @Param("permissionId") Long permissionId);

    @Select("SELECT p.code FROM sys_permission p JOIN sys_role_permission rp ON rp.permission_id = p.id " +
            "WHERE rp.role_id = #{roleId}")
    List<String> listPermCodes(Long roleId);
}
