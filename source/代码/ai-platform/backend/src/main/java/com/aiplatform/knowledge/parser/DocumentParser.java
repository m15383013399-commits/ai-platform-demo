package com.aiplatform.knowledge.parser;

import com.aiplatform.common.BizException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.*;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 文档解析：docx / pdf / txt / md → 结构化块（HEADING / PARA / TABLE）。
 * 表格统一转 markdown（表头 + 分隔行 + 数据行），供切片整体保留。
 */
@Component
public class DocumentParser {

    private static final Pattern MD_HEADING = Pattern.compile("^(#{1,6})\\s+(.*)$");
    private static final Pattern TABLE_SEP = Pattern.compile("^\\s*\\|?\\s*:?-{2,}.*$");
    private static final Pattern HEADING_STYLE = Pattern.compile("(?i)^(?:heading|标题)\\s*(\\d)");
    private static final Pattern PLAIN_HEADING = Pattern.compile(
            "^(第[一二三四五六七八九十百零〇\\d]+[章节条篇部分]|[一二三四五六七八九十]+、|\\d+(\\.\\d+)*[、.\\s]|[（(][一二三四五六七八九十\\d]+[）)]).*");

    public ParsedDocument parse(String filename, byte[] bytes) {
        String ext = extOf(filename);
        List<DocBlock> blocks = switch (ext) {
            case "md" -> parseMarkdown(decodeText(bytes));
            case "txt" -> parsePlain(decodeText(bytes));
            case "docx" -> parseDocx(bytes);
            case "pdf" -> parsePdf(bytes);
            default -> throw new BizException("暂不支持的文件类型：" + (ext.isEmpty() ? "无扩展名" : ext)
                    + "（支持 docx / pdf / txt / md）");
        };
        blocks.removeIf(b -> b.getText() == null || b.getText().isBlank());
        String raw = rawText(blocks);
        if (blocks.isEmpty() || raw.isBlank()) {
            throw new BizException("文档解析结果为空（可能是扫描件或内容为空）");
        }
        return new ParsedDocument(blocks, raw);
    }

    private static String rawText(List<DocBlock> blocks) {
        StringBuilder sb = new StringBuilder();
        for (DocBlock b : blocks) {
            if (sb.length() > 0) {
                sb.append("\n\n");
            }
            sb.append(b.getText());
        }
        return sb.toString();
    }

    static String extOf(String filename) {
        if (filename == null) {
            return "";
        }
        int i = filename.lastIndexOf('.');
        return i < 0 ? "" : filename.substring(i + 1).toLowerCase(Locale.ROOT);
    }

    private static String decodeText(byte[] bytes) {
        String s = new String(bytes, StandardCharsets.UTF_8);
        if (s.startsWith("\uFEFF")) {
            s = s.substring(1);
        }
        return s.replace("\r\n", "\n").replace('\r', '\n');
    }

    // ---------------- Markdown ----------------

    List<DocBlock> parseMarkdown(String md) {
        List<DocBlock> blocks = new ArrayList<>();
        List<String> para = new ArrayList<>();
        String[] lines = md.split("\n", -1);
        int i = 0;
        while (i < lines.length) {
            String t = lines[i].trim();
            Matcher m = MD_HEADING.matcher(t);
            if (m.matches()) {
                flushPara(blocks, para);
                blocks.add(new DocBlock(DocBlock.HEADING, m.group(1).length(), m.group(2).trim()));
                i++;
                continue;
            }
            if (isTableRow(t) && i + 1 < lines.length && TABLE_SEP.matcher(lines[i + 1].trim()).matches()) {
                flushPara(blocks, para);
                List<String> rows = new ArrayList<>();
                while (i < lines.length && isTableRow(lines[i].trim())) {
                    rows.add(lines[i].trim());
                    i++;
                }
                String table = normalizeTable(rows);
                if (!table.isBlank()) {
                    blocks.add(new DocBlock(DocBlock.TABLE, 0, table));
                }
                continue;
            }
            if (t.isEmpty()) {
                flushPara(blocks, para);
            } else {
                para.add(t);
            }
            i++;
        }
        flushPara(blocks, para);
        return blocks;
    }

    private static boolean isTableRow(String t) {
        return t.startsWith("|") && t.lastIndexOf('|') > 0;
    }

    /** 保证表格是合法 markdown（第一行表头 + 第二行分隔行） */
    static String normalizeTable(List<String> rows) {
        if (rows.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        boolean hasSep = rows.size() > 1 && TABLE_SEP.matcher(rows.get(1)).matches();
        sb.append(rows.get(0));
        if (hasSep) {
            sb.append("\n").append(rows.get(1));
            for (int i = 2; i < rows.size(); i++) {
                sb.append("\n").append(rows.get(i));
            }
        } else {
            int cols = Math.max(rows.get(0).split("\\|", -1).length - 2, 1);
            sb.append("\n|").append(" --- |".repeat(cols));
            for (int i = 1; i < rows.size(); i++) {
                sb.append("\n").append(rows.get(i));
            }
        }
        return sb.toString();
    }

    private static void flushPara(List<DocBlock> blocks, List<String> para) {
        if (para.isEmpty()) {
            return;
        }
        String p = String.join("\n", para).trim();
        para.clear();
        if (!p.isEmpty()) {
            blocks.add(new DocBlock(DocBlock.PARA, 0, p));
        }
    }

    // ---------------- 纯文本（txt / pdf） ----------------

    List<DocBlock> parsePlain(String txt) {
        List<DocBlock> blocks = new ArrayList<>();
        StringBuilder para = new StringBuilder();
        for (String raw : txt.split("\n")) {
            String t = raw.trim();
            if (t.isEmpty()) {
                flushPlainPara(blocks, para);
                continue;
            }
            if (looksLikeHeading(t)) {
                flushPlainPara(blocks, para);
                blocks.add(new DocBlock(DocBlock.HEADING, headingLevelOf(t), t));
            } else {
                if (para.length() > 0) {
                    para.append("\n");
                }
                para.append(t);
            }
        }
        flushPlainPara(blocks, para);
        return blocks;
    }

    private static void flushPlainPara(List<DocBlock> blocks, StringBuilder para) {
        if (para.length() == 0) {
            return;
        }
        String p = para.toString().trim();
        para.setLength(0);
        if (!p.isEmpty()) {
            blocks.add(new DocBlock(DocBlock.PARA, 0, p));
        }
    }

    private static boolean looksLikeHeading(String t) {
        if (t.length() > 40) {
            return false;
        }
        if (t.matches("^第[一二三四五六七八九十百零〇\\d]+[章节条篇部分].*") && t.length() <= 30) {
            return true;
        }
        if (PLAIN_HEADING.matcher(t).matches() && t.length() <= 30
                && !t.endsWith("。") && !t.endsWith("；") && !t.endsWith("，") && !t.endsWith("：")) {
            return true;
        }
        // 很短的短语且不带句读，按标题处理
        return t.length() <= 16 && !t.contains("。") && !t.contains("，") && !t.contains("；") && !t.contains("、");
    }

    private static int headingLevelOf(String t) {
        if (t.startsWith("第") && t.contains("章")) {
            return 1;
        }
        if (t.matches("^\\d+\\.\\d+.*")) {
            return 2;
        }
        return 1;
    }

    // ---------------- DOCX ----------------

    List<DocBlock> parseDocx(byte[] bytes) {
        List<DocBlock> blocks = new ArrayList<>();
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            for (IBodyElement el : doc.getBodyElements()) {
                if (el instanceof XWPFParagraph p) {
                    String t = p.getText();
                    if (t == null || t.trim().isEmpty()) {
                        continue;
                    }
                    int level = headingLevel(doc, p);
                    if (level > 0) {
                        blocks.add(new DocBlock(DocBlock.HEADING, Math.min(level, 6), t.trim()));
                    } else {
                        blocks.add(new DocBlock(DocBlock.PARA, 0, t.trim()));
                    }
                } else if (el instanceof XWPFTable table) {
                    String md = tableToMarkdown(table);
                    if (!md.isBlank()) {
                        blocks.add(new DocBlock(DocBlock.TABLE, 0, md));
                    }
                }
            }
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException("DOCX 解析失败：" + msgOf(e));
        }
        return blocks;
    }

    private int headingLevel(XWPFDocument doc, XWPFParagraph p) {
        try {
            String styleId = p.getStyleID();
            String styleName = null;
            if (styleId != null && doc.getStyles() != null) {
                XWPFStyle style = doc.getStyles().getStyle(styleId);
                if (style != null) {
                    styleName = style.getName();
                }
            }
            if (styleName != null) {
                String n = styleName.trim();
                Matcher m = HEADING_STYLE.matcher(n);
                if (m.matches()) {
                    return Integer.parseInt(m.group(1));
                }
                if ("Title".equalsIgnoreCase(n)) {
                    return 1;
                }
            }
            if (p.getCTP() != null && p.getCTP().getPPr() != null && p.getCTP().getPPr().getOutlineLvl() != null) {
                int lvl = p.getCTP().getPPr().getOutlineLvl().getVal().intValue();
                if (lvl >= 0 && lvl <= 5) {
                    return lvl + 1;
                }
            }
        } catch (Exception ignored) {
            // 样式读取失败就当正文
        }
        return 0;
    }

    private String tableToMarkdown(XWPFTable table) {
        List<XWPFTableRow> rows = table.getRows();
        if (rows == null || rows.isEmpty()) {
            return "";
        }
        List<List<String>> grid = new ArrayList<>();
        int cols = 0;
        for (XWPFTableRow r : rows) {
            List<String> row = new ArrayList<>();
            for (XWPFTableCell c : r.getTableCells()) {
                String v = c.getText();
                v = v == null ? "" : v.replace("\r", "").replace("\n", " ").replace("|", "\\|").trim();
                row.add(v);
            }
            grid.add(row);
            cols = Math.max(cols, row.size());
        }
        if (cols == 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int ri = 0; ri < grid.size(); ri++) {
            List<String> row = new ArrayList<>(grid.get(ri));
            while (row.size() < cols) {
                row.add("");
            }
            sb.append("| ").append(String.join(" | ", row)).append(" |");
            if (ri == 0) {
                sb.append("\n|");
                for (int c = 0; c < cols; c++) {
                    sb.append(" --- |");
                }
            }
            sb.append("\n");
        }
        return sb.toString().trim();
    }

    // ---------------- PDF ----------------

    List<DocBlock> parsePdf(byte[] bytes) {
        try (PDDocument pdf = Loader.loadPDF(bytes)) {
            if (pdf.isEncrypted()) {
                throw new BizException("PDF 已加密，无法解析");
            }
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            String text = stripper.getText(pdf);
            if (text == null || text.isBlank()) {
                throw new BizException("PDF 未提取到文本（可能是扫描件，需要 OCR）");
            }
            return parsePlain(text.replace("\r\n", "\n").replace('\r', '\n'));
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException("PDF 解析失败：" + msgOf(e));
        }
    }

    private static String msgOf(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }
}
