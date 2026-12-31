package com.aiplatform.ontology.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class SyncResultVO {
    private Long mappingId;
    private String status;
    private Integer total;
    private Integer created;
    private Integer updated;
    private Integer skipped;
    /** 本次清理的同步记录数（实例或边；手工数据不参与清理） */
    private Integer deleted;
    /** 清理实例时连带删除的关联边数 */
    private Integer deletedEdges;
    private Long durationMs;
    private String message;
    /** 行级问题（缺主键、找不到源/目标实例、自连等），最多返回前 20 条 */
    private List<String> errors = new ArrayList<>();
}
