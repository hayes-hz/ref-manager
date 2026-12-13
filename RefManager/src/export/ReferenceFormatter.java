package export;

import model.Author;
import model.BibEntry;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 参考列表格式化器：把条目渲染成 {@link Style} 指定的引用样式。
 * <p>
 * <b>为什么要把「格式化」独立成一个类？</b>
 * 引用样式的差异全在「标点、顺序、大小写、缩写规则」这些排版细节上，属于典型的
 * 「同一份数据、多种视图」问题。若把这些规则散落在界面按钮的监听器里，
 * 加一种新样式（比如 MLA）就得改界面代码。抽成枚举 + 策略后，
 * 新增样式只是加一个 switch 分支，界面完全不用动。
 * <p>
 * <b>纯函数、无副作用。</b> 不依赖数据库、不依赖 Swing，因此 SelfTest 可以直接断言
 * 输出字符串，是课程设计中「可测试性」最容易做好的地方。
 * <p>
 * <b>三种样式的差异总结：</b>
 * <table border="1">
 *   <caption>样式对比</caption>
 *   <tr><th>样式</th><th>作者写法</th><th>年份位置</th><th>文献类型标志</th></tr>
 *   <tr><td>GB/T 7714</td><td>姓 名首字母，全大写姓</td><td>刊名之后</td><td>有（[J]/[M]/[C]）</td></tr>
 *   <tr><td>APA</td><td>Last, F. M.</td><td>作者之后括号内</td><td>无</td></tr>
 *   <tr><td>IEEE</td><td>F. M. Last</td><td>最后</td><td>无</td></tr>
 * </table>
 */
public final class ReferenceFormatter {

    /** 参考文献样式 */
    public enum Style {
        /** 中国国家标准，本科毕业论文默认 */
        GB_T_7714("GB/T 7714", "国标"),
        /** 美国心理学会，社科常用 */
        APA("APA", "APA"),
        /** 电气电子工程师学会，工科常用 */
        IEEE("IEEE", "IEEE");

        private final String label;
        private final String shortName;

        Style(String label, String shortName) {
            this.label = label;
            this.shortName = shortName;
        }

        public String getLabel() {
            return label;
        }

        public String getShortName() {
            return shortName;
        }

        /** 下拉框里显示的文本 */
        @Override
        public String toString() {
            return label;
        }

        /** 容错解析：界面传来乱值时退回国标 */
        public static Style fromLabel(String text) {
            if (text == null) {
                return GB_T_7714;
            }
            for (Style s : values()) {
                if (s.label.equalsIgnoreCase(text) || s.name().equalsIgnoreCase(text)
                        || s.shortName.equalsIgnoreCase(text)) {
                    return s;
                }
            }
            return GB_T_7714;
        }
    }

    private ReferenceFormatter() {
    }

    /**
     * 生成整份参考列表。
     * <p>
     * 列表内按「第一作者姓氏 → 年份 → 标题」排序，这是三种样式通行的顺序；
     * 序号从 1 开始统一编号，方便直接贴进论文。
     */
    public static String formatList(List<BibEntry> entries, Style style) {
        List<BibEntry> sorted = new ArrayList<>(entries);
        sorted.sort((a, b) -> {
            String la = a.getAuthors().isEmpty() ? "" : a.getAuthors().get(0).normalizedLastName();
            String lb = b.getAuthors().isEmpty() ? "" : b.getAuthors().get(0).normalizedLastName();
            int c = la.compareToIgnoreCase(lb);
            if (c != 0) {
                return c;
            }
            c = Integer.compare(a.getYear(), b.getYear());
            if (c != 0) {
                return c;
            }
            return a.getTitle().compareToIgnoreCase(b.getTitle());
        });
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < sorted.size(); i++) {
            sb.append(format(sorted.get(i), style, i + 1)).append('\n');
        }
        return sb.toString();
    }

    /** 格式化单条；{@code index} 为编号（从 1 开始） */
    public static String format(BibEntry entry, Style style, int index) {
        if (entry == null) {
            return "";
        }
        return switch (style) {
            case APA -> formatApa(entry);
            case IEEE -> formatIeee(entry, index);
            default -> formatGb(entry, index);
        };
    }

    // ------------------------------------------------------------------ GB/T 7714

    /**
     * GB/T 7714-2015 顺序编码制。
     * <p>
     * 期刊论文模板：
     * {@code [1] 主要责任者. 题名[J]. 刊名, 年, 卷(期): 起止页码.}
     * 专著：{@code [2] 主要责任者. 书名[M]. 出版地: 出版者, 出版年.}
     * 会议论文：{@code [3] 作者. 题名[C]//会议名. 出版地: 出版者, 年: 页码.}
     */
    public static String formatGb(BibEntry entry, int index) {
        StringBuilder sb = new StringBuilder("[").append(index).append("] ");
        sb.append(gbAuthors(entry)).append(". ");
        sb.append(clean(entry.getTitle()));

        String type = entry.getEntryType().toLowerCase(Locale.ROOT);
        String publisher = entry.getField("publisher");
        if (type.equals("article")) {
            sb.append("[J]. ").append(clean(entry.getJournal()));
            appendGbYearVolume(sb, entry);
        } else if (type.equals("inproceedings") || type.equals("conference")) {
            // 会议论文按 GB/T 7714「析出文献」写法：题名[C]//论文集名
            String container = entry.getField("booktitle");
            if (container.isBlank()) {
                container = entry.getJournal();
            }
            sb.append("[C]//").append(clean(container));
            if (!publisher.isBlank()) {
                sb.append(". ").append(clean(publisher));
            }
            appendGbYearVolume(sb, entry);
        } else if (type.equals("incollection")) {
            String container = entry.getField("booktitle");
            sb.append("[M]//").append(clean(container));
            if (!publisher.isBlank()) {
                sb.append(". ").append(clean(publisher));
            }
            appendGbYearVolume(sb, entry);
        } else if (type.equals("phdthesis") || type.equals("mastersthesis")
                || type.equals("thesis")) {
            sb.append("[D]. ").append(clean(entry.getField("school")));
            String address = entry.getField("address");
            if (!address.isBlank()) {
                sb.append(", ").append(clean(address));
            }
            if (entry.getYear() > 0) {
                sb.append(", ").append(entry.getYear());
            }
        } else if (type.equals("book") || type.equals("inbook")) {
            String address = entry.getField("address");
            sb.append("[M]. ");
            if (!address.isBlank()) {
                sb.append(clean(address));
            }
            if (!publisher.isBlank()) {
                sb.append(address.isBlank() ? "" : ": ").append(clean(publisher));
            }
            if (entry.getYear() > 0) {
                sb.append(address.isBlank() && publisher.isBlank() ? "" : ", ")
                        .append(entry.getYear());
            }
        } else if (type.equals("techreport") || type.equals("report")) {
            sb.append("[R]. ").append(clean(entry.getField("institution")));
            if (entry.getYear() > 0) {
                sb.append(", ").append(entry.getYear());
            }
        } else {
            sb.append(typeFlag(type));
            if (entry.getYear() > 0) {
                sb.append(". ").append(entry.getYear());
            }
        }
        appendDoi(sb, entry);
        String result = sb.toString();
        if (!result.endsWith(".")) {
            result = result + ".";
        }
        return result.replace("..", ".").replace(" .", ".")
                .replaceAll("\\s{2,}", " ").trim();
    }

    private static void appendGbYearVolume(StringBuilder sb, BibEntry entry) {
        if (entry.getYear() > 0) {
            sb.append(", ").append(entry.getYear());
        }
        String volume = entry.getField("volume");
        String number = entry.getField("number");
        if (!volume.isBlank()) {
            sb.append(", ").append(volume);
            if (!number.isBlank()) {
                sb.append('(').append(number).append(')');
            }
        } else if (!number.isBlank()) {
            sb.append(", (").append(number).append(')');
        }
        String pages = entry.getField("pages");
        if (!pages.isBlank()) {
            sb.append(": ").append(pages.replace("--", "-"));
        }
    }

    /** GB/T 7714 的作者：姓全大写在前，名首字母在后；三名以上加「等」 */
    private static String gbAuthors(BibEntry entry) {
        List<Author> authors = entry.getAuthors();
        if (authors.isEmpty()) {
            return "佚名";
        }
        List<String> names = new ArrayList<>();
        int limit = Math.min(authors.size(), 3);
        for (int i = 0; i < limit; i++) {
            Author a = authors.get(i);
            String initials = a.initials();
            String name = a.getLastName().toUpperCase(Locale.ROOT);
            if (!initials.isEmpty()) {
                name = name + " " + initials;
            }
            names.add(name);
        }
        String joined = String.join(", ", names);
        if (authors.size() > 3) {
            joined = joined + ", 等";
        }
        return joined;
    }

    /** 文献类型标志，GB/T 7714 特有 */
    public static String typeFlag(String entryType) {
        String type = entryType == null ? "" : entryType.toLowerCase(Locale.ROOT);
        return switch (type) {
            case "article" -> "[J]";
            case "book", "inbook" -> "[M]";
            case "inproceedings", "conference" -> "[C]";
            case "phdthesis", "mastersthesis", "thesis" -> "[D]";
            case "techreport", "report" -> "[R]";
            case "incollection" -> "[G]";
            case "manual" -> "[K]";
            case "online", "electronic", "misc" -> "[EB/OL]";
            default -> "[Z]";
        };
    }

    // ------------------------------------------------------------------ APA

    /**
     * APA 第 7 版期刊论文模板：
     * {@code Author, A. A., & Author, B. B. (Year). Title. Journal, Volume(Issue), Pages. https://doi.org/xxx}
     */
    public static String formatApa(BibEntry entry) {
        StringBuilder sb = new StringBuilder();
        sb.append(apaAuthors(entry));
        sb.append(" (").append(entry.getYear() > 0 ? entry.getYear() : "n.d.").append("). ");
        sb.append(sentenceCase(entry.getTitle())).append(". ");
        String journal = entry.getJournal();
        if (!journal.isBlank()) {
            sb.append(italicPlaceholder(clean(journal)));
            String volume = entry.getField("volume");
            String number = entry.getField("number");
            String pages = entry.getField("pages");
            if (!volume.isBlank()) {
                sb.append(", ").append(volume);
                if (!number.isBlank()) {
                    sb.append('(').append(number).append(')');
                }
            }
            if (!pages.isBlank()) {
                sb.append(", ").append(pages.replace("--", "–"));
            }
            sb.append(". ");
        }
        String publisher = entry.getField("publisher");
        if (journal.isBlank() && !publisher.isBlank()) {
            sb.append(clean(publisher)).append(". ");
        }
        appendDoi(sb, entry);
        return sb.toString().trim().replace("  ", " ");
    }

    /** APA 作者：Last, F. M.；两人用 & 连接；三名以上最多列 20 名，这里精简为「前 6 + et al.」 */
    private static String apaAuthors(BibEntry entry) {
        List<Author> authors = entry.getAuthors();
        if (authors.isEmpty()) {
            return "Anonymous";
        }
        List<String> names = new ArrayList<>();
        int limit = Math.min(authors.size(), 6);
        for (int i = 0; i < limit; i++) {
            Author a = authors.get(i);
            String initials = a.abbreviatedFirstName();
            String name = a.getLastName();
            if (!initials.isEmpty()) {
                name = name + ", " + initials;
            }
            names.add(name);
        }
        String joined;
        if (names.size() == 1) {
            joined = names.get(0);
        } else {
            joined = String.join(", ", names.subList(0, names.size() - 1))
                    + ", & " + names.get(names.size() - 1);
        }
        if (authors.size() > 6) {
            joined = joined + " et al.";
        }
        return joined;
    }

    // ------------------------------------------------------------------ IEEE

    /**
     * IEEE 模板：
     * {@code [1] A. B. Author and C. D. Author, "Title," Journal, vol. 1, no. 2, pp. 3-4, Year.}
     */
    public static String formatIeee(BibEntry entry, int index) {
        StringBuilder sb = new StringBuilder("[").append(index).append("] ");
        sb.append(ieeeAuthors(entry)).append(", ");
        sb.append('"').append(clean(entry.getTitle())).append(",\" ");
        String type = entry.getEntryType().toLowerCase(Locale.ROOT);
        String journal = entry.getJournal();
        if (type.equals("inproceedings") || type.equals("conference")) {
            String booktitle = entry.getField("booktitle");
            if (booktitle.isBlank()) {
                booktitle = journal;
            }
            if (!booktitle.isBlank()) {
                sb.append("in ").append(clean(booktitle)).append(", ");
            }
        } else if (!journal.isBlank()) {
            sb.append(clean(journal)).append(", ");
        }
        String volume = entry.getField("volume");
        if (!volume.isBlank()) {
            sb.append("vol. ").append(volume).append(", ");
        }
        String number = entry.getField("number");
        if (!number.isBlank()) {
            sb.append("no. ").append(number).append(", ");
        }
        String pages = entry.getField("pages");
        if (!pages.isBlank()) {
            sb.append("pp. ").append(pages.replace("--", "-")).append(", ");
        }
        String publisher = entry.getField("publisher");
        if (journal.isBlank() && !publisher.isBlank()) {
            sb.append(clean(publisher)).append(", ");
        }
        if (entry.getYear() > 0) {
            sb.append(entry.getYear());
        }
        String result = sb.toString().trim();
        if (result.endsWith(",")) {
            result = result.substring(0, result.length() - 1);
        }
        result = result + ".";
        if (!entry.getDoi().isBlank()) {
            result = result + " doi: " + entry.getDoi() + ".";
        }
        return result;
    }

    /** IEEE 作者：F. M. Last，两名用 and，三名以上逗号分隔、最后一名前加 and */
    private static String ieeeAuthors(BibEntry entry) {
        List<Author> authors = entry.getAuthors();
        if (authors.isEmpty()) {
            return "Anon.";
        }
        List<String> names = new ArrayList<>();
        for (Author a : authors) {
            String initials = a.abbreviatedFirstName();
            String name = a.getLastName();
            names.add(initials.isEmpty() ? name : initials + " " + name);
        }
        if (names.size() == 1) {
            return names.get(0);
        }
        return String.join(", ", names.subList(0, names.size() - 1))
                + " and " + names.get(names.size() - 1);
    }

    // ------------------------------------------------------------------ 工具

    private static void appendDoi(StringBuilder sb, BibEntry entry) {
        String doi = entry.getDoi();
        if (!doi.isBlank()) {
            String text = sb.toString().trim();
            if (!text.endsWith(".")) {
                sb.append(". ");
            } else {
                sb.append(' ');
            }
            sb.append("https://doi.org/").append(doi);
            sb.append('.');
        }
    }

    /** APA 里期刊名用斜体；纯文本输出无法体现斜体，这里原样返回以便将来替换为富文本 */
    private static String italicPlaceholder(String text) {
        return text;
    }

    /** APA 标题句首大写：只把首字母大写，其余保持原样 */
    static String sentenceCase(String title) {
        String cleaned = clean(title);
        if (cleaned.isEmpty()) {
            return cleaned;
        }
        return Character.toUpperCase(cleaned.charAt(0)) + cleaned.substring(1);
    }

    /**
     * 去掉 LaTeX 的花括号保护符，让输出是「人话」。
     * <p>
     * 例如 {@code {B}ayesian {N}etwork} 应输出 {@code Bayesian Network}；
     * 若不处理，参考文献里就会出现刺眼的花括号。
     */
    public static String clean(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '{' || c == '}') {
                continue;
            }
            if (c == '\\') {
                int j = i + 1;
                if (j < text.length() && !Character.isLetter(text.charAt(j))) {
                    sb.append(text.charAt(j));
                    i = j;
                    continue;
                }
                while (j < text.length() && Character.isLetter(text.charAt(j))) {
                    j++;
                }
                i = j - 1;
                continue;
            }
            sb.append(c);
        }
        return sb.toString().replace("~", " ").trim().replaceAll("\\s{2,}", " ");
    }
}
