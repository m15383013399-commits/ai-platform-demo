package com.aiplatform.knowledge.parser;

import java.util.List;

/** 解析结果：结构化块 + 拼好的纯文本 */
public class ParsedDocument {

    private final List<DocBlock> blocks;
    private final String rawText;

    public ParsedDocument(List<DocBlock> blocks, String rawText) {
        this.blocks = blocks;
        this.rawText = rawText;
    }

    public List<DocBlock> getBlocks() {
        return blocks;
    }

    public String getRawText() {
        return rawText;
    }
}
