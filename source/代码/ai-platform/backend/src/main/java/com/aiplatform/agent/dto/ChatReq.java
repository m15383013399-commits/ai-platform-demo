package com.aiplatform.agent.dto;

import lombok.Data;

import java.util.List;

/** 智能体对话入参：conversationId 为空时新建会话 */
@Data
public class ChatReq {
    private Long agentId;
    private Long conversationId;
    private String question;
    /** 人工引用的工具 id 列表（仅智能体 toolMode=MANUAL 时生效；需为绑定且启用中的工具） */
    private List<Long> toolIds;
    /** 图谱种子上下文：以某个本体实例为锚点做确定性邻域召回（如从图谱中的异常实例发起解读） */
    private Seed seed;
    /** 批量种子上下文：多个异常一次性聚合解读；与 seed 二选一，seeds 优先（最多 20 个） */
    private List<Seed> seeds;

    /** 种子实例定位（可选）：传了 instanceId 时本轮忽略关键词召回，改为按种子邻域召回本体上下文 */
    @Data
    public static class Seed {
        /** 种子实例所属本体域 id；为空时取智能体绑定的首个本体域 */
        private Long domainId;
        /** 种子实例 id（图谱节点 / 异常实例） */
        private Long instanceId;
        /** 场景标识（如 ANOMALY / INSTANCE），仅用于追踪与提示词标注 */
        private String scene;
    }
}
