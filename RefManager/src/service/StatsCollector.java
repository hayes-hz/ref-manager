package service;

import model.BibEntry;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 文献统计（纯计算，无界面无数据库）。
 * <p>
 * 提供三个维度的分布：<b>年份</b>、<b>类型</b>、<b>标签</b>。
 * 统计结果统一用「有序 Map」返回，直接就能喂给 {@code view.StatsPanel} 画柱状图，
 * 也便于导出 CSV。把它做成独立类而不是写在面板里，
 * 是为了让「统计算法」和「怎么画图」彻底分开——前者可单测，后者只负责渲染。
 * <p>
 * <b>年份为什么用 TreeMap？</b> 年份是天然有序的，若不排序，柱状图的横轴会
 * 按「首次出现的顺序」排列，看起来毫无规律；按年份升序排列后，
 * 「发文量随时间变化」的趋势一眼就能看出来。
 */
public final class StatsCollector {

    private StatsCollector() {
    }

    /** 按年份统计，键为年份升序 */
    public static Map<String, Integer> byYear(List<BibEntry> entries) {
        Map<Integer, Integer> temp = new TreeMap<>();
        for (BibEntry entry : entries) {
            int year = entry.getYear();
            if (year > 0) {
                temp.merge(year, 1, Integer::sum);
            }
        }
        Map<String, Integer> result = new LinkedHashMap<>();
        temp.forEach((year, count) -> result.put(String.valueOf(year), count));
        return result;
    }

    /** 按条目类型统计，数量降序 */
    public static Map<String, Integer> byType(List<BibEntry> entries) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (BibEntry entry : entries) {
            counts.merge(entry.getEntryType(), 1, Integer::sum);
        }
        return sortByCountDesc(counts);
    }

    /** 按标签统计，数量降序；一条文献的多个标签各计一次 */
    public static Map<String, Integer> byTag(List<BibEntry> entries) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (BibEntry entry : entries) {
            for (String tag : entry.getTags()) {
                counts.merge(tag, 1, Integer::sum);
            }
        }
        return sortByCountDesc(counts);
    }

    /** 按第一作者统计，用于发现「哪个课题组是主力」 */
    public static Map<String, Integer> byFirstAuthor(List<BibEntry> entries) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (BibEntry entry : entries) {
            String name = entry.getAuthors().isEmpty()
                    ? "未知" : entry.getAuthors().get(0).getLastName();
            counts.merge(name, 1, Integer::sum);
        }
        return sortByCountDesc(counts);
    }

    /** 有 PDF 关联的条目数 */
    public static int countWithPdf(List<BibEntry> entries) {
        int n = 0;
        for (BibEntry entry : entries) {
            if (entry.hasField("file")) {
                n++;
            }
        }
        return n;
    }

    /** 缺失年份的条目数——这类数据在统计里会被年份维度忽略，需要单独提示 */
    public static int countWithoutYear(List<BibEntry> entries) {
        int n = 0;
        for (BibEntry entry : entries) {
            if (entry.getYear() <= 0) {
                n++;
            }
        }
        return n;
    }

    /** 概况文本，供界面顶部或状态栏显示 */
    public static String summary(List<BibEntry> entries) {
        int total = entries.size();
        int withYear = total - countWithoutYear(entries);
        int withPdf = countWithPdf(entries);
        Map<String, Integer> tags = byTag(entries);
        return String.format("共 %d 条文献；有年份 %d 条；关联 PDF %d 条；标签 %d 种",
                total, withYear, withPdf, tags.size());
    }

    /** 把统计结果转成「标签 + 数值」两条平行数组，方便柱状图遍历 */
    public static List<String> keys(Map<String, Integer> counts) {
        return new ArrayList<>(counts.keySet());
    }

    /** 取最大值，柱状图据此确定纵轴刻度；空表返回 0 避免除零 */
    public static int maxValue(Map<String, Integer> counts) {
        int max = 0;
        for (int v : counts.values()) {
            max = Math.max(max, v);
        }
        return max;
    }

    private static Map<String, Integer> sortByCountDesc(Map<String, Integer> counts) {
        List<Map.Entry<String, Integer>> list = new ArrayList<>(counts.entrySet());
        list.sort((a, b) -> {
            int c = Integer.compare(b.getValue(), a.getValue());
            return c != 0 ? c : a.getKey().compareToIgnoreCase(b.getKey());
        });
        Map<String, Integer> sorted = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : list) {
            sorted.put(e.getKey(), e.getValue());
        }
        return sorted;
    }
}
