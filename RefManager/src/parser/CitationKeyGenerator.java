package parser;

import model.Author;
import model.BibEntry;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 引用键（citation key）生成器。
 * <p>
 * 规则与 JabRef 的默认策略一致：<b>第一作者姓氏 + 年份 + 标题首个实词</b>，例如
 * {@code @article{knuth1984texbook}}。这样生成的键既可读又基本唯一，
 * 写论文时在正文里敲 {@code \cite{knuth1984texbook}} 一眼能认出是哪篇。
 * <p>
 * <b>为什么要处理重名？</b> 同一作者同一年可能有多篇（如 {@code smith2020learning} 与
 * {@code smith2020towards}），标题首词不同就天然区分开了；但标题首词也相同的概率虽然低，
 * 依然存在。因此提供 {@link #generateUnique}，发现冲突时追加 {@code a}/{@code b}/{@code c}
 * 后缀——这正是 BibTeX 生态里的通行做法。
 * <p>
 * <b>停用词表。</b> 标题首词直接取「第一个词」会得到大量 {@code the}/{@code a}/{@code on}，
 * 所以跳过冠词、介词、连词等虚词，取第一个实词，键的信息量更高。
 */
public final class CitationKeyGenerator {

    /** 生成引用键时跳过的虚词（小写比较） */
    private static final Set<String> STOP_WORDS = new LinkedHashSet<>(List.of(
            "a", "an", "the", "on", "in", "of", "for", "to", "and", "or", "at", "by",
            "with", "from", "into", "about", "as", "is", "are", "be", "using", "towards",
            "toward", "via", "over", "under", "between", "among"));

    private CitationKeyGenerator() {
    }

    /**
     * 生成基础引用键（不查重）。
     * <p>
     * 各部分都为空时依次退化为 {@code anonymous}、{@code nodate}、{@code untitled}，
     * 保证返回值永远非空——数据库里 citation_key 是 NOT NULL 且唯一的。
     */
    public static String generate(BibEntry entry) {
        String authorPart = authorToken(entry);
        String yearPart = entry.getYear() > 0 ? String.valueOf(entry.getYear()) : "nodate";
        String titlePart = titleToken(entry);
        return authorPart + yearPart + titlePart;
    }

    /**
     * 在已有键集合中生成不冲突的引用键。
     *
     * @param entry  目标条目
     * @param taken  已被占用的键（大小写不敏感）
     */
    public static String generateUnique(BibEntry entry, Set<String> taken) {
        String base = generate(entry);
        if (taken == null || taken.isEmpty()) {
            return base;
        }
        Set<String> lower = new LinkedHashSet<>();
        for (String s : taken) {
            lower.add(s.toLowerCase());
        }
        if (!lower.contains(base.toLowerCase())) {
            return base;
        }
        for (char suffix = 'a'; suffix <= 'z'; suffix++) {
            String candidate = base + suffix;
            if (!lower.contains(candidate.toLowerCase())) {
                return candidate;
            }
        }
        // 26 个后缀都用完（现实中不可能），退化为加数字，保证函数一定返回。
        int n = 2;
        while (lower.contains((base + n).toLowerCase())) {
            n++;
        }
        return base + n;
    }

    /** 第一作者姓氏，无作者时返回 anonymous */
    private static String authorToken(BibEntry entry) {
        List<Author> authors = entry.getAuthors();
        if (authors.isEmpty()) {
            return "anonymous";
        }
        String last = authors.get(0).normalizedLastName();
        if (last == null || last.isEmpty()) {
            return "anonymous";
        }
        return lowerFirst(last);
    }

    /** 标题首个实词，无标题或全是虚词时返回空串 */
    private static String titleToken(BibEntry entry) {
        String title = entry.getTitle();
        if (title == null || title.isBlank()) {
            return "";
        }
        String plain = stripBracesAndCommands(title);
        for (String rawWord : plain.split("[^\\p{L}\\p{N}]+")) {
            if (rawWord.isEmpty()) {
                continue;
            }
            String word = rawWord.toLowerCase();
            if (!STOP_WORDS.contains(word)) {
                return word;
            }
        }
        return "";
    }

    /**
     * 去掉标题里的花括号保护符与 LaTeX 命令，只留下纯文本。
     * <p>
     * BibTeX 标题常写成 {@code {B}ayesian inference} 或 {@code \emph{Deep} learning}，
     * 若不去掉这些标记，引用键里会混进反斜杠与花括号等非法字符。
     */
    public static String stripBracesAndCommands(String text) {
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
                // 跳过 \" 这类转义，或 \emph 这类命令名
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
        return sb.toString();
    }

    private static String lowerFirst(String s) {
        if (s.isEmpty()) {
            return s;
        }
        return Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }
}
