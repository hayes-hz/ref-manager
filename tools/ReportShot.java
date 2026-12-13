import view.MainFrame;

import javax.imageio.ImageIO;
import javax.swing.JTabbedPane;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Field;

/**
 * 报告运行效果截图工具：启动主窗口，依次切到「文献列表 / 统计分析 / 重复条目」
 * 三个页签，把窗口内容离屏渲染成 PNG，供报告 4.4.2 节使用。
 *
 * 离屏渲染（rootPane().paint(Graphics2D)）而不是 Robot 抓屏：
 * 不会把压在窗口上的其它窗口拍进去，且没有真实显示器的环境同样可用。
 *
 * 编译运行（项目根目录）：
 *   javac -encoding UTF-8 -cp "RefManager/out/production/RefManager" -d tools/out tools/ReportShot.java
 *   java -Dfile.encoding=UTF-8 -cp "RefManager/out/production/RefManager;lib/*;tools/out" ReportShot
 */
public class ReportShot {

    private static final String OUTPUT_DIR = "docs/images";

    private static MainFrame frame;

    public static void main(String[] args) throws Exception {
        File dir = new File(OUTPUT_DIR);
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IllegalStateException("无法创建输出目录：" + dir.getAbsolutePath());
        }

        SwingUtilities.invokeAndWait(() -> {
            frame = new MainFrame();
            frame.setExtendedState(JFrame.MAXIMIZED_BOTH);
            frame.setVisible(true);
        });
        pause(1800);
        capture("fig4-1_主界面.png");

        // 主选项卡：0 文献列表 / 1 统计分析 / 2 引用预览 / 3 重复条目。
        // mainTabs 是 MainFrame 的私有字段，截图工具用反射切换，不为此改动源码。
        switchMainTab(1);
        pause(800);
        capture("fig4-2_统计分析.png");

        switchMainTab(3);
        pause(800);
        capture("fig4-3_重复条目.png");

        System.out.println("截图完成，输出目录：" + dir.getAbsolutePath());
        System.exit(0);
    }

    private static void switchMainTab(int index) throws Exception {
        Field field = MainFrame.class.getDeclaredField("mainTabs");
        field.setAccessible(true);
        JTabbedPane tabs = (JTabbedPane) field.get(frame);
        SwingUtilities.invokeAndWait(() -> tabs.setSelectedIndex(index));
    }

    private static void capture(String fileName) throws Exception {
        int width = frame.getRootPane().getWidth();
        int height = frame.getRootPane().getHeight();
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        SwingUtilities.invokeAndWait(() -> {
            Graphics2D g = image.createGraphics();
            frame.getRootPane().paint(g);
            g.dispose();
        });
        File target = new File(OUTPUT_DIR, fileName);
        ImageIO.write(image, "png", target);
        System.out.println("  已保存 " + target.getPath() + "  (" + width + "x" + height + ")");
    }

    private static void pause(long millis) throws InterruptedException {
        Thread.sleep(millis);
    }
}
