package com.aiplatform.feedback.dto;

import lombok.Data;

/** 线上反馈入参：对某条回答点赞/点踩/撤销，可带备注 */
@Data
public class FeedbackReq {
    /** QA 知识库问答 / AGENT 智能体 */
    private String bizType;
    /** 回答唯一标识：前端拿到的 traceId */
    private String refId;
    /** 1 点赞 / -1 点踩 / 0 撤销 */
    private Integer score;
    /** 可选备注 */
    private String comment;
    /** 问题快照（可选，便于统计回溯） */
    private String question;
}
