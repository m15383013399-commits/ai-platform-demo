package com.aiplatform;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@MapperScan({"com.aiplatform.ontology.mapper", "com.aiplatform.system.mapper", "com.aiplatform.knowledge.mapper", "com.aiplatform.ai.mapper", "com.aiplatform.agent.mapper", "com.aiplatform.tool.mapper", "com.aiplatform.workflow.mapper", "com.aiplatform.observe.mapper", "com.aiplatform.eval.mapper", "com.aiplatform.mcp.mapper", "com.aiplatform.feedback.mapper", "com.aiplatform.prompt.mapper"})
public class AiPlatformApplication {

    public static void main(String[] args) {
        SpringApplication.run(AiPlatformApplication.class, args);
    }
}
