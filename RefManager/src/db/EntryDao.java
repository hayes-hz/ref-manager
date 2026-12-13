package db;

import model.BibEntry;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 文献条目 DAO。
 * <p>
 * <b>「固定列 + 自定义字段」的映射策略。</b>
 * {@code tb_entry} 只放最常用、要参与 SQL 检索与排序的字段（标题、作者、年份、期刊……），
 * 其余字段（含用户自造的字段）统统写进 {@code tb_custom_field}。
 * 这比「每加一个字段就改表结构」灵活得多，也正是 JabRef 的做法：
 * 关系表负责可检索的核心字段，键值表负责开放扩展。
 * <p>
 * <b>事务边界。</b> 保存一条条目要写 3 张表（entry、entry_tag、entry_collection），
 * 因此 insert/update 都走 {@link DatabaseManager#withTransaction}，
 * 保证不会出现「条目写进去了但标签丢了」的半截数据。
 * <p>
 * <b>无数据库时。</b> 所有方法都通过 {@code withConnection} / {@code withTransaction}，
 * 数据库不可用会直接返回兜底值，不抛异常，界面照常工作。
 */
public class EntryDao {

    /**
     * 「数据库列 → BibEntry 字段名」的读取映射（不含 id / entry_type / year，它们类型特殊）。
     * <p>
     * 写入时的列顺序必须与 {@link #bindEntry} 中 {@code ?} 的顺序严格一致，
     * 因此这里把顺序显式写死，不用反射或注解，避免「改了表结构忘了改代码」的隐性 bug。
     */
    private static final String[][] COLUMN_MAP = {
            {"title", "title"},
            {"authors", "author"},
            {"journal", "journal"},
            {"volume", "volume"},
            {"number", "number"},
            {"pages", "pages"},
            {"doi", "doi"},
            {"url", "url"},
            {"abstract", "abstract"},
            {"file_path", "file"},
            {"note", "note"},
            {"publisher", "publisher"},
            {"keywords", "keywords"},
    };

    /**
     * 已由 {@code tb_entry} 固定列承载的字段名，其余字段写进 {@code tb_custom_field}。
     * <p>
     * {@code booktitle} 特意<b>不</b>在此集合中：它被合并进 journal 列后仍会以自定义字段
     * 的形式保留一份，这样 {@code @inproceedings} 的会议名在「导入 → 导出」往返后不丢失。
     */
    private static final Set<String> FIXED_FIELDS = new LinkedHashSet<>(List.of(
            "title", "author", "year", "journal", "volume", "number", "pages",
            "doi", "url", "abstract", "file", "note", "publisher", "keywords", "type"));

    // ---------------------------------------------------------------- 查询

    /** 读取全部条目（含标签与自定义字段），任何一步失败都返回已读到的部分 */
    public List<BibEntry> findAll() {
        return DatabaseManager.getInstance().withConnection(connection -> {
            List<BibEntry> entries = loadEntries(connection);
            if (entries.isEmpty()) {
                return entries;
            }
            Map<Long, BibEntry> byId = new HashMap<>();
            for (BibEntry e : entries) {
                if (e.getId() != null) {
                    byId.put(e.getId(), e);
                }
            }
            loadTags(connection, byId);
            loadCustomFields(connection, byId);
            loadCollections(connection, byId);
            return entries;
        }, new ArrayList<>());
    }

    private List<BibEntry> loadEntries(Connection connection) throws SQLException {
        String sql = "SELECT `id`, `citation_key`, `entry_type`, `title`, `authors`, `year`,"
                + " `journal`, `volume`, `number`, `pages`, `doi`, `url`, `abstract`,"
                + " `file_path`, `note`, `publisher`, `keywords` FROM `tb_entry`"
                + " ORDER BY `year` DESC, `title` ASC";
        List<BibEntry> entries = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                BibEntry entry = new BibEntry();
                entry.setId(rs.getLong("id"));
                entry.setCitationKey(nvl(rs.getString("citation_key")));
                entry.setEntryType(nvl(rs.getString("entry_type")));
                for (String[] pair : COLUMN_MAP) {
                    String value = rs.getString(pair[0]);
                    if (value != null && !value.isEmpty()) {
                        entry.setField(pair[1], value);
                    }
                }
                int year = rs.getInt("year");
                if (!rs.wasNull() && year > 0) {
                    entry.setYear(year);
                }
                entries.add(entry);
            }
        }
        return entries;
    }

    private void loadTags(Connection connection, Map<Long, BibEntry> byId) throws SQLException {
        String sql = "SELECT et.`entry_id`, t.`name` FROM `tb_entry_tag` et"
                + " JOIN `tb_tag` t ON t.`id` = et.`tag_id`";
        try (PreparedStatement ps = connection.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                BibEntry entry = byId.get(rs.getLong("entry_id"));
                if (entry != null) {
                    entry.addTag(rs.getString("name"));
                }
            }
        }
    }

    private void loadCustomFields(Connection connection, Map<Long, BibEntry> byId) throws SQLException {
        String sql = "SELECT `entry_id`, `field_name`, `field_value` FROM `tb_custom_field`";
        try (PreparedStatement ps = connection.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                BibEntry entry = byId.get(rs.getLong("entry_id"));
                if (entry != null) {
                    entry.setField(rs.getString("field_name"), rs.getString("field_value"));
                }
            }
        }
    }

    private void loadCollections(Connection connection, Map<Long, BibEntry> byId) throws SQLException {
        String sql = "SELECT `entry_id`, `collection_id` FROM `tb_entry_collection`";
        try (PreparedStatement ps = connection.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                BibEntry entry = byId.get(rs.getLong("entry_id"));
                if (entry != null) {
                    entry.addCollectionId(rs.getLong("collection_id"));
                }
            }
        }
    }

    /** 条目总数，供状态栏展示 */
    public int count() {
        return DatabaseManager.getInstance().withConnection(connection -> {
            try (PreparedStatement ps = connection.prepareStatement("SELECT COUNT(*) FROM `tb_entry`");
                 ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }, 0);
    }

    // ---------------------------------------------------------------- 写入

    /**
     * 新增条目，返回自增主键；失败返回 -1。
     * <p>
     * 同一条记录会写三张表，所以必须在一个事务里完成。
     */
    public long insert(BibEntry entry) {
        Long id = DatabaseManager.getInstance().withTransaction(connection -> {
            long newId = insertRow(connection, entry);
            entry.setId(newId);
            saveTags(connection, newId, entry.getTags());
            saveCollections(connection, newId, entry.getCollectionIds());
            saveCustomFields(connection, newId, entry);
            return newId;
        }, -1L);
        return id == null ? -1 : id;
    }

    /** 批量插入（同一事务），返回成功写入的条数 */
    public int insertAll(List<BibEntry> entries) {
        Integer n = DatabaseManager.getInstance().withTransaction(connection -> {
            int count = 0;
            for (BibEntry entry : entries) {
                long id = insertRow(connection, entry);
                entry.setId(id);
                saveTags(connection, id, entry.getTags());
                saveCollections(connection, id, entry.getCollectionIds());
                saveCustomFields(connection, id, entry);
                count++;
            }
            return count;
        }, 0);
        return n == null ? 0 : n;
    }

    /** 更新条目（含标签与自定义字段的重建） */
    public boolean update(BibEntry entry) {
        if (entry.getId() == null) {
            return false;
        }
        Boolean ok = DatabaseManager.getInstance().withTransaction(connection -> {
            String sql = "UPDATE `tb_entry` SET `citation_key`=?, `entry_type`=?, `title`=?,"
                    + " `authors`=?, `year`=?, `journal`=?, `volume`=?, `number`=?, `pages`=?,"
                    + " `doi`=?, `url`=?, `abstract`=?, `file_path`=?, `note`=?,"
                    + " `publisher`=?, `keywords`=? WHERE `id`=?";
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                bindEntry(ps, entry);
                ps.setLong(17, entry.getId());
                ps.executeUpdate();
            }
            long id = entry.getId();
            clearLinks(connection, id);
            saveTags(connection, id, entry.getTags());
            saveCollections(connection, id, entry.getCollectionIds());
            saveCustomFields(connection, id, entry);
            return true;
        }, false);
        return Boolean.TRUE.equals(ok);
    }

    /** 删除条目（关联表由外键 ON DELETE CASCADE 自动清理） */
    public boolean delete(long id) {
        Boolean ok = DatabaseManager.getInstance().withConnection(connection -> {
            try (PreparedStatement ps = connection.prepareStatement("DELETE FROM `tb_entry` WHERE `id`=?")) {
                ps.setLong(1, id);
                return ps.executeUpdate() > 0;
            }
        }, false);
        return Boolean.TRUE.equals(ok);
    }

    /** 清空全部条目（界面上的「重置示例库」用） */
    public boolean deleteAll() {
        Boolean ok = DatabaseManager.getInstance().withConnection(connection -> {
            try (Statement st = connection.createStatement()) {
                st.executeUpdate("DELETE FROM `tb_entry`");
                return true;
            }
        }, false);
        return Boolean.TRUE.equals(ok);
    }

    // ---------------------------------------------------------------- 内部辅助

    private long insertRow(Connection connection, BibEntry entry) throws SQLException {
        String sql = "INSERT INTO `tb_entry` (`citation_key`, `entry_type`, `title`, `authors`,"
                + " `year`, `journal`, `volume`, `number`, `pages`, `doi`, `url`, `abstract`,"
                + " `file_path`, `note`, `publisher`, `keywords`)"
                + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
        try (PreparedStatement ps = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            bindEntry(ps, entry);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getLong(1);
                }
            }
        }
        return -1;
    }

    /**
     * 按 {@code INSERT/UPDATE} 语句里 {@code ?} 的出现顺序绑定 1..16 共 16 个参数。
     * <p>
     * 顺序即：citation_key, entry_type, title, authors, year, journal, volume, number,
     * pages, doi, url, abstract, file_path, note, publisher, keywords。
     */
    private void bindEntry(PreparedStatement ps, BibEntry entry) throws SQLException {
        String citationKey = entry.getCitationKey();
        if (citationKey == null || citationKey.isBlank()) {
            citationKey = "entry" + System.nanoTime();
            entry.setCitationKey(citationKey);
        }
        ps.setString(1, citationKey);
        ps.setString(2, entry.getEntryType());
        ps.setString(3, entry.getTitle());
        ps.setString(4, entry.getAuthorField());
        if (entry.getYear() > 0) {
            ps.setInt(5, entry.getYear());
        } else {
            ps.setNull(5, java.sql.Types.INTEGER);
        }
        ps.setString(6, entry.getJournal());
        ps.setString(7, entry.getField("volume"));
        ps.setString(8, entry.getField("number"));
        ps.setString(9, entry.getField("pages"));
        ps.setString(10, entry.getField("doi"));
        ps.setString(11, entry.getField("url"));
        ps.setString(12, entry.getField("abstract"));
        ps.setString(13, entry.getField("file"));
        ps.setString(14, entry.getField("note"));
        ps.setString(15, entry.getField("publisher"));
        ps.setString(16, entry.getField("keywords"));
    }

    private void clearLinks(Connection connection, long entryId) throws SQLException {
        for (String table : new String[]{"tb_entry_tag", "tb_entry_collection", "tb_custom_field"}) {
            try (PreparedStatement ps = connection.prepareStatement(
                    "DELETE FROM `" + table + "` WHERE `entry_id`=?")) {
                ps.setLong(1, entryId);
                ps.executeUpdate();
            }
        }
    }

    private void saveTags(Connection connection, long entryId, Set<String> tags) throws SQLException {
        if (tags == null || tags.isEmpty()) {
            return;
        }
        TagDao tagDao = new TagDao();
        for (String tag : tags) {
            long tagId = tagDao.ensureTag(connection, tag);
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT IGNORE INTO `tb_entry_tag` (`entry_id`, `tag_id`) VALUES (?,?)")) {
                ps.setLong(1, entryId);
                ps.setLong(2, tagId);
                ps.executeUpdate();
            }
        }
    }

    private void saveCollections(Connection connection, long entryId, Set<Long> collectionIds) throws SQLException {
        if (collectionIds == null || collectionIds.isEmpty()) {
            return;
        }
        for (Long collectionId : collectionIds) {
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT IGNORE INTO `tb_entry_collection` (`entry_id`, `collection_id`) VALUES (?,?)")) {
                ps.setLong(1, entryId);
                ps.setLong(2, collectionId);
                ps.executeUpdate();
            }
        }
    }

    /** 把固定列之外的字段写入自定义字段表——这是「开放字段」落地的关键 */
    private void saveCustomFields(Connection connection, long entryId, BibEntry entry) throws SQLException {
        Map<String, String> extra = new LinkedHashMap<>();
        for (Map.Entry<String, String> field : entry.getFields().entrySet()) {
            if (!FIXED_FIELDS.contains(field.getKey()) && !field.getValue().isBlank()) {
                extra.put(field.getKey(), field.getValue());
            }
        }
        for (Map.Entry<String, String> field : extra.entrySet()) {
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO `tb_custom_field` (`entry_id`, `field_name`, `field_value`) VALUES (?,?,?)")) {
                ps.setLong(1, entryId);
                ps.setString(2, field.getKey());
                ps.setString(3, field.getValue());
                ps.executeUpdate();
            }
        }
    }

    private static String nvl(String s) {
        return s == null ? "" : s;
    }
}
