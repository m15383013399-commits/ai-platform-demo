package com.aiplatform.ontology.dto;

import lombok.Data;

import java.util.Map;

/** 当前草稿相对最新已发布版本的差异预览（未落库） */
@Data
public class ChangePreviewVO {
    private Long domainId;
    private String domainName;
    /** 基线版本标签；尚未发布过为 null */
    private String baseVersionTag;
    private Boolean hasChanges;
    private String summary;
    private Integer typeAdded;
    private Integer typeUpdated;
    private Integer typeRemoved;
    private Integer relAdded;
    private Integer relUpdated;
    private Integer relRemoved;
    private Map<String, Object> diff;
    /** 建议的下一个版本标签，如 V1 */
    private String nextVersionLabel;
}
