package com.aiplatform.system.mapper;

import com.aiplatform.system.entity.SysUser;
import org.apache.ibatis.annotations.*;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface SysUserMapper {

    @Select("""
            <script>
            SELECT * FROM sys_user
            <where>
              <if test="keyword != null and keyword != ''">
                AND (username LIKE CONCAT('%', #{keyword}, '%') OR real_name LIKE CONCAT('%', #{keyword}, '%'))
              </if>
              <if test="orgIds != null and orgIds.size() > 0">
                AND org_id IN
                <foreach collection="orgIds" item="oid" open="(" separator="," close=")">#{oid}</foreach>
              </if>
              <if test="orgIds != null and orgIds.size() == 0">
                AND 1 = 0
              </if>
              <if test="onlySelf != null">
                AND id = #{onlySelf}
              </if>
              <if test="status != null">
                AND status = #{status}
              </if>
            </where>
            ORDER BY id
            </script>
            """)
    List<SysUser> search(@Param("keyword") String keyword,
                         @Param("orgIds") List<Long> orgIds,
                         @Param("onlySelf") Long onlySelf,
                         @Param("status") Integer status);

    @Select("SELECT * FROM sys_user WHERE id = #{id}")
    SysUser get(Long id);

    @Select("SELECT * FROM sys_user WHERE username = #{username}")
    SysUser getByUsername(String username);

    @Select("SELECT COUNT(*) FROM sys_user")
    int countAll();

    @Insert("INSERT INTO sys_user(username, password, real_name, org_id, phone, email, status, remark) " +
            "VALUES(#{username}, #{password}, #{realName}, #{orgId}, #{phone}, #{email}, #{status}, #{remark})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(SysUser u);

    @Update("UPDATE sys_user SET real_name=#{realName}, org_id=#{orgId}, phone=#{phone}, email=#{email}, " +
            "status=#{status}, remark=#{remark} WHERE id=#{id}")
    int update(SysUser u);

    @Update("UPDATE sys_user SET password=#{password} WHERE id=#{id}")
    int updatePassword(@Param("id") Long id, @Param("password") String password);

    @Update("UPDATE sys_user SET last_login_at=#{time} WHERE id=#{id}")
    int updateLastLogin(@Param("id") Long id, @Param("time") LocalDateTime time);

    @Delete("DELETE FROM sys_user WHERE id = #{id}")
    int delete(Long id);

    // ---- 用户-角色 ----

    @Delete("DELETE FROM sys_user_role WHERE user_id = #{userId}")
    int deleteUserRoles(Long userId);

    @Insert("INSERT INTO sys_user_role(user_id, role_id) VALUES(#{userId}, #{roleId})")
    int insertUserRole(@Param("userId") Long userId, @Param("roleId") Long roleId);
}
