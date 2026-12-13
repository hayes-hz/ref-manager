package search;

import model.BibEntry;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 内存倒排索引（可选加速组件）。
 * <p>
 * <b>为什么需要它？</b> {@link SearchEngine} 的线性扫描在几千条时毫无压力，
 * 但用户一旦把整个课题组的 .bib 全部导入（上万条），每次敲一个字符都全量遍历就卡了。
 * 倒排索引把「词 → 条目 id」预先建好，检索时只在候选集合里求交，复杂度从 O(N) 降到 O(命中数)。
 * <p>
 * <b>中文怎么切词？</b> 不引入分词库（课程设计禁止第三方依赖），改用 <b>bigram</b>：
 * 把「深度学习」切成「深度」「度学」「学习」。查询词同样切 bigram 再求交，
 * 这样中文的子串检索也能走索引，而英文单词本来就以空格分隔，直接整词入索引即可。
 * 这是搜索引擎里最经典的「n-gram 索引」做法。
 * <p>
 * <b>它是可选的。</b> 索引由调用方显式 {@link #build} 与 {@link #invalidate}，
 * 不建索引时检索自动退回线性扫描，功能上完全等价。
 */
public class InvertedIndex {

    /** 词 → 条目下标集合 */
    private final Map<String, Set<Integer>> index = new HashMap<>();
    /** 建立索引时的快照，用于判断索引是否已经过期 */
    private final List<BibEntry> snapshot = new ArrayList<>();

    /** 重建索引 */
    public void build(List<BibEntry> entries) {
        index.clear();
        snapshot.clear();
        if (entries == null) {
            return;
        }
        snapshot.addAll(entries);
        for (int i = 0; i < entries.size(); i++) {
            for (String token : tokenize(entries.get(i).searchableText())) {
                index.computeIfAbsent(token, k -> new HashSet<>()).add(i);
            }
        }
    }

    /** 数据变化后调用，使索引失效（下次检索会自动退回线性扫描） */
    public void invalidate() {
        snapshot.clear();
        index.clear();
    }

    public boolean isStale(List<BibEntry> entries) {
        return snapshot.size() != (entries == null ? 0 : entries.size());
    }

    /**
     * 用索引求候选集。
     * <p>
     * 多个查询词取交集（AND 语义），与 {@link SearchEngine} 保持一致。
     * 某个词在索引里完全不存在，说明结果必为空，直接返回空表。
     */
    public List<BibEntry> candidates(String keyword) {
        if (keyword == null || keyword.isBlank() || index.isEmpty()) {
            return new ArrayList<>(snapshot);
        }
        Set<Integer> result = null;
        for (String token : tokenize(keyword.toLowerCase(Locale.ROOT))) {
            Set<Integer> hit = index.get(token);
            if (hit == null) {
                return new ArrayList<>();
            }
            if (result == null) {
                result = new HashSet<>(hit);
            } else {
                result.retainAll(hit);
            }
            if (result.isEmpty()) {
                return new ArrayList<>();
            }
        }
        List<BibEntry> entries = new ArrayList<>();
        if (result != null) {
            List<Integer> sorted = new ArrayList<>(result);
            sorted.sort(Integer::compareTo);
            for (int i : sorted) {
                if (i >= 0 && i < snapshot.size()) {
                    entries.add(snapshot.get(i));
                }
            }
        }
        return entries;
    }

    public int tokenCount() {
        return index.size();
    }

    /**
     * 切词：ASCII 按连续字母数字切词，非 ASCII（中日韩）按 bigram 切。
     * <p>
     * 这种「混合切词」只用一个循环就能覆盖中英混排的文献标题，无需词典。
     */
    public static Set<String> tokenize(String text) {
        Set<String> tokens = new HashSet<>();
        if (text == null || text.isEmpty()) {
            return tokens;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        StringBuilder word = new StringBuilder();
        List<Character> cjk = new ArrayList<>();
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if (isCjk(c)) {
                cjk.add(c);
                if (word.length() > 0) {
                    tokens.add(word.toString());
                    word.setLength(0);
                }
            } else if (Character.isLetterOrDigit(c)) {
                if (!cjk.isEmpty()) {
                    addBigrams(tokens, cjk);
                    cjk.clear();
                }
                word.append(c);
            } else {
                if (word.length() > 0) {
                    tokens.add(word.toString());
                    word.setLength(0);
                }
                if (!cjk.isEmpty()) {
                    addBigrams(tokens, cjk);
                    cjk.clear();
                }
            }
        }
        if (word.length() > 0) {
            tokens.add(word.toString());
        }
        if (!cjk.isEmpty()) {
            addBigrams(tokens, cjk);
        }
        return tokens;
    }

    private static void addBigrams(Set<String> tokens, List<Character> chars) {
        if (chars.size() == 1) {
            tokens.add(String.valueOf(chars.get(0)));
            return;
        }
        for (int i = 0; i + 1 < chars.size(); i++) {
            tokens.add("" + chars.get(i) + chars.get(i + 1));
        }
    }

    private static boolean isCjk(char c) {
        return c >= 0x4E00 && c <= 0x9FFF;
    }
}
