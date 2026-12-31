package com.aiplatform.workflow.dto;

import lombok.Data;

import java.util.List;

/** 工作流 DAG 图（graph_json 的结构）：节点数组 + 连线数组 */
@Data
public class WorkflowGraph {
    private List<GraphNode> nodes;
    private List<GraphEdge> edges;

    @Data
    public static class GraphNode {
        /** 节点 id（字母开头字母数字下划线；开始节点固定为 start） */
        private String id;
        /** start / kb / ont / tool / llm / condition / output */
        private String type;
        /** 页面展示名称 */
        private String label;
        private Double x;
        private Double y;
        /** 节点配置（按节点类型不同字段不同） */
        private java.util.Map<String, Object> config;
    }

    @Data
    public static class GraphEdge {
        private String id;
        private String source;
        private String target;
        /** 条件分支节点的出边句柄：true / false；其他节点为空 */
        private String sourceHandle;
        private String targetHandle;
    }
}
