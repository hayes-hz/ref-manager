import db.DatabaseManager;
import service.RefLibrary;
import view.MainFrame;
import view.UITheme;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/**
 * 程序入口。
 * <p>
 * <b>为什么要把界面创建放进 {@code SwingUtilities.invokeLater}？</b>
 * 因为 Swing 组件不是线程安全的，所有对组件的访问都必须在「事件分发线程」
 * （Event Dispatch Thread，EDT）上进行。{@code main} 运行在主线程，
 * 直接在 main 里 {@code new JFrame()} 会埋下随机崩溃的隐患
 * （表现为偶发的界面卡死或 {@code NullPointerException}）。
 * {@code invokeLater} 把创建动作投递到 EDT，是 Swing 程序的规范起手式。
 * <p>
 * <b>启动顺序。</b>
 * <ol>
 *   <li>设置外观（LookAndFeel）与字体 —— 必须在创建任何组件之前；</li>
 *   <li>探测数据库（连不上就自动降级，不会中断启动）；</li>
 *   <li>在 EDT 上创建并显示主窗口。</li>
 * </ol>
 * 数据库探测失败只打印一行提示，程序照常打开并装载内置示例数据，
 * 因此「老师电脑上没装 MySQL」也不会影响演示。
 */
public class Main {

    public static void main(String[] args) {
        // 1) 先设置外观与全局字体
        UITheme.install();

        // 2) 提前探测数据库，把结果打印到控制台便于排查
        System.out.println("========================================");
        System.out.println("  文献管理助手 RefManager 正在启动 ...");
        System.out.println("========================================");
        DatabaseManager.getInstance().initialize();
        DatabaseManager manager = DatabaseManager.getInstance();
        if (manager.isAvailable()) {
            System.out.println("[启动] 数据库可用，文献库将持久化到 MySQL。");
        } else {
            System.out.println("[启动] 数据库不可用（" + manager.lastError()
                    + "），已切换为内置示例数据模式，所有功能仍可正常使用。");
        }

        // 3) 在事件分发线程上创建界面
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
                // 系统外观不可用时沿用当前设置
            }
            MainFrame frame = new MainFrame();
            frame.setVisible(true); // 第 9 章强调：不调用 setVisible(true) 窗口永远不会出现
            System.out.println("[启动] 主窗口已显示。");
        });
    }

    /** 供外部（如将来做命令行批量导入）复用的入口：只建库模型不建界面 */
    public static RefLibrary createLibrary() {
        return new RefLibrary();
    }
}
