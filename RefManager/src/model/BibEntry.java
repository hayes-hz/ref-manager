package model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 一条文献条目，是整个系统的中心数据结构。
 * <p>
 * <b>核心设计：字段用 {@code LinkedHashMap} 而不是固定成员变量。</b>
 * BibTeX 的字段集合是<b>开放</b>的——标准字段有几十个（title/author/journal/booktitle/
 * publisher/school/...），而且用户可以写任意自定义字段（{@code @article{..., 我的笔记={...}}}）。
 * 如果每个字段都做成一个成员变量，那么：(1) 解析器遇到没见过的字段就只能丢掉；
 * (2) 数据库的 {@code tb_custom_field} 表形同虚设；(3) 写出 .bib 时会丢掉用户的原始信息。
 * 因此这里用「有序 Map」保存全部字段，标题、作者等只是在此基础上提供的<b>类型化便捷读写</b>，
 * 既保证 round-trip 不丢字段，又让调用方不必到处写 {@code getField("title")}。
 * <p>
 * <b>为什么保留字段的插入顺序？</b> 因为写出 .bib 时按原始顺序输出，diff 更友好，
 * 也符合「导入 → 编辑 → 导出」不应打乱用户文件的心理预期。
 */
public class BibEntry {

    /** 数据库主键；尚未入库时为 {@code null} */
    private Long id;
    /** 引用键，如 {@code knuth1984texbook}；为空时可自动生成 */
    private String citationKey = "";
    /** 条目类型，如 article / book / inproceedings */
    private String entryType = "article";
    /** 全部字段，键统一小写 */
    private final Map<String, String> fields = new LinkedHashMap<>();
    /** 标签名集合（保持插入顺序） */
    private final Set<String> tags = new LinkedHashSet<>();
    /** 所属分组 id 集合（内存模型只保留 id，名称通过 RefLibrary 反查） */
    private final Set<Long> collectionIds = new LinkedHashSet<>();

    public BibEntry() {
    }

    public BibEntry(String entryType, String citationKey) {
        this.entryType = entryType;
        this.citationKey = citationKey;
    }

    // ------------------------------------------------------------------ 字段读写

    /** 读取字段；缺失返回空串而不是 null，避免上层到处判空 */
    public String getField(String name) {
        if (name == null) {
            return "";
        }
        return fields.getOrDefault(name.toLowerCase(), "");
    }

    /** 字段是否存在（含空串判断，空白视为不存在） */
    public boolean hasField(String name) {
        String v = fields.get(name == null ? "" : name.toLowerCase());
        return v != null && !v.isBlank();
    }

    public void setField(String name, String value) {
        if (name == null || name.isBlank()) {
            return;
        }
        String key = name.toLowerCase();
        if (value == null || value.isEmpty()) {
            fields.remove(key);
        } else {
            fields.put(key, value);
        }
    }

    public void removeField(String name) {
        if (name != null) {
            fields.remove(name.toLowerCase());
        }
    }

    /** 只读视图，供导出器遍历全部字段（含自定义字段） */
    public Map<String, String> getFields() {
        return java.util.Collections.unmodifiableMap(fields);
    }

    public void setFields(Map<String, String> source) {
        fields.clear();
        if (source != null) {
            source.forEach(this::setField);
        }
    }

    // ------------------------------------------------------------------ 便捷属性

    public String getTitle() {
        return getField("title");
    }

    public void setTitle(String title) {
        setField("title", title);
    }

    public String getAuthorField() {
        return getField("author");
    }

    public void setAuthorField(String author) {
        setField("author", author);
    }

    /** 解析后的作者列表；每次调用重新解析，保证字段被改写后立刻生效 */
    public List<Author> getAuthors() {
        return Author.parseList(getField("author"));
    }

    /** 用作者列表回写 author 字段 */
    public void setAuthors(List<Author> authors) {
        if (authors == null || authors.isEmpty()) {
            setField("author", "");
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (Author a : authors) {
            if (sb.length() > 0) {
                sb.append(" and ");
            }
            sb.append(a.displayName());
        }
        setField("author", sb.toString());
    }

    public String getYearField() {
        return getField("year");
    }

    /** 年份；无法解析时返回 0，便于统计时统一过滤 */
    public int getYear() {
        String y = getField("year");
        if (y == null) {
            return 0;
        }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d{4}").matcher(y);
        if (m.find()) {
            return Integer.parseInt(m.group());
        }
        return 0;
    }

    public void setYear(int year) {
        setField("year", year <= 0 ? "" : String.valueOf(year));
    }

    public String getJournal() {
        String journal = getField("journal");
        return journal.isBlank() ? getField("booktitle") : journal;
    }

    public String getDoi() {
        return getField("doi");
    }

    public String getAbstractText() {
        return getField("abstract");
    }

    public String getFilePath() {
        return getField("file");
    }

    public String getNote() {
        return getField("note");
    }

    // ------------------------------------------------------------------ 标签与分组

    public Set<String> getTags() {
        return tags;
    }

    public void addTag(String tag) {
        if (tag != null && !tag.isBlank()) {
            tags.add(tag.trim());
        }
    }

    public void removeTag(String tag) {
        tags.remove(tag);
    }

    public Set<Long> getCollectionIds() {
        return collectionIds;
    }

    public void addCollectionId(Long collectionId) {
        if (collectionId != null) {
            collectionIds.add(collectionId);
        }
    }

    public void clearCollections() {
        collectionIds.clear();
    }

    // ------------------------------------------------------------------ 检索辅助

    /**
     * 供全文检索使用的「可搜索文本」：把全部字段与标签拼成一整串小写文本。
     * <p>
     * 简单实现（每次检索时现算）在本系统几百条文献的规模下完全够用；
     * 若数据量升到十万级，再换成 {@code search.InvertedIndex} 里的倒排索引。
     */
    public String searchableText() {
        StringBuilder sb = new StringBuilder();
        sb.append(citationKey).append(' ').append(entryType).append(' ');
        for (String value : fields.values()) {
            sb.append(value).append(' ');
        }
        for (String tag : tags) {
            sb.append(tag).append(' ');
        }
        return sb.toString().toLowerCase();
    }

    /** 标题归一化：小写、去标点、压空白，用于去重比较 */
    public String normalizedTitle() {
        String t = getTitle().toLowerCase();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                sb.append(c);
            } else if (Character.isWhitespace(c) && sb.length() > 0
                    && sb.charAt(sb.length() - 1) != ' ') {
                sb.append(' ');
            }
        }
        return sb.toString().trim();
    }

    // ------------------------------------------------------------------ 对象操作

    /** 深拷贝：编辑对话框里先拷贝再改，取消时原对象不受影响 */
    public BibEntry copy() {
        BibEntry copy = new BibEntry(entryType, citationKey);
        copy.id = id;
        copy.fields.putAll(fields);
        copy.tags.addAll(tags);
        copy.collectionIds.addAll(collectionIds);
        return copy;
    }

    @Override
    public String toString() {
        return citationKey + " (" + entryType + ")";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof BibEntry other)) {
            return false;
        }
        if (id != null && other.id != null) {
            return Objects.equals(id, other.id);
        }
        return Objects.equals(normalizedTitle(), other.normalizedTitle())
                && getYear() == other.getYear();
    }

    @Override
    public int hashCode() {
        return id != null ? id.hashCode() : Objects.hash(normalizedTitle(), getYear());
    }

    // ------------------------------------------------------------------ getter/setter

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getCitationKey() {
        return citationKey;
    }

    public void setCitationKey(String citationKey) {
        this.citationKey = citationKey == null ? "" : citationKey;
    }

    public String getEntryType() {
        return entryType;
    }

    public void setEntryType(String entryType) {
        this.entryType = entryType == null ? "misc" : entryType.toLowerCase();
    }

    /** 返回作者显示串（用于表格列），无作者时返回空串 */
    public String getAuthorDisplay() {
        List<Author> authors = getAuthors();
        if (authors.isEmpty()) {
            return "";
        }
        List<String> names = new ArrayList<>();
        for (Author a : authors) {
            names.add(a.displayName());
        }
        return String.join(", ", names);
    }
}
