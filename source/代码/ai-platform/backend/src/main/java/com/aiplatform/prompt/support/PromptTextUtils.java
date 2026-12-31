package com.aiplatform.prompt.support;

import com.aiplatform.prompt.dto.PromptRenderVO;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 提示词模板变量：{{name}} 形式，name 允许字母 / 数字 / 下划线 / 点 / 短横线 */
public final class PromptTextUtils {

    private static final Pattern VAR = Pattern.compile("\\{\\{\\s*([A-Za-z_][A-Za-z0-9_.\\-]*)\\s*}}");

    private PromptTextUtils() {
    }

    /** 按出现顺序提取变量名（去重） */
    public static List<String> extractVariables(String content) {
        Set<String> names = new LinkedHashSet<>();
        Matcher m = VAR.matcher(content == null ? "" : content);
        while (m.find()) {
            names.add(m.group(1));
        }
        return new ArrayList<>(names);
    }

    /**
     * 渲染模板：variables 中 key 存在（含空串）即替换；未提供值的变量保留原占位符并记入 missing。
     */
    public static PromptRenderVO render(String content, Map<String, String> variables) {
        String src = content == null ? "" : content;
        List<String> vars = extractVariables(src);
        Set<String> missing = new LinkedHashSet<>();
        Matcher m = VAR.matcher(src);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String key = m.group(1);
            String val = variables == null ? null : variables.get(key);
            if (val == null || val.isBlank()) {
                missing.add(key);
                m.appendReplacement(sb, Matcher.quoteReplacement(m.group(0)));
            } else {
                m.appendReplacement(sb, Matcher.quoteReplacement(val));
            }
        }
        m.appendTail(sb);
        PromptRenderVO vo = new PromptRenderVO();
        vo.setRendered(sb.toString());
        vo.setVariables(vars);
        vo.setMissing(new ArrayList<>(missing));
        return vo;
    }
}
