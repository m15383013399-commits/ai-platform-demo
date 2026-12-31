package com.aiplatform.feedback.controller;

import com.aiplatform.common.ApiResponse;
import com.aiplatform.feedback.dto.FeedbackItemVO;
import com.aiplatform.feedback.dto.FeedbackReq;
import com.aiplatform.feedback.dto.FeedbackVO;
import com.aiplatform.feedback.service.FeedbackService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** 线上回答反馈：登录用户即可点赞点踩（无需额外权限点） */
@RestController
@RequestMapping("/api/feedback")
@RequiredArgsConstructor
public class FeedbackController {

    private final FeedbackService service;

    /** 提交/修改反馈（按 bizType+refId+用户 唯一，重复提交覆盖） */
    @PostMapping
    public ApiResponse<FeedbackVO> submit(@RequestBody FeedbackReq req) {
        return ApiResponse.ok(service.submit(req));
    }

    /** 某条回答的反馈详情：我的选择 + 赞踩数 + 好评率 */
    @GetMapping("/detail")
    public ApiResponse<FeedbackVO> detail(@RequestParam String bizType, @RequestParam String refId) {
        return ApiResponse.ok(service.detail(bizType, refId));
    }

    /** 全局好评率统计；bizType 可选 */
    @GetMapping("/stats")
    public ApiResponse<Map<String, Object>> stats(@RequestParam(required = false) String bizType) {
        return ApiResponse.ok(service.stats(bizType));
    }

    /** 反馈明细列表：score=1 点赞 / -1 点踩，bizType 可选，limit 默认 100（上限 200） */
    @GetMapping("/list")
    public ApiResponse<List<FeedbackItemVO>> list(@RequestParam(required = false) String bizType,
                                                  @RequestParam(required = false) Integer score,
                                                  @RequestParam(required = false) Integer limit) {
        return ApiResponse.ok(service.list(bizType, score, limit));
    }
}
