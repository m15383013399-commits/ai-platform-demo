package com.aiplatform.knowledge.dto;

import lombok.Data;

import java.util.List;

/** RAG 回答引用校验结果：回答里的 [n] 与返回的引用片段列表逐一核对 */
@Data
public class CitationCheck {
    /** 无无效编号且至少有一处引用 */
    private Boolean valid;
    /** 引用片段总数 */
    private Integer total;
    /** 回答中有效引用的编号（升序去重） */
    private List<Integer> cited;
    /** 回答中出现但无对应片段的编号（越界或小于 1） */
    private List<Integer> invalid;
    /** 未被回答引用的片段编号（升序） */
    private List<Integer> uncited;
    /** 需要提示用户的问题（无效编号 / 完全未标注引用），正常时为 null */
    private String warning;
}
