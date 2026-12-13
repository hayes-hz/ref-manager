package view;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.UIManager;
import java.awt.Color;
import java.awt.Font;

/**
 * 界面主题常量与统一设置。
 * <p>
 * <b>为什么要把颜色、字体、边框收在一起？</b>
 * Swing 默认的 Metal 外观在中文 Windows 上既不好看、字体也偏小。
 * 如果每个面板各写各的字号，改一次风格要翻十几个文件。集中到本类后，
 * 全局改配色只需动这里的一行常量。
 * <p>
 * <b>为什么用「系统外观」而不是自带风格？</b>
 * {@code UIManager.getSystemLookAndFeelClassName()} 会让程序跟随操作系统的
 * 原生控件外观（Windows 上就是 Windows 风格），用户观感更自然；
 * 代价是部分细节（如表格行高）需要手工微调，这也正是本类存在的原因。
 */
public final class UITheme {

    /** 主色调（深蓝，用于标题与选中高亮） */
    public static final Color PRIMARY = new Color(0x1A, 0x53, 0x7E);
    /** 次色调（浅蓝灰，用于面板背景） */
    public static final Color SECONDARY = new Color(0xEC, 0xF1, 0xF6);
    /** 强调色（橙色，用于统计图的柱子） */
    public static final Color ACCENT = new Color(0xE8, 0x8A, 0x2A);
    /** 危险色（红色，用于删除操作） */
    public static final Color DANGER = new Color(0xC0, 0x39, 0x2B);
    /** 正常文本色 */
    public static final Color TEXT = new Color(0x1F, 0x2A, 0x33);
    /** 次要文本色 */
    public static final Color MUTED = new Color(0x6B, 0x7B, 0x8C);

    /** 正文字体：Windows 上优先用微软雅黑，保证中文显示清晰 */
    public static final Font FONT_BODY = pickFont(Font.PLAIN, 14);
    /** 标题字体 */
    public static final Font FONT_TITLE = pickFont(Font.BOLD, 20);
    /** 章节字体 */
    public static final Font FONT_SECTION = pickFont(Font.BOLD, 15);
    /** 小字（状态栏、提示） */
    public static final Font FONT_SMALL = pickFont(Font.PLAIN, 12);
    /** 加粗小字（状态栏里的关键数字） */
    public static final Font FONT_BOLD_SMALL = pickFont(Font.BOLD, 12);
    /** 等宽字体（引用预览、统计图坐标轴） */
    public static final Font FONT_MONO = new Font(Font.MONOSPACED, Font.PLAIN, 14);

    private static final String CHINESE_FAMILY = "Microsoft YaHei";

    private UITheme() {
    }

    /** 挑一个可用的中文字体族，找不到就退回逻辑字体 */
    private static Font pickFont(int style, int size) {
        String[] candidates = {CHINESE_FAMILY, "微软雅黑", "SimHei", "SimSun",
                Font.SANS_SERIF};
        java.util.Set<String> available = new java.util.HashSet<>(
                java.util.Arrays.asList(java.awt.GraphicsEnvironment
                        .getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
        for (String name : candidates) {
            if (available.contains(name)) {
                return new Font(name, style, size);
            }
        }
        return new Font(Font.SANS_SERIF, style, size);
    }

    /**
     * 把全局外观设为系统风格，并把默认字体调大。
     * <p>
     * 必须在创建任何 Swing 组件之前调用，否则部分组件已经用旧字体初始化，改不回来。
     */
    public static void install() {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
            // 系统外观不可用时沿用默认 Metal，不影响功能
        }
        String[] keys = {"Label.font", "Button.font", "TextField.font", "TextArea.font",
                "ComboBox.font", "CheckBox.font", "RadioButton.font", "Menu.font",
                "MenuItem.font", "MenuBar.font", "Table.font", "TableHeader.font",
                "List.font", "Tree.font", "TabbedPane.font", "OptionPane.messageFont",
                "OptionPane.buttonFont", "TitledBorder.font", "ToolTip.font"};
        for (String key : keys) {
            UIManager.put(key, FONT_BODY);
        }
        UIManager.put("Table.rowHeight", 26);
        UIManager.put("Tree.rowHeight", 24);
        UIManager.put("OptionPane.messageForeground", TEXT);
    }

    /** 给组件加上统一的内边距与浅色背景，做成「卡片」效果 */
    public static <T extends JComponent> T card(T component) {
        component.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(0xD3, 0xDC, 0xE3)),
                BorderFactory.createEmptyBorder(8, 10, 8, 10)));
        component.setBackground(Color.WHITE);
        return component;
    }

    /** 生成一个带主色的标题标签 */
    public static JLabel titleLabel(String text) {
        JLabel label = new JLabel(text);
        label.setFont(FONT_TITLE);
        label.setForeground(PRIMARY);
        return label;
    }

    /** 生成一个小号的说明标签 */
    public static JLabel hintLabel(String text) {
        JLabel label = new JLabel(text);
        label.setFont(FONT_SMALL);
        label.setForeground(MUTED);
        return label;
    }
}
