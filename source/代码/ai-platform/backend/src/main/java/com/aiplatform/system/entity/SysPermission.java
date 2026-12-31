package com.aiplatform.system.entity;

import lombok.Data;

@Data
public class SysPermission {
    private Long id;
    private String code;
    private String name;
    private String module;
    /** MENU / BUTTON */
    private String type;
    private Integer sort;
}
