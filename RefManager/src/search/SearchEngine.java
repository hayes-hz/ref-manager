package search;

import model.BibEntry;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 检索与排序引擎（纯内存，不依赖数据库与界面，因此可以单独跑断言）。
 * <p>
 * <b>为什么在内存里筛而不是拼 SQL？</b> 两个理由：
 * <ol>
 *   <li><b>可用性</b>：本系统允许在「无数据库模式」下运行，此时条目来自内置示例库，
 *       根本没有 SQL 可拼。把检索做成纯函数，两种模式共用同一套逻辑，不会出现
 *       「有库能搜、没库搜不了」的割裂；</li>
 *   <li><b>规模</b>：个人文献库通常在几千条以内，全量遍历一遍是微秒级的事，
 *       比往返数据库还快。真到了十万级再换成 {@link InvertedIndex} 的倒排索引。</li>
 * </ol>
 * <b>多关键字语义：</b> 空格分隔的多个词之间是「与」关系（AND），
 * 即所有词都必须在同一条目的可搜索文本中出现——这符合用户「逐步缩小范围」的直觉。
 */
public class SearchEngine {

    /**
     * 按条件筛选。
     *
     * @param entries  全量条目
     * @param criteria 检索条件
     * @return 命中的条目（已按 criteria 指定的字段排序）
     */
    public List<BibEntry> search(List<BibEntry> entries, SearchCriteria criteria) {
        List<BibEntry> result = new ArrayList<>();
        if (entries == null) {
            return result;
        }
        for (BibEntry entry : entries) {
            if (matches(entry, criteria)) {
                result.add(entry);
            }
        }
        sort(result, criteria);
        return result;
    }

    /** 单条是否命中（公开出来便于单元测试逐条验证） */
    public boolean matches(BibEntry entry, SearchCriteria criteria) {
        if (criteria == null) {
            return true;
        }
        // 1) 类型过滤
        if (!criteria.getTypes().isEmpty()
                && !criteria.getTypes().contains(entry.getEntryType().toLowerCase(Locale.ROOT))) {
            return false;
        }
        // 2) 标签过滤（要求包含全部所选标签）
        for (String tag : criteria.getTags()) {
            if (!entry.getTags().contains(tag)) {
                return false;
            }
        }
        // 3) 年份区间
        if (criteria.getYearFrom() > 0 && entry.getYear() < criteria.getYearFrom()) {
            return false;
        }
        if (criteria.getYearTo() > 0 && entry.getYear() > criteria.getYearTo()) {
            return false;
        }
        // 4) 必须有 PDF
        if (criteria.isRequirePdf() && !entry.hasField("file")) {
            return false;
        }
        // 5) 关键字
        String keyword = criteria.getKeyword();
        if (keyword == null || keyword.isBlank()) {
            return true;
        }
        for (String token : keyword.toLowerCase(Locale.ROOT).split("\\s+")) {
            if (token.isEmpty()) {
                continue;
            }
            if (!matchesToken(entry, token, criteria)) {
                return false;
            }
        }
        return true;
    }

    /** 判断单个词是否命中指定范围 */
    private boolean matchesToken(BibEntry entry, String token, SearchCriteria criteria) {
        if (criteria.getScopes().isEmpty() || criteria.getScopes().contains(SearchCriteria.Scope.ALL)) {
            return entry.searchableText().contains(token);
        }
        for (SearchCriteria.Scope scope : criteria.getScopes()) {
            switch (scope) {
                case TITLE -> {
                    if (entry.getTitle().toLowerCase(Locale.ROOT).contains(token)) {
                        return true;
                    }
                }
                case AUTHOR -> {
                    if (entry.getAuthorField().toLowerCase(Locale.ROOT).contains(token)) {
                        return true;
                    }
                }
                case YEAR -> {
                    if (entry.getYearField().contains(token)) {
                        return true;
                    }
                }
                case TAG -> {
                    for (String tag : entry.getTags()) {
                        if (tag.toLowerCase(Locale.ROOT).contains(token)) {
                            return true;
                        }
                    }
                }
                default -> {
                    if (entry.searchableText().contains(token)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** 就地排序：年份、标题、作者、类型、引用键；年份相同时用标题作次级键，保证顺序稳定 */
    public void sort(List<BibEntry> entries, SearchCriteria criteria) {
        Comparator<BibEntry> comparator = comparatorFor(
                criteria == null ? "year" : criteria.getSortField());
        if (criteria != null && criteria.isAscending()) {
            entries.sort(comparator);
        } else {
            entries.sort(comparator.reversed());
        }
    }

    /** 把排序字段名映射成比较器 */
    public static Comparator<BibEntry> comparatorFor(String field) {
        Comparator<BibEntry> primary;
        if (field == null) {
            field = "year";
        }
        switch (field.toLowerCase(Locale.ROOT)) {
            case "title" -> primary = Comparator.comparing(
                    e -> e.getTitle().toLowerCase(Locale.ROOT));
            case "author" -> primary = Comparator.comparing(
                    e -> e.getAuthorField().toLowerCase(Locale.ROOT));
            case "type" -> primary = Comparator.comparing(BibEntry::getEntryType);
            case "key" -> primary = Comparator.comparing(
                    e -> e.getCitationKey().toLowerCase(Locale.ROOT));
            case "journal" -> primary = Comparator.comparing(
                    e -> e.getJournal().toLowerCase(Locale.ROOT));
            default -> primary = Comparator.comparingInt(BibEntry::getYear);
        }
        return primary.thenComparing(e -> e.getTitle().toLowerCase(Locale.ROOT));
    }

    /**
     * 相似度：归一化编辑距离（0~1，1 表示完全相同）。
     * <p>
     * 去重时用「编辑距离 / 较长串长度」而不是简单相等，是为了抓住
     * 「Deep learning」与「Deep Learning.」这类大小写与标点差异——
     * 这类差异在从不同数据库导出的 .bib 里极其常见。
     * 用滚动数组把空间压到 O(min(m,n))。
     */
    public static double similarity(String a, String b) {
        if (a == null || b == null) {
            return 0;
        }
        if (a.equals(b)) {
            return 1.0;
        }
        int n = a.length();
        int m = b.length();
        if (n == 0 || m == 0) {
            return 0;
        }
        int[] previous = new int[m + 1];
        int[] current = new int[m + 1];
        for (int j = 0; j <= m; j++) {
            previous[j] = j;
        }
        for (int i = 1; i <= n; i++) {
            current[0] = i;
            for (int j = 1; j <= m; j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                current[j] = Math.min(Math.min(current[j - 1] + 1, previous[j] + 1),
                        previous[j - 1] + cost);
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        int distance = previous[m];
        return 1.0 - (double) distance / Math.max(n, m);
    }
}
