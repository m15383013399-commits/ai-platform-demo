package com.aiplatform.ontology.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class GraphVO {
    private List<GraphNode> nodes = new ArrayList<>();
    private List<GraphEdge> edges = new ArrayList<>();

    @Data
    public static class GraphNode {
        private Long id;
        private String name;
        private Long typeId;
        private String typeCode;
        private String typeName;
        private String color;
        private String props;
    }

    @Data
    public static class GraphEdge {
        private Long id;
        private Long source;
        private Long target;
        private Long relationTypeId;
        private String relationCode;
        private String relationName;
        private String props;
    }
}
