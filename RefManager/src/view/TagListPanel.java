package view;

import model.Tag;

import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListSelectionModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 标签列表面板（{@code JList}），支持多选后按多个标签联合过滤。
 * <p>
 * <b>为什么用 JList 而不是第二个 JTree？</b>
 * 分组是<b>层次</b>结构（有父子），标签是<b>扁平</b>集合（彼此平等）。
 * 用树展示扁平数据会强加一个并不存在的层级，反而让用户困惑；
 * 列表 + 多选才是标签的正确隐喻。
 */
public class TagListPanel extends JPanel {

    /** 选中标签变化回调 */
    public interface Listener {
        void onTagsSelected(Set<String> tagNames);
    }

    private final DefaultListModel<Tag> model = new DefaultListModel<>();
    private final JList<Tag> list = new JList<>(model);
    private final Listener listener;

    public TagListPanel(Listener listener) {
        super(new BorderLayout());
        this.listener = listener;
        list.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        list.setCellRenderer(new TagCellRenderer());
        list.setFont(UITheme.FONT_BODY);
        list.setFixedCellHeight(24);
        list.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        list.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                listener.onTagsSelected(selectedTags());
            }
        });

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        JButton addButton = new JButton("新建标签");
        JButton clearButton = new JButton("清空选择");
        addButton.addActionListener(e -> {
            String name = JOptionPane.showInputDialog(this, "请输入标签名称：", "新建标签",
                    JOptionPane.PLAIN_MESSAGE);
            if (name != null && !name.isBlank()) {
                createCallback.create(name.trim());
            }
        });
        clearButton.addActionListener(e -> list.clearSelection());
        buttons.add(addButton);
        buttons.add(clearButton);

        add(new JScrollPane(list), BorderLayout.CENTER);
        add(buttons, BorderLayout.SOUTH);
    }

    /** 刷新标签列表；同时按名字保持原有选中项 */
    public void refresh(List<Tag> tags) {
        Set<String> selected = selectedTags();
        model.clear();
        for (Tag tag : tags) {
            model.addElement(tag);
        }
        if (!selected.isEmpty()) {
            for (int i = 0; i < model.size(); i++) {
                if (selected.contains(model.get(i).getName())) {
                    list.addSelectionInterval(i, i);
                }
            }
        }
    }

    /** 当前选中的标签名集合 */
    public Set<String> selectedTags() {
        Set<String> names = new LinkedHashSet<>();
        for (Tag tag : list.getSelectedValuesList()) {
            names.add(tag.getName());
        }
        return names;
    }

    /** 让外部（如菜单）以编程方式选中若干标签 */
    public void setSelectedTags(Set<String> names) {
        list.clearSelection();
        for (int i = 0; i < model.size(); i++) {
            if (names.contains(model.get(i).getName())) {
                list.addSelectionInterval(i, i);
            }
        }
    }

    /** 创建标签的回调（由主窗口注入） */
    public interface CreateCallback {
        void create(String name);
    }

    private CreateCallback createCallback = name -> {
    };

    public void setCreateCallback(CreateCallback callback) {
        this.createCallback = callback;
    }

    /** 每个标签前面画一个小色块，颜色来自标签自身的 color 字段 */
    private static class TagCellRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                      boolean isSelected, boolean cellHasFocus) {
            super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
            if (value instanceof Tag tag) {
                setText(tag.getName());
                setIcon(new ColorDot(tag.toAwtColor()));
            }
            return this;
        }
    }

    /** 极简的圆形色块图标，用 Graphics 画出来（顺带复习教材里的绘图 API） */
    private static class ColorDot implements javax.swing.Icon {
        private final Color color;

        ColorDot(Color color) {
            this.color = color;
        }

        @Override
        public void paintIcon(Component c, java.awt.Graphics g, int x, int y) {
            java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
            g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING,
                    java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(color);
            g2.fillOval(x + 2, y + 4, 10, 10);
            g2.setColor(color.darker());
            g2.drawOval(x + 2, y + 4, 10, 10);
            g2.dispose();
        }

        @Override
        public int getIconWidth() {
            return 16;
        }

        @Override
        public int getIconHeight() {
            return 18;
        }
    }
}
