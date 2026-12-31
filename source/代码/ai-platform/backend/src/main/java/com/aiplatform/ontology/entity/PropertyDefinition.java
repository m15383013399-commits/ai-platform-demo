package com.aiplatform.ontology.entity;

/** 编码是实例 props_json 中的键。派生属性在绑定函数前没有可写的值。 */
public record PropertyDefinition(String code, String name, String description, String dataType,
                                 String unit, boolean required, String source, boolean identity) {
    public boolean derived() {
        return "DERIVED".equals(source);
    }

    public boolean numeric() {
        return "DECIMAL".equals(dataType) || "INTEGER".equals(dataType);
    }
}
