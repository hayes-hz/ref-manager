package db;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 导入日志 DAO（对应 {@code tb_import_log}）。
 * <p>
 * 每次从 .bib 文件导入都会写一条：源文件、总条数、新增数、合并数。
 * 它的价值在于「可追溯」——用户批量导入一批文献后，过几天想确认「这批到底进没进、
 * 去重合并了多少条」，看日志比重新数一遍条目快得多。
 * <p>
 * 日志属于「写了就很少读」的数据，因此表结构刻意保持极简（无外键、无级联），
 * 即使关联的条目后来被删掉，历史记录依然完整。
 */
public class ImportLogDao {

    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 记录一次导入；失败静默（日志不该影响主流程） */
    public void record(String sourceFile, int total, int inserted, int merged) {
        DatabaseManager.getInstance().withConnection(connection -> {
            String sql = "INSERT INTO `tb_import_log` (`source_file`, `total`, `inserted`, `merged`)"
                    + " VALUES (?,?,?,?)";
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setString(1, sourceFile);
                ps.setInt(2, total);
                ps.setInt(3, inserted);
                ps.setInt(4, merged);
                ps.executeUpdate();
            }
            return null;
        }, null);
    }

    /** 读取最近若干条导入记录，返回「时间 / 文件 / 总数 / 新增 / 合并」摘要 */
    public List<Map<String, String>> recent(int limit) {
        return DatabaseManager.getInstance().withConnection(connection -> {
            String sql = "SELECT `source_file`, `total`, `inserted`, `merged`, `created_at`"
                    + " FROM `tb_import_log` ORDER BY `id` DESC LIMIT ?";
            List<Map<String, String>> rows = new ArrayList<>();
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setInt(1, limit);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Map<String, String> row = new LinkedHashMap<>();
                        row.put("time", format(rs.getTimestamp("created_at")));
                        row.put("file", rs.getString("source_file"));
                        row.put("total", String.valueOf(rs.getInt("total")));
                        row.put("inserted", String.valueOf(rs.getInt("inserted")));
                        row.put("merged", String.valueOf(rs.getInt("merged")));
                        rows.add(row);
                    }
                }
            }
            return rows;
        }, new ArrayList<>());
    }

    private static String format(java.sql.Timestamp timestamp) {
        if (timestamp == null) {
            return LocalDateTime.now().format(FORMAT);
        }
        return timestamp.toLocalDateTime().format(FORMAT);
    }
}
