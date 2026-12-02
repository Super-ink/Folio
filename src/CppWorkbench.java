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
                Workspace workspace = Workspace.locate();
                MainFrame frame = new MainFrame(workspace);
                frame.setExtendedState(frame.getExtendedState() | JFrame.MAXIMIZED_BOTH);
                frame.showFrame();
                DevSnapshot.install(frame);
            } catch (Throwable error) {
                error.printStackTrace();
                try {
                    JOptionPane.showMessageDialog(null,
                            "程序启动失败：\n" + error.getMessage(),
                            "Folio 纸", JOptionPane.ERROR_MESSAGE);
                } catch (Throwable ignored) {
                }
            }
        });
    }
}
