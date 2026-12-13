package export;

import model.BibEntry;
import parser.BibTeXWriter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 导出服务：BibTeX / RIS / CSV 三种格式（第 10 章「输入输出流」的落点）。
 * <p>
 * <b>为什么导出的编码固定 UTF-8 并写 BOM（仅 CSV）？</b>
 * 因为中文文献导出成 CSV 后大多要用 Excel 打开，而 Excel 在中文 Windows 上默认按 GBK
 * 解释无 BOM 的文件，标题里的中文会变成乱码。加上 UTF-8 BOM（{@code EF BB BF}）后
 * Excel 才会正确识别。BibTeX 与 RIS 面向的是 Zotero / JabRef / EndNote 这类专业工具，
 * 它们都按 UTF-8 读，不需要 BOM，加了反而可能被当成内容。
 * <p>
 * <b>RIS 是什么？</b> 一种被 EndNote、NoteExpress 广泛支持的标签行格式，
 * 每行形如 {@code TY  - JOUR}，字段用两个空格加连字符分隔。
 */
public final class ExportService {

    private ExportService() {
    }

    /** 支持的导出格式 */
    public enum Format {
        BIBTEX("BibTeX (.bib)", ".bib"),
        RIS("RIS (.ris)", ".ris"),
        CSV("CSV (.csv)", ".csv"),
        TEXT("参考列表 (.txt)", ".txt");

        private final String label;
        private final String extension;

        Format(String label, String extension) {
            this.label = label;
            this.extension = extension;
        }

        public String getLabel() {
            return label;
        }

        public String getExtension() {
            return extension;
        }

        @Override
        public String toString() {
            return label;
        }

        public static Format fromLabel(String label) {
            if (label == null) {
                return BIBTEX;
            }
            for (Format f : values()) {
                if (f.label.equalsIgnoreCase(label) || f.name().equalsIgnoreCase(label)) {
                    return f;
                }
            }
            return BIBTEX;
        }
    }

    /** 把条目渲染成指定格式的文本（不落盘，便于界面预览） */
    public static String render(List<BibEntry> entries, Format format, ReferenceFormatter.Style style) {
        return switch (format) {
            case RIS -> toRis(entries);
            case CSV -> toCsv(entries);
            case TEXT -> ReferenceFormatter.formatList(entries, style);
            default -> BibTeXWriter.write(entries);
        };
    }

    /** 渲染并写入文件；返回写入的字节数，失败抛 IOException 由界面提示 */
    public static long exportToFile(List<BibEntry> entries, Format format,
                                    ReferenceFormatter.Style style, Path target) throws IOException {
        byte[] bytes;
        if (format == Format.CSV) {
            byte[] bom = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
            byte[] body = render(entries, format, style).getBytes(StandardCharsets.UTF_8);
            bytes = new byte[bom.length + body.length];
            System.arraycopy(bom, 0, bytes, 0, bom.length);
            System.arraycopy(body, 0, bytes, bom.length, body.length);
        } else {
            bytes = render(entries, format, style).getBytes(StandardCharsets.UTF_8);
        }
        Files.write(target, bytes);
        return bytes.length;
    }

    // ------------------------------------------------------------------ RIS

    /**
     * RIS 输出。
     * <p>
     * 条目以 {@code TY} 开头、{@code ER} 结束，这是 RIS 的硬性约定；
     * 少了 ER，EndNote 会把后面所有条目当成同一条的续行。
     */
    public static String toRis(List<BibEntry> entries) {
        StringBuilder sb = new StringBuilder();
        for (BibEntry entry : entries) {
            sb.append("TY  - ").append(risType(entry.getEntryType())).append('\n');
            appendRis(sb, "TI", entry.getTitle());
            for (model.Author author : entry.getAuthors()) {
                appendRis(sb, "AU", author.displayName());
            }
            appendRis(sb, "PY", entry.getYear() > 0 ? String.valueOf(entry.getYear()) : "");
            appendRis(sb, "JO", entry.getJournal());
            appendRis(sb, "T2", entry.getField("booktitle"));
            appendRis(sb, "VL", entry.getField("volume"));
            appendRis(sb, "IS", entry.getField("number"));
            appendRis(sb, "SP", firstPage(entry.getField("pages")));
            appendRis(sb, "EP", lastPage(entry.getField("pages")));
            appendRis(sb, "DO", entry.getDoi());
            appendRis(sb, "UR", entry.getField("url"));
            appendRis(sb, "AB", entry.getAbstractText());
            appendRis(sb, "PB", entry.getField("publisher"));
            appendRis(sb, "KW", String.join(", ", entry.getTags()));
            appendRis(sb, "N1", entry.getNote());
            sb.append("ER  - \n\n");
        }
        return sb.toString();
    }

    private static void appendRis(StringBuilder sb, String tag, String value) {
        if (value != null && !value.isBlank()) {
            sb.append(tag).append("  - ").append(value.replace("\n", " ").trim()).append('\n');
        }
    }

    private static String risType(String entryType) {
        String type = entryType == null ? "" : entryType.toLowerCase(Locale.ROOT);
        return switch (type) {
            case "article" -> "JOUR";
            case "book", "inbook", "incollection" -> "BOOK";
            case "inproceedings", "conference" -> "CONF";
            case "phdthesis", "mastersthesis", "thesis" -> "THES";
            case "techreport", "report" -> "RPRT";
            case "online", "electronic" -> "ELEC";
            default -> "GEN";
        };
    }

    // ------------------------------------------------------------------ CSV

    /** CSV 表头（与 Excel 列一一对应） */
    private static final String[] CSV_HEADERS = {
            "引用键", "类型", "标题", "作者", "年份", "期刊/会议", "卷", "期", "页码",
            "DOI", "URL", "摘要", "标签", "PDF路径", "备注"};

    public static String toCsv(List<BibEntry> entries) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.join(",", CSV_HEADERS)).append("\r\n");
        for (BibEntry entry : entries) {
            String[] row = {
                    entry.getCitationKey(), entry.getEntryType(), entry.getTitle(),
                    entry.getAuthorField(),
                    entry.getYear() > 0 ? String.valueOf(entry.getYear()) : "",
                    entry.getJournal(), entry.getField("volume"), entry.getField("number"),
                    entry.getField("pages"), entry.getDoi(), entry.getField("url"),
                    entry.getAbstractText(), String.join("; ", entry.getTags()),
                    entry.getFilePath(), entry.getNote()};
            for (int i = 0; i < row.length; i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(csvEscape(row[i]));
            }
            sb.append("\r\n");
        }
        return sb.toString();
    }

    /**
     * CSV 字段转义。
     * <p>
     * 含逗号、引号、换行的字段必须整体用双引号包住，内部的引号要写成两个引号——
     * 这是 RFC 4180 的规定。文献摘要是中文长文本、几乎必然含逗号，
     * 漏掉这一步会让 Excel 里的列全部错位。
     */
    static String csvEscape(String value) {
        if (value == null) {
            return "";
        }
        boolean needQuote = value.contains(",") || value.contains("\"")
                || value.contains("\n") || value.contains("\r");
        String escaped = value.replace("\"", "\"\"");
        return needQuote ? "\"" + escaped + "\"" : escaped;
    }

    // ------------------------------------------------------------------ 工具

    private static String firstPage(String pages) {
        if (pages == null || pages.isBlank()) {
            return "";
        }
        String[] parts = pages.split("--|–|-");
        return parts[0].trim();
    }

    private static String lastPage(String pages) {
        if (pages == null || pages.isBlank()) {
            return "";
        }
        String[] parts = pages.split("--|–|-");
        return parts.length > 1 ? parts[parts.length - 1].trim() : "";
    }

    /** 把统计结果导出为 CSV，供课程设计报告直接引用 */
    public static String statsToCsv(Map<String, Integer> counts, String dimension) {
        StringBuilder sb = new StringBuilder();
        sb.append(dimension).append(",数量\r\n");
        counts.forEach((k, v) -> sb.append(csvEscape(k)).append(',').append(v).append("\r\n"));
        return sb.toString();
    }
}
