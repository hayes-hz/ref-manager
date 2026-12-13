package view;

import model.BibEntry;
import model.Collection;
import model.Tag;
import service.RefLibrary;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.GridLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.ItemEvent;
import java.awt.event.ItemListener;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 条目编辑对话框（新增 / 修改共用）。
 * <p>
 * <b>课程知识点落点：</b>
 * <ul>
 *   <li><b>JDialog</b>：模式对话框，打开期间主窗口不可操作，避免「编辑到一半主界面被改」；</li>
 *   <li><b>JTabbedPane</b>：把十几个字段分到「基本信息 / 摘要与笔记 / 关联文件」三页，
 *       避免一个超长表单；</li>
 *   <li><b>GridLayout</b>：表单按「标签-输入框」两列对齐排布；</li>
 *   <li><b>JComboBox + ItemListener</b>：切换条目类型时联动更新「文献类型标志」提示；</li>
 *   <li><b>JTextArea + JScrollPane</b>：摘要与笔记是多行文本；</li>
 *   <li><b>ActionListener + getSource</b>：保存 / 取消 / 校验 / 浏览 / 重新生成引用键
 *       五个按钮共享一个监听器；</li>
 *   <li><b>JOptionPane.showMessageDialog</b>：字段校验失败时提示具体原因。</li>
 * </ul>
 * <p>
 * <b>设计要点：编辑副本，取消即丢弃。</b>
 * 对话框打开时先 {@code entry.copy()} 一份工作副本，所有输入都写进副本；
 * 只有点了「保存」才把副本内容写回原对象（由主窗口调用 {@code library.updateEntry}）。
 * 用户点「取消」或直接关窗口时，原数据毫发无损——这是编辑类对话框的标准做法，
 * 也是「值语义」思想的体现。
 */
public class EntryEditDialog extends JDialog implements ActionListener, ItemListener {

    /** 可选的条目类型 */
    private static final String[] ENTRY_TYPES = {
            "article", "book", "inproceedings", "incollection", "phdthesis",
            "mastersthesis", "techreport", "misc", "online"};

    private final RefLibrary library;
    /** 工作副本：对话框里改的一直是它 */
    private final BibEntry working;
    private final boolean creating;
    private boolean saved;

    private final JTextField keyField = new JTextField(24);
    private final JComboBox<String> typeCombo = new JComboBox<>(ENTRY_TYPES);
    private final JLabel typeHintLabel = new JLabel();
    private final JTextField titleField = new JTextField(24);
    private final JTextField authorField = new JTextField(24);
    private final JTextField yearField = new JTextField(24);
    private final JTextField journalField = new JTextField(24);
    private final JTextField volumeField = new JTextField(24);
    private final JTextField numberField = new JTextField(24);
    private final JTextField pagesField = new JTextField(24);
    private final JTextField doiField = new JTextField(24);
    private final JTextField urlField = new JTextField(24);
    private final JTextField publisherField = new JTextField(24);
    private final JTextField schoolField = new JTextField(24);

    private final JTextArea abstractArea = new JTextArea(10, 40);
    private final JTextArea noteArea = new JTextArea(6, 40);

    private final JTextField fileField = new JTextField(24);
    private final DefaultListModel<String> tagModel = new DefaultListModel<>();
    private final JList<String> tagList = new JList<>(tagModel);
    private final JTextField newTagField = new JTextField(12);
    private final DefaultListModel<Collection> collectionModel = new DefaultListModel<>();
    private final JList<Collection> collectionList = new JList<>(collectionModel);

    // 按钮提升为字段，便于在 actionPerformed 里用 e.getSource() 判断事件源
    private final JButton browseButton = new JButton("浏览…");
    private final JButton openButton = new JButton("打开");
    private final JButton clearFileButton = new JButton("解除关联");
    private final JButton addTagButton = new JButton("添加标签");
    private final JButton regenerateButton = new JButton("重新生成引用键");
    private final JButton validateButton = new JButton("校验字段");
    private final JButton saveButton = new JButton("保存");
    private final JButton cancelButton = new JButton("取消");

    private EntryEditDialog(Component parent, RefLibrary library, BibEntry source, boolean creating) {
        super(parent instanceof Frame ? (Frame) parent : null,
                creating ? "新增文献条目" : "编辑文献条目", true);
        this.library = library;
        this.creating = creating;
        this.working = source == null ? new BibEntry() : source.copy();
        buildUi();
        fillFromEntry();
        pack();
        setSize(Math.max(720, getWidth()), Math.max(520, getHeight()));
        setLocationRelativeTo(parent);
    }

    /**
     * 弹出对话框。
     *
     * @return 用户点了保存并校验通过时返回被编辑的条目，否则返回 {@code null}
     */
    public static BibEntry showDialog(Component parent, RefLibrary library, BibEntry entry) {
        EntryEditDialog dialog = new EntryEditDialog(parent, library, entry, entry == null);
        dialog.setVisible(true);
        return dialog.saved ? dialog.working : null;
    }

    // ------------------------------------------------------------------ 界面搭建

    private void buildUi() {
        setLayout(new BorderLayout());
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("基本信息", buildBasicTab());
        tabs.addTab("摘要与笔记", buildTextTab());
        tabs.addTab("关联文件与标签", buildRelationTab());

        add(tabs, BorderLayout.CENTER);
        add(buildButtonBar(), BorderLayout.SOUTH);
    }

    /** 基本信息页：GridLayout 两列表单 */
    private JPanel buildBasicTab() {
        JPanel form = new JPanel(new GridLayout(0, 2, 10, 8));
        form.setBorder(BorderFactory.createEmptyBorder(14, 16, 14, 16));
        addRow(form, "引用键：", keyField);
        addRow(form, "条目类型：", typeCombo);
        form.add(new JLabel(""));
        form.add(typeHintLabel);
        addRow(form, "标题：", titleField);
        addRow(form, "作者：", authorField);
        addRow(form, "年份：", yearField);
        addRow(form, "期刊 / 会议名：", journalField);
        addRow(form, "卷：", volumeField);
        addRow(form, "期：", numberField);
        addRow(form, "页码：", pagesField);
        addRow(form, "DOI：", doiField);
        addRow(form, "URL：", urlField);
        addRow(form, "出版社：", publisherField);
        addRow(form, "学校（学位论文）：", schoolField);

        authorField.setToolTipText("多个作者用 and 连接，例如：Zhang, San and Li, Si");
        typeCombo.addItemListener(this);

        JPanel wrapper = new JPanel(new BorderLayout());
        wrapper.add(form, BorderLayout.NORTH);
        return wrapper;
    }

    private void addRow(JPanel form, String label, Component field) {
        form.add(new JLabel(label));
        form.add(field);
    }

    /** 摘要与笔记页：两个 JTextArea，各自放在 JScrollPane 里 */
    private JPanel buildTextTab() {
        JPanel panel = new JPanel(new BorderLayout(6, 6));
        panel.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
        abstractArea.setLineWrap(true);
        abstractArea.setWrapStyleWord(true);
        noteArea.setLineWrap(true);
        noteArea.setWrapStyleWord(true);

        JPanel abstractPanel = new JPanel(new BorderLayout());
        abstractPanel.setBorder(BorderFactory.createTitledBorder("摘要"));
        abstractPanel.add(new JScrollPane(abstractArea), BorderLayout.CENTER);

        JPanel notePanel = new JPanel(new BorderLayout());
        notePanel.setBorder(BorderFactory.createTitledBorder("阅读笔记"));
        notePanel.add(new JScrollPane(noteArea), BorderLayout.CENTER);

        panel.add(abstractPanel, BorderLayout.CENTER);
        panel.add(notePanel, BorderLayout.SOUTH);
        return panel;
    }

    /** 关联页：PDF 路径 + 标签多选 + 分组多选 */
    private JPanel buildRelationTab() {
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));

        JPanel filePanel = new JPanel(new BorderLayout(6, 0));
        filePanel.setBorder(BorderFactory.createTitledBorder("关联 PDF 文件"));
        browseButton.addActionListener(this);
        openButton.addActionListener(this);
        clearFileButton.addActionListener(this);
        JPanel fileButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        fileButtons.add(browseButton);
        fileButtons.add(openButton);
        fileButtons.add(clearFileButton);
        filePanel.add(fileField, BorderLayout.CENTER);
        filePanel.add(fileButtons, BorderLayout.EAST);

        tagList.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        for (Tag tag : library.getTags()) {
            tagModel.addElement(tag.getName());
        }
        collectionList.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        for (Collection c : library.getCollections()) {
            collectionModel.addElement(c);
        }

        JPanel tagPanel = new JPanel(new BorderLayout(6, 6));
        tagPanel.setBorder(BorderFactory.createTitledBorder("标签（可多选）"));
        tagPanel.add(new JScrollPane(tagList), BorderLayout.CENTER);
        JPanel tagAddPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        addTagButton.addActionListener(this);
        tagAddPanel.add(newTagField);
        tagAddPanel.add(addTagButton);
        tagPanel.add(tagAddPanel, BorderLayout.SOUTH);

        JPanel collectionPanel = new JPanel(new BorderLayout());
        collectionPanel.setBorder(BorderFactory.createTitledBorder("所属分组（可多选）"));
        collectionPanel.add(new JScrollPane(collectionList), BorderLayout.CENTER);

        JPanel middle = new JPanel(new GridLayout(1, 2, 10, 0));
        middle.add(tagPanel);
        middle.add(collectionPanel);

        panel.add(filePanel, BorderLayout.NORTH);
        panel.add(middle, BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildButtonBar() {
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        bar.setBackground(UITheme.SECONDARY);
        saveButton.setToolTipText("校验通过后保存");
        regenerateButton.addActionListener(this);
        validateButton.addActionListener(this);
        saveButton.addActionListener(this);
        cancelButton.addActionListener(this);
        bar.add(regenerateButton);
        bar.add(validateButton);
        bar.add(saveButton);
        bar.add(cancelButton);
        getRootPane().setDefaultButton(saveButton);
        return bar;
    }

    // ------------------------------------------------------------------ 数据绑定

    /** 把条目内容填进控件 */
    private void fillFromEntry() {
        keyField.setText(working.getCitationKey());
        typeCombo.setSelectedItem(working.getEntryType());
        if (typeCombo.getSelectedIndex() < 0) {
            typeCombo.setSelectedItem("misc");
        }
        titleField.setText(working.getTitle());
        authorField.setText(working.getAuthorField());
        yearField.setText(working.getYear() > 0 ? String.valueOf(working.getYear()) : "");
        journalField.setText(working.getField("journal"));
        volumeField.setText(working.getField("volume"));
        numberField.setText(working.getField("number"));
        pagesField.setText(working.getField("pages"));
        doiField.setText(working.getDoi());
        urlField.setText(working.getField("url"));
        publisherField.setText(working.getField("publisher"));
        schoolField.setText(working.getField("school"));
        abstractArea.setText(working.getAbstractText());
        noteArea.setText(working.getNote());
        fileField.setText(working.getFilePath());

        for (int i = 0; i < tagModel.size(); i++) {
            if (working.getTags().contains(tagModel.get(i))) {
                tagList.addSelectionInterval(i, i);
            }
        }
        for (int i = 0; i < collectionModel.size(); i++) {
            Long id = collectionModel.get(i).getId();
            if (id != null && working.getCollectionIds().contains(id)) {
                collectionList.addSelectionInterval(i, i);
            }
        }
        updateTypeHint();
    }

    /** 把控件内容写回工作副本 */
    private void collectToEntry() {
        working.setCitationKey(keyField.getText().trim());
        working.setEntryType((String) typeCombo.getSelectedItem());
        working.setTitle(titleField.getText().trim());
        working.setAuthorField(authorField.getText().trim());
        int year = parseInt(yearField.getText());
        working.setYear(year);
        setOrRemove("journal", journalField.getText());
        setOrRemove("volume", volumeField.getText());
        setOrRemove("number", numberField.getText());
        setOrRemove("pages", pagesField.getText());
        setOrRemove("doi", doiField.getText());
        setOrRemove("url", urlField.getText());
        setOrRemove("publisher", publisherField.getText());
        setOrRemove("school", schoolField.getText());
        setOrRemove("abstract", abstractArea.getText());
        setOrRemove("note", noteArea.getText());
        setOrRemove("file", fileField.getText());

        Set<String> tags = new LinkedHashSet<>(tagList.getSelectedValuesList());
        working.getTags().clear();
        tags.forEach(working::addTag);

        working.clearCollections();
        for (Collection c : collectionList.getSelectedValuesList()) {
            working.addCollectionId(c.getId());
        }
    }

    private void setOrRemove(String field, String value) {
        if (value == null || value.trim().isEmpty()) {
            working.removeField(field);
        } else {
            working.setField(field, value.trim());
        }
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

    /** 类型改变时更新提示文字（ItemListener 的联动效果） */
    private void updateTypeHint() {
        String type = (String) typeCombo.getSelectedItem();
        String hint = switch (type == null ? "" : type) {
            case "article" -> "期刊论文：建议填写「期刊名 / 卷 / 期 / 页码」";
            case "book", "incollection" -> "专著：建议填写「出版社」";
            case "inproceedings" -> "会议论文：把会议名填进「期刊 / 会议名」或 booktitle";
            case "phdthesis", "mastersthesis" -> "学位论文：建议填写「学校」";
            case "techreport" -> "技术报告：建议填写「机构」";
            default -> "其它类型：至少填写标题与年份以便统计";
        };
        typeHintLabel.setText(hint);
        typeHintLabel.setFont(UITheme.FONT_SMALL);
        typeHintLabel.setForeground(UITheme.MUTED);
    }

    // ------------------------------------------------------------------ 事件

    /**
     * 按钮点击统一入口。
     * <p>
     * <b>课程知识点：{@code e.getSource()} 判断事件源。</b>
     * 五个按钮只注册同一个监听器（{@code addActionListener(this)}），
     * 在方法里用 {@code getSource()} 分辨是哪一个被按下——
     * 这正是第 9 章讲的事件处理三要素（事件源 → 监视器 → 接口）的标准写法。
     */
    @Override
    public void actionPerformed(ActionEvent e) {
        Object source = e.getSource();
        if (source == browseButton) {
            browseForPdf();
        } else if (source == openButton) {
            openPdf();
        } else if (source == clearFileButton) {
            fileField.setText("");
        } else if (source == addTagButton) {
            addNewTag();
        } else if (source == regenerateButton) {
            regenerateKey();
        } else if (source == validateButton) {
            List<String> problems = validateFields();
            if (problems.isEmpty()) {
                JOptionPane.showMessageDialog(this, "字段校验通过，没有发现问题。",
                        "校验结果", JOptionPane.INFORMATION_MESSAGE);
            } else {
                JOptionPane.showMessageDialog(this, String.join("\n", problems),
                        "字段校验发现问题", JOptionPane.WARNING_MESSAGE);
            }
        } else if (source == saveButton) {
            collectToEntry();
            List<String> problems = validateFields();
            if (!problems.isEmpty()) {
                JOptionPane.showMessageDialog(this,
                        "以下问题必须先解决：\n\n" + String.join("\n", problems),
                        "无法保存", JOptionPane.ERROR_MESSAGE);
                return;
            }
            saved = true;
            dispose();
        } else if (source == cancelButton) {
            dispose();
        }
    }

    @Override
    public void itemStateChanged(ItemEvent e) {
        if (e.getSource() == typeCombo) {
            updateTypeHint();
        }
    }

    // ------------------------------------------------------------------ 动作实现

    private void browseForPdf() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("选择关联的 PDF 文件");
        chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(
                "PDF 文件 (*.pdf)", "pdf"));
        if (!fileField.getText().isBlank()) {
            File current = new File(fileField.getText());
            if (current.getParentFile() != null && current.getParentFile().exists()) {
                chooser.setCurrentDirectory(current.getParentFile());
            }
        }
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            fileField.setText(chooser.getSelectedFile().getAbsolutePath());
        }
    }

    private void openPdf() {
        String path = fileField.getText();
        if (path == null || path.isBlank()) {
            JOptionPane.showMessageDialog(this, "尚未关联 PDF 文件。",
                    "提示", JOptionPane.WARNING_MESSAGE);
            return;
        }
        File file = new File(path);
        if (!file.exists()) {
            JOptionPane.showMessageDialog(this, "文件不存在：\n" + path,
                    "无法打开", JOptionPane.ERROR_MESSAGE);
            return;
        }
        try {
            if (java.awt.Desktop.isDesktopSupported()) {
                java.awt.Desktop.getDesktop().open(file);
            } else {
                JOptionPane.showMessageDialog(this, "当前系统不支持直接打开文件。",
                        "提示", JOptionPane.WARNING_MESSAGE);
            }
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "打开失败：" + ex.getMessage(),
                    "错误", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void addNewTag() {
        String name = newTagField.getText().trim();
        if (name.isEmpty()) {
            return;
        }
        boolean exists = false;
        for (int i = 0; i < tagModel.size(); i++) {
            if (tagModel.get(i).equalsIgnoreCase(name)) {
                exists = true;
                tagList.addSelectionInterval(i, i);
            }
        }
        if (!exists) {
            tagModel.addElement(name);
            tagList.addSelectionInterval(tagModel.size() - 1, tagModel.size() - 1);
        }
        newTagField.setText("");
    }

    private void regenerateKey() {
        collectToEntry();
        String key = library.regenerateCitationKey(working);
        keyField.setText(key);
    }

    /**
     * 字段校验。
     * <p>
     * 规则刻意保持「宽进严出」：只拦真正会破坏数据完整性的问题
     * （没有标题、年份不是数字、DOI 格式明显不对），不强制填一堆可选字段——
     * 否则用户导入一批只有标题的文献后根本改不完。
     */
    private List<String> validateFields() {
        List<String> problems = new ArrayList<>();
        String title = titleField.getText().trim();
        if (title.isEmpty()) {
            problems.add("· 标题不能为空");
        }
        String yearText = yearField.getText().trim();
        if (!yearText.isEmpty()) {
            int year = parseInt(yearText);
            if (year < 1000 || year > 2200) {
                problems.add("· 年份「" + yearText + "」不是合理的四位年份");
            }
        }
        String doi = doiField.getText().trim();
        if (!doi.isEmpty() && !doi.matches("(?i)^(https?://(dx\\.)?doi\\.org/)?10\\.\\d{4,9}/\\S+$")) {
            problems.add("· DOI「" + doi + "」格式可疑（应以 10. 开头）");
        }
        String url = urlField.getText().trim();
        if (!url.isEmpty() && !url.matches("(?i)^https?://\\S+$")) {
            problems.add("· URL「" + url + "」必须是以 http:// 或 https:// 开头的地址");
        }
        String pages = pagesField.getText().trim();
        if (!pages.isEmpty() && !pages.matches("^\\d+\\s*(--|-|–)\\s*\\d+$")
                && !pages.matches("^\\d+$") && !pages.matches("^[A-Za-z]?\\d+$")) {
            problems.add("· 页码「" + pages + "」格式应为 123--130 或 123");
        }
        String file = fileField.getText().trim();
        if (!file.isEmpty() && !new File(file).exists()) {
            problems.add("· 关联的 PDF 文件不存在：" + file);
        }
        return problems;
    }
}
