package com.aiplatform.tool.mapper;

import com.aiplatform.tool.entity.ToolDef;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface ToolDefMapper {

    @Select("SELECT * FROM tool_def ORDER BY id")
    List<ToolDef> listAll();

    @Select("SELECT * FROM tool_def WHERE id = #{id}")
    ToolDef get(Long id);

    @Select("SELECT * FROM tool_def WHERE code = #{code} LIMIT 1")
    ToolDef getByCode(String code);

    @Select("SELECT COUNT(*) FROM tool_def")
    int countAll();

    @Select("SELECT * FROM tool_def WHERE server_id = #{serverId} ORDER BY id")
    List<ToolDef> listByServer(Long serverId);

    @Select("SELECT COUNT(*) FROM tool_def WHERE server_id = #{serverId}")
    int countByServer(Long serverId);

    @Update("UPDATE tool_def SET status = #{status} WHERE id = #{id}")
    int updateStatus(@Param("id") Long id, @Param("status") Integer status);

    @Insert("INSERT INTO tool_def(org_id, code, name, description, type, config_json, params_json, server_id, remote_name, status, created_by) " +
            "VALUES(#{orgId}, #{code}, #{name}, #{description}, #{type}, #{configJson}, #{paramsJson}, #{serverId}, #{remoteName}, #{status}, #{createdBy})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(ToolDef t);

    @Update("UPDATE tool_def SET org_id=#{orgId}, code=#{code}, name=#{name}, description=#{description}, type=#{type}, " +
            "config_json=#{configJson}, params_json=#{paramsJson}, server_id=#{serverId}, remote_name=#{remoteName}, " +
            "status=#{status} WHERE id=#{id}")
    int update(ToolDef t);

    @Delete("DELETE FROM tool_def WHERE id = #{id}")
    int delete(Long id);
}
