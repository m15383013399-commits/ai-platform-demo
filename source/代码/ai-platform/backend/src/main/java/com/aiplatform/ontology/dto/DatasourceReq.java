package com.aiplatform.ontology.dto;

import lombok.Data;

@Data
public class DatasourceReq {
    private String code;
    private String name;
    /** 目前仅支持 mysql */
    private String dbType;
    private String jdbcUrl;
    private String username;
    /** 新增可填；编辑留空表示沿用已保存密码 */
    private String password;
    private Integer status;
}
