package parser;

/**
 * BibTeX 解析异常。
 * <p>
 * 之所以单独定义而不是直接抛 {@code RuntimeException}，是因为调用方（导入流程）
 * 需要区分「文件里有语法错误」与「IO 失败」两种情况，前者可以只跳过出错的那一条
 * 条目继续解析后面的内容，后者只能整份文件放弃。
 * <p>
 * 异常里携带 {@link #getLine()}，界面上就能提示「第 37 行附近的花括号没有闭合」，
 * 而不是丢一句无用的「解析失败」。
 */
public class BibTeXParseException extends RuntimeException {

    private final int line;

    public BibTeXParseException(String message, int line) {
        super(message + "（第 " + line + " 行附近）");
        this.line = line;
    }

    public int getLine() {
        return line;
    }
}
