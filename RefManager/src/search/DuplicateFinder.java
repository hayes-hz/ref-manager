package search;

import model.BibEntry;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 重复条目识别与字段级合并。
 * <p>
 * <b>为什么「去重」是文献管理器最要紧的功能之一？</b> 实际写论文时，文献往往来自
 * Google Scholar、知网、arXiv、导师发的 .bib 等多个渠道，同一条论文被反复导入是常态。
 * 库里如果混着三份「Attention is all you need」，引用列表就会重复编号，直接影响成绩。
 * <p>
 * <b>三级判据（从严到宽）。</b>
 * <ol>
 *   <li><b>DOI 相同</b>：DOI 是数字对象唯一标识，相同即同一篇，置信度 100%；</li>
 *   <li><b>标题归一化后完全相等 且 年份相同</b>：抓「标题大小写/标点不同」的常见重复；</li>
 *   <li><b>标题相似度 ≥ 阈值 且 年份相同</b>：抓「标题多一个副标题」「拼写微差」的情况。
 *       阈值取 0.92 是经验值——再低会把「同一主题的两篇不同论文」误判成重复。</li>
 * </ol>
 * 只有年份也相同才判重，是为了避免把「某综述 2018 版」和「2020 版」合并掉。
 * 两篇都没写年份时（年份为 0）不参与第 2、3 条，只靠 DOI。
 */
public class DuplicateFinder {

    /** 标题相似度阈值（默认值，界面上可通过单选按钮切换三档） */
    public static final double SIMILARITY_THRESHOLD = 0.92;

    /**
     * 实际使用的相似度阈值。
     * <p>
     * 做成可调而不是写死常量，是因为「多相似才算同一篇」本身没有标准答案：
     * 严谨的综述作者宁可漏合并也不要错合并（阈值调高），
     * 而整理个人库时宁愿多合并几条再手工拆开（阈值调低）。
     * 把这个选择权交给用户，比替用户拍板更合理。
     */
    private double similarityThreshold = SIMILARITY_THRESHOLD;

    /** 一组重复条目（key 为组内选出的「主条目」） */
    public static class DuplicateGroup {
        /** 建议保留的主条目（信息最全的一条） */
        public BibEntry primary;
        /** 与之重复的其它条目 */
        public final List<BibEntry> duplicates = new ArrayList<>();
        /** 判重依据描述，用于界面提示 */
        public String reason = "";

        public int size() {
            return 1 + duplicates.size();
        }
    }

    /**
     * 扫描全库，找出所有重复组。
     * <p>
     * 用「并查集式」的单趟归并：对每条条目依次与已建组的代表比较，命中就并入该组。
     * 这样 N 条数据最坏 O(N²) 次标题比较，但实际重复很少，且相似度计算只在
     * 「年份相同」时才触发，因此常量很小。
     */
    public List<DuplicateGroup> findDuplicates(List<BibEntry> entries) {
        List<DuplicateGroup> groups = new ArrayList<>();
        if (entries == null || entries.size() < 2) {
            return groups;
        }
        List<BibEntry> representatives = new ArrayList<>();
        List<DuplicateGroup> byRep = new ArrayList<>();

        for (BibEntry entry : entries) {
            DuplicateGroup hit = null;
            String reason = null;
            for (int i = 0; i < representatives.size(); i++) {
                String r = duplicateReason(representatives.get(i), entry);
                if (r != null) {
                    hit = byRep.get(i);
                    reason = r;
                    break;
                }
            }
            if (hit != null) {
                hit.duplicates.add(entry);
                if (hit.reason == null || hit.reason.isEmpty()) {
                    hit.reason = reason;
                }
            } else {
                DuplicateGroup group = new DuplicateGroup();
                group.primary = entry;
                representatives.add(entry);
                byRep.add(group);
                groups.add(group);
            }
        }
        // 只保留真正有重复的组
        groups.removeIf(g -> g.duplicates.isEmpty());
        for (DuplicateGroup g : groups) {
            g.primary = choosePrimary(g);
        }
        return groups;
    }

    /**
     * 判断两条条目是否重复，返回判重依据；不重复返回 {@code null}。
     * <p>
     * 公开此方法是为了让 SelfTest 能逐条构造用例验证三级判据。
     */
    public String duplicateReason(BibEntry a, BibEntry b) {
        if (a == null || b == null) {
            return null;
        }
        if (a == b) {
            return null;
        }
        // 1) DOI
        String doiA = normalizeDoi(a.getDoi());
        String doiB = normalizeDoi(b.getDoi());
        if (!doiA.isEmpty() && doiA.equals(doiB)) {
            return "DOI 相同（" + doiA + "）";
        }
        boolean sameYear = a.getYear() > 0 && a.getYear() == b.getYear();
        if (!sameYear) {
            return null;
        }
        String titleA = a.normalizedTitle();
        String titleB = b.normalizedTitle();
        if (titleA.isEmpty() || titleB.isEmpty()) {
            return null;
        }
        // 2) 归一化标题完全相等
        if (titleA.equals(titleB)) {
            return "标题与年份相同";
        }
        // 3) 标题高相似
        double similarity = SearchEngine.similarity(titleA, titleB);
        if (similarity >= similarityThreshold) {
            return String.format("标题高度相似（%.2f，%d 年）", similarity, a.getYear());
        }
        return null;
    }

    /** 调整相似度阈值（界面上「严格 / 标准 / 宽松」三档单选按钮） */
    public void setSimilarityThreshold(double similarityThreshold) {
        this.similarityThreshold = similarityThreshold;
    }

    public double getSimilarityThreshold() {
        return similarityThreshold;
    }

    /** DOI 归一化：小写、去掉 https://doi.org/ 前缀与首尾空白 */
    public static String normalizeDoi(String doi) {
        if (doi == null) {
            return "";
        }
        String d = doi.trim().toLowerCase(Locale.ROOT);
        d = d.replace("https://doi.org/", "").replace("http://dx.doi.org/", "")
                .replace("doi:", "").trim();
        return d;
    }

    /**
     * 在一组重复条目里挑「信息最完整」的一条作为主条目。
     * <p>
     * 打分规则：每个非空字段 +1，摘要、DOI、PDF 路径额外加权，
     * 因为这三样正是用户最不希望丢的信息。并列时取先出现的（即库中较早的那条）。
     */
    public static BibEntry choosePrimary(DuplicateGroup group) {
        BibEntry best = group.primary;
        int bestScore = score(best);
        for (BibEntry candidate : group.duplicates) {
            int s = score(candidate);
            if (s > bestScore) {
                best = candidate;
                bestScore = s;
            }
        }
        return best;
    }

    private static int score(BibEntry entry) {
        int score = 0;
        Map<String, String> fields = entry.getFields();
        for (Map.Entry<String, String> e : fields.entrySet()) {
            if (e.getValue() == null || e.getValue().isBlank()) {
                continue;
            }
            score++;
            switch (e.getKey()) {
                case "abstract", "doi", "file" -> score += 3;
                case "url", "keywords", "note" -> score += 1;
                default -> {
                }
            }
        }
        score += entry.getTags().size();
        return score;
    }

    /**
     * 字段级合并：把 {@code source} 中「主条目为空」的字段补进主条目。
     * <p>
     * <b>为什么不整条覆盖？</b> 因为两条重复记录往往各有长处——A 有摘要没 DOI，
     * B 有 DOI 没摘要。合并策略必须是「取并集、以主条目为准」，才能真正做到
     * 「合并后信息不减」。返回合并了哪些字段，供界面展示合并明细。
     */
    public static List<String> mergeInto(BibEntry primary, BibEntry source) {
        List<String> mergedFields = new ArrayList<>();
        Set<String> keys = new LinkedHashSet<>(source.getFields().keySet());
        keys.addAll(primary.getFields().keySet());
        for (String key : keys) {
            if (key.equals("year")) {
                if (primary.getYear() <= 0 && source.getYear() > 0) {
                    primary.setYear(source.getYear());
                    mergedFields.add("year");
                }
                continue;
            }
            String sourceValue = source.getField(key);
            if (sourceValue.isBlank()) {
                continue;
            }
            if (primary.getField(key).isBlank()) {
                primary.setField(key, sourceValue);
                mergedFields.add(key);
            } else if ((key.equals("abstract") || key.equals("note"))
                    && sourceValue.length() > primary.getField(key).length()) {
                // 摘要/笔记这类长文本，取更详细的那份
                primary.setField(key, sourceValue);
                mergedFields.add(key + "(更详细)");
            }
        }
        for (String tag : source.getTags()) {
            if (primary.getTags().add(tag)) {
                mergedFields.add("tag:" + tag);
            }
        }
        for (Long collectionId : source.getCollectionIds()) {
            if (primary.getCollectionIds().add(collectionId)) {
                mergedFields.add("collection:" + collectionId);
            }
        }
        return mergedFields;
    }

    /** 合并明细的易读描述 */
    public static String describeMerge(Map<String, String> labels, List<String> mergedFields) {
        if (mergedFields.isEmpty()) {
            return "无新字段可补充";
        }
        List<String> names = new ArrayList<>();
        for (String field : mergedFields) {
            if (field.startsWith("tag:")) {
                names.add("标签「" + field.substring(4) + "」");
            } else if (field.startsWith("collection:")) {
                names.add("分组");
            } else if (labels != null && labels.containsKey(field)) {
                names.add(labels.get(field));
            } else {
                names.add(field);
            }
        }
        return String.join("、", new LinkedHashSet<>(names));
    }
}
