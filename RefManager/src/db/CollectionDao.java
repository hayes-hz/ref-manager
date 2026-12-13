package db;

import model.Collection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 分组（文件夹）DAO。
 * <p>
 * {@code tb_collection} 用 {@code parent_id} 自关联表达多级目录。
 * 读取时一次取全表，再交给 {@link Collection#buildTree} 在内存里装配成树——
 * 分组数量是「几十个」量级，一次全取远比递归查库（N+1 次查询）划算，
 * 也避免了 MySQL 8 里递归 CTE 的写法复杂度。
 * <p>
 * 删除分组时，为不误删用户数据，采用<b>子分组上提</b>策略：先把子分组的 parent_id
 * 指向被删分组的父级，再删除自身；条目本身不受影响（只是不再属于任何分组）。
 */
public class CollectionDao {

    public List<Collection> findAll() {
        return DatabaseManager.getInstance().withConnection(connection -> {
            String sql = "SELECT `id`, `name`, `parent_id`, `sort_order` FROM `tb_collection`"
                    + " ORDER BY `sort_order`, `id`";
            List<Collection> list = new ArrayList<>();
            try (PreparedStatement ps = connection.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Collection c = new Collection();
                    c.setId(rs.getLong("id"));
                    c.setName(rs.getString("name"));
                    long parent = rs.getLong("parent_id");
                    c.setParentId(rs.wasNull() ? null : parent);
                    c.setSortOrder(rs.getInt("sort_order"));
                    list.add(c);
                }
            }
            return list;
        }, new ArrayList<>());
    }

    /** 分组 id → 名称，供条目详情显示 */
    public Map<Long, String> nameById() {
        Map<Long, String> map = new LinkedHashMap<>();
        for (Collection c : findAll()) {
            map.put(c.getId(), c.getName());
        }
        return map;
    }

    public long insert(Collection collection) {
        Long id = DatabaseManager.getInstance().withConnection(connection -> {
            String sql = "INSERT INTO `tb_collection` (`name`, `parent_id`, `sort_order`) VALUES (?,?,?)";
            try (PreparedStatement ps = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, collection.getName());
                if (collection.getParentId() == null) {
                    ps.setNull(2, java.sql.Types.BIGINT);
                } else {
                    ps.setLong(2, collection.getParentId());
                }
                ps.setInt(3, collection.getSortOrder());
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (keys.next()) {
                        return keys.getLong(1);
                    }
                }
            }
            return -1L;
        }, -1L);
        return id == null ? -1 : id;
    }

    public boolean update(Collection collection) {
        Boolean ok = DatabaseManager.getInstance().withConnection(connection -> {
            String sql = "UPDATE `tb_collection` SET `name`=?, `parent_id`=?, `sort_order`=? WHERE `id`=?";
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setString(1, collection.getName());
                if (collection.getParentId() == null) {
                    ps.setNull(2, java.sql.Types.BIGINT);
                } else {
                    ps.setLong(2, collection.getParentId());
                }
                ps.setInt(3, collection.getSortOrder());
                ps.setLong(4, collection.getId());
                return ps.executeUpdate() > 0;
            }
        }, false);
        return Boolean.TRUE.equals(ok);
    }

    /** 删除分组：先上提子分组，再删自身（一个事务） */
    public boolean delete(long id) {
        Boolean ok = DatabaseManager.getInstance().withTransaction(connection -> {
            Long parentId = null;
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT `parent_id` FROM `tb_collection` WHERE `id`=?")) {
                ps.setLong(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        long p = rs.getLong(1);
                        parentId = rs.wasNull() ? null : p;
                    }
                }
            }
            try (PreparedStatement ps = connection.prepareStatement(
                    "UPDATE `tb_collection` SET `parent_id`=? WHERE `parent_id`=?")) {
                if (parentId == null) {
                    ps.setNull(1, java.sql.Types.BIGINT);
                } else {
                    ps.setLong(1, parentId);
                }
                ps.setLong(2, id);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = connection.prepareStatement(
                    "DELETE FROM `tb_collection` WHERE `id`=?")) {
                ps.setLong(1, id);
                ps.executeUpdate();
            }
            return true;
        }, false);
        return Boolean.TRUE.equals(ok);
    }

    /** 条目 id → 所属分组名列表（用于表格里的「分组」列） */
    public Map<Long, List<String>> collectionsByEntry() {
        return DatabaseManager.getInstance().withConnection(connection -> {
            String sql = "SELECT ec.`entry_id`, c.`name` FROM `tb_entry_collection` ec"
                    + " JOIN `tb_collection` c ON c.`id` = ec.`collection_id`";
            Map<Long, List<String>> map = new LinkedHashMap<>();
            try (PreparedStatement ps = connection.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    map.computeIfAbsent(rs.getLong("entry_id"), k -> new ArrayList<>())
                            .add(rs.getString("name"));
                }
            }
            return map;
        }, new LinkedHashMap<>());
    }
}
