package com.aiplatform.knowledge.parser;

/** 解析出的结构化块：标题 / 段落 / 表格 */
public class DocBlock {

    public static final String HEADING = "HEADING";
    public static final String PARA = "PARA";
    public static final String TABLE = "TABLE";

    private final String kind;
    /** HEADING 级别 1~6，其他为 0 */
    private final int level;
    private final String text;

    public DocBlock(String kind, int level, String text) {
        this.kind = kind;
        this.level = level;
        this.text = text;
    }

    public String getKind() {
        return kind;
    }

    public int getLevel() {
        return level;
    }

    public String getText() {
        return text;
    }
}
