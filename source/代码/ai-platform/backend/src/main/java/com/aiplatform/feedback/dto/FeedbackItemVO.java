package com.aiplatform.feedback.dto;

import lombok.Data;

import java.time.LocalDateTime;

/** 反馈明细项：一条用户对回答的赞 / 踩及备注 */
@Data
public class FeedbackItemVO {
    private Long id;
    /** QA / AGENT */
    private String bizType;
    /** 回答标识（traceId） */
    private String refId;
    private String username;
    /** 1 赞 / -1 踩 */
    private Integer score;
    private String comment;
    private String question;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
