package model;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 分组（文件夹），自关联形成多级树。
 * <p>
 * 用 {@code parentId} 自关联而不是「路径字符串」，是为了让重命名与移动分组只改一行数据；
 * 代价是读取整棵树需要一次内存装配（见 {@link #buildTree}），但文献分组规模很小，
 * 这点开销可以忽略。
 */
public class Collection {

    private Long id;
    private String name;
    /** 父分组 id；顶层分组为 {@code null} */
    private Long parentId;
    private int sortOrder;

    public Collection() {
    }

    public Collection(String name, Long parentId) {
        this.name = name;
        this.parentId = parentId;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Long getParentId() {
        return parentId;
    }

    public void setParentId(Long parentId) {
        this.parentId = parentId;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public void setSortOrder(int sortOrder) {
        this.sortOrder = sortOrder;
    }

    /**
     * 把扁平的分组列表装配成树。
     * <p>
     * 采用两趟算法：先建 id → 节点的索引，再按 parentId 挂接。找不到父节点的
     * 节点（父分组被删除的脏数据）会被提升为顶层，保证界面永远不会「丢分组」。
     *
     * @param flat 扁平列表
     * @return 顶层分组列表，children 已填好
     */
    public static List<TreeNode> buildTree(List<Collection> flat) {
        List<TreeNode> nodes = new ArrayList<>();
        java.util.Map<Long, TreeNode> index = new java.util.HashMap<>();
        for (Collection c : flat) {
            TreeNode node = new TreeNode(c);
            nodes.add(node);
            if (c.getId() != null) {
                index.put(c.getId(), node);
            }
        }
        List<TreeNode> roots = new ArrayList<>();
        for (TreeNode node : nodes) {
            Long pid = node.collection.getParentId();
            TreeNode parent = pid == null ? null : index.get(pid);
            if (parent != null && parent != node) {
                parent.children.add(node);
            } else {
                roots.add(node);
            }
            node.children.sort((a, b) -> Integer.compare(
                    a.collection.getSortOrder(), b.collection.getSortOrder()));
        }
        roots.sort((a, b) -> Integer.compare(
                a.collection.getSortOrder(), b.collection.getSortOrder()));
        return roots;
    }

    /** 树的节点包装（分组本身保持纯数据，避免和 Swing 的 DefaultMutableTreeNode 耦合） */
    public static class TreeNode {
        public final Collection collection;
        public final List<TreeNode> children = new ArrayList<>();

        public TreeNode(Collection collection) {
            this.collection = collection;
        }

        @Override
        public String toString() {
            return collection.getName();
        }
    }

    @Override
    public String toString() {
        return name == null ? "" : name;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Collection other)) {
            return false;
        }
        return Objects.equals(id, other.id) && Objects.equals(name, other.name);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, name);
    }
}
