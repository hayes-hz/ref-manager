package view;

import model.BibEntry;
import service.StatsCollector;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.ItemEvent;
import java.awt.event.ItemListener;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 统计分析面板：按年份 / 类型 / 标签 / 第一作者统计并绘制柱状图。
 * <p>
 * <b>课程知识点落点：Graphics 绘图（教材第 9 章实例 DrawCorp / Triangle）。</b>
 * 柱状图完全由 {@link BarChartCanvas#paintComponent(Graphics)} 手工绘制：
 * 画坐标轴用 {@code drawLine}，画柱子用 {@code fillRect}，写文字用 {@code drawString}，
 * 还开了抗锯齿让线条更平滑。这比引入 JFreeChart（第三方库）更符合课程要求，
 * 也更能体现「理解绘图模型」而不是「会调库」。
 * <p>
 * <b>绘图三件套的关系。</b> {@code paintComponent} 是「被系统回调」的，
 * 不是主动调用的。因此这里只做「读当前数据 → 画」这件事，
 * 数据变化时调 {@code repaint()} 请求重绘即可，绝不手工调用 {@code paintComponent}。
 * <p>
 * <b>为什么纵轴刻度要「取整」？</b> 最大值若是 7，直接按 7 等分刻度会出现 1.17 这种
 * 难读的数字。这里把刻度上限向上取整到「好看的数」（5 的倍数），
 * 这是数据可视化里的常规处理。
 */
public class StatsPanel extends JPanel implements ActionListener, ItemListener {

    /** 统计维度 */
    private static final String[] DIMENSIONS = {"按年份", "按类型", "按标签", "按第一作者"};

    private final BarChartCanvas canvas = new BarChartCanvas();
    private final JComboBox<String> dimensionCombo = new JComboBox<>(DIMENSIONS);
    private final JCheckBox showValues = new JCheckBox("显示数值", true);
    private final JCheckBox horizontal = new JCheckBox("横向柱状图", false);
    private final JLabel summaryLabel = new JLabel();
    private final JTextArea detailArea = new JTextArea(6, 24);

    private List<BibEntry> entries = List.of();
    private String currentDimension = DIMENSIONS[0];
    private Map<String, Integer> currentCounts = new LinkedHashMap<>();

    public StatsPanel() {
        super(new BorderLayout());
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        controls.add(new JLabel("统计维度："));
        controls.add(dimensionCombo);
        controls.add(showValues);
        controls.add(horizontal);
        JButton refreshButton = new JButton("刷新统计");
        controls.add(refreshButton);
        controls.add(summaryLabel);

        showValues.setSelected(true);
        dimensionCombo.addItemListener(this);
        showValues.addItemListener(this);
        horizontal.addItemListener(this);
        refreshButton.addActionListener(this);

        detailArea.setEditable(false);
        detailArea.setFont(UITheme.FONT_MONO);
        detailArea.setBackground(new Color(0xFA, 0xFB, 0xFC));
        detailArea.setBorder(BorderFactory.createTitledBorder("明细数据"));

        canvas.setPreferredSize(new Dimension(760, 380));

        add(controls, BorderLayout.NORTH);
        add(canvas, BorderLayout.CENTER);
        add(new JScrollPane(detailArea), BorderLayout.SOUTH);
        refresh();
    }

    /** 换一批数据后重新统计并重绘 */
    public void setEntries(List<BibEntry> entries) {
        this.entries = entries == null ? List.of() : entries;
        refresh();
    }

    /** 依据当前维度重新计算统计结果 */
    public void refresh() {
        currentDimension = (String) dimensionCombo.getSelectedItem();
        currentCounts = switch (currentDimension == null ? "" : currentDimension) {
            case "按类型" -> StatsCollector.byType(entries);
            case "按标签" -> StatsCollector.byTag(entries);
            case "按第一作者" -> StatsCollector.byFirstAuthor(entries);
            default -> StatsCollector.byYear(entries);
        };
        summaryLabel.setText(StatsCollector.summary(entries));
        canvas.setData(currentCounts, currentDimension,
                showValues.isSelected(), horizontal.isSelected());
        detailArea.setText(buildDetailText());
        detailArea.setCaretPosition(0);
    }

    private String buildDetailText() {
        StringBuilder sb = new StringBuilder();
        int max = StatsCollector.maxValue(currentCounts);
        int total = entries.size();
        for (Map.Entry<String, Integer> e : currentCounts.entrySet()) {
            double percent = total == 0 ? 0 : e.getValue() * 100.0 / total;
            sb.append(String.format("%-24s %4d 条   占比 %5.1f%%   %s%n",
                    e.getKey(), e.getValue(), percent, bar(e.getValue(), max)));
        }
        sb.append("─".repeat(64)).append('\n');
        sb.append(StatsCollector.summary(entries)).append('\n');
        if (StatsCollector.countWithoutYear(entries) > 0) {
            sb.append("提示：有 ").append(StatsCollector.countWithoutYear(entries))
                    .append(" 条文献缺少年份，不会出现在「按年份」统计中。\n");
        }
        return sb.toString();
    }

    /** 文本版迷你条形图，用方块字符画，纯文本界面下也能看出分布 */
    private static String bar(int value, int max) {
        if (max <= 0) {
            return "";
        }
        int width = (int) Math.round(value * 30.0 / max);
        return "█".repeat(Math.max(1, width));
    }

    @Override
    public void actionPerformed(ActionEvent e) {
        refresh();
    }

    @Override
    public void itemStateChanged(ItemEvent e) {
        refresh();
    }

    // ------------------------------------------------------------------ 柱状图画布

    /**
     * 柱状图画布。
     * <p>
     * 布局计算全部放在 {@code paintComponent} 里，因为窗口尺寸随时会变，
     * 一旦缓存坐标就会在缩放时画错位置。绘图顺序也有讲究：
     * <b>先画网格线 → 再画柱子 → 最后画文字</b>，这样文字永远压在最上层不会被遮挡。
     */
    private static class BarChartCanvas extends JPanel {

        private Map<String, Integer> data = new LinkedHashMap<>();
        private String dimension = "按年份";
        private boolean showValues = true;
        private boolean horizontal;

        BarChartCanvas() {
            setBackground(Color.WHITE);
            setBorder(BorderFactory.createLineBorder(new Color(0xD3, 0xDC, 0xE3)));
        }

        void setData(Map<String, Integer> data, String dimension,
                     boolean showValues, boolean horizontal) {
            this.data = data == null ? new LinkedHashMap<>() : data;
            this.dimension = dimension;
            this.showValues = showValues;
            this.horizontal = horizontal;
            repaint(); // 请求重绘，而不是直接调用 paintComponent
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                    RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

            int width = getWidth();
            int height = getHeight();

            if (data.isEmpty()) {
                g2.setColor(UITheme.MUTED);
                g2.setFont(UITheme.FONT_SECTION);
                String text = "当前条件下没有可统计的数据";
                FontMetrics fm = g2.getFontMetrics();
                g2.drawString(text, (width - fm.stringWidth(text)) / 2, height / 2);
                g2.dispose();
                return;
            }

            if (horizontal) {
                paintHorizontal(g2, width, height);
            } else {
                paintVertical(g2, width, height);
            }
            g2.dispose();
        }

        /** 竖向柱状图：横轴为分类，纵轴为数量 */
        private void paintVertical(Graphics2D g2, int width, int height) {
            int left = 70;
            int right = 30;
            int top = 46;
            int bottom = 84;
            int plotWidth = Math.max(10, width - left - right);
            int plotHeight = Math.max(10, height - top - bottom);

            int max = niceCeiling(StatsCollector.maxValue(data));
            drawAxes(g2, left, top, plotWidth, plotHeight, max, width, height);

            int n = data.size();
            int slot = plotWidth / Math.max(1, n);
            int barWidth = Math.max(10, (int) (slot * 0.62));

            int index = 0;
            for (Map.Entry<String, Integer> entry : data.entrySet()) {
                int value = entry.getValue();
                int barHeight = (int) Math.round(value * (double) plotHeight / max);
                int x = left + index * slot + (slot - barWidth) / 2;
                int y = top + plotHeight - barHeight;

                g2.setColor(barColor(index));
                g2.fillRect(x, y, barWidth, barHeight);
                g2.setColor(barColor(index).darker());
                g2.setStroke(new BasicStroke(1f));
                g2.drawRect(x, y, barWidth, barHeight);

                if (showValues) {
                    g2.setColor(UITheme.TEXT);
                    g2.setFont(UITheme.FONT_SMALL);
                    String valueText = String.valueOf(value);
                    FontMetrics fm = g2.getFontMetrics();
                    g2.drawString(valueText, x + (barWidth - fm.stringWidth(valueText)) / 2,
                            Math.max(top + 12, y - 4));
                }

                g2.setColor(UITheme.TEXT);
                g2.setFont(UITheme.FONT_SMALL);
                drawRotatedLabel(g2, entry.getKey(), x + barWidth / 2, top + plotHeight + 8,
                        slot - 4);
                index++;
            }
            drawTitle(g2, width, dimension + " 分布（共 " + data.size() + " 个分类）");
        }

        /** 横向柱状图：分类名称在左，长度表示数量 */
        private void paintHorizontal(Graphics2D g2, int width, int height) {
            int left = 150;
            int right = 60;
            int top = 46;
            int bottom = 30;
            int plotWidth = Math.max(10, width - left - right);
            int plotHeight = Math.max(10, height - top - bottom);

            int max = niceCeiling(StatsCollector.maxValue(data));
            drawAxes(g2, left, top, plotWidth, plotHeight, max, width, height);

            int n = data.size();
            int slot = plotHeight / Math.max(1, n);
            int barHeight = Math.max(8, (int) (slot * 0.6));

            int index = 0;
            for (Map.Entry<String, Integer> entry : data.entrySet()) {
                int value = entry.getValue();
                int barWidth = (int) Math.round(value * (double) plotWidth / max);
                int y = top + index * slot + (slot - barHeight) / 2;

                g2.setColor(barColor(index));
                g2.fillRect(left, y, barWidth, barHeight);
                g2.setColor(barColor(index).darker());
                g2.drawRect(left, y, barWidth, barHeight);

                g2.setColor(UITheme.TEXT);
                g2.setFont(UITheme.FONT_SMALL);
                FontMetrics fm = g2.getFontMetrics();
                String label = ellipsize(entry.getKey(), left - 18, fm);
                g2.drawString(label, left - 8 - fm.stringWidth(label), y + barHeight - 2);
                if (showValues) {
                    g2.drawString(String.valueOf(value), left + barWidth + 6,
                            y + barHeight - 2);
                }
                index++;
            }
            drawTitle(g2, width, dimension + " 分布（共 " + data.size() + " 个分类）");
        }

        /** 画坐标轴、刻度线与刻度值（两个方向共用） */
        private void drawAxes(Graphics2D g2, int left, int top, int plotWidth, int plotHeight,
                              int max, int width, int height) {
            g2.setColor(new Color(0x9E, 0xAD, 0xB8));
            g2.setStroke(new BasicStroke(1.4f));
            g2.drawLine(left, top, left, top + plotHeight);
            g2.drawLine(left, top + plotHeight, left + plotWidth, top + plotHeight);

            int ticks = 5;
            g2.setFont(UITheme.FONT_SMALL);
            for (int i = 0; i <= ticks; i++) {
                int value = max * i / ticks;
                int y = top + plotHeight - plotHeight * i / ticks;
                g2.setColor(new Color(0xE3, 0xE9, 0xEE));
                g2.drawLine(left + 1, y, left + plotWidth, y);
                g2.setColor(UITheme.MUTED);
                String text = String.valueOf(value);
                FontMetrics fm = g2.getFontMetrics();
                g2.drawString(text, left - 8 - fm.stringWidth(text), y + 4);
            }
        }

        private void drawTitle(Graphics2D g2, int width, String text) {
            g2.setColor(UITheme.PRIMARY);
            g2.setFont(UITheme.FONT_SECTION);
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(text, (width - fm.stringWidth(text)) / 2, 28);
        }

        /**
         * 斜排分类标签。
         * <p>
         * 年份、标签这类分类名可能较长，横排会互相压住。这里把文字旋转 35°，
         * 靠 {@code Graphics2D.rotate} 完成——这是教材绘图部分「坐标变换」的典型应用。
         */
        private void drawRotatedLabel(Graphics2D g2, String text, int x, int y, int maxWidth) {
            FontMetrics fm = g2.getFontMetrics();
            String label = ellipsize(text, maxWidth * 2, fm);
            java.awt.geom.AffineTransform old = g2.getTransform();
            g2.rotate(Math.toRadians(35), x, y);
            g2.setColor(UITheme.TEXT);
            g2.drawString(label, x, y + fm.getAscent());
            g2.setTransform(old);
        }

        /** 超出宽度的文字用省略号截断 */
        private static String ellipsize(String text, int maxWidth, FontMetrics fm) {
            if (text == null) {
                return "";
            }
            if (fm.stringWidth(text) <= maxWidth) {
                return text;
            }
            String ellipsis = "…";
            int i = text.length();
            while (i > 0 && fm.stringWidth(text.substring(0, i) + ellipsis) > maxWidth) {
                i--;
            }
            return text.substring(0, Math.max(1, i)) + ellipsis;
        }

        /** 刻度上限向上取整到「好看的数」（1/2/5 × 10^n），避免刻度出现小数 */
        private static int niceCeiling(int max) {
            if (max <= 0) {
                return 5;
            }
            int step;
            if (max <= 5) {
                step = 1;
            } else if (max <= 20) {
                step = 5;
            } else if (max <= 100) {
                step = 10;
            } else if (max <= 500) {
                step = 100;
            } else {
                step = 500;
            }
            return ((max + step - 1) / step) * step;
        }

        /** 柱子颜色：按序号在色相环上取色，相邻柱子不会撞色 */
        private static Color barColor(int index) {
            float hue = (0.58f + index * 0.11f) % 1.0f;
            return Color.getHSBColor(hue, 0.55f, 0.82f);
        }
    }
}
