package search;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 检索条件（值对象）。
 * <p>
 * <b>为什么把条件单独做成对象？</b> 检索栏上有「关键字 + 范围复选框 + 类型下拉 +
 * 年份区间 + 标签」一大把控件，如果直接把这些值散在界面类里传给检索函数，
 * 函数签名会变成七八个参数，既难读也难在「保存检索条件」这类需求上复用。
 * 收成一个对象后，界面只负责填充它，检索引擎只负责读它，双方解耦。
 * <p>
 * <b>不可变还是可变？</b> 这里选择可变 + 链式 setter，因为 Swing 事件是逐控件触发的，
 * 每次改动一个字段再重查，比每次重建对象更自然。
 */
public class SearchCriteria {

    /** 检索范围：与关键字匹配的字段范围 */
    public enum Scope {
        /** 全部字段（默认） */
        ALL,
        /** 仅标题 */
        TITLE,
        /** 仅作者 */
        AUTHOR,
        /** 仅年份 */
        YEAR,
        /** 仅标签 */
        TAG
    }

    private String keyword = "";
    private final Set<Scope> scopes = new LinkedHashSet<>();
    private final Set<String> types = new LinkedHashSet<>();
    private final Set<String> tags = new LinkedHashSet<>();
    private int yearFrom;
    private int yearTo;
    private boolean requirePdf;
    private String sortField = "year";
    private boolean ascending;

    public SearchCriteria() {
        scopes.add(Scope.ALL);
    }

    public String getKeyword() {
        return keyword;
    }

    public SearchCriteria setKeyword(String keyword) {
        this.keyword = keyword == null ? "" : keyword.trim();
        return this;
    }

    public Set<Scope> getScopes() {
        return scopes;
    }

    public SearchCriteria setScope(Scope scope, boolean enabled) {
        if (enabled) {
            scopes.add(scope);
        } else {
            scopes.remove(scope);
        }
        return this;
    }

    public Set<String> getTypes() {
        return types;
    }

    public SearchCriteria setType(String type, boolean enabled) {
        if (enabled) {
            types.add(type);
        } else {
            types.remove(type);
        }
        return this;
    }

    public Set<String> getTags() {
        return tags;
    }

    public SearchCriteria toggleTag(String tag) {
        if (!tags.remove(tag)) {
            tags.add(tag);
        }
        return this;
    }

    public int getYearFrom() {
        return yearFrom;
    }

    public SearchCriteria setYearFrom(int yearFrom) {
        this.yearFrom = yearFrom;
        return this;
    }

    public int getYearTo() {
        return yearTo;
    }

    public SearchCriteria setYearTo(int yearTo) {
        this.yearTo = yearTo;
        return this;
    }

    public boolean isRequirePdf() {
        return requirePdf;
    }

    public SearchCriteria setRequirePdf(boolean requirePdf) {
        this.requirePdf = requirePdf;
        return this;
    }

    public String getSortField() {
        return sortField;
    }

    public SearchCriteria setSortField(String sortField) {
        this.sortField = sortField == null ? "year" : sortField;
        return this;
    }

    public boolean isAscending() {
        return ascending;
    }

    public SearchCriteria setAscending(boolean ascending) {
        this.ascending = ascending;
        return this;
    }

    /** 是否是一条「空条件」（界面据此决定显示「全部文献」还是「检索结果」） */
    public boolean isEmpty() {
        return keyword.isEmpty() && types.isEmpty() && tags.isEmpty()
                && yearFrom <= 0 && yearTo <= 0 && !requirePdf
                && (scopes.isEmpty() || (scopes.size() == 1 && scopes.contains(Scope.ALL)));
    }

    /** 清空为默认状态，供「重置」按钮使用 */
    public SearchCriteria reset() {
        keyword = "";
        scopes.clear();
        scopes.add(Scope.ALL);
        types.clear();
        tags.clear();
        yearFrom = 0;
        yearTo = 0;
        requirePdf = false;
        sortField = "year";
        ascending = false;
        return this;
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append("关键字=\"").append(keyword).append('"');
        sb.append(" 范围=").append(scopes);
        if (!types.isEmpty()) {
            sb.append(" 类型=").append(types);
        }
        if (!tags.isEmpty()) {
            sb.append(" 标签=").append(tags);
        }
        if (yearFrom > 0 || yearTo > 0) {
            sb.append(" 年份=").append(yearFrom).append('-').append(yearTo);
        }
        return sb.toString();
    }
}
