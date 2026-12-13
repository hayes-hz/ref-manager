package db;

import model.Tag;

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
 * 标签 DAO。
 * <p>
 * <b>ensureTag 是「先查后插」而不是「INSERT IGNORE 后取 ID」。</b>
 * 因为 {@code tb_tag.name} 上有唯一索引，重复插入不会产生新行，此时
 * {@code getGeneratedKeys()} 拿不到 id；只有先 SELECT 命中再复用，才能保证
 * 「同一个标签名永远对应同一个 tag_id」，条目与标签的多对多关系才不会发散。
 * <p>
 * 该方法接收外部传入的 {@link Connection}，因为它要在条目保存的事务里被调用，
 * 必须与主写入共用同一个连接与事务。
 */
public class TagDao {

    /** 列出全部标签（附带条目数，用于标签树显示） */
    public List<Tag> findAll() {
        return DatabaseManager.getInstance().withConnection(connection -> {
            String sql = "SELECT `id`, `name`, `color` FROM `tb_tag` ORDER BY `name`";
            List<Tag> tags = new ArrayList<>();
            try (PreparedStatement ps = connection.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Tag tag = new Tag();
                    tag.setId(rs.getLong("id"));
                    tag.setName(rs.getString("name"));
                    tag.setColor(rs.getString("color"));
                    tags.add(tag);
                }
            }
            return tags;
        }, new ArrayList<>());
    }

    /** 标签名 → 条目数 */
    public Map<String, Integer> countsByTag() {
        return DatabaseManager.getInstance().withConnection(connection -> {
            String sql = "SELECT t.`name`, COUNT(et.`entry_id`) AS c FROM `tb_tag` t"
                    + " LEFT JOIN `tb_entry_tag` et ON et.`tag_id` = t.`id`"
                    + " GROUP BY t.`id`, t.`name` ORDER BY c DESC";
            Map<String, Integer> result = new LinkedHashMap<>();
            try (PreparedStatement ps = connection.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.put(rs.getString("name"), rs.getInt("c"));
                }
            }
            return result;
        }, new LinkedHashMap<>());
    }

    /**
     * 保证标签存在并返回其 id；已存在则直接复用。
     * <p>
     * 注意这里<b>不</b>捕获异常——它运行在事务里，失败必须上抛让外层回滚。
     */
    public long ensureTag(Connection connection, String name) throws SQLException {
        String color = defaultColorFor(name);
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT `id` FROM `tb_tag` WHERE `name` = ?")) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getLong(1);
                }
            }
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO `tb_tag` (`name`, `color`) VALUES (?,?)",
                Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, name);
            ps.setString(2, color);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getLong(1);
                }
            }
        }
        return -1;
    }

    /** 独立（非事务）场景下的建标签入口 */
    public long create(String name, String color) {
        Long id = DatabaseManager.getInstance().withConnection(connection -> {
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO `tb_tag` (`name`, `color`) VALUES (?,?)"
                            + " ON DUPLICATE KEY UPDATE `color` = VALUES(`color`)",
                    Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, name);
                ps.setString(2, color == null || color.isBlank() ? defaultColorFor(name) : color);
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

    public boolean delete(String name) {
        Boolean ok = DatabaseManager.getInstance().withConnection(connection -> {
            try (PreparedStatement ps = connection.prepareStatement("DELETE FROM `tb_tag` WHERE `name`=?")) {
                ps.setString(1, name);
                return ps.executeUpdate() > 0;
            }
        }, false);
        return Boolean.TRUE.equals(ok);
    }

    /**
     * 由标签名稳定地推导一个颜色。
     * <p>
     * 用「名字哈希 → 色相」而不是随机色，好处是同一个标签在任何一次运行里颜色都一样，
     * 界面上不会出现「昨天蓝色今天绿色」的困惑。
     */
    public static String defaultColorFor(String name) {
        int hash = name == null ? 0 : Math.abs(name.hashCode());
        float hue = (hash % 360) / 360f;
        java.awt.Color color = java.awt.Color.getHSBColor(hue, 0.55f, 0.80f);
        return String.format("#%02X%02X%02X", color.getRed(), color.getGreen(), color.getBlue());
    }
}
