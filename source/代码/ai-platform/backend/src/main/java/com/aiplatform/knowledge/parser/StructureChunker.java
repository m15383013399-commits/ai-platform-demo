package com.aiplatform.knowledge.parser;

import com.aiplatform.knowledge.dto.ChunkDraft;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * 结构感知切片（不是按固定长度硬切）：
 * 1. 标题只作为章节路径（section）记录，不切出单独的碎片；
 * 2. 段落累积到上限前，优先在段落/句子边界切开；
 * 3. 表格整体成块，超长表格按行拆但每片都重复表头；
 * 4. 相邻正文块尽量合并，避免大量一两句话的碎块。
 */
@Component
public class StructureChunker {

    public static final int MAX_CHUNK_CHARS = 500;
    public static final int MAX_TABLE_CHARS = 1200;

    private record Heading(int level, String text) {
    }

    public List<ChunkDraft> split(List<DocBlock> blocks) {
        List<ChunkDraft> out = new ArrayList<>();
        Deque<Heading> path = new ArrayDeque<>();
        List<String> buf = new ArrayList<>();
        int bufLen = 0;

        for (DocBlock b : blocks) {
            switch (b.getKind()) {
                case DocBlock.HEADING -> {
                    flushText(out, path, buf);
                    bufLen = 0;
                    int level = Math.max(1, Math.min(6, b.getLevel()));
                    while (!path.isEmpty() && path.peekLast().level >= level) {
                        path.removeLast();
                    }
                    path.addLast(new Heading(level, b.getText().trim()));
                }
                case DocBlock.TABLE -> {
                    flushText(out, path, buf);
                    bufLen = 0;
                    addTable(out, path, b.getText());
                }
                default -> {
                    String t = b.getText().trim();
                    if (t.isEmpty()) {
                        continue;
                    }
                    for (String piece : splitLongText(t, MAX_CHUNK_CHARS)) {
                        if (bufLen + piece.length() + 1 > MAX_CHUNK_CHARS && !buf.isEmpty()) {
                            flushText(out, path, buf);
                            bufLen = 0;
                        }
                        buf.add(piece);
                        bufLen += piece.length() + 1;
                    }
                }
            }
        }
        flushText(out, path, buf);
        return out;
    }

    private void flushText(List<ChunkDraft> out, Deque<Heading> path, List<String> buf) {
        if (buf.isEmpty()) {
            return;
        }
        String content = String.join("\n", buf).trim();
        buf.clear();
        if (!content.isEmpty()) {
            out.add(new ChunkDraft(section(path), "TEXT", content));
        }
    }

    private void addTable(List<ChunkDraft> out, Deque<Heading> path, String md) {
        String sec = section(path);
        if (md.length() <= MAX_TABLE_CHARS) {
            out.add(new ChunkDraft(sec, "TABLE", md));
            return;
        }
        String[] lines = md.split("\n");
        if (lines.length <= 2) {
            for (String p : splitLongText(md, MAX_TABLE_CHARS)) {
                out.add(new ChunkDraft(sec, "TABLE", p));
            }
            return;
        }
        String header = lines[0] + "\n" + lines[1];
        StringBuilder cur = new StringBuilder(header);
        for (int i = 2; i < lines.length; i++) {
            if (cur.length() + lines[i].length() + 1 > MAX_TABLE_CHARS) {
                out.add(new ChunkDraft(sec, "TABLE", cur.toString()));
                cur = new StringBuilder(header);
            }
            cur.append("\n").append(lines[i]);
        }
        if (cur.length() > header.length()) {
            out.add(new ChunkDraft(sec, "TABLE", cur.toString()));
        }
    }

    private String section(Deque<Heading> path) {
        if (path.isEmpty()) {
            return "";
        }
        String s = String.join(" > ", path.stream().map(Heading::text).toList());
        return s.length() > 500 ? s.substring(0, 500) : s;
    }

    /** 超长文本按句末标点/换行切开，每片不超过 max */
    static List<String> splitLongText(String text, int max) {
        List<String> res = new ArrayList<>();
        int start = 0;
        while (start < text.length()) {
            int end = Math.min(text.length(), start + max);
            if (end < text.length()) {
                int cut = -1;
                for (int i = end; i > start + Math.max(1, max / 3); i--) {
                    char c = text.charAt(i - 1);
                    if (c == '。' || c == '！' || c == '？' || c == '；' || c == '\n'
                            || c == '.' || c == ';' || c == '!' || c == '?') {
                        cut = i;
                        break;
                    }
                }
                if (cut > start) {
                    end = cut;
                }
            }
            String piece = text.substring(start, end).trim();
            if (!piece.isEmpty()) {
                res.add(piece);
            }
            start = end;
        }
        return res;
    }
}
