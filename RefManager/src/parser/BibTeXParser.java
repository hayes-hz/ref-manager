package parser;

import model.BibEntry;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 自研 BibTeX 解析器：<b>词法分析 + 递归下降语法分析</b>，不依赖任何第三方库。
 * <p>
 * <b>为什么不用正则？</b> 正则处理不了 BibTeX 的嵌套结构：字段值里可以再套花括号
 * （{@code title = {A {B} C}}），双引号串里可以出现逗号，{@code @string} 宏还能与字面量
 * 用 {@code #} 拼接。这些都是「上下文相关」的，必须用带状态的扫描器逐字符推进。
 * <p>
 * <b>两阶段设计。</b>
 * <ol>
 *   <li><b>词法/结构阶段</b>：扫到 {@code @} 后读条目类型，再用<b>括号配对扫描</b>把
 *       整条条目的花括号体原样切出来（正确处理转义 {@code \{} 与引号串里的括号）；</li>
 *   <li><b>语法阶段</b>：把条目体按<b>顶层逗号</b>切成若干片段，逐个解析成
 *       {@code 字段名 = 值}，值再按顶层 {@code #} 做宏拼接。</li>
 * </ol>
 * 这样把「找边界」和「解内容」两件事分开，每个函数都只关心一件事，便于单测。
 * <p>
 * <b>支持的语法子集：</b>
 * <ul>
 *   <li>{@code @type{key, field = value, ...}} 与 {@code @type(...)} 两种括号；</li>
 *   <li>值的形式：{@code {花括号串}}、{@code "引号串"}、纯数字、{@code @string} 宏名；</li>
 *   <li>值的拼接：{@code field = "a" # macro # "b"}；</li>
 *   <li>{@code @string{abbr = "..."}}、{@code @comment{...}}、{@code @preamble{...}}；</li>
 *   <li>条目之间的任意文本（含 {@code %} 到行尾）视为注释忽略；</li>
 *   <li>跨行字段（值里含换行）与嵌套花括号。</li>
 * </ul>
 */
public final class BibTeXParser {

    /** 源码全文 */
    private String src = "";
    /** 当前扫描位置 */
    private int pos;
    /** {@code @string} 定义的宏表（键小写） */
    private final Map<String, String> macros = new HashMap<>();
    /** 解析过程中的非致命提示（如宏未定义） */
    private final List<String> warnings = new ArrayList<>();

    /** 从字符串解析 */
    public List<BibEntry> parse(String text) {
        this.src = text == null ? "" : text;
        this.pos = 0;
        this.macros.clear();
        this.warnings.clear();
        return parseFile();
    }

    /** 从文件解析（UTF-8）；读文件失败会包装成运行时异常，交由导入流程提示 */
    public List<BibEntry> parseFile(Path path) throws IOException {
        String text = Files.readString(path, StandardCharsets.UTF_8);
        return parse(text);
    }

    /** 解析过程中产生的问题列表（如「宏 xxx 未定义，按字面量处理」） */
    public List<String> getWarnings() {
        return warnings;
    }

    /** 已解析出的 {@code @string} 宏表（只读副本） */
    public Map<String, String> getMacros() {
        return java.util.Collections.unmodifiableMap(macros);
    }

    // ================================================================= 结构阶段

    private List<BibEntry> parseFile() {
        List<BibEntry> entries = new ArrayList<>();
        while (true) {
            skipInBetween();
            if (pos >= src.length()) {
                break;
            }
            if (src.charAt(pos) != '@') {
                pos++;
                continue;
            }
            pos++; // 吃掉 '@'
            int typeStart = pos;
            String type = readIdentifier().toLowerCase(Locale.ROOT);
            if (type.isEmpty()) {
                warnings.add("第 " + lineOf(typeStart) + " 行：'@' 之后缺少条目类型，已跳过");
                continue;
            }
            int bodyStart = skipSpaces(pos);
            if (bodyStart >= src.length()
                    || (src.charAt(bodyStart) != '{' && src.charAt(bodyStart) != '(')) {
                warnings.add("第 " + lineOf(typeStart) + " 行：@" + type + " 缺少 '{'，已跳过");
                pos = bodyStart;
                continue;
            }
            char open = src.charAt(bodyStart);
            char close = open == '{' ? '}' : ')';
            int end = matchBracket(bodyStart, open, close);
            if (end < 0) {
                throw new BibTeXParseException("@" + type + " 的 " + open + " 没有闭合", lineOf(bodyStart));
            }
            String body = src.substring(bodyStart + 1, end);
            pos = end + 1;

            switch (type) {
                case "string" -> handleStringMacro(body, lineOf(bodyStart));
                case "comment", "preamble" -> {
                    // @comment / @preamble 不产生条目，内容直接忽略
                }
                default -> {
                    BibEntry entry = parseEntryBody(type, body, lineOf(bodyStart));
                    if (entry != null) {
                        entries.add(entry);
                    }
                }
            }
        }
        return entries;
    }

    /** 处理 {@code @string{abbr = "..."}}；名字与值都允许拼接 */
    private void handleStringMacro(String body, int line) {
        int eq = indexOfTopLevel(body, '=');
        if (eq < 0) {
            warnings.add("第 " + line + " 行：@string 缺少 '='，已忽略");
            return;
        }
        String name = body.substring(0, eq).trim().toLowerCase(Locale.ROOT);
        String value = evaluateValue(body.substring(eq + 1).trim(), line);
        if (!name.isEmpty()) {
            macros.put(name, value);
        }
    }

    /**
     * 解析一条普通条目（非 string/comment/preamble）。
     * <p>
     * 条目体形如 {@code key, field = value, field = value}；引用键是可选的，
     * 判断依据是「第一个顶层逗号之前没有出现顶层 {@code =}」。
     */
    private BibEntry parseEntryBody(String type, String body, int line) {
        String key = "";
        Map<String, String> fields = new LinkedHashMap<>();
        List<String> chunks = splitTopLevel(body, ',');
        boolean keyConsumed = false;
        for (String chunk : chunks) {
            String part = chunk.trim();
            if (part.isEmpty()) {
                continue;
            }
            int eq = indexOfTopLevel(part, '=');
            if (!keyConsumed && eq < 0) {
                // 还没有出现过等号，且这一段没有等号 —— 它就是引用键
                key = part;
                keyConsumed = true;
                continue;
            }
            keyConsumed = true;
            if (eq < 0) {
                warnings.add("第 " + line + " 行：字段片段 \"" + abbreviate(part) + "\" 缺少 '='，已忽略");
                continue;
            }
            String name = part.substring(0, eq).trim().toLowerCase(Locale.ROOT);
            String value = evaluateValue(part.substring(eq + 1).trim(), line);
            if (!name.isEmpty()) {
                fields.put(name, value);
            }
        }

        BibEntry entry = new BibEntry(type, key);
        entry.setFields(fields);
        if (key.isEmpty()) {
            // 缺引用键的条目仍然导入（用户可能只是忘了写），引用键留空由上层补全。
            warnings.add("第 " + line + " 行：@" + type + " 没有引用键");
        }
        return entry;
    }

    /**
     * 求值：把 {@code a # b # c} 形式拼接起来。
     * <p>
     * 每一段可能是花括号串、引号串、纯数字或宏名。花括号/引号的最外层要剥掉，
     * 但内层花括号要保留（BibTeX 用它来保护大小写）。
     */
    private String evaluateValue(String raw, int line) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String piece : splitTopLevel(raw, '#')) {
            sb.append(evaluateAtom(piece.trim(), line));
        }
        return sb.toString().trim();
    }

    private String evaluateAtom(String atom, int line) {
        if (atom.isEmpty()) {
            return "";
        }
        char first = atom.charAt(0);
        if (first == '{') {
            int end = matchBracket(0, atom, '{', '}');
            if (end == atom.length() - 1) {
                return atom.substring(1, atom.length() - 1);
            }
            // 花括号不配对时容错：去掉首尾即可
            return stripOuter(atom, '{', '}');
        }
        if (first == '"') {
            return stripOuter(atom, '"', '"');
        }
        if (first == '(') {
            return stripOuter(atom, '(', ')');
        }
        // 宏名或数字
        String macro = macros.get(atom.toLowerCase(Locale.ROOT));
        if (macro != null) {
            return macro;
        }
        if (atom.chars().allMatch(Character::isDigit)) {
            return atom;
        }
        // 未定义的宏：BibTeX 会报错，这里按字面量处理并记一条提示，保证不中断导入。
        if (isIdentifier(atom)) {
            warnings.add("第 " + line + " 行：宏 \"" + atom + "\" 未定义，按字面量处理");
        }
        return atom;
    }

    // ================================================================= 扫描工具

    /** 跳过条目之间的空白与 {@code %} 注释 */
    private void skipInBetween() {
        while (pos < src.length()) {
            char c = src.charAt(pos);
            if (Character.isWhitespace(c)) {
                pos++;
            } else if (c == '%') {
                while (pos < src.length() && src.charAt(pos) != '\n') {
                    pos++;
                }
            } else {
                return;
            }
        }
    }

    private int skipSpaces(int from) {
        int i = from;
        while (i < src.length() && Character.isWhitespace(src.charAt(i))) {
            i++;
        }
        return i;
    }

    private String readIdentifier() {
        int start = pos;
        while (pos < src.length()) {
            char c = src.charAt(pos);
            if (Character.isLetterOrDigit(c) || c == '_' || c == '-') {
                pos++;
            } else {
                break;
            }
        }
        return src.substring(start, pos);
    }

    /**
     * 从 {@code openIndex}（指向 {@code open}）出发找配对的 {@code close}，返回其下标；找不到返回 -1。
     * <p>
     * 关键细节：
     * <ul>
     *   <li>反斜杠转义（{@code \{} / {@code \}}）不计入深度；</li>
     *   <li>当 {@code open == '{'} 时，{@code "..."} 内部的括号不计入深度 ——
     *       因为引号串里可以合法出现不平衡的花括号；</li>
     *   <li>当 {@code open == '"'} 时，花括号内的引号不结束字符串。</li>
     * </ul>
     */
    private int matchBracket(int openIndex, char open, char close) {
        return matchBracket(openIndex, src, open, close);
    }

    private static int matchBracket(int openIndex, String text, char open, char close) {
        if (open == '"') {
            for (int i = openIndex + 1; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c == '\\' && isEscapable(peek(text, i + 1))) {
                    i++;
                    continue;
                }
                if (c == '{') {
                    int e = matchBracket(i, text, '{', '}');
                    if (e < 0) {
                        return -1;
                    }
                    i = e;
                    continue;
                }
                if (c == '"') {
                    return i;
                }
            }
            return -1;
        }
        // 花括号/圆括号配对扫描：只看括号深度与转义。
        // 注意这里**不**跟踪双引号——在花括号内部，引号只是普通字符
        // （如 abstract = {他说 "你好" 就走了}），若把它当成字符串边界，
        // 一个落单的引号就会让后面所有括号全部错位。
        int depth = 0;
        for (int i = openIndex; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\' && isEscapable(peek(text, i + 1))) {
                i++; // 跳过被转义的下一个字符
                continue;
            }
            if (c == open) {
                depth++;
            } else if (c == close) {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    /**
     * 该字符是否可以被反斜杠转义。
     * <p>
     * 只把 BibTeX 的元字符（花括号、引号、井号、逗号等）当转义目标；
     * 这样 {@code file = {C:\Users\me\paper.pdf}} 这类 Windows 路径里的反斜杠
     * 就不会被误当成转义符而吃掉后面的字符。
     */
    private static boolean isEscapable(char c) {
        return c == '{' || c == '}' || c == '(' || c == ')' || c == '"'
                || c == '#' || c == '%' || c == '\\' || c == ',' || c == '&'
                || c == '_' || c == '$' || c == '~' || c == '^';
    }

    private static char peek(String text, int index) {
        return index >= 0 && index < text.length() ? text.charAt(index) : '\0';
    }

    /** 在顶层（不在花括号、不在引号内）查找字符 */
    private static int indexOfTopLevel(String text, char target) {
        List<String> parts = splitTopLevel(text, target);
        if (parts.size() <= 1) {
            return -1;
        }
        return parts.get(0).length();
    }

    /**
     * 按顶层分隔符切分：花括号内部与引号内部的分隔符不参与切分。
     * <p>
     * 这是整个解析器最核心的复用点：切条目体的逗号、切值拼接的 {@code #}、
     * 找字段名的等号，全部建立在它之上。
     */
    private static List<String> splitTopLevel(String text, char delimiter) {
        List<String> parts = new ArrayList<>();
        if (text == null) {
            parts.add("");
            return parts;
        }
        int depth = 0;
        boolean inQuote = false;
        int last = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\' && isEscapable(peek(text, i + 1))) {
                i++;
                continue;
            }
            // 只有「不在花括号里」的引号才是字符串边界；花括号内部的引号是普通字符。
            if (depth == 0 && c == '"') {
                inQuote = !inQuote;
                continue;
            }
            if (inQuote) {
                continue;
            }
            if (c == '{' || c == '(') {
                depth++;
            } else if (c == '}' || c == ')') {
                if (depth > 0) {
                    depth--;
                }
            } else if (c == delimiter && depth == 0) {
                parts.add(text.substring(last, i));
                last = i + 1;
            }
        }
        parts.add(text.substring(last));
        return parts;
    }

    private static String stripOuter(String text, char open, char close) {
        if (text.length() >= 2 && text.charAt(0) == open
                && text.charAt(text.length() - 1) == close) {
            return text.substring(1, text.length() - 1);
        }
        return text;
    }

    private static boolean isIdentifier(String text) {
        if (text.isEmpty()) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!Character.isLetterOrDigit(c) && c != '_' && c != '-' && c != '.') {
                return false;
            }
        }
        return true;
    }

    private static String abbreviate(String s) {
        return s.length() <= 40 ? s : s.substring(0, 40) + "...";
    }

    /** 把字符下标换算成行号（从 1 开始），用于错误提示 */
    private int lineOf(int index) {
        int line = 1;
        int limit = Math.min(index, src.length());
        for (int i = 0; i < limit; i++) {
            if (src.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
    }
}
