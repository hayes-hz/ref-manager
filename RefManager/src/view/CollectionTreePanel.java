package view;

import model.Collection;

import javax.swing.JButton;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTree;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.util.List;

/**
 * 左侧分组树（{@code JTree} + {@code JScrollPane}）。
 * <p>
 * 树的第一层是虚拟根「全部文献」（{@code userObject} 为 {@code null}），
 * 下面才是真正的分组。这样「不选任何分组 = 看全部」这个最常用的操作
 * 就有了自然的表达方式，不需要额外放一个「全部」按钮。
 * <p>
 * <b>JTree 与 JTable 的配合。</b> 选中分组后，本面板只回调一个「分组 id 变了」的通知，
 * 由主窗口去过滤表格数据。树本身不持有文献列表，因此不会出现
 * 「树里显示 5 篇、表格里显示 6 篇」的不一致。
 */
public class CollectionTreePanel extends JPanel {

    /** 选中分组变化的回调；{@code collectionId} 为 {@code null} 表示「全部文献」 */
    public interface Listener {
        void onCollectionSelected(Long collectionId);
    }

    private final JTree tree;
    private final DefaultMutableTreeNode root = new DefaultMutableTreeNode("全部文献");
    private final DefaultTreeModel treeModel = new DefaultTreeModel(root);
    private final Listener listener;

    public CollectionTreePanel(Listener listener) {
        super(new BorderLayout());
        this.listener = listener;
        tree = new JTree(treeModel);
        tree.setRootVisible(true);
        tree.setShowsRootHandles(true);
        tree.setRowHeight(24);
        tree.setFont(UITheme.FONT_BODY);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        JButton addButton = new JButton("新建");
        JButton deleteButton = new JButton("删除");
        addButton.setToolTipText("在当前选中的分组下新建子分组");
        deleteButton.setToolTipText("删除选中的分组（子分组会提升到上一级，文献不受影响）");
        buttons.add(addButton);
        buttons.add(deleteButton);
        addButton.addActionListener(e -> createCollection());
        deleteButton.addActionListener(e -> deleteCollection());

        tree.addTreeSelectionListener(e -> listener.onCollectionSelected(selectedCollectionId()));

        add(new JScrollPane(tree), BorderLayout.CENTER);
        add(buttons, BorderLayout.SOUTH);
    }

    /** 重建整棵树；{@code counts} 为「分组 id → 条目数」，用于在节点上显示数量 */
    public void refresh(List<Collection> collections, java.util.Map<Long, Integer> counts) {
        Object selected = selectedNodeObject();
        root.removeAllChildren();
        List<Collection.TreeNode> roots = Collection.buildTree(collections);
        for (Collection.TreeNode node : roots) {
            root.add(toNode(node, counts));
        }
        treeModel.reload();
        for (int i = 0; i < tree.getRowCount(); i++) {
            tree.expandRow(i);
        }
        restoreSelection(selected);
    }

    private DefaultMutableTreeNode toNode(Collection.TreeNode node, java.util.Map<Long, Integer> counts) {
        Integer count = node.collection.getId() == null ? null : counts.get(node.collection.getId());
        String label = count == null
                ? node.collection.getName()
                : node.collection.getName() + " (" + count + ")";
        DefaultMutableTreeNode treeNode = new DefaultMutableTreeNode(node.collection) {
            @Override
            public String toString() {
                return label;
            }
        };
        for (Collection.TreeNode child : node.children) {
            treeNode.add(toNode(child, counts));
        }
        return treeNode;
    }

    private void restoreSelection(Object previous) {
        if (previous == null) {
            tree.setSelectionRow(0);
            return;
        }
        for (int i = 0; i < tree.getRowCount(); i++) {
            TreePath path = tree.getPathForRow(i);
            Object last = ((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject();
            if (last instanceof Collection c && c.getId() != null
                    && previous instanceof Collection p
                    && c.getId().equals(p.getId())) {
                tree.setSelectionRow(i);
                return;
            }
        }
        tree.setSelectionRow(0);
    }

    private Object selectedNodeObject() {
        TreePath path = tree.getSelectionPath();
        if (path == null) {
            return null;
        }
        return ((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject();
    }

    /** 当前选中分组的 id；选中「全部文献」时返回 null */
    public Long selectedCollectionId() {
        Object userObject = selectedNodeObject();
        if (userObject instanceof Collection c) {
            return c.getId();
        }
        return null;
    }

    /** 当前选中分组对象（「全部文献」时为 null） */
    public Collection selectedCollection() {
        Object userObject = selectedNodeObject();
        return userObject instanceof Collection c ? c : null;
    }

    /** 供主窗口在建/删分组后调用，把树选中项恢复到指定分组 */
    public void selectCollection(Long collectionId) {
        for (int i = 0; i < tree.getRowCount(); i++) {
            TreePath path = tree.getPathForRow(i);
            Object last = ((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject();
            if (last instanceof Collection c && c.getId() != null
                    && c.getId().equals(collectionId)) {
                tree.setSelectionRow(i);
                return;
            }
        }
    }

    private void createCollection() {
        String name = JOptionPane.showInputDialog(this, "请输入新分组名称：", "新建分组",
                JOptionPane.PLAIN_MESSAGE);
        if (name == null || name.isBlank()) {
            return;
        }
        // 在新选中的分组下建子分组；选中「全部文献」则建为顶层分组
        Collection parent = selectedCollection();
        Long parentId = parent == null ? null : parent.getId();
        createCallback.create(name.trim(), parentId);
    }

    private void deleteCollection() {
        Collection selected = selectedCollection();
        if (selected == null) {
            JOptionPane.showMessageDialog(this, "「全部文献」是虚拟节点，不能删除。",
                    "提示", JOptionPane.WARNING_MESSAGE);
            return;
        }
        int choice = JOptionPane.showConfirmDialog(this,
                "确定删除分组「" + selected.getName() + "」吗？\n"
                        + "子分组会自动提升到上一级，文献条目不受影响。",
                "删除分组", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (choice == JOptionPane.OK_OPTION) {
            deleteCallback.delete(selected);
        }
    }

    /** 新建回调（由主窗口注入，避免树面板直接依赖 RefLibrary） */
    public interface CreateCallback {
        void create(String name, Long parentId);
    }

    /** 删除回调 */
    public interface DeleteCallback {
        void delete(Collection collection);
    }

    private CreateCallback createCallback = (name, parentId) -> {
    };
    private DeleteCallback deleteCallback = collection -> {
    };

    public void setCreateCallback(CreateCallback callback) {
        this.createCallback = callback;
    }

    public void setDeleteCallback(DeleteCallback callback) {
        this.deleteCallback = callback;
    }
}
