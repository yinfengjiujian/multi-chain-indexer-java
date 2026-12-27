package com.yinfeng.indexer.storage.postgres.typehandler;

import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;

import java.sql.Array;
import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;

/**
 * PostgreSQL TEXT[] ↔ Java List<String> 通用 MyBatis 类型处理器（让含数组字段的表也能纯 Entity 操作）。
 * Reusable MyBatis TypeHandler mapping PostgreSQL TEXT[] columns to Java List<String>.
 */
public class PgStringArrayTypeHandler extends BaseTypeHandler<List<String>> {

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, List<String> parameter, JdbcType jdbcType) throws SQLException {
        Array sqlArray = ps.getConnection().createArrayOf("text", parameter.toArray(new String[0]));
        ps.setArray(i, sqlArray);
    }

    @Override
    public List<String> getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return fromSqlArray(rs.getArray(columnName));
    }

    @Override
    public List<String> getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return fromSqlArray(rs.getArray(columnIndex));
    }

    @Override
    public List<String> getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return fromSqlArray(cs.getArray(columnIndex));
    }

    private static List<String> fromSqlArray(Array arr) throws SQLException {
        if (arr == null) return List.of();
        Object raw = arr.getArray();
        return raw instanceof String[] ss ? Arrays.asList(ss) : List.of();
    }
}
