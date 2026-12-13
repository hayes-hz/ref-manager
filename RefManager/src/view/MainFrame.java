package view;

import export.ExportService;
import export.ReferenceFormatter;
import model.BibEntry;
import model.Collection;
import search.DuplicateFinder;
import search.SearchEngine;
import service.RefLibrary;
import service.StatsCollector;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.JTableHeader;
import javax.swing.JTable;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.ItemEvent;
import java.awt.event.ItemListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 主窗口（MVC 里的 View + Controller）。
 * <p>
 * <b>布局总览（BorderLayout 五区用法）：</b>
 * <pre>
 *   NORTH  ── 标题栏 + 检索条件面板（FlowLayout）
 *   WEST   ── 左侧 JTabbedPane：分组树 / 标签列表
 *   CENTER ── 主 JTabbedPane：文献列表 / 统计分析 / 引用预览 / 重复条目
 *   SOUTH  ── 状态栏（FlowLayout）：数据库状态、条数、最后一条提示
 *   EAST   ── 未使用（详情区放在「文献列表」页内部的 JSplitPane 右侧，
 *             这样可以随表格一起最大化，比挤在窗口最右边更实用）
 * </pre>
 * <b>BorderLayout 的经典坑：</b> 每个区域只能放一个组件，直接放第二个会把前一个挤掉。
 * 因此凡是需要「多个东西排在同一侧」的地方，都先套一个 JPanel 再放进去
 * （例如 NORTH 区里同时有标题栏和检索栏）。
 * <p>
 * <b>事件处理。</b> 本窗口实现 {@link ActionListener} 与 {@link ItemListener}，
 * 菜单项、工具栏按钮全部 {@code addActionListener(this)}，
 * 在 {@code actionPerformed} 里用 {@code e.getSource()} 逐个分派；
 * 下拉框与复选框用 {@code itemStateChanged}。
 * <p>
 * <b>数据流。</b> 用户操作 → 改 {@code RefLibrary} → 触发 {@code onLibraryChanged}
 * → {@link #refreshAll()} 重新过滤并刷新各面板。视图之间永远不直接通信。
 */
public class MainFrame extends JFrame implements ActionListener, ItemListener, RefLibrary.LibraryListener {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final RefLibrary library = new RefLibrary();

    private final SearchPanel searchPanel = new SearchPanel(library, this::refreshTable);
    private final EntryTablePanel tablePanel = new EntryTablePanel();
    private final CollectionTreePanel collectionTree = new CollectionTreePanel(this::onCollectionSelected);
    private final TagListPanel tagListPanel = new TagListPanel(this::onTagsSelected);
    private final StatsPanel statsPanel = new StatsPanel();
    private final JTabbedPane mainTabs = new JTabbedPane();
    private final JTabbedPane leftTabs = new JTabbedPane();

    private final JTextArea detailArea = new JTextArea();
    private final JTextArea referenceArea = new JTextArea();
    private final JComboBox<ReferenceFormatter.Style> styleCombo =
            new JComboBox<>(ReferenceFormatter.Style.values());
    private final JCheckBox onlySelectedBox = new JCheckBox("仅导出选中条目");

    private final JTable duplicateTable = new JTable(new DuplicateTableModel());
    private final DuplicateTableModel duplicateModel = (DuplicateTableModel) duplicateTable.getModel();
    private final JLabel statusLabel = new JLabel("就绪");
    private final JLabel countLabel = new JLabel("0 条");
    private final JLabel dbLabel = new JLabel();

    // 菜单项（需要被 actionPerformed 用 getSource 分辨，因此提升为字段）
    private final JMenuItem menuImportBib = new JMenuItem("导入 BibTeX 文件…");
    private final JMenuItem menuExportBib = new JMenuItem("导出为 BibTeX…");
    private final JMenuItem menuExportRis = new JMenuItem("导出为 RIS…");
    private final JMenuItem menuExportCsv = new JMenuItem("导出为 CSV…");
    private final JMenuItem menuReload = new JMenuItem("重新载入数据");
    private final JMenuItem menuResetSample = new JMenuItem("重置为示例库");
    private final JMenuItem menuExit = new JMenuItem("退出");
    private final JMenuItem menuAdd = new JMenuItem("新增条目…");
    private final JMenuItem menuEdit = new JMenuItem("编辑选中条目…");
    private final JMenuItem menuDelete = new JMenuItem("删除选中条目");
    private final JMenuItem menuSelectAll = new JMenuItem("全选");
    private final JMenuItem menuGenerateKey = new JMenuItem("为缺失条目生成引用键");
    private final JMenuItem menuMarkRead = new JMenuItem("标记为「已读」");
    private final JMenuItem menuNewCollection = new JMenuItem("新建分组…");
    private final JMenuItem menuDeleteCollection = new JMenuItem("删除当前分组");
    private final JMenuItem menuNewTag = new JMenuItem("新建标签…");
    private final JMenuItem menuFocusSearch = new JMenuItem("定位到关键字框");
    private final JMenuItem menuRunSearch = new JMenuItem("执行检索");
    private final JMenuItem menuClearSearch = new JMenuItem("清除检索条件");
    private final JMenuItem menuFindDuplicates = new JMenuItem("扫描重复条目");
    private final JMenuItem menuRefGb = new JMenuItem("参考列表（GB/T 7714）");
    private final JMenuItem menuRefApa = new JMenuItem("参考列表（APA）");
    private final JMenuItem menuRefIeee = new JMenuItem("参考列表（IEEE）");
    private final JMenuItem menuExportStats = new JMenuItem("导出统计结果为 CSV");
    private final JMenuItem menuAbout = new JMenuItem("关于 RefManager");
    private final JMenuItem menuHelp = new JMenuItem("使用说明");

    private final JButton openPdfButton = new JButton("打开关联 PDF");
    private final JButton generateRefButton = new JButton("生成参考列表");
    private final JButton copyRefButton = new JButton("复制到剪贴板");
    private final JButton exportRefButton = new JButton("导出参考列表…");
    private final JButton scanDuplicateButton = new JButton("扫描重复条目");
    private final JButton mergeSelectedButton = new JButton("合并选中的重复组");
    private final JButton mergeAllButton = new JButton("一键合并全部重复");

    // 去重阈值三档单选：JRadioButton 必须放进 ButtonGroup 才能互斥
    private final JRadioButton strictRadio = new JRadioButton("严格 0.98");
    private final JRadioButton normalRadio = new JRadioButton("标准 0.92", true);
    private final JRadioButton looseRadio = new JRadioButton("宽松 0.85");
    private final ButtonGroup duplicateThresholdGroup = new ButtonGroup();

    private final SearchEngine searchEngine = new SearchEngine();
    private final DuplicateFinder duplicateFinder = new DuplicateFinder();

    /** 当前选中的分组 / 标签过滤条件 */
    private Long currentCollectionId;
    private final Set<String> currentTags = new LinkedHashSet<>();

    public MainFrame() {
        super("文献管理助手 RefManager —— BibTeX 解析 · 去重合并 · 引用导出");
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        setLayout(new BorderLayout());
        library.addListener(this);

        add(buildHeader(), BorderLayout.NORTH);
        add(buildLeftTabs(), BorderLayout.WEST);
        add(buildMainTabs(), BorderLayout.CENTER);
        add(buildStatusBar(), BorderLayout.SOUTH);
        setJMenuBar(buildMenuBar());

        wireEvents();
        setSize(1340, 860);
        setMinimumSize(new Dimension(1080, 700));
        setLocationRelativeTo(null);

        refreshAll();
        refreshReferencePreview();
        scanDuplicates();
        appendStatus("欢迎使用，当前" + (library.isUsingSampleData() ? "为内置示例数据" : "已连接数据库")
                + "。双击表格行可编辑条目。");
    }

    // ================================================================= 界面搭建

    /** NORTH：标题 + 检索栏（BorderLayout 套一个面板，避免 NORTH 区只能放一个组件） */
    private JComponent buildHeader() {
        JPanel header = new JPanel(new BorderLayout());
        JPanel titleBar = new JPanel(new BorderLayout());
        titleBar.setBackground(UITheme.PRIMARY);
        titleBar.setBorder(BorderFactory.createEmptyBorder(8, 14, 8, 14));
        JLabel title = new JLabel("文献管理助手  Reference Manager");
        title.setFont(UITheme.FONT_TITLE);
        title.setForeground(Color.WHITE);
        JLabel subtitle = new JLabel("对标 JabRef · 自研 BibTeX 解析器 · 去重合并 · 多格式引用导出");
        subtitle.setFont(UITheme.FONT_SMALL);
        subtitle.setForeground(new Color(0xCF, 0xE2, 0xF3));
        JPanel titleText = new JPanel(new GridLayout(2, 1));
        titleText.setOpaque(false);
        titleText.add(title);
        titleText.add(subtitle);
        titleBar.add(titleText, BorderLayout.WEST);
        header.add(titleBar, BorderLayout.NORTH);
        header.add(searchPanel, BorderLayout.CENTER);
        return header;
    }

    /** WEST：左侧选项卡（分组树 / 标签列表） */
    private JComponent buildLeftTabs() {
        collectionTree.setPreferredSize(new Dimension(230, 400));
        collectionTree.setCreateCallback(this::createCollection);
        collectionTree.setDeleteCallback(this::deleteCollection);
        tagListPanel.setCreateCallback(this::createTag);
        leftTabs.addTab("分组", collectionTree);
        leftTabs.addTab("标签", tagListPanel);
        leftTabs.setPreferredSize(new Dimension(250, 500));
        return leftTabs;
    }

    /** CENTER：主选项卡 */
    private JComponent buildMainTabs() {
        mainTabs.addTab("文献列表", buildListTab());
        mainTabs.addTab("统计分析", statsPanel);
        mainTabs.addTab("引用预览", buildReferenceTab());
        mainTabs.addTab("重复条目", buildDuplicateTab());
        mainTabs.addChangeListener(e -> {
            if (mainTabs.getSelectedComponent() == statsPanel) {
                statsPanel.setEntries(currentVisibleEntries());
            }
            if (mainTabs.getSelectedIndex() == 2) {
                refreshReferencePreview();
            }
        });
        return mainTabs;
    }

    /** 文献列表页：JSplitPane 左表格 + 右详情 */
    private JComponent buildListTab() {
        tablePanel.addSelectionListener(this::updateDetail);
        detailArea.setEditable(false);
        detailArea.setFont(UITheme.FONT_BODY);
        detailArea.setBackground(new Color(0xFA, 0xFB, 0xFC));
        detailArea.setLineWrap(true);
        detailArea.setWrapStyleWord(true);

        JPanel detailPanel = new JPanel(new BorderLayout());
        JPanel detailHeader = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        detailHeader.setBackground(UITheme.SECONDARY);
        detailHeader.add(new JLabel("条目详情"));
        detailHeader.add(openPdfButton);
        detailPanel.add(detailHeader, BorderLayout.NORTH);
        detailPanel.add(new JScrollPane(detailArea), BorderLayout.CENTER);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,
                tablePanel, detailPanel);
        split.setResizeWeight(0.72);
        split.setDividerLocation(880);
        return split;
    }

    /** 引用预览页 */
    private JComponent buildReferenceTab() {
        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));
        top.setBackground(UITheme.SECONDARY);
        top.add(new JLabel("引用样式："));
        top.add(styleCombo);
        top.add(onlySelectedBox);
        top.add(generateRefButton);
        top.add(copyRefButton);
        top.add(exportRefButton);
        top.add(UITheme.hintLabel("提示：切换样式会自动重新生成"));

        referenceArea.setEditable(false);
        referenceArea.setFont(UITheme.FONT_MONO);
        referenceArea.setLineWrap(true);
        referenceArea.setWrapStyleWord(true);
        referenceArea.setBackground(Color.WHITE);

        JPanel panel = new JPanel(new BorderLayout());
        panel.add(top, BorderLayout.NORTH);
        panel.add(new JScrollPane(referenceArea), BorderLayout.CENTER);
        return panel;
    }

    /**
     * 重复条目页。
     * <p>
     * <b>课程知识点：JRadioButton + ButtonGroup。</b>
     * 「相似度阈值」三档是典型的<b>互斥单选</b>场景——同一时刻只能取一档，
     * 因此三个 JRadioButton 必须放进同一个 {@code ButtonGroup}。
     * 如果不放进 ButtonGroup，三个按钮会各自独立地按下/弹起，用户能同时选中多个，
     * 语义上就说不通了（这是第 9 章强调 ButtonGroup 存在意义的地方）。
     */
    private JComponent buildDuplicateTab() {
        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));
        top.setBackground(UITheme.SECONDARY);
        top.add(scanDuplicateButton);
        top.add(mergeSelectedButton);
        top.add(mergeAllButton);
        top.add(Box.createHorizontalStrut(12));
        top.add(new JLabel("相似度阈值："));
        for (JRadioButton radio : new JRadioButton[]{strictRadio, normalRadio, looseRadio}) {
            radio.setBackground(UITheme.SECONDARY);
            radio.addActionListener(this);
            duplicateThresholdGroup.add(radio);
        }
        strictRadio.setToolTipText("阈值 0.98：宁可漏合并，也不误合并（适合正式论文库）");
        normalRadio.setToolTipText("阈值 0.92：默认档，兼顾准确与召回");
        looseRadio.setToolTipText("阈值 0.85：宁可多合并，事后再手工拆开（适合整理个人库）");
        top.add(strictRadio);
        top.add(normalRadio);
        top.add(looseRadio);
        top.add(Box.createHorizontalStrut(12));
        top.add(UITheme.hintLabel("判重依据：DOI 相同 → 标题+年份相同 → 标题相似度达标且年份相同"));

        duplicateTable.setRowHeight(26);
        duplicateTable.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
        JTableHeader header = duplicateTable.getTableHeader();
        header.setReorderingAllowed(false);

        JPanel panel = new JPanel(new BorderLayout());
        panel.add(top, BorderLayout.NORTH);
        panel.add(new JScrollPane(duplicateTable), BorderLayout.CENTER);
        return panel;
    }

    /** SOUTH：状态栏（FlowLayout） */
    private JComponent buildStatusBar() {
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 4));
        bar.setBackground(UITheme.SECONDARY);
        bar.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, new Color(0xC8, 0xD4, 0xDE)));
        statusLabel.setFont(UITheme.FONT_SMALL);
        countLabel.setFont(UITheme.FONT_BOLD_SMALL);
        dbLabel.setFont(UITheme.FONT_SMALL);
        bar.add(statusLabel);
        bar.add(Box.createHorizontalStrut(20));
        bar.add(countLabel);
        bar.add(Box.createHorizontalStrut(20));
        bar.add(dbLabel);
        return bar;
    }

    /** 菜单栏 */
    private JMenuBar buildMenuBar() {
        JMenuBar bar = new JMenuBar();

        JMenu fileMenu = new JMenu("文件(F)");
        menuImportBib.setAccelerator(KeyStroke.getKeyStroke("control I"));
        menuExportBib.setAccelerator(KeyStroke.getKeyStroke("control E"));
        menuExit.setAccelerator(KeyStroke.getKeyStroke("control Q"));
        fileMenu.add(menuImportBib);
        fileMenu.addSeparator();
        fileMenu.add(menuExportBib);
        fileMenu.add(menuExportRis);
        fileMenu.add(menuExportCsv);
        fileMenu.addSeparator();
        fileMenu.add(menuReload);
        fileMenu.add(menuResetSample);
        fileMenu.addSeparator();
        fileMenu.add(menuExit);

        JMenu editMenu = new JMenu("编辑(E)");
        menuAdd.setAccelerator(KeyStroke.getKeyStroke("control N"));
        menuEdit.setAccelerator(KeyStroke.getKeyStroke("control ENTER"));
        menuDelete.setAccelerator(KeyStroke.getKeyStroke("DELETE"));
        menuSelectAll.setAccelerator(KeyStroke.getKeyStroke("control A"));
        editMenu.add(menuAdd);
        editMenu.add(menuEdit);
        editMenu.add(menuDelete);
        editMenu.addSeparator();
        editMenu.add(menuSelectAll);
        editMenu.add(menuGenerateKey);

        JMenu organizeMenu = new JMenu("组织(O)");
        organizeMenu.add(menuNewCollection);
        organizeMenu.add(menuDeleteCollection);
        organizeMenu.addSeparator();
        organizeMenu.add(menuNewTag);
        organizeMenu.addSeparator();
        organizeMenu.add(menuMarkRead);

        JMenu searchMenu = new JMenu("检索(S)");
        searchMenu.add(menuFocusSearch);
        searchMenu.add(menuRunSearch);
        searchMenu.add(menuClearSearch);
        searchMenu.addSeparator();
        searchMenu.add(menuFindDuplicates);

        JMenu exportMenu = new JMenu("导出(X)");
        exportMenu.add(menuRefGb);
        exportMenu.add(menuRefApa);
        exportMenu.add(menuRefIeee);
        exportMenu.addSeparator();
        exportMenu.add(menuExportStats);

        JMenu helpMenu = new JMenu("帮助(H)");
        helpMenu.add(menuHelp);
        helpMenu.add(menuAbout);

        bar.add(fileMenu);
        bar.add(editMenu);
        bar.add(organizeMenu);
        bar.add(searchMenu);
        bar.add(exportMenu);
        bar.add(helpMenu);
        return bar;
    }

    /** 把全部可点击控件注册到同一个监听器上 */
    private void wireEvents() {
        JMenuItem[] items = {menuImportBib, menuExportBib, menuExportRis, menuExportCsv,
                menuReload, menuResetSample, menuExit, menuAdd, menuEdit, menuDelete,
                menuSelectAll, menuGenerateKey, menuMarkRead, menuNewCollection,
                menuDeleteCollection, menuNewTag, menuFocusSearch, menuRunSearch,
                menuClearSearch, menuFindDuplicates, menuRefGb, menuRefApa, menuRefIeee,
                menuExportStats, menuAbout, menuHelp};
        for (JMenuItem item : items) {
            item.addActionListener(this);
        }
        JButton[] buttons = {openPdfButton, generateRefButton, copyRefButton, exportRefButton,
                scanDuplicateButton, mergeSelectedButton, mergeAllButton};
        for (JButton button : buttons) {
            button.addActionListener(this);
        }
        // 样式下拉与复选框属于「状态变化」事件，用 ItemListener
        styleCombo.addItemListener(this);
        onlySelectedBox.addItemListener(this);
        onlySelectedBox.setBackground(UITheme.SECONDARY);

        // 双击表格行 → 编辑条目
        tablePanel.getTable().addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2) {
                    editSelectedEntry();
                }
            }
        });

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                confirmExit();
            }
        });
    }

    // ================================================================= 事件处理

    /**
     * 所有按钮与菜单项的统一入口。
     * <p>
     * 用 {@code e.getSource()} 而不是 {@code getActionCommand()}，
     * 是因为菜单项与按钮都属于 {@code AbstractButton}，用对象身份比较最直观，
     * 也不怕菜单文本被改中文时把判断条件一起改错。
     */
    @Override
    public void actionPerformed(ActionEvent e) {
        Object source = e.getSource();
        if (source == menuExit) {
            confirmExit();
        } else if (source == menuImportBib) {
            importBibFile();
        } else if (source == menuExportBib) {
            exportFile(ExportService.Format.BIBTEX);
        } else if (source == menuExportRis) {
            exportFile(ExportService.Format.RIS);
        } else if (source == menuExportCsv) {
            exportFile(ExportService.Format.CSV);
        } else if (source == menuReload) {
            reloadData();
        } else if (source == menuResetSample) {
            resetSample();
        } else if (source == menuAdd) {
            addEntry();
        } else if (source == menuEdit) {
            editSelectedEntry();
        } else if (source == menuDelete) {
            deleteSelectedEntries();
        } else if (source == menuSelectAll) {
            tablePanel.getTable().selectAll();
        } else if (source == menuGenerateKey) {
            int n = library.assignCitationKeys();
            showMessage("生成引用键", n > 0 ? "已为 " + n + " 条文献生成引用键。"
                    : "所有条目都已有引用键。");
            refreshAll();
        } else if (source == menuMarkRead) {
            markSelectedRead();
        } else if (source == menuNewCollection) {
            createCollectionFromMenu();
        } else if (source == menuDeleteCollection) {
            Collection selected = collectionTree.selectedCollection();
            if (selected == null) {
                showMessage("提示", "请先在左侧「分组」中选中一个分组。");
            } else {
                deleteCollection(selected);
            }
        } else if (source == menuNewTag) {
            String name = JOptionPane.showInputDialog(this, "请输入标签名称：", "新建标签",
                    JOptionPane.PLAIN_MESSAGE);
            if (name != null && !name.isBlank()) {
                createTag(name.trim());
            }
        } else if (source == menuFocusSearch) {
            leftTabs.setSelectedIndex(0);
            searchPanel.focusKeyword();
        } else if (source == menuRunSearch) {
            mainTabs.setSelectedIndex(0);
            refreshTable();
        } else if (source == menuClearSearch) {
            searchPanel.clearAll();
        } else if (source == menuFindDuplicates) {
            mainTabs.setSelectedIndex(3);
            scanDuplicates();
        } else if (source == menuRefGb) {
            setStyleAndShow(ReferenceFormatter.Style.GB_T_7714);
        } else if (source == menuRefApa) {
            setStyleAndShow(ReferenceFormatter.Style.APA);
        } else if (source == menuRefIeee) {
            setStyleAndShow(ReferenceFormatter.Style.IEEE);
        } else if (source == menuExportStats) {
            exportStats();
        } else if (source == menuAbout) {
            showAbout();
        } else if (source == menuHelp) {
            showHelp();
        } else if (source == openPdfButton) {
            openSelectedPdf();
        } else if (source == generateRefButton) {
            refreshReferencePreview();
        } else if (source == copyRefButton) {
            copyReferenceToClipboard();
        } else if (source == exportRefButton) {
            exportReferenceList();
        } else if (source == scanDuplicateButton) {
            scanDuplicates();
        } else if (source == strictRadio || source == normalRadio || source == looseRadio) {
            // 三档单选：改变阈值后立即重扫，让用户马上看到差异
            double threshold = strictRadio.isSelected() ? 0.98
                    : looseRadio.isSelected() ? 0.85 : 0.92;
            library.setDuplicateThreshold(threshold);
            scanDuplicates();
        } else if (source == mergeSelectedButton) {
            mergeSelectedDuplicate();
        } else if (source == mergeAllButton) {
            mergeAllDuplicates();
        }
    }

    /** 下拉框 / 复选框的状态变化（ItemListener） */
    @Override
    public void itemStateChanged(ItemEvent e) {
        Object source = e.getSource();
        if (source == styleCombo || source == onlySelectedBox) {
            refreshReferencePreview();
        }
    }

    /** RefLibrary 数据变化回调 */
    @Override
    public void onLibraryChanged() {
        refreshAll();
    }

    // ================================================================= 数据刷新

    /** 全量刷新：左侧树、标签、表格、统计、状态栏 */
    private void refreshAll() {
        collectionTree.refresh(library.getCollections(), collectionCounts());
        tagListPanel.refresh(library.getTags());
        refreshTable();
        statsPanel.setEntries(currentVisibleEntries());
        duplicateModel.setGroups(library.findDuplicates());
        updateStatusBar();
    }

    /** 只刷新表格与统计（检索条件变化时调用，避免树被反复重建） */
    private void refreshTable() {
        List<BibEntry> visible = currentVisibleEntries();
        tablePanel.setEntries(visible);
        statsPanel.setEntries(visible);
        updateDetail();
        updateStatusBar();
    }

    /**
     * 计算当前可见条目：<b>分组过滤 → 标签过滤 → 检索条件</b>，逐层收窄。
     * <p>
     * 过滤顺序有讲究：先按分组（用户心里最大的分类），再按标签，最后才应用关键字，
     * 这样任何一步的结果都是「上一步的子集」，符合用户的直觉预期。
     */
    private List<BibEntry> currentVisibleEntries() {
        List<BibEntry> pool = new ArrayList<>();
        for (BibEntry entry : library.getEntries()) {
            if (currentCollectionId != null
                    && !entry.getCollectionIds().contains(currentCollectionId)) {
                continue;
            }
            if (!currentTags.isEmpty() && !entry.getTags().containsAll(currentTags)) {
                continue;
            }
            pool.add(entry);
        }
        return searchEngine.search(pool, searchPanel.collect());
    }

    /** 分组 id → 条目数 */
    private Map<Long, Integer> collectionCounts() {
        Map<Long, Integer> counts = new HashMap<>();
        for (BibEntry entry : library.getEntries()) {
            for (Long id : entry.getCollectionIds()) {
                counts.merge(id, 1, Integer::sum);
            }
        }
        return counts;
    }

    private void updateStatusBar() {
        List<BibEntry> visible = currentVisibleEntries();
        countLabel.setText("显示 " + visible.size() + " / 共 " + library.getEntries().size() + " 条");
        String dbText = library.isDatabaseAvailable()
                ? "数据库：已连接 refmanager"
                : "数据库：未连接（示例数据模式）";
        dbLabel.setText(dbText);
        dbLabel.setForeground(library.isDatabaseAvailable()
                ? new Color(0x1E, 0x8E, 0x3E) : UITheme.DANGER);
    }

    /** 刷新右侧详情面板 */
    private void updateDetail() {
        BibEntry entry = tablePanel.getSelectedEntry();
        if (entry == null) {
            detailArea.setText("请在上方表格中选择一条文献，这里会显示它的完整信息。\n\n"
                    + "提示：\n"
                    + "· 双击表格行可以直接编辑该条目；\n"
                    + "· 按住 Ctrl / Shift 可以多选，便于批量删除或批量生成引用；\n"
                    + "· 点击「引用预览」页可以按 GB/T 7714、APA、IEEE 三种样式生成参考列表。");
            detailArea.setCaretPosition(0);
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("引用键：").append(entry.getCitationKey()).append('\n');
        sb.append("类型：").append(entry.getEntryType())
                .append("　").append(ReferenceFormatter.typeFlag(entry.getEntryType())).append('\n');
        sb.append("标题：").append(ReferenceFormatter.clean(entry.getTitle())).append('\n');
        sb.append("作者：").append(entry.getAuthorDisplay()).append('\n');
        sb.append("年份：").append(entry.getYear() > 0 ? entry.getYear() : "（未填写）").append('\n');
        appendIfPresent(sb, "期刊/会议", entry.getJournal());
        appendIfPresent(sb, "卷", entry.getField("volume"));
        appendIfPresent(sb, "期", entry.getField("number"));
        appendIfPresent(sb, "页码", entry.getField("pages"));
        appendIfPresent(sb, "出版社", entry.getField("publisher"));
        appendIfPresent(sb, "学校", entry.getField("school"));
        appendIfPresent(sb, "DOI", entry.getDoi());
        appendIfPresent(sb, "URL", entry.getField("url"));
        if (!entry.getTags().isEmpty()) {
            sb.append("标签：").append(String.join("、", entry.getTags())).append('\n');
        }
        if (!entry.getCollectionIds().isEmpty()) {
            List<String> names = new ArrayList<>();
            for (Collection c : library.getCollections()) {
                if (entry.getCollectionIds().contains(c.getId())) {
                    names.add(c.getName());
                }
            }
            if (!names.isEmpty()) {
                sb.append("分组：").append(String.join("、", names)).append('\n');
            }
        }
        appendIfPresent(sb, "PDF", entry.getFilePath());
        if (!entry.getAbstractText().isBlank()) {
            sb.append("\n【摘要】\n").append(entry.getAbstractText()).append('\n');
        }
        if (!entry.getNote().isBlank()) {
            sb.append("\n【笔记】\n").append(entry.getNote()).append('\n');
        }
        sb.append("\n【全部字段】\n");
        entry.getFields().forEach((k, v) -> sb.append("  ").append(k).append(" = ")
                .append(v.length() > 120 ? v.substring(0, 120) + "…" : v).append('\n'));
        detailArea.setText(sb.toString());
        detailArea.setCaretPosition(0);
    }

    private static void appendIfPresent(StringBuilder sb, String label, String value) {
        if (value != null && !value.isBlank()) {
            sb.append(label).append("：").append(value).append('\n');
        }
    }

    // ================================================================= 业务动作

    private void importBibFile() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("选择要导入的 BibTeX 文件");
        chooser.setFileFilter(new FileNameExtensionFilter("BibTeX 文件 (*.bib)", "bib"));
        chooser.setAcceptAllFileFilterUsed(true);
        Path sample = Path.of("sample");
        if (Files.isDirectory(sample)) {
            chooser.setCurrentDirectory(sample.toFile());
        }
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File file = chooser.getSelectedFile();
        try {
            RefLibrary.ImportResult result = library.importBibFile(file.toPath());
            showMessage("导入完成", result.describe());
            appendStatus("导入 " + file.getName() + " 完成");
        } catch (IOException ex) {
            showError("导入失败", "无法读取文件：" + ex.getMessage());
        } catch (RuntimeException ex) {
            showError("导入失败", "解析出错：" + ex.getMessage());
        }
        refreshAll();
        refreshReferencePreview();
    }

    private void exportFile(ExportService.Format format) {
        List<BibEntry> targets = exportTargets();
        if (targets.isEmpty()) {
            showMessage("无可导出内容", "当前没有可导出的文献条目。");
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("导出为 " + format.getLabel());
        chooser.setSelectedFile(new File("refmanager-export" + format.getExtension()));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path target = chooser.getSelectedFile().toPath();
        if (!target.toString().toLowerCase().endsWith(format.getExtension())) {
            target = Path.of(target + format.getExtension());
        }
        try {
            long bytes = ExportService.exportToFile(targets, format,
                    (ReferenceFormatter.Style) styleCombo.getSelectedItem(), target);
            showMessage("导出成功", "已导出 " + targets.size() + " 条文献（" + bytes
                    + " 字节）到：\n" + target.toAbsolutePath());
            appendStatus("导出 " + target.getFileName() + " 完成");
        } catch (IOException ex) {
            showError("导出失败", ex.getMessage());
        }
    }

    private void exportReferenceList() {
        List<BibEntry> targets = exportTargets();
        if (targets.isEmpty()) {
            showMessage("无可导出内容", "当前没有可导出的文献条目。");
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("导出参考列表");
        chooser.setSelectedFile(new File("references.txt"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        try {
            Path target = chooser.getSelectedFile().toPath();
            ReferenceFormatter.Style style =
                    (ReferenceFormatter.Style) styleCombo.getSelectedItem();
            Files.writeString(target, ReferenceFormatter.formatList(targets, style),
                    StandardCharsets.UTF_8);
            showMessage("导出成功", "已按 " + style.getLabel() + " 样式导出 "
                    + targets.size() + " 条参考文献到：\n" + target.toAbsolutePath());
        } catch (IOException ex) {
            showError("导出失败", ex.getMessage());
        }
    }

    private void exportStats() {
        Map<String, Integer> counts = StatsCollector.byType(currentVisibleEntries());
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("导出统计结果");
        chooser.setSelectedFile(new File("statistics.csv"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        try {
            Path target = chooser.getSelectedFile().toPath();
            Files.writeString(target, ExportService.statsToCsv(counts, "条目类型"),
                    StandardCharsets.UTF_8);
            showMessage("导出成功", "统计结果已写入：\n" + target.toAbsolutePath());
        } catch (IOException ex) {
            showError("导出失败", ex.getMessage());
        }
    }

    /** 导出目标：勾了「仅导出选中条目」就取选中项，否则取当前可见的全部 */
    private List<BibEntry> exportTargets() {
        if (onlySelectedBox.isSelected()) {
            List<BibEntry> selected = tablePanel.getSelectedEntries();
            if (!selected.isEmpty()) {
                return selected;
            }
        }
        return currentVisibleEntries();
    }

    private void addEntry() {
        BibEntry created = EntryEditDialog.showDialog(this, library, null);
        if (created != null) {
            library.addEntry(created);
            tablePanel.selectEntry(created);
            appendStatus("已新增条目：" + created.getCitationKey());
        }
    }

    private void editSelectedEntry() {
        BibEntry selected = tablePanel.getSelectedEntry();
        if (selected == null) {
            showMessage("提示", "请先在表格中选中一条文献。");
            return;
        }
        BibEntry edited = EntryEditDialog.showDialog(this, library, selected);
        if (edited != null) {
            library.updateEntry(edited);
            appendStatus("已更新条目：" + edited.getCitationKey());
        }
    }

    private void deleteSelectedEntries() {
        List<BibEntry> selected = tablePanel.getSelectedEntries();
        if (selected.isEmpty()) {
            showMessage("提示", "请先在表格中选中要删除的文献。");
            return;
        }
        int choice = JOptionPane.showConfirmDialog(this,
                "确定删除选中的 " + selected.size() + " 条文献吗？此操作不可撤销。",
                "删除确认", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
        if (choice == JOptionPane.OK_OPTION) {
            int n = library.deleteEntries(selected);
            appendStatus("已删除 " + n + " 条文献");
        }
    }

    private void markSelectedRead() {
        List<BibEntry> selected = tablePanel.getSelectedEntries();
        if (selected.isEmpty()) {
            showMessage("提示", "请先在表格中选中文献。");
            return;
        }
        for (BibEntry entry : selected) {
            entry.addTag("已读");
            library.updateEntry(entry);
        }
        appendStatus("已为 " + selected.size() + " 条文献打上「已读」标签");
    }

    private void openSelectedPdf() {
        BibEntry entry = tablePanel.getSelectedEntry();
        if (entry == null) {
            showMessage("提示", "请先在表格中选中一条文献。");
            return;
        }
        String path = entry.getFilePath();
        if (path == null || path.isBlank()) {
            showMessage("未关联 PDF", "条目「" + entry.getCitationKey()
                    + "」还没有关联本地 PDF 文件。\n可以在编辑对话框的「关联文件与标签」页中选择。");
            return;
        }
        File file = new File(path);
        if (!file.exists()) {
            showError("文件不存在", "关联的 PDF 已不在原位置：\n" + path);
            return;
        }
        try {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(file);
            } else {
                showMessage("提示", "当前系统不支持直接打开文件：" + path);
            }
        } catch (IOException ex) {
            showError("打开失败", ex.getMessage());
        }
    }

    private void reloadData() {
        library.load();
        appendStatus("已重新载入数据");
        refreshAll();
    }

    private void resetSample() {
        int choice = JOptionPane.showConfirmDialog(this,
                "重置会把当前库中所有条目替换为内置示例数据，确定继续吗？",
                "重置示例库", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
        if (choice == JOptionPane.OK_OPTION) {
            library.resetToSample();
            appendStatus("已重置为内置示例数据");
            refreshAll();
        }
    }

    private void onCollectionSelected(Long collectionId) {
        this.currentCollectionId = collectionId;
        refreshTable();
        if (collectionId != null) {
            Collection c = collectionTree.selectedCollection();
            appendStatus("已切换到分组：" + (c == null ? "全部" : c.getName()));
        } else {
            appendStatus("已切换到：全部文献");
        }
    }

    private void onTagsSelected(Set<String> tags) {
        currentTags.clear();
        currentTags.addAll(tags);
        refreshTable();
        if (!tags.isEmpty()) {
            appendStatus("标签过滤：" + String.join(" + ", tags));
        }
    }

    private void createCollection(String name, Long parentId) {
        library.createCollection(name, parentId);
        appendStatus("已新建分组：" + name);
        refreshAll();
    }

    private void createCollectionFromMenu() {
        String name = JOptionPane.showInputDialog(this, "请输入新分组名称：", "新建分组",
                JOptionPane.PLAIN_MESSAGE);
        if (name == null || name.isBlank()) {
            return;
        }
        Collection parent = collectionTree.selectedCollection();
        createCollection(name.trim(), parent == null ? null : parent.getId());
    }

    private void deleteCollection(Collection collection) {
        int choice = JOptionPane.showConfirmDialog(this,
                "确定删除分组「" + collection.getName() + "」吗？\n条目本身不会被删除。",
                "删除分组", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
        if (choice != JOptionPane.OK_OPTION) {
            return;
        }
        library.deleteCollection(collection);
        if (collection.getId() != null && collection.getId().equals(currentCollectionId)) {
            currentCollectionId = null;
        }
        appendStatus("已删除分组：" + collection.getName());
        refreshAll();
    }

    private void createTag(String name) {
        library.createTag(name);
        appendStatus("已新建标签：" + name);
        refreshAll();
    }

    private void setStyleAndShow(ReferenceFormatter.Style style) {
        styleCombo.setSelectedItem(style);
        mainTabs.setSelectedIndex(2);
        refreshReferencePreview();
    }

    /** 生成引用预览文本 */
    private void refreshReferencePreview() {
        ReferenceFormatter.Style style =
                (ReferenceFormatter.Style) styleCombo.getSelectedItem();
        if (style == null) {
            style = ReferenceFormatter.Style.GB_T_7714;
        }
        List<BibEntry> targets = exportTargets();
        if (targets.isEmpty()) {
            referenceArea.setText("当前没有可生成引用的条目。");
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("【").append(style.getLabel()).append("】样式，共 ")
                .append(targets.size()).append(" 条\n")
                .append("─".repeat(72)).append("\n");
        sb.append(ReferenceFormatter.formatList(targets, style));
        sb.append("─".repeat(72)).append("\n");
        sb.append("提示：BibTeX 正文里用 \\cite{引用键} 引用，引用键见「文献列表」第一列。\n");
        referenceArea.setText(sb.toString());
        referenceArea.setCaretPosition(0);
    }

    private void copyReferenceToClipboard() {
        if (referenceArea.getText().isBlank()) {
            showMessage("提示", "引用预览为空，无法复制。");
            return;
        }
        java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
                new java.awt.datatransfer.StringSelection(referenceArea.getText()), null);
        appendStatus("参考列表已复制到剪贴板");
        showMessage("复制成功", "参考列表已复制到剪贴板，可直接粘贴到论文里。");
    }

    private void scanDuplicates() {
        List<DuplicateFinder.DuplicateGroup> groups = library.findDuplicates();
        duplicateModel.setGroups(groups);
        if (groups.isEmpty()) {
            appendStatus("未发现重复条目");
        } else {
            int total = 0;
            for (DuplicateFinder.DuplicateGroup g : groups) {
                total += g.duplicates.size();
            }
            appendStatus("发现 " + groups.size() + " 组重复，共 " + total + " 条冗余记录");
        }
    }

    private void mergeSelectedDuplicate() {
        int row = duplicateTable.getSelectedRow();
        if (row < 0) {
            showMessage("提示", "请先在重复条目表中选择一组。");
            return;
        }
        DuplicateFinder.DuplicateGroup group = duplicateModel.getGroup(
                duplicateTable.convertRowIndexToModel(row));
        if (group == null) {
            return;
        }
        String description = library.mergeGroup(group);
        showMessage("合并完成", "已合并 " + group.size() + " 条重复文献。\n补充字段：" + description);
        scanDuplicates();
        refreshAll();
        refreshReferencePreview();
    }

    private void mergeAllDuplicates() {
        List<DuplicateFinder.DuplicateGroup> groups = library.findDuplicates();
        if (groups.isEmpty()) {
            showMessage("无需合并", "当前没有发现重复条目。");
            return;
        }
        int choice = JOptionPane.showConfirmDialog(this,
                "发现 " + groups.size() + " 组重复条目。\n"
                        + "合并会保留信息最全的一条，把其余条目的独有字段补充进来后删除。\n"
                        + "确定全部合并吗？",
                "一键合并重复", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
        if (choice != JOptionPane.OK_OPTION) {
            return;
        }
        int removed = library.mergeAllDuplicates();
        showMessage("合并完成", "共删除 " + removed + " 条冗余记录。");
        scanDuplicates();
        refreshAll();
        refreshReferencePreview();
    }

    // ================================================================= 通用

    private void appendStatus(String message) {
        statusLabel.setText("[" + LocalDateTime.now().format(TIME_FORMAT) + "] " + message);
    }

    private void showMessage(String title, String message) {
        JOptionPane.showMessageDialog(this, message, title, JOptionPane.INFORMATION_MESSAGE);
    }

    private void showError(String title, String message) {
        JOptionPane.showMessageDialog(this, message, title, JOptionPane.ERROR_MESSAGE);
    }

    private void confirmExit() {
        int choice = JOptionPane.showConfirmDialog(this, "确定退出文献管理助手吗？",
                "退出确认", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (choice == JOptionPane.OK_OPTION) {
            dispose();
            System.exit(0);
        }
    }

    private void showAbout() {
        JOptionPane.showMessageDialog(this,
                "文献管理助手 RefManager\n"
                        + "版本 1.0　·　Java 程序课程设计\n\n"
                        + "对标开源项目 JabRef 的核心功能：\n"
                        + "  · 自研 BibTeX 词法 / 递归下降解析器（不依赖第三方库）\n"
                        + "  · 条目增删改查、字段校验、引用键自动生成\n"
                        + "  · DOI / 标题+年份 / 标题相似度三级去重与字段级合并\n"
                        + "  · 多级分组与多标签组织\n"
                        + "  · 全字段模糊检索、组合条件检索与排序\n"
                        + "  · GB/T 7714 / APA / IEEE 引用格式化，BibTeX / RIS / CSV 导出\n"
                        + "  · Graphics 手绘统计柱状图\n\n"
                        + "技术栈：Java 21 + Swing + JDBC(MySQL 8) + 自研解析器",
                "关于 RefManager", JOptionPane.INFORMATION_MESSAGE);
    }

    private void showHelp() {
        JOptionPane.showMessageDialog(this,
                "常用操作速查\n\n"
                        + "1. 导入文献：文件 → 导入 BibTeX 文件…（Ctrl+I），"
                        + "会自动跳过库中已存在的重复条目。\n"
                        + "2. 新增条目：编辑 → 新增条目…（Ctrl+N）或工具栏按钮。"
                        + "双击表格行可直接编辑。\n"
                        + "3. 组织文献：左侧「分组」页可建多级文件夹；"
                        + "「标签」页可多选标签做联合过滤。\n"
                        + "4. 检索：顶部检索栏支持关键字 + 范围（标题/作者/年份/标签）"
                        + "+ 类型 + 年份区间 + 排序方式。\n"
                        + "5. 去重：切到「重复条目」页点「扫描重复条目」，"
                        + "支持单组合并与一键合并全部。\n"
                        + "6. 引用导出：切到「引用预览」页选择 GB/T 7714、APA 或 IEEE 样式，"
                        + "可复制或导出为 txt。\n"
                        + "7. 统计：切到「统计分析」页，按年份 / 类型 / 标签 / 第一作者看分布柱状图。\n"
                        + "8. PDF 关联：编辑条目 →「关联文件与标签」→ 浏览选择本地 PDF，"
                        + "之后可一键打开。",
                "使用说明", JOptionPane.INFORMATION_MESSAGE);
    }

    // ================================================================= 重复条目表模型

    /** 重复组表格模型 */
    private static class DuplicateTableModel extends AbstractTableModel {

        private static final String[] COLUMNS = {"主条目（建议保留）", "年份", "重复条数", "判重依据", "将被合并的条目"};
        private List<DuplicateFinder.DuplicateGroup> groups = new ArrayList<>();

        void setGroups(List<DuplicateFinder.DuplicateGroup> groups) {
            this.groups = groups == null ? new ArrayList<>() : groups;
            fireTableDataChanged();
        }

        DuplicateFinder.DuplicateGroup getGroup(int row) {
            return row >= 0 && row < groups.size() ? groups.get(row) : null;
        }

        @Override
        public int getRowCount() {
            return groups.size();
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
        public boolean isCellEditable(int rowIndex, int columnIndex) {
            return false;
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            DuplicateFinder.DuplicateGroup group = getGroup(rowIndex);
            if (group == null) {
                return "";
            }
            return switch (columnIndex) {
                case 0 -> group.primary.getCitationKey() + " — "
                        + ReferenceFormatter.clean(group.primary.getTitle());
                case 1 -> group.primary.getYear() > 0 ? group.primary.getYear() : "";
                case 2 -> group.duplicates.size();
                case 3 -> group.reason;
                default -> {
                    StringBuilder sb = new StringBuilder();
                    for (BibEntry entry : group.duplicates) {
                        if (sb.length() > 0) {
                            sb.append("；");
                        }
                        sb.append(entry.getCitationKey());
                    }
                    yield sb.toString();
                }
            };
        }
    }
}
