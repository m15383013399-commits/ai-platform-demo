package com.aiplatform.knowledge.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * BM25 词表：停用词 + 同义词组。
 *
 * 内置中英文停用词与通用领域同义词；可通过配置扩展：
 * - app.knowledge.bm25.extra-stopwords：额外停用词，逗号 / 空白 / 分号分隔
 * - app.knowledge.bm25.extra-synonyms：同义词组，分号分隔词组，组内用 = 或 / 分隔，如「风控=风险控制=风险管控;内控=内部控制」
 * 同义词只做查询侧扩展：查询中出现组内任一术语时，把同组其它术语的分词结果加入查询词项。
 */
@Component
public class Bm25Lexicon {

    private static final String ZH_STOP_TEXT = """
            的 了 和 是 在 有 与 及 或 等 中 为 就 都 而 被 把 对 会 能 可 上 下 这 那 也 很 到 从 将 于 以 之 其 所 则 但 并 且 若 如 因 由 向 给 让 使 着 过 吗 呢 啊 吧 呗 么
            什么 怎么 怎样 如何 哪些 哪个 哪类 是否 有没有 可以 能否 能够 应该 请问 一下 一些 这些 那些 这个 那个 我们 你们 他们 以及 关于 对于 根据 按照 通过 进行 包括 包含 分别 其中 因为 所以 如果 那么 但是 而且 或者 还是 就是 只是 不是 没有 已经 可能 帮助 告诉 介绍 解释 相关 时候
            """;

    private static final String EN_STOP_TEXT = """
            a an the and or but if then else so such as at by for from in into of on to with within about above below over under
            is are was were be been being am do does did done have has had having
            i me my we our you your he his she her it its they them their this that these those there here
            what which who whom whose when where why how
            can could should would will shall may might must not no nor only also than too very just
            """;

    /** 领域同义词（非包含关系的别名）：风控/内控/风险评估 等 */
    private static final String BUILTIN_SYNONYMS = "风控=风险控制=风险管控;内控=内部控制;风险评估=风险评价";

    private final Set<String> stopwords;
    private final List<List<String>> synonymGroups;

    public Bm25Lexicon(@Value("${app.knowledge.bm25.extra-stopwords:}") String extraStopwords,
                       @Value("${app.knowledge.bm25.extra-synonyms:}") String extraSynonyms) {
        Set<String> stop = new LinkedHashSet<>();
        addWords(stop, ZH_STOP_TEXT);
        addWords(stop, EN_STOP_TEXT);
        addWords(stop, extraStopwords);
        this.stopwords = Collections.unmodifiableSet(stop);

        List<LinkedHashSet<String>> groups = new ArrayList<>();
        parseSynonymGroups(groups, BUILTIN_SYNONYMS);
        parseSynonymGroups(groups, extraSynonyms);
        this.synonymGroups = mergeGroups(groups);
    }

    public boolean isStopword(String token) {
        return token != null && stopwords.contains(token.toLowerCase(Locale.ROOT));
    }

    /** 过滤停用词，保留原有顺序与重复（文档侧需要词频） */
    public List<String> filter(List<String> tokens) {
        if (tokens == null || tokens.isEmpty()) {
            return List.of();
        }
        List<String> out = new ArrayList<>(tokens.size());
        for (String t : tokens) {
            if (t != null && !t.isEmpty() && !isStopword(t)) {
                out.add(t);
            }
        }
        return out;
    }

    /** 查询命中的同义词组内所有术语（含原术语），未命中返回空列表 */
    public List<String> expandedTerms(String query) {
        if (!StringUtils.hasText(query)) {
            return List.of();
        }
        String q = query.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (List<String> group : synonymGroups) {
            boolean hit = false;
            for (String term : group) {
                if (q.contains(term)) {
                    hit = true;
                    break;
                }
            }
            if (hit) {
                out.addAll(group);
            }
        }
        return out;
    }

    public Set<String> stopwords() {
        return stopwords;
    }

    public List<List<String>> synonymGroups() {
        return synonymGroups;
    }

    private void addWords(Set<String> target, String text) {
        if (!StringUtils.hasText(text)) {
            return;
        }
        for (String s : text.trim().split("[,，;；\\s]+")) {
            String w = s.trim().toLowerCase(Locale.ROOT);
            if (!w.isEmpty()) {
                target.add(w);
            }
        }
    }

    private void parseSynonymGroups(List<LinkedHashSet<String>> groups, String raw) {
        if (!StringUtils.hasText(raw)) {
            return;
        }
        for (String groupText : raw.split("[;；]")) {
            if (!StringUtils.hasText(groupText)) {
                continue;
            }
            LinkedHashSet<String> terms = new LinkedHashSet<>();
            for (String t : groupText.split("[=/]")) {
                String term = t.trim().toLowerCase(Locale.ROOT);
                if (!term.isEmpty()) {
                    terms.add(term);
                }
            }
            if (terms.size() >= 2) {
                groups.add(terms);
            }
        }
    }

    /** 合并有交集的同义词组（配置与内置重复时归一） */
    private List<List<String>> mergeGroups(List<LinkedHashSet<String>> groups) {
        List<LinkedHashSet<String>> merged = new ArrayList<>();
        for (LinkedHashSet<String> g : groups) {
            LinkedHashSet<String> target = null;
            for (LinkedHashSet<String> existing : merged) {
                for (String t : g) {
                    if (existing.contains(t)) {
                        target = existing;
                        break;
                    }
                }
                if (target != null) {
                    break;
                }
            }
            if (target == null) {
                merged.add(new LinkedHashSet<>(g));
            } else {
                target.addAll(g);
            }
        }
        List<List<String>> out = new ArrayList<>(merged.size());
        for (LinkedHashSet<String> g : merged) {
            out.add(Collections.unmodifiableList(new ArrayList<>(g)));
        }
        return Collections.unmodifiableList(out);
    }
}
