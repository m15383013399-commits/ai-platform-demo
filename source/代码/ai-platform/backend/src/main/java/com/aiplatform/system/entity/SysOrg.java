package com.aiplatform.system.entity;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class SysOrg {
    private Long id;
    private Long parentId;
    private String code;
    private String name;
    private Integer sort;
    private Integer status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    /** 非表字段：树形结构子节点 */
    private List<SysOrg> children;
}
