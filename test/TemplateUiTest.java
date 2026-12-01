import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.Action;
import javax.swing.JDialog;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/** 开发期用：验证参考模板下拉菜单的打开、撤销、保存和删除。 */
public final class TemplateUiTest {
    private TemplateUiTest() {
    }

    public static void main(String[] args) {
        int exit = 0;
        try {
            run();
            System.out.println("TemplateUiTest: ALL PASSED");
        } catch (Throwable error) {
            error.printStackTrace();
            exit = 1;
        } finally {
            System.exit(exit);
        }
    }

    private static void run() throws Exception {
        Path data = Paths.get("build", "template-ui-data");
        deleteTree(data);
        Workspace workspace = new Workspace(data);
        String original = "// 这是原来的参考代码\nint original() { return 0; }\n";
        String dsu = "#include <bits/stdc++.h>\n// 并查集\n";
        String bigInt = "#include <bits/stdc++.h>\n// 高精度\n";
        workspace.save(original, "int main() { return 0; }",
                new ArrayList<>(List.of("3 5\n")), false);
        TemplateStore store = new TemplateStore(workspace.templatesDir());
        store.save("并查集", dsu);
        store.save("高精度", bigInt);

        MainFrame[] holder = new MainFrame[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
                Theme.initDefaults();
                MainFrame frame = new MainFrame(workspace);
                frame.setSize(1440, 900);
                frame.setLocation(30, 30);
                holder[0] = frame;
                frame.showFrame();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        MainFrame frame = holder[0];
        frame.toFront();
        Thread.sleep(900);

        CodeEditor referenceEditor = (CodeEditor) field(frame, "referenceEditor");
        AbstractButton templateButton = (AbstractButton) field(frame, "templateButton");
        check(referenceEditor.getText().equals(original), "initial reference");

        SwingUtilities.invokeAndWait(templateButton::doClick);
        TemplateMenu menu = waitForMenu(frame);
        Rectangle anchor = new Rectangle(templateButton.getLocationOnScreen(),
                templateButton.getSize());
        Rectangle popup = new Rectangle(menu.getLocationOnScreen(), menu.getSize());
        check(popup.y >= anchor.y + anchor.height - 2, "menu should open below the button");
        check(popup.x + popup.width <= anchor.x + anchor.width + 2,
                "menu should align to the button's right edge");
        check(popup.x >= frame.getLocationOnScreen().x, "menu should stay inside the frame");
        check(findButton(menu, "并查集") != null, "menu should list 并查集");
        check(findButton(menu, "高精度") != null, "menu should list 高精度");
        check(findButton(menu, "保存当前参考为模板…") != null, "menu should have save action");
        capturePopup(menu, "build/ui-template-menu.png");

        AbstractButton unionFind = findButton(menu, "并查集");
        SwingUtilities.invokeAndWait(unionFind::doClick);
        Thread.sleep(300);
        check(!menu.isShowing(), "menu should close after opening a template");
        check(dsu.equals(referenceEditor.getText()), "template should replace reference");

        Action undo = referenceEditor.getTextArea().getActionMap().get("editor-undo");
        check(undo != null, "reference editor should have undo");
        SwingUtilities.invokeAndWait(() -> undo.actionPerformed(
                new ActionEvent(referenceEditor, ActionEvent.ACTION_PERFORMED, "undo")));
        Thread.sleep(200);
        check(original.equals(referenceEditor.getText()),
                "undo should restore the reference before the template was opened: "
                        + referenceEditor.getText());

        store.save("新模板", "// 后来添加的模板\n");
        SwingUtilities.invokeAndWait(templateButton::doClick);
        menu = waitForMenu(frame);
        check(findButton(menu, "新模板") != null, "menu should reload templates from disk");
        AbstractButton saveAction = findButton(menu, "保存当前参考为模板…");
        SwingUtilities.invokeLater(saveAction::doClick);

        JDialog saveDialog = waitForDialog("保存参考为模板");
        captureComponent(saveDialog.getContentPane(), "build/ui-template-dialog.png");
        JTextField nameField = findField(saveDialog, JTextField.class);
        check(nameField != null, "name input should exist");
        AbstractButton saveConfirm = findButton(saveDialog, "保存");
        check(saveConfirm != null, "save dialog should have confirm button");

        SwingUtilities.invokeAndWait(() -> nameField.setText("a/b"));
        SwingUtilities.invokeAndWait(saveConfirm::doClick);
        Thread.sleep(200);
        check(saveDialog.isShowing(), "invalid template name should keep the dialog open");
        captureComponent(saveDialog.getContentPane(), "build/ui-template-dialog-error.png");

        SwingUtilities.invokeAndWait(() -> nameField.setText("我的模板"));
        SwingUtilities.invokeAndWait(saveConfirm::doClick);
        waitForDialogToClose(saveDialog);
        waitUntil(() -> store.exists("我的模板"), "saved template should exist on disk");

        SwingUtilities.invokeAndWait(templateButton::doClick);
        menu = waitForMenu(frame);
        AbstractButton myTemplate = findButton(menu, "我的模板");
        check(myTemplate != null, "saved template should appear in menu");
        Container row = myTemplate.getParent();
        AbstractButton delete = findButton(row, "×");
        check(delete != null, "template row should have delete button");
        SwingUtilities.invokeLater(delete::doClick);

        JDialog deleteDialog = waitForDialog("删除模板");
        AbstractButton deleteConfirm = findButton(deleteDialog, "删除");
        check(deleteConfirm != null, "delete dialog should have confirm button");
        SwingUtilities.invokeAndWait(deleteConfirm::doClick);
        waitForDialogToClose(deleteDialog);
        waitUntil(() -> !store.exists("我的模板"), "template should be deleted");

        // 模板很多时应出现滚动条，且行末的 × 仍要可见。
        for (int i = 1; i <= 8; i++) {
            store.save("示例模板" + i, "// 示例 " + i + "\n");
        }
        SwingUtilities.invokeAndWait(templateButton::doClick);
        menu = waitForMenu(frame);
        capturePopup(menu, "build/ui-template-menu-scroll.png");
        check(findButton(menu, "×") != null, "scrollable menu should still show delete buttons");
        TemplateMenu scrollMenu = menu;
        SwingUtilities.invokeAndWait(() -> scrollMenu.setVisible(false));

        SwingUtilities.invokeAndWait(frame::dispose);
    }

    private static TemplateMenu waitForMenu(MainFrame frame) throws Exception {
        long deadline = System.currentTimeMillis() + 4000;
        while (System.currentTimeMillis() < deadline) {
            TemplateMenu menu = (TemplateMenu) field(frame, "activeTemplateMenu");
            if (menu != null && menu.isShowing()) {
                return menu;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("FAILED: template menu did not show");
    }

    private static JDialog waitForDialog(String title) throws Exception {
        long deadline = System.currentTimeMillis() + 4000;
        while (System.currentTimeMillis() < deadline) {
            for (Window window : Window.getWindows()) {
                if (window instanceof JDialog dialog && dialog.isShowing()
                        && title.equals(dialog.getTitle())) {
                    return dialog;
                }
            }
            Thread.sleep(50);
        }
        throw new AssertionError("FAILED: dialog did not show: " + title);
    }

    private static void waitForDialogToClose(JDialog dialog) throws Exception {
        long deadline = System.currentTimeMillis() + 4000;
        while (dialog.isShowing() && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }
        check(!dialog.isShowing(), "dialog should close");
    }

    private static void capturePopup(TemplateMenu menu, String file) throws Exception {
        captureComponent(menu, file);
    }

    private static void captureComponent(Component component, String file) throws Exception {
        BufferedImage image = new BufferedImage(component.getWidth(), component.getHeight(),
                BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        SwingUtilities.invokeAndWait(() -> component.paint(g));
        g.dispose();
        ImageIO.write(image, "png", new File(file));
    }

    private static void waitUntil(BooleanSupplier condition, String message)
            throws InterruptedException {
        long deadline = System.currentTimeMillis() + 4000;
        while (!condition.getAsBoolean() && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }
        check(condition.getAsBoolean(), message);
    }

    private static AbstractButton findButton(Container root, String text) {
        for (Component child : root.getComponents()) {
            if (child instanceof AbstractButton button && text.equals(button.getText())) {
                return button;
            }
            if (child instanceof Container container) {
                AbstractButton found = findButton(container, text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static JTextField findField(Container root, Class<JTextField> type) {
        for (Component child : root.getComponents()) {
            if (type.isInstance(child)) {
                return (JTextField) child;
            }
            if (child instanceof Container container) {
                JTextField found = findField(container, type);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static Object field(Object target, String name) {
        Class<?> type = target.getClass();
        while (type != null) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException e) {
                type = type.getSuperclass();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
        throw new RuntimeException("missing field " + name);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("FAILED: " + message);
        }
    }

    private static void deleteTree(Path path) throws Exception {
        if (!Files.exists(path)) {
            return;
        }
        try (var stream = Files.walk(path)) {
            stream.sorted((a, b) -> b.getNameCount() - a.getNameCount())
                    .forEach(p -> {
                        try {
                            Files.deleteIfExists(p);
                        } catch (Exception ignored) {
                        }
                    });
        }
    }
}
