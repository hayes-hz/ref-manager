package view;

import search.SearchCriteria;
import service.RefLibrary;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JTextField;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.ItemEvent;
import java.awt.event.ItemListener;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 检索条件面板（两行：上面是条件、下面是排序）。
 * <p>
 * <b>课程知识点落点：</b>
 * <ul>
 *   <li><b>FlowLayout</b>：两行内容各自用一个 FlowLayout 面板排列。检索条件长度不一，
 *       流式布局会自动换行，窗口拉窄也不会把控件挤没；</li>
 *   <li><b>ActionListener / actionPerformed / getSource</b>：三个按钮（检索、清除、生成引用键）
 *       共用一个 {@code actionPerformed}，靠 {@code e.getSource()} 判断是哪一个被按下；</li>
 *   <li><b>ItemListener / itemStateChanged</b>：复选框、下拉框与单选按钮都是「状态变化」型事件，
 *       必须实现 {@code itemStateChanged} 而不是 {@code actionPerformed}
 *       ——这是第 9 章最容易混淆的两个事件接口；</li>
 *   <li><b>JRadioButton + ButtonGroup</b>：下面的「快速排序」三选一。
 *       <b>三个 JRadioButton 必须放进同一个 ButtonGroup 对象里才能互斥</b>——
 *       不加 ButtonGroup，它们会各自独立地按下/弹起，用户可以同时选中三个，
 *       排序方式就无从判断了。这正是课件里「两个单选按钮要实现互斥，关键是加入
 *       ButtonGroup」那句话的落点。</li>
 * </ul>
 * <p>
 * <b>设计要点：面板自己不查数据。</b> 它只负责把界面上的值读成一个
 * {@link SearchCriteria} 对象，然后回调 {@link Listener#onCriteriaChanged()}。
 * 真正的检索交给 {@code search.SearchEngine}，面板因此可以独立复用与测试。
 * <p>
 * <b>两套排序控件如何共存？</b>「快速排序」单选组是三个常用预设
 * （时间升序 / 时间降序 / 标题升序），「排序字段」下拉框可以选到引擎支持的
 * 全部字段（年份 / 标题 / 作者 / 类型 / 引用键 / 期刊）。
 * 两者的关系是：点单选组会同步下拉框与方向；反之，若用户在下拉框里选了一个
 * 单选组表达不了的组合，就把单选组的选中态清掉（{@code clearSelection}），
 * 避免界面上出现「显示的是 A、实际生效的是 B」的假象。
 */
public class SearchPanel extends JPanel implements ActionListener, ItemListener {

    /** 条件变化回调 */
    public interface Listener {
        /** 用户改动了检索条件（点按钮、敲回车、勾复选框、切下拉框、切单选按钮） */
        void onCriteriaChanged();
    }

    private final RefLibrary library;
    private final Listener listener;
    private final SearchCriteria criteria = new SearchCriteria();

    private final JTextField keywordField = new JTextField(16);
    private final JCheckBox scopeTitle = new JCheckBox("标题");
    private final JCheckBox scopeAuthor = new JCheckBox("作者");
    private final JCheckBox scopeYear = new JCheckBox("年份");
    private final JCheckBox scopeTag = new JCheckBox("标签");
    private final JCheckBox requirePdf = new JCheckBox("仅含 PDF");
    private final JComboBox<String> typeCombo = new JComboBox<>();
    private final JTextField yearFromField = new JTextField(5);
    private final JTextField yearToField = new JTextField(5);
    private final JButton searchButton = new JButton("检索");
    private final JButton clearButton = new JButton("清除");
    private final JButton generateKeyButton = new JButton("生成引用键");

    // ---- 第二行：排序方向（JRadioButton + ButtonGroup）----
    private final JRadioButton sortTimeAsc = new JRadioButton("时间升序");
    private final JRadioButton sortTimeDesc = new JRadioButton("时间降序", true);
    private final JRadioButton sortTitleAsc = new JRadioButton("标题升序");
    private final ButtonGroup sortGroup = new ButtonGroup();
    private final JComboBox<String> sortCombo = new JComboBox<>(
            new String[]{"年份", "标题", "作者", "类型", "引用键", "期刊"});

    /** 排序方向：由单选组驱动，下拉框只改字段不改方向 */
    private boolean ascending;
    /** 防止「单选组 → 下拉框 → 单选组」互相触发造成递归 */
    private boolean syncing;

    /** 类型下拉的显示名 → BibTeX 类型名 */
    private final Map<String, String> typeLabels = new LinkedHashMap<>();

    public SearchPanel(RefLibrary library, Listener listener) {
        this.library = library;
        this.listener = listener;
        setLayout(new BorderLayout());
        setBackground(UITheme.SECONDARY);
        setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        build();
    }

    private void build() {
        typeLabels.put("全部类型", "");
        typeLabels.put("期刊论文 article", "article");
        typeLabels.put("专著 book", "book");
        typeLabels.put("会议论文 inproceedings", "inproceedings");
        typeLabels.put("学位论文 thesis", "phdthesis");
        typeLabels.put("技术报告 techreport", "techreport");
        typeLabels.put("其它 misc", "misc");
        for (String label : typeLabels.keySet()) {
            typeCombo.addItem(label);
        }
        // 先在没有任何监听器的情况下把初值摆好，避免构造期间触发回调
        sortCombo.setSelectedItem("年份");
        ascending = false;

        add(buildConditionRow(), BorderLayout.NORTH);
        add(buildSortRow(), BorderLayout.SOUTH);
    }

    /** 第一行：关键字、检索范围、类型、年份区间、按钮 */
    private JPanel buildConditionRow() {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        row.setBackground(UITheme.SECONDARY);
        row.add(new JLabel("关键字："));
        row.add(keywordField);
        row.add(searchButton);
        row.add(clearButton);
        row.add(new JLabel("　范围："));
        row.add(scopeTitle);
        row.add(scopeAuthor);
        row.add(scopeYear);
        row.add(scopeTag);
        row.add(new JLabel("　类型："));
        row.add(typeCombo);
        row.add(new JLabel("　年份："));
        row.add(yearFromField);
        row.add(new JLabel("-"));
        row.add(yearToField);
        row.add(requirePdf);
        row.add(generateKeyButton);

        keywordField.setToolTipText("多个关键字用空格分隔，取「与」关系；按回车可直接检索");
        searchButton.setToolTipText("按当前条件检索");
        clearButton.setToolTipText("清空全部条件，恢复显示全部文献");
        generateKeyButton.setToolTipText("为缺少引用键的条目自动生成 作者+年份+标题首词");

        keywordField.addActionListener(this);
        searchButton.addActionListener(this);
        clearButton.addActionListener(this);
        generateKeyButton.addActionListener(this);
        typeCombo.addItemListener(this);
        requirePdf.addItemListener(this);
        for (JCheckBox box : new JCheckBox[]{scopeTitle, scopeAuthor, scopeYear, scopeTag}) {
            box.addItemListener(this);
        }
        scopeTitle.setBackground(UITheme.SECONDARY);
        scopeAuthor.setBackground(UITheme.SECONDARY);
        scopeYear.setBackground(UITheme.SECONDARY);
        scopeTag.setBackground(UITheme.SECONDARY);
        requirePdf.setBackground(UITheme.SECONDARY);
        return row;
    }

    /**
     * 第二行：排序（单选组 + 字段下拉）。
     * <p>
     * 三个 JRadioButton 全部 {@code sortGroup.add(...)} 进同一个 ButtonGroup，
     * 并各自 {@code addItemListener(this)} 复用本面板的监视器——
     * 不需要为每个按钮写一个匿名内部类，靠 {@code e.getSource()} 就能分辨。
     */
    private JPanel buildSortRow() {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        row.setBackground(UITheme.SECONDARY);
        row.add(new JLabel("快速排序："));
        for (JRadioButton radio : new JRadioButton[]{sortTimeAsc, sortTimeDesc, sortTitleAsc}) {
            radio.setBackground(UITheme.SECONDARY);
            radio.addItemListener(this);
            sortGroup.add(radio);
        }
        sortTimeAsc.setToolTipText("按发表年份从早到晚排列");
        sortTimeDesc.setToolTipText("按发表年份从晚到早排列（默认）");
        sortTitleAsc.setToolTipText("按标题字母升序排列");
        row.add(sortTimeAsc);
        row.add(sortTimeDesc);
        row.add(sortTitleAsc);
        row.add(new JLabel("　排序字段："));
        sortCombo.addItemListener(this);
        row.add(sortCombo);
        row.add(UITheme.hintLabel("（单选组是常用预设；下拉框可选到引擎支持的全部字段）"));
        return row;
    }

    /**
     * 事件处理：把界面控件的当前值「抄」进 {@link SearchCriteria}。
     * <p>
     * 把「读控件 → 填条件」抽成 {@link #collect()} 而不是在每个事件里重复写，
     * 是避免「改了复选框却忘了同步某个字段」这类低级错误的关键。
     */
    @Override
    public void actionPerformed(ActionEvent e) {
        Object source = e.getSource();
        if (source == clearButton) {
            clearAll();
            return;
        }
        if (source == generateKeyButton) {
            int n = library.assignCitationKeys();
            javax.swing.JOptionPane.showMessageDialog(this,
                    n > 0 ? "已为 " + n + " 条文献生成引用键。" : "所有条目都已有引用键，无需生成。",
                    "生成引用键", javax.swing.JOptionPane.INFORMATION_MESSAGE);
            listener.onCriteriaChanged();
            return;
        }
        // 检索按钮与关键字回车走同一条路径
        collect();
        listener.onCriteriaChanged();
    }

    /**
     * 状态变化事件（复选框 / 下拉框 / 单选按钮）。
     * <p>
     * <b>单选按钮为什么要判断 {@code SELECTED}？</b>
     * 点一个新选项时，Swing 会发两个事件：旧按钮的 {@code DESELECTED} 与新按钮的
     * {@code SELECTED}。若不做判断，同一个动作会被处理两次（虽然结果一样，
     * 但会白跑两遍检索）。这里只响应 {@code SELECTED}。
     */
    @Override
    public void itemStateChanged(ItemEvent e) {
        if (syncing) {
            return;
        }
        Object source = e.getSource();
        if (e.getStateChange() == ItemEvent.SELECTED) {
            if (source == sortTimeAsc) {
                applySortPreset("年份", true);
            } else if (source == sortTimeDesc) {
                applySortPreset("年份", false);
            } else if (source == sortTitleAsc) {
                applySortPreset("标题", true);
            }
        }
        if (source == sortCombo && e.getStateChange() == ItemEvent.SELECTED) {
            // 用户手选字段：若这组「字段 + 方向」不被任何预设表达，就清空单选组，
            // 避免界面显示的选中项与实际生效的排序不一致。
            String field = sortFieldOf((String) sortCombo.getSelectedItem());
            boolean matchesPreset = field.equals("year")
                    || (field.equals("title") && ascending);
            if (!matchesPreset) {
                syncing = true;
                try {
                    sortGroup.clearSelection();
                } finally {
                    syncing = false;
                }
            }
        }
        collect();
        listener.onCriteriaChanged();
    }

    /** 应用一个「快速排序」预设：同步字段下拉框与方向 */
    private void applySortPreset(String comboLabel, boolean asc) {
        syncing = true;
        try {
            sortCombo.setSelectedItem(comboLabel);
            ascending = asc;
        } finally {
            syncing = false;
        }
    }

    /** 读取全部控件并填充检索条件对象 */
    public SearchCriteria collect() {
        criteria.setKeyword(keywordField.getText());
        criteria.setScope(SearchCriteria.Scope.TITLE, scopeTitle.isSelected());
        criteria.setScope(SearchCriteria.Scope.AUTHOR, scopeAuthor.isSelected());
        criteria.setScope(SearchCriteria.Scope.YEAR, scopeYear.isSelected());
        criteria.setScope(SearchCriteria.Scope.TAG, scopeTag.isSelected());

        // 范围复选框按「追加」语义处理：由 collect 每次重建，避免残留上一次的勾选
        criteria.getScopes().remove(SearchCriteria.Scope.ALL);
        if (criteria.getScopes().isEmpty()) {
            criteria.getScopes().add(SearchCriteria.Scope.ALL);
        }

        String type = typeLabels.get((String) typeCombo.getSelectedItem());
        criteria.getTypes().clear();
        if (type != null && !type.isEmpty()) {
            criteria.getTypes().add(type);
        }
        criteria.setYearFrom(parseInt(yearFromField.getText()));
        criteria.setYearTo(parseInt(yearToField.getText()));
        criteria.setRequirePdf(requirePdf.isSelected());
        criteria.setSortField(sortFieldOf((String) sortCombo.getSelectedItem()));
        criteria.setAscending(ascending);
        return criteria;
    }

    private static String sortFieldOf(String label) {
        if (label == null) {
            return "year";
        }
        return switch (label) {
            case "标题" -> "title";
            case "作者" -> "author";
            case "类型" -> "type";
            case "引用键" -> "key";
            case "期刊" -> "journal";
            default -> "year";
        };
    }

    private static int parseInt(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** 清空全部条件并触发一次刷新 */
    public void clearAll() {
        syncing = true;
        try {
            keywordField.setText("");
            scopeTitle.setSelected(false);
            scopeAuthor.setSelected(false);
            scopeYear.setSelected(false);
            scopeTag.setSelected(false);
            requirePdf.setSelected(false);
            typeCombo.setSelectedIndex(0);
            yearFromField.setText("");
            yearToField.setText("");
            sortCombo.setSelectedItem("年份");
            ascending = false;
            sortTimeDesc.setSelected(true);
        } finally {
            syncing = false;
        }
        criteria.reset();
        listener.onCriteriaChanged();
    }

    /** 供菜单「检索 → 聚焦关键字」调用 */
    public void focusKeyword() {
        keywordField.requestFocusInWindow();
        keywordField.selectAll();
    }

    /** 供菜单设置关键字（如点标签树时按标签过滤） */
    public void setKeyword(String keyword) {
        keywordField.setText(keyword == null ? "" : keyword);
    }

    public SearchCriteria getCriteria() {
        return criteria;
    }
}
