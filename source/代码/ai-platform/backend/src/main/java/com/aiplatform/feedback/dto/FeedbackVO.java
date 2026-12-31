package com.aiplatform.feedback.dto;

import lombok.Data;

import java.math.BigDecimal;

/** 某条回答的反馈汇总：我的选择 + 赞踩统计 */
@Data
public class FeedbackVO {
    /** 当前用户的选择：1 赞 / -1 踩 / 0 撤销；null 表示未反馈 */
    private Integer myScore;
    private String myComment;
    /** 点赞数 */
    private int up;
    /** 点踩数 */
    private int down;
    /** 好评率 = 赞 / (赞+踩)，无有效反馈时为 null */
    private BigDecimal goodRate;
}
