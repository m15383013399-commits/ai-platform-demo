package com.aiplatform.ontology.dto;

import lombok.Data;

import java.util.Map;

@Data
public class MappingReq {
    private Long domainId;
    private Long datasourceId;
    private String name;
    /** INSTANCE / EDGE */
    private String kind;
    /** INSTANCE=对象类型 id；EDGE=关系类型 id */
    private Long targetTypeId;
    private String querySql;
    /** INSTANCE：业务主键列（幂等键） */
    private String keyCol;
    /** INSTANCE：实例名称列 */
    private String nameCol;
    /** EDGE：源实例业务主键列 */
    private String srcKeyCol;
    /** EDGE：目标实例业务主键列 */
    private String dstKeyCol;
    /** 属性映射：属性名 -> 查询结果列名 */
    private Map<String, String> propsCols;
    private Integer status;
    /** 同步成功后清理源端已删除的同步记录（仅 external_key 非空） */
    private Boolean cleanupMissing;
}
