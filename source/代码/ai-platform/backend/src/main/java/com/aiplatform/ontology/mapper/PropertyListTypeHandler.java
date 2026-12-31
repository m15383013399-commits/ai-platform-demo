package com.aiplatform.ontology.mapper;

import com.aiplatform.ontology.entity.PropertyDefinition;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;

import java.io.IOException;
import java.sql.*;
import java.util.List;

/** 仅在对象类型的 properties_json 列使用。损坏的定义不能当作空列表覆盖。 */
public final class PropertyListTypeHandler extends BaseTypeHandler<List<PropertyDefinition>> {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final TypeReference<List<PropertyDefinition>> TYPE = new TypeReference<>() {};

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, List<PropertyDefinition> value,
                                    JdbcType jdbcType) throws SQLException {
        try {
            ps.setString(i, JSON.writeValueAsString(value));
        } catch (IOException ex) {
            throw new SQLException("无法保存属性定义", ex);
        }
    }

    private static List<PropertyDefinition> read(String value) throws SQLException {
        if (value == null) return List.of();
        try {
            return JSON.readValue(value, TYPE);
        } catch (IOException ex) {
            throw new SQLException("无法读取属性定义", ex);
        }
    }

    @Override public List<PropertyDefinition> getNullableResult(ResultSet rs, String name) throws SQLException {
        return read(rs.getString(name));
    }
    @Override public List<PropertyDefinition> getNullableResult(ResultSet rs, int index) throws SQLException {
        return read(rs.getString(index));
    }
    @Override public List<PropertyDefinition> getNullableResult(CallableStatement cs, int index) throws SQLException {
        return read(cs.getString(index));
    }
}
