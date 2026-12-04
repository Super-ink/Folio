import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;
import javax.swing.UIManager;

/** Folio 纸入口。 */
public final class CppWorkbench {
    private CppWorkbench() {
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
                Theme.initDefaults();
                ToolTipManager.sharedInstance().setInitialDelay(320);
                openMainWindow();
            } catch (Throwable error) {
                reportStartupFailure(error);
            }
        });
    }

    private static void openMainWindow() {
        try {
            Workspace workspace = Workspace.locate();
            MainFrame frame = new MainFrame(workspace);
            // 启动动画是主窗口上的一层遮罩：先盖好再显示窗口，
            // 这样窗口一出现就是完整画面，也不会出现"开在后台"的问题。
            LaunchOverlay overlay = LaunchOverlay.install(frame);
            frame.setExtendedState(frame.getExtendedState() | JFrame.MAXIMIZED_BOTH);
            frame.showFrame();
            if (overlay != null) {
                overlay.start();
            }
            DevSnapshot.install(frame);
        } catch (Throwable error) {
            reportStartupFailure(error);
        }
    }

    private static void reportStartupFailure(Throwable error) {
        error.printStackTrace();
        try {
            JOptionPane.showMessageDialog(null,
                    "程序启动失败：\n" + error.getMessage(),
                    "Folio 纸", JOptionPane.ERROR_MESSAGE);
        } catch (Throwable ignored) {
        }
    }
}
