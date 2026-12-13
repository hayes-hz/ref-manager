package view;

import model.BibEntry;

import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.util.ArrayList;
import java.util.List;

/**
 * 文献条目主表格（JTable + JScrollPane）。
 * <p>
 * <b>课程知识点落点：JTable、JScrollPane、MVC。</b>
 * 表格是「模型驱动」的：{@link EntryTableModel} 只提供数据，
 * {@code JTable} 负责渲染与交互，本面板负责两者之间的装配。
 * 数据一变就调 {@code fireTableDataChanged()}，界面自动重绘，不需要手工刷新单元格。
 * <p>
 * <b>为什么自定义 TableModel 而不用 DefaultTableModel？</b>
 * {@code DefaultTableModel} 只存 {@code Object[][]}，拿回选中行时只能得到字符串，
 * 还得反查是哪条文献。自定义模型可以直接用行号取回 {@link BibEntry}，
 * 后续「编辑」「删除」「生成引用」都只需要 {@code getSelectedEntry()} 一句话。
 * <p>
 * <b>排序。</b> 用 {@code TableRowSorter} 实现点击表头排序，它在「视图行号」与
 * 「模型行号」之间自动做映射，因此排序后再取选中行依然拿到正确的数据。
 */
public class EntryTablePanel extends JPanel {

    /** 表格列定义：标题 + 取值方式 */
    private static final String[] COLUMNS = {
            "引用键", "类型", "标题", "作者", "年份", "期刊 / 会议", "标签", "PDF"};

    private final EntryTableModel model = new EntryTableModel();
    private final JTable table = new JTable(model);
    private final TableRowSorter<EntryTableModel> sorter = new TableRowSorter<>(model);

    public EntryTablePanel() {
        super(new BorderLayout());
        table.setRowSorter(sorter);
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);
        table.setFillsViewportHeight(true);
        table.setShowGrid(true);
        table.setGridColor(new Color(0xE2, 0xE8, 0xED));
        table.getTableHeader().setReorderingAllowed(false);
        table.setFont(UITheme.FONT_BODY);
        table.setAutoCreateRowSorter(false);

        // 年份列右对齐，符合阅读习惯
        DefaultTableCellRenderer rightRenderer = new DefaultTableCellRenderer();
        rightRenderer.setHorizontalAlignment(javax.swing.SwingConstants.RIGHT);
        table.getColumnModel().getColumn(4).setCellRenderer(rightRenderer);

        // PDF 列用绿点/灰点表示有无，比 "true/false" 直观
        table.getColumnModel().getColumn(7).setCellRenderer(new PdfCellRenderer());

        setColumnWidths();
        add(new JScrollPane(table), BorderLayout.CENTER);
    }

    private void setColumnWidths() {
        int[] widths = {170, 90, 320, 200, 60, 200, 140, 50};
        for (int i = 0; i < widths.length && i < table.getColumnModel().getColumnCount(); i++) {
            TableColumn column = table.getColumnModel().getColumn(i);
            column.setPreferredWidth(widths[i]);
        }
    }

    /** 刷新表格数据 */
    public void setEntries(List<BibEntry> entries) {
        model.setEntries(entries);
    }

    public List<BibEntry> getEntries() {
        return model.getEntries();
    }

    /** 当前选中的条目（多条时返回第一条），未选中返回 null */
    public BibEntry getSelectedEntry() {
        int row = table.getSelectedRow();
        if (row < 0) {
            return null;
        }
        return model.getEntry(table.convertRowIndexToModel(row));
    }

    /** 当前选中的全部条目，已经过「视图行号 → 模型行号」换算，排序后依然正确 */
    public List<BibEntry> getSelectedEntries() {
        List<BibEntry> selected = new ArrayList<>();
        for (int viewRow : table.getSelectedRows()) {
            selected.add(model.getEntry(table.convertRowIndexToModel(viewRow)));
        }
        return selected;
    }

    public JTable getTable() {
        return table;
    }

    /** 选中行变化时通知外部（用于联动右侧详情面板） */
    public void addSelectionListener(Runnable callback) {
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                callback.run();
            }
        });
    }

    /** 让指定条目滚动到可见位置并选中 */
    public void selectEntry(BibEntry entry) {
        int index = model.getEntries().indexOf(entry);
        if (index < 0) {
            return;
        }
        int viewRow = table.convertRowIndexToView(index);
        if (viewRow >= 0) {
            table.setRowSelectionInterval(viewRow, viewRow);
            table.scrollRectToVisible(table.getCellRect(viewRow, 0, true));
        }
    }

    // ------------------------------------------------------------------ 表格模型

    /**
     * 表格数据模型。
     * <p>
     * 只暴露「读」接口，写入统一走 {@code setEntries}——
     * 这样表格永远不会和数据源（RefLibrary 的列表）产生两份副本而互相打架。
     */
    private static class EntryTableModel extends AbstractTableModel {

        private List<BibEntry> entries = new ArrayList<>();

        void setEntries(List<BibEntry> entries) {
            this.entries = entries == null ? new ArrayList<>() : entries;
            fireTableDataChanged();
        }

        List<BibEntry> getEntries() {
            return entries;
        }

        BibEntry getEntry(int row) {
            return row >= 0 && row < entries.size() ? entries.get(row) : null;
        }

        @Override
        public int getRowCount() {
            return entries.size();
        }

        @Override
        public int getColumnCount() {
            return COLUMNS.length;
        }

        @Override
        public String getColumnName(int column) {
            return COLUMNS[column];
        }

        @Override
        public Class<?> getColumnClass(int columnIndex) {
            return columnIndex == 4 ? Integer.class : String.class;
        }

        @Override
        public boolean isCellEditable(int rowIndex, int columnIndex) {
            return false;
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            BibEntry entry = getEntry(rowIndex);
            if (entry == null) {
                return "";
            }
            return switch (columnIndex) {
                case 0 -> entry.getCitationKey();
                case 1 -> entry.getEntryType();
                case 2 -> export.ReferenceFormatter.clean(entry.getTitle());
                case 3 -> entry.getAuthorDisplay();
                case 4 -> entry.getYear();
                case 5 -> export.ReferenceFormatter.clean(entry.getJournal());
                case 6 -> String.join(", ", entry.getTags());
                case 7 -> entry.hasField("file") ? "有" : "—";
                default -> "";
            };
        }
    }

    /** PDF 列的彩色标记渲染器 */
    private static class PdfCellRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus,
                    row, column);
            setHorizontalAlignment(javax.swing.SwingConstants.CENTER);
            if (!isSelected) {
                setForeground("有".equals(value) ? new Color(0x1E, 0x8E, 0x3E) : UITheme.MUTED);
            }
            return c;
        }
    }
}
