package com.aiplatform.feedback.service;

import com.aiplatform.auth.LoginUser;
import com.aiplatform.auth.UserContext;
import com.aiplatform.common.BizException;
import com.aiplatform.feedback.dto.FeedbackItemVO;
import com.aiplatform.feedback.dto.FeedbackReq;
import com.aiplatform.feedback.dto.FeedbackVO;
import com.aiplatform.feedback.entity.AiFeedback;
import com.aiplatform.feedback.mapper.FeedbackMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;

/** 线上反馈：点赞点踩 + 备注，每条回答每人唯一、可改；统计好评率 */
@Service
@RequiredArgsConstructor
public class FeedbackService {

    private static final String QA = "QA";
    private static final String AGENT = "AGENT";

    private final FeedbackMapper mapper;

    /** 提交反馈：同一 (bizType, refId, user) 覆盖更新 */
    public FeedbackVO submit(FeedbackReq req) {
        LoginUser cur = UserContext.require();
        validate(req);
        AiFeedback f = new AiFeedback();
        f.setBizType(req.getBizType());
        f.setRefId(req.getRefId().trim());
        f.setUserId(cur.getUserId());
        f.setUsername(cur.getUsername());
        f.setScore(req.getScore());
        f.setComment(clip(req.getComment(), 500));
        f.setQuestion(clip(req.getQuestion(), 1000));
        mapper.upsert(f);
        return detail(req.getBizType(), f.getRefId());
    }

    /** 某条回答的反馈详情：我的选择 + 赞踩统计 */
    public FeedbackVO detail(String bizType, String refId) {
        validateKey(bizType, refId);
        LoginUser cur = UserContext.get();
        AiFeedback mine = cur == null ? null
                : mapper.findMine(bizType, refId.trim(), cur.getUserId());
        Map<String, Object> counts = mapper.countByRef(bizType, refId.trim());
        int up = intOf(counts.get("up"));
        int down = intOf(counts.get("down"));
        FeedbackVO vo = new FeedbackVO();
        if (mine != null) {
            vo.setMyScore(mine.getScore());
            vo.setMyComment(mine.getComment());
        }
        vo.setUp(up);
        vo.setDown(down);
        vo.setGoodRate(rate(up, down));
        return vo;
    }

    /** 全局好评率统计；bizType 为空时统计全部 */
    public Map<String, Object> stats(String bizType) {
        Map<String, Object> counts = mapper.countAll(StringUtils.hasText(bizType) ? bizType : null);
        int up = intOf(counts.get("up"));
        int down = intOf(counts.get("down"));
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("up", up);
        out.put("down", down);
        out.put("total", intOf(counts.get("total")));
        out.put("goodRate", rate(up, down));
        return out;
    }

    /** 反馈明细列表：仅有效赞/踩，按最近更新倒序；bizType / score 可选过滤 */
    public List<FeedbackItemVO> list(String bizType, Integer score, Integer limit) {
        String bt = StringUtils.hasText(bizType) ? bizType.trim() : null;
        if (bt != null && !QA.equals(bt) && !AGENT.equals(bt)) {
            throw new BizException("业务类型只能是 QA 或 AGENT");
        }
        if (score != null && score != 1 && score != -1) {
            throw new BizException("评分只能是 1（赞）/ -1（踩）");
        }
        int lim = limit == null ? 100 : Math.max(1, Math.min(limit, 200));
        return mapper.listFiltered(bt, score, lim).stream().map(f -> {
            FeedbackItemVO vo = new FeedbackItemVO();
            vo.setId(f.getId());
            vo.setBizType(f.getBizType());
            vo.setRefId(f.getRefId());
            vo.setUsername(f.getUsername());
            vo.setScore(f.getScore());
            vo.setComment(f.getComment());
            vo.setQuestion(f.getQuestion());
            vo.setCreatedAt(f.getCreatedAt());
            vo.setUpdatedAt(f.getUpdatedAt());
            return vo;
        }).toList();
    }

    private static BigDecimal rate(int up, int down) {
        int denom = up + down;
        if (denom == 0) {
            return null;
        }
        return BigDecimal.valueOf(up).divide(BigDecimal.valueOf(denom), 4, RoundingMode.HALF_UP);
    }

    private static int intOf(Object o) {
        return o == null ? 0 : ((Number) o).intValue();
    }

    private static String clip(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static void validate(FeedbackReq req) {
        if (req == null) {
            throw new BizException("请求体不能为空");
        }
        validateKey(req.getBizType(), req.getRefId());
        if (req.getScore() == null || (req.getScore() != 1 && req.getScore() != -1 && req.getScore() != 0)) {
            throw new BizException("评分只能是 1（赞）/ -1（踩）/ 0（撤销）");
        }
    }

    private static void validateKey(String bizType, String refId) {
        if (!QA.equals(bizType) && !AGENT.equals(bizType)) {
            throw new BizException("业务类型只能是 QA 或 AGENT");
        }
        if (!StringUtils.hasText(refId) || refId.trim().length() > 64) {
            throw new BizException("回答标识不能为空且不能超过 64 字");
        }
    }
}
