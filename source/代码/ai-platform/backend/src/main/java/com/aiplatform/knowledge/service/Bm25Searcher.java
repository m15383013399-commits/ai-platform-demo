package com.aiplatform.knowledge.service;

import com.aiplatform.common.BizException;
import com.aiplatform.knowledge.dto.SearchHitVO;
import com.aiplatform.knowledge.entity.KbChunk;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * 应用层 BM25 关键词检索（M1 默认检索方式，不依赖外部模型）。
 * 分词策略：中文按二元组（bigram，另给文档侧补单字）+ 英文/数字按词，小写；无需词典。
 * 停用词过滤与同义词查询扩展见 Bm25Lexicon（可配置）。
 */
@Service
@RequiredArgsConstructor
public class Bm25Searcher {

    private static final double K1 = 1.5;
    private static final double B = 0.75;
    private static final int SECTION_WEIGHT = 2;

    private final Bm25Lexicon lexicon;

    public List<SearchHitVO> search(List<KbChunk> chunks, Map<Long, String> docNames, String query, int topK) {
        if (query == null || query.isBlank()) {
            throw new BizException("请输入检索关键词");
        }
        // 查询词项：原始分词去停用词 + 同义词组扩展（按组内术语分词后再去停用词，去重）
        LinkedHashSet<String> qSet = new LinkedHashSet<>(lexicon.filter(tokenize(query, false)));
        for (String term : lexicon.expandedTerms(query)) {
            qSet.addAll(lexicon.filter(tokenize(term, false)));
        }
        List<String> qTokens = new ArrayList<>(qSet);
        if (qTokens.isEmpty()) {
            throw new BizException("检索词为空或无可匹配内容");
        }
        int limit = topK <= 0 ? 5 : Math.min(topK, 20);
        int n = chunks.size();
        if (n == 0) {
            return List.of();
        }

        List<Map<String, Integer>> tfs = new ArrayList<>(n);
        int[] lens = new int[n];
        double totalLen = 0;
        Map<String, Integer> df = new HashMap<>();
        for (int i = 0; i < n; i++) {
            KbChunk c = chunks.get(i);
            List<String> contentTokens = lexicon.filter(tokenize(c.getContent(), true));
            List<String> sectionTokens = lexicon.filter(tokenize(c.getSection() == null ? "" : c.getSection(), false));
            Map<String, Integer> tf = new HashMap<>();
            for (String t : contentTokens) {
                tf.merge(t, 1, Integer::sum);
            }
            for (String t : sectionTokens) {
                tf.merge(t, SECTION_WEIGHT, Integer::sum);
            }
            tfs.add(tf);
            int len = contentTokens.size() + sectionTokens.size() * SECTION_WEIGHT;
            lens[i] = Math.max(len, 1);
            totalLen += lens[i];
            for (String t : tf.keySet()) {
                df.merge(t, 1, Integer::sum);
            }
        }
        double avgdl = totalLen / n;

        double[] scores = new double[n];
        for (int i = 0; i < n; i++) {
            Map<String, Integer> tf = tfs.get(i);
            double s = 0;
            for (String t : qTokens) {
                int f = tf.getOrDefault(t, 0);
                if (f == 0) {
                    continue;
                }
                int d = df.getOrDefault(t, 0);
                double idf = Math.log(1 + (n - d + 0.5) / (d + 0.5));
                s += idf * (f * (K1 + 1)) / (f + K1 * (1 - B + B * lens[i] / avgdl));
            }
            scores[i] = s;
        }

        List<Integer> idx = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            if (scores[i] > 0) {
                idx.add(i);
            }
        }
        idx.sort((a, b) -> Double.compare(scores[b], scores[a]));

        List<SearchHitVO> hits = new ArrayList<>();
        for (int i = 0; i < Math.min(limit, idx.size()); i++) {
            int k = idx.get(i);
            KbChunk c = chunks.get(k);
            SearchHitVO h = new SearchHitVO();
            h.setChunkId(c.getId());
            h.setDocId(c.getDocId());
            h.setDocName(docNames.getOrDefault(c.getDocId(), "未知文档"));
            h.setSeq(c.getSeq());
            h.setSection(c.getSection());
            h.setChunkType(c.getChunkType());
            h.setContent(c.getContent());
            h.setScore(Math.round(scores[k] * 10000.0) / 10000.0);
            hits.add(h);
        }
        return hits;
    }

    /**
     * @param withUnigram 文档侧为 true：短串补单字，支持单字查询命中；查询侧 false 只用语义词/bigram 降噪
     */
    static List<String> tokenize(String text, boolean withUnigram) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        List<String> tokens = new ArrayList<>();
        StringBuilder word = new StringBuilder();
        StringBuilder cjk = new StringBuilder();
        for (int i = 0; i <= text.length(); i++) {
            char ch = i < text.length() ? text.charAt(i) : ' ';
            if (isCjk(ch)) {
                flushWord(tokens, word);
                cjk.append(ch);
            } else if (isWordChar(ch)) {
                flushCjk(tokens, cjk, withUnigram);
                word.append(Character.toLowerCase(ch));
            } else {
                flushWord(tokens, word);
                flushCjk(tokens, cjk, withUnigram);
            }
        }
        flushWord(tokens, word);
        flushCjk(tokens, cjk, withUnigram);
        return tokens;
    }

    private static void flushWord(List<String> tokens, StringBuilder word) {
        if (word.length() > 0) {
            tokens.add(word.toString());
            word.setLength(0);
        }
    }

    private static void flushCjk(List<String> tokens, StringBuilder cjk, boolean withUnigram) {
        if (cjk.length() == 0) {
            return;
        }
        String s = cjk.toString();
        if (s.length() == 1) {
            tokens.add(s);
        } else {
            for (int i = 0; i + 1 < s.length(); i++) {
                tokens.add(s.substring(i, i + 2));
            }
            if (withUnigram) {
                for (int i = 0; i < s.length(); i++) {
                    tokens.add(String.valueOf(s.charAt(i)));
                }
            }
        }
        cjk.setLength(0);
    }

    private static boolean isCjk(char c) {
        return Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN;
    }

    private static boolean isWordChar(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_' || c == '-';
    }
}
