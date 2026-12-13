package db;

/**
 * 数据库连接参数。
 * <p>
 * 集中放在一个类里，方便课程设计验收时「改一处即可换环境」。
 * 默认值对应本机演示环境（MySQL 8.x，localhost:3306，root，库名 refmanager）。
 * 口令通过环境变量 {@code MYTHOUGHT_DB_PASSWORD} 注入，不写进仓库。
 * <p>
 * <b>连接串里的几个参数为什么必须写？</b>
 * <ul>
 *   <li>{@code useUnicode} + {@code characterEncoding=utf8}：中文标题、作者、摘要不乱码；</li>
 *   <li>{@code serverTimezone=Asia/Shanghai}：MySQL 8 要求显式声明时区，否则驱动直接抛异常；</li>
 *   <li>{@code allowPublicKeyRetrieval=true} + {@code useSSL=false}：本地开发用
 *       caching_sha2_password 认证时，不加这两项会连不上（这是 MySQL 8 的常见坑）；</li>
 *   <li>{@code rewriteBatchedStatements=true}：批量导入时把多条 INSERT 合并发送。</li>
 * </ul>
 */
public final class DbConfig {

    /** 数据库主机 */
    public static String host = "localhost";
    /** 端口 */
    public static int port = 3306;
    /** 数据库名 */
    public static String database = "refmanager";
    /** 用户名 */
    public static String user = "root";
    /** 口令：取环境变量 MYTHOUGHT_DB_PASSWORD */
    public static String password = System.getenv().getOrDefault("MYTHOUGHT_DB_PASSWORD", "");

    private DbConfig() {
    }

    public static String jdbcUrl() {
        return "jdbc:mysql://" + host + ":" + port + "/" + database
                + "?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai"
                + "&useSSL=false&allowPublicKeyRetrieval=true&rewriteBatchedStatements=true";
    }

    /** 不含库名的连接串，用于「库还没建好」时自动建库 */
    public static String serverUrl() {
        return "jdbc:mysql://" + host + ":" + port
                + "/?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai"
                + "&useSSL=false&allowPublicKeyRetrieval=true";
    }
}
