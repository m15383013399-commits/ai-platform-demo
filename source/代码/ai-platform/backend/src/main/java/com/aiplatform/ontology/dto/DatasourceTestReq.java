package com.aiplatform.ontology.dto;

import lombok.Data;

@Data
public class DatasourceTestReq {
    /** 传 id 且对应字段留空时，沿用库里已保存的地址 / 用户名 / 密码 */
    private Long id;
    private String jdbcUrl;
    private String username;
    private String password;
}
