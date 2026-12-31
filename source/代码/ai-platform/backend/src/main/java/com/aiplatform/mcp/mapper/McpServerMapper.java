package com.aiplatform.mcp.mapper;

import com.aiplatform.mcp.entity.McpServer;
import org.apache.ibatis.annotations.*;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface McpServerMapper {

    @Select("SELECT * FROM mcp_server ORDER BY id DESC")
    List<McpServer> listAll();

    @Select("SELECT COUNT(*) FROM mcp_server")
    int countAll();

    @Select("SELECT * FROM mcp_server WHERE id = #{id}")
    McpServer get(Long id);

    @Select("SELECT * FROM mcp_server WHERE name = #{name} LIMIT 1")
    McpServer getByName(String name);

    @Insert("INSERT INTO mcp_server(org_id, name, transport, endpoint, auth_type, auth_enc, status, created_by) " +
            "VALUES(#{orgId}, #{name}, #{transport}, #{endpoint}, #{authType}, #{authEnc}, #{status}, #{createdBy})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(McpServer s);

    @Update("UPDATE mcp_server SET org_id=#{orgId}, name=#{name}, transport=#{transport}, endpoint=#{endpoint}, " +
            "auth_type=#{authType}, auth_enc=#{authEnc}, status=#{status} WHERE id=#{id}")
    int update(McpServer s);

    @Update("UPDATE mcp_server SET last_sync_at=#{lastSyncAt}, last_error=NULL WHERE id=#{id}")
    int updateSyncOk(@Param("id") Long id, @Param("lastSyncAt") LocalDateTime lastSyncAt);

    @Update("UPDATE mcp_server SET last_error=#{lastError} WHERE id=#{id}")
    int updateSyncError(@Param("id") Long id, @Param("lastError") String lastError);

    @Delete("DELETE FROM mcp_server WHERE id = #{id}")
    int delete(Long id);
}
