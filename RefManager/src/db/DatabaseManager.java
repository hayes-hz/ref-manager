package db;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/**
 * 数据库连接管理（单例）。
 * <p>
 * <b>核心设计：没有数据库时程序必须照常可用。</b>
 * 答辩或演示环境里不一定装了 MySQL，如果一上来就抛异常，整个系统就打不开了。
 * 因此这里采用「探测 + 降级」策略：启动时尝试连一次，
 * 连不上就把 {@code available} 置为 false 并打印一行提示，
 * 之后所有 DAO 调用都会直接返回兜底值（空列表 / false / 0），界面功能完全不受影响——
 * 用户仍然可以导入 .bib、编辑条目、检索、生成引用，只是数据不落库而已。
 * 这样「有没有数据库」从一个硬依赖变成了一个可选增强。
 * <p>
 * <b>为什么不用连接池？</b>
 * 本系统的数据库访问集中在「打开界面时读一次、每次编辑后写一条」这种低频场景，
 * 并发压力极小。引入连接池会多出配置与关闭逻辑，收益不成正比。
 * 这里每次操作新建连接、用完即关（try-with-resources），更简单也更不容易出连接泄漏。
 * <p>
 * <b>编译期不依赖驱动 jar。</b> JDBC 驱动用 {@code Class.forName} 反射加载，
 * 因此编译时 classpath 里不需要 mysql-connector，只要运行时 lib/ 下有即可。
 */
public final class DatabaseManager {

    /** 让调用方在「有连接」的上下文中执行 SQL，并显式声明失败时的兜底返回值 */
    @FunctionalInterface
    public interface SqlFunction<T> {
        T apply(Connection connection) throws SQLException;
    }

    private static final DatabaseManager INSTANCE = new DatabaseManager();
    private static final String DRIVER_CLASS = "com.mysql.cj.jdbc.Driver";

    private boolean available;
    private boolean schemaReady;
    private String lastError = "";
    private boolean initialized;

    private DatabaseManager() {
    }

    public static DatabaseManager getInstance() {
        return INSTANCE;
    }

    /**
     * 初始化：加载驱动并探测一次连接。
     * <p>
     * 可重复调用，重复调用只探测一次，避免每开一个窗口就重连一次。
     * 探测成功后顺带执行一次轻量级的「补建表」检查，保证第一次运行也能直接落库。
     */
    public synchronized void initialize() {
        if (initialized) {
            return;
        }
        initialized = true;

        try {
            Class.forName(DRIVER_CLASS);
        } catch (ClassNotFoundException e) {
            available = false;
            lastError = "未找到 MySQL 驱动，请把驱动 jar 放入 lib/ 目录";
            System.out.println("[数据库] " + lastError + " —— 已进入无数据库模式");
            return;
        }

        try (Connection connection = DriverManager.getConnection(
                DbConfig.jdbcUrl(), DbConfig.user, DbConfig.password)) {
            available = connection != null && !connection.isClosed();
            if (available) {
                System.out.println("[数据库] 连接成功：" + DbConfig.jdbcUrl());
            }
        } catch (SQLException e) {
            available = false;
            lastError = e.getMessage();
            System.out.println("[数据库] 连接失败：" + lastError + " —— 已进入无数据库模式");
        }
    }

    /** 数据库是否可用；不可用时所有持久化调用都会被静默跳过 */
    public synchronized boolean isAvailable() {
        return available;
    }

    /** 上一次失败的原因，供状态栏展示 */
    public synchronized String lastError() {
        return lastError;
    }

    /** 手动重新探测一次（用户在界面上改完配置后可点「重新连接」） */
    public synchronized void reconnect() {
        initialized = false;
        schemaReady = false;
        initialize();
    }

    /** 供 DAO 直接取连接的入口（调用方负责关闭） */
    public Connection openConnection() throws SQLException {
        return DriverManager.getConnection(DbConfig.jdbcUrl(), DbConfig.user, DbConfig.password);
    }

    /**
     * 在连接上下文中执行操作。
     * <p>
     * 这是 DAO 的唯一入口：不可用时直接返回 {@code fallback}，
     * 出现 SQLException 时打印日志并返回 {@code fallback}。
     * 因此上层调用者永远不需要写 try/catch，也不会因为数据库问题让界面崩溃。
     *
     * @param action   实际的 SQL 操作
     * @param fallback 不可用或失败时的返回值
     */
    public <T> T withConnection(SqlFunction<T> action, T fallback) {
        if (!isAvailable()) {
            return fallback;
        }
        try (Connection connection = openConnection()) {
            return action.apply(connection);
        } catch (SQLException e) {
            lastError = e.getMessage();
            System.out.println("[数据库] 操作失败：" + e.getMessage());
            return fallback;
        }
    }

    /**
     * 在<b>事务</b>中执行操作。
     * <p>
     * 「条目 + 标签 + 分组关联」是一次逻辑写入，必须同生共死，否则一旦中途失败
     * 就会出现「有标签没有条目」的脏数据。这里统一关闭自动提交、成功才 commit、
     * 异常则 rollback，把事务边界收口到一个地方，DAO 里不再重复写样板代码。
     */
    public <T> T withTransaction(SqlFunction<T> action, T fallback) {
        if (!isAvailable()) {
            return fallback;
        }
        Connection connection = null;
        try {
            connection = openConnection();
            connection.setAutoCommit(false);
            T result = action.apply(connection);
            connection.commit();
            return result;
        } catch (SQLException e) {
            lastError = e.getMessage();
            System.out.println("[数据库] 事务失败已回滚：" + e.getMessage());
            if (connection != null) {
                try {
                    connection.rollback();
                } catch (SQLException ignored) {
                    // 回滚失败通常意味着连接已断开，无需进一步处理
                }
            }
            return fallback;
        } finally {
            if (connection != null) {
                try {
                    connection.setAutoCommit(true);
                    connection.close();
                } catch (SQLException ignored) {
                    // 关闭失败不影响业务结果
                }
            }
        }
    }

    /** 标记建表脚本已执行（由 SchemaInitializer 调用，避免重复建表） */
    public synchronized void markSchemaReady() {
        schemaReady = true;
    }

    public synchronized boolean isSchemaReady() {
        return schemaReady;
    }
}
