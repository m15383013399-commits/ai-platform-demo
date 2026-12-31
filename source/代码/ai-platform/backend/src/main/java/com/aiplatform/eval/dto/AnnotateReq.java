package com.aiplatform.eval.dto;

import lombok.Data;

/** 人工标注单条评测结果入参 */
@Data
public class AnnotateReq {
    /** 1 赞 / 0 中 / -1 踩；null 表示清除标注 */
    private Integer humanScore;
    /** 可选备注 */
    private String humanComment;
}
