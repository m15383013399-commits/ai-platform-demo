package com.aiplatform.knowledge.service;

import com.aiplatform.knowledge.dto.CitationCheck;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 校验 RAG 回答里的 [n] / 【n】 引用编号：
 * - 有效：1 <= n <= 引用片段数
 * - 无效：越界 / 0 / 负数（正则只匹配 1~3 位数字，0 也算无效）
 * - 未引用：返回的片段中没有被回答引用到的编号
 * - 缺失：回答完全没有标注引用
 */
public final class CitationChecker {

    private static final Pattern CITE = Pattern.compile("[\\[【]\\s*(\\d{1,3})\\s*[\\]】]");

    private CitationChecker() {
    }

    public static CitationCheck check(String answer, int totalRefs) {
        int total = Math.max(0, totalRefs);
        TreeSet<Integer> cited = new TreeSet<>();
        TreeSet<Integer> invalid = new TreeSet<>();
        Matcher m = CITE.matcher(answer == null ? "" : answer);
        while (m.find()) {
            int n;
            try {
                n = Integer.parseInt(m.group(1));
            } catch (NumberFormatException e) {
                continue;
            }
            if (n >= 1 && n <= total) {
                cited.add(n);
            } else {
                invalid.add(n);
            }
        }
        List<Integer> uncited = new ArrayList<>();
        for (int i = 1; i <= total; i++) {
            if (!cited.contains(i)) {
                uncited.add(i);
            }
        }

        CitationCheck c = new CitationCheck();
        c.setTotal(total);
        c.setCited(new ArrayList<>(cited));
        c.setInvalid(new ArrayList<>(invalid));
        c.setUncited(uncited);
        c.setValid(invalid.isEmpty() && !cited.isEmpty());

        StringBuilder warn = new StringBuilder();
        if (!invalid.isEmpty()) {
            warn.append("回答中包含无效引用编号：");
            int i = 0;
            for (Integer n : invalid) {
                if (i++ > 0) {
                    warn.append("、");
                }
                warn.append('[').append(n).append(']');
            }
            warn.append("（有效范围 1~").append(total).append("），请核对下方引用片段。");
        } else if (cited.isEmpty()) {
            warn.append("回答中未标注引用编号，请结合下方引用片段核对。");
        }
        c.setWarning(warn.length() > 0 ? warn.toString() : null);
        return c;
    }
}
