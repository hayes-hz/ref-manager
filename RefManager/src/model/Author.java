package model;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 文献作者。
 * <p>
 * <b>设计取舍：为什么不直接用字符串保存作者？</b>
 * BibTeX 的 author 字段是把多个作者用 {@code and} 连起来的单个字符串
 * （如 {@code "Knuth, Donald E. and Lamport, Leslie"}）。如果整个系统里都只存这一个
 * 长字符串，那么「按第一作者姓氏生成引用键」「按作者检索」「按 APA 风格把姓提前」
 * 这些操作都得反复做同样的字符串切分，既容易出错也重复劳动。
 * 因此在解析阶段就一次性拆成 {@link Author} 对象，之后所有逻辑都基于结构化数据。
 * <p>
 * <b>姓名形式。</b> BibTeX 支持多种写法，这里归纳为两类：
 * <ul>
 *   <li>{@code Last, First}（可带后缀：{@code Last, Jr, First}）——西方参考文献常用；</li>
 *   <li>{@code First Last}（如中文姓名 {@code Zhang San}）——把最后一个词当姓。</li>
 * </ul>
 * 另外还支持「von」前缀（{@code van der Berg, Johan}），因为欧美姓名里小写介词
 * 属于姓的一部分，若粗暴取第一个词会得到错误姓氏。
 */
public class Author {

    /** 名（可能为空，例如只写了姓氏） */
    private String firstName;
    /** 姓（必填） */
    private String lastName;
    /** 后缀，如 Jr. / Sr. / III */
    private String suffix;
    /** 姓名前缀（von / van / de 等），拼写引用键时忽略 */
    private String prefix;

    public Author() {
    }

    public Author(String firstName, String lastName) {
        this.firstName = firstName;
        this.lastName = lastName;
    }

    /**
     * 从 BibTeX 的单个作者字符串解析。
     * <p>
     * 规则：
     * <ol>
     *   <li>含逗号：按逗号切分。1 段视为姓；2 段为「姓, 名」；3 段为「姓, 后缀, 名」。</li>
     *   <li>不含逗号：按空格切分，最后一个词为姓，其余为名；若倒数第二个词是小写
     *       （如 van / de / von），则把它并入姓。</li>
     * </ol>
     */
    public static Author parse(String raw) {
        Author author = new Author();
        if (raw == null) {
            return author;
        }
        String text = raw.trim();
        if (text.isEmpty()) {
            return author;
        }

        if (text.contains(",")) {
            String[] parts = text.split(",");
            for (int i = 0; i < parts.length; i++) {
                parts[i] = parts[i].trim();
            }
            author.lastName = parts[0];
            if (parts.length == 2) {
                author.firstName = parts[1];
            } else if (parts.length >= 3) {
                author.suffix = parts[1];
                author.firstName = parts[2];
            }
            return author;
        }

        String[] words = text.split("\\s+");
        if (words.length == 1) {
            author.lastName = words[0];
            return author;
        }
        // 检测 von 前缀：从倒数第二个词往前，只要首字母小写就并入姓。
        int lastIndex = words.length - 1;
        int vonStart = lastIndex;
        for (int i = lastIndex - 1; i >= 0; i--) {
            if (!words[i].isEmpty() && Character.isLowerCase(words[i].charAt(0))) {
                vonStart = i;
            } else {
                break;
            }
        }
        if (vonStart < lastIndex) {
            author.prefix = String.join(" ", java.util.Arrays.copyOfRange(words, vonStart, lastIndex));
        }
        StringBuilder last = new StringBuilder();
        for (int i = vonStart; i < words.length; i++) {
            if (last.length() > 0) {
                last.append(' ');
            }
            last.append(words[i]);
        }
        author.lastName = last.toString();
        StringBuilder first = new StringBuilder();
        for (int i = 0; i < vonStart; i++) {
            if (first.length() > 0) {
                first.append(' ');
            }
            first.append(words[i]);
        }
        author.firstName = first.toString();
        return author;
    }

    /** 从 BibTeX author 字段（{@code and} 分隔）解析作者列表 */
    public static List<Author> parseList(String field) {
        List<Author> result = new ArrayList<>();
        if (field == null || field.isBlank()) {
            return result;
        }
        String[] chunks = field.split("(?i)\\s+and\\s+");
        for (String chunk : chunks) {
            if (!chunk.isBlank()) {
                result.add(parse(chunk));
            }
        }
        return result;
    }

    /**
     * 姓氏的「引用键友好」形式：只保留字母与数字，去掉连字符、空格、重音等。
     * 例如 {@code "O'Brien"} → {@code OBrien}，{@code "van der Berg"} → {@code vanderBerg}。
     */
    public String normalizedLastName() {
        return normalize(lastName);
    }

    /**
     * 名首字母串，如 {@code "Donald E."} → {@code DE}（用于 IEEE 风格）。
     */
    public String initials() {
        if (firstName == null || firstName.isBlank()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String word : firstName.split("[\\s.]+")) {
            if (!word.isBlank()) {
                sb.append(Character.toUpperCase(word.charAt(0)));
            }
        }
        return sb.toString();
    }

    /** 名的缩写形式，如 {@code "Donald E."} → {@code "D. E."} */
    public String abbreviatedFirstName() {
        if (firstName == null || firstName.isBlank()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String word : firstName.split("[\\s.]+")) {
            if (word.isBlank()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(Character.toUpperCase(word.charAt(0))).append('.');
        }
        return sb.toString();
    }

    /** 显示用全名：{@code First Last} */
    public String displayName() {
        StringBuilder sb = new StringBuilder();
        if (firstName != null && !firstName.isBlank()) {
            sb.append(firstName.trim()).append(' ');
        }
        sb.append(lastName == null ? "" : lastName.trim());
        if (suffix != null && !suffix.isBlank()) {
            sb.append(", ").append(suffix.trim());
        }
        return sb.toString().trim();
    }

    /** 通用归一化：仅保留单词字符（含 Unicode 字母），其余字符丢弃，并去掉重音 */
    public static String normalize(String text) {
        if (text == null) {
            return "";
        }
        String decomposed = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < decomposed.length(); i++) {
            char c = decomposed.charAt(i);
            if (Character.getType(c) == Character.NON_SPACING_MARK) {
                continue; // 去掉重音符号
            }
            if (Character.isLetterOrDigit(c)) {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    public String getFirstName() {
        return firstName;
    }

    public void setFirstName(String firstName) {
        this.firstName = firstName;
    }

    public String getLastName() {
        return lastName;
    }

    public void setLastName(String lastName) {
        this.lastName = lastName;
    }

    public String getSuffix() {
        return suffix;
    }

    public void setSuffix(String suffix) {
        this.suffix = suffix;
    }

    public String getPrefix() {
        return prefix;
    }

    public void setPrefix(String prefix) {
        this.prefix = prefix;
    }

    @Override
    public String toString() {
        return displayName();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Author other)) {
            return false;
        }
        return Objects.equals(displayName(), other.displayName());
    }

    @Override
    public int hashCode() {
        return Objects.hash(displayName());
    }
}
