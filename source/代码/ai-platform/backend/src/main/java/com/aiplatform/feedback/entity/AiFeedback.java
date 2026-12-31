package com.aiplatform.feedback.entity;

import lombok.Data;

import java.time.LocalDateTime;

/** 线上回答反馈：点赞点踩 + 备注；每条回答每人唯一 */
@Data
public class AiFeedback {
    private Long id;
    /** QA / AGENT */
    private String bizType;
    /** 回答唯一标识（traceId） */
    private String refId;
    private Long userId;
    private String username;
    /** 1 赞 / -1 踩 / 0 撤销 */
    private Integer score;
    private String comment;
    private String question;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
