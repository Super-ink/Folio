import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** 与深色界面配套的简单确认/输入弹窗。 */
final class Dialogs {
    private Dialogs() {
    }

    /** 返回 null 表示用户取消；validator 返回非空文本时留在弹窗内显示错误。 */
    static String prompt(Component parent, String title, String message,
                         String initialValue, String confirmText, TextValidator validator) {
        Window owner = parent instanceof Window
                ? (Window) parent
                : SwingUtilities.getWindowAncestor(parent);
        final String[] result = {null};
        JDialog dialog = new JDialog(owner, title, JDialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        try {
            dialog.setIconImage(Icons.appImage(32));
        } catch (Exception ignored) {
        }

        JPanel content = new JPanel(new BorderLayout(0, 16));
        content.setBackground(Theme.CARD);
        content.setBorder(new EmptyBorder(20, 22, 16, 22));

        JPanel center = new JPanel(new GridBagLayout());
        center.setOpaque(false);
        JLabel text = new JLabel(toHtml(message));
        text.setFont(Theme.ui(Font.PLAIN, 13));
        text.setForeground(Theme.TEXT_SOFT);
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridx = 0;
        gc.gridy = 0;
        gc.weightx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.anchor = GridBagConstraints.WEST;
        gc.insets = new Insets(0, 0, 10, 0);
        center.add(text, gc);

        JTextField field = new JTextField(initialValue == null ? "" : initialValue);
        field.setFont(Theme.ui(Font.PLAIN, 13));
        field.setBackground(Theme.EDITOR_BG);
        field.setForeground(Theme.TEXT);
        field.setCaretColor(Theme.ACCENT);
        field.setSelectionColor(Theme.SELECTION);
        field.setSelectedTextColor(Theme.TEXT);
        field.setBorder(new CompoundBorder(
                new LineBorder(Theme.BORDER, 1), new EmptyBorder(6, 9, 6, 9)));
        GridBagConstraints fieldGc = new GridBagConstraints();
        fieldGc.gridx = 0;
        fieldGc.gridy = 1;
        fieldGc.weightx = 1;
        fieldGc.fill = GridBagConstraints.HORIZONTAL;
        fieldGc.anchor = GridBagConstraints.WEST;
        center.add(field, fieldGc);

        JLabel error = new JLabel(" ");
        error.setFont(Theme.ui(Font.PLAIN, 11));
        error.setForeground(Theme.RED);
        field.getDocument().addDocumentListener(new DocumentListener() {
            private void clear() {
                error.setText(" ");
            }

            @Override
            public void insertUpdate(DocumentEvent e) {
                clear();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                clear();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                clear();
            }
        });
        GridBagConstraints errorGc = new GridBagConstraints();
        errorGc.gridx = 0;
        errorGc.gridy = 2;
        errorGc.weightx = 1;
        errorGc.fill = GridBagConstraints.HORIZONTAL;
        errorGc.anchor = GridBagConstraints.WEST;
        errorGc.insets = new Insets(4, 0, 0, 0);
        center.add(error, errorGc);
        content.add(center, BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        UiComponents.FlatButton cancel = new UiComponents.FlatButton(
                "取消", null, new Color(0, 0, 0, 0), Theme.MUTED);
        cancel.setBorder(new EmptyBorder(7, 18, 7, 18));
        cancel.addActionListener(e -> dialog.dispose());

        UiComponents.FlatButton confirm = new UiComponents.FlatButton(
                confirmText, null, Theme.ACCENT, Color.WHITE);
        confirm.setBorder(new EmptyBorder(7, 18, 7, 18));
        Runnable accept = () -> {
            String raw = field.getText();
            String problem = validator == null ? null : validator.validate(raw);
            if (problem != null && !problem.isBlank()) {
                error.setText(problem);
                field.requestFocusInWindow();
                return;
            }
            result[0] = raw;
            dialog.dispose();
        };
        confirm.addActionListener(e -> accept.run());
        buttons.add(cancel);
        buttons.add(confirm);
        content.add(buttons, BorderLayout.SOUTH);

        dialog.setContentPane(content);
        dialog.getRootPane().setDefaultButton(confirm);
        dialog.getRootPane().registerKeyboardAction(
                e -> dialog.dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.pack();
        dialog.setMinimumSize(new Dimension(400, dialog.getPreferredSize().height));
        dialog.setResizable(false);
        dialog.setLocationRelativeTo(parent);
        field.selectAll();
        SwingUtilities.invokeLater(field::requestFocusInWindow);
        dialog.setVisible(true);
        return result[0];
    }

    interface TextValidator {
        String validate(String text);
    }

    static boolean confirm(Component parent, String title, String message, String confirmText) {
        Window owner = parent instanceof Window
                ? (Window) parent
                : SwingUtilities.getWindowAncestor(parent);
        final boolean[] result = {false};
        JDialog dialog = new JDialog(owner, title, JDialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        try {
            dialog.setIconImage(Icons.appImage(32));
        } catch (Exception ignored) {
        }

        JPanel content = new JPanel(new BorderLayout(0, 18));
        content.setBackground(Theme.CARD);
        content.setBorder(new EmptyBorder(20, 22, 16, 22));

        JLabel text = new JLabel(toHtml(message));
        text.setFont(Theme.ui(Font.PLAIN, 13));
        text.setForeground(Theme.TEXT_SOFT);
        content.add(text, BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);

        UiComponents.FlatButton cancel = new UiComponents.FlatButton(
                "取消", null, new Color(0, 0, 0, 0), Theme.MUTED);
        cancel.setBorder(new EmptyBorder(7, 18, 7, 18));
        cancel.addActionListener(e -> dialog.dispose());

        UiComponents.FlatButton confirm = new UiComponents.FlatButton(
                confirmText, null, Theme.DANGER, Color.WHITE);
        confirm.setBorder(new EmptyBorder(7, 18, 7, 18));
        confirm.addActionListener(e -> {
            result[0] = true;
            dialog.dispose();
        });

        buttons.add(cancel);
        buttons.add(confirm);
        content.add(buttons, BorderLayout.SOUTH);

        dialog.setContentPane(content);
        dialog.getRootPane().setDefaultButton(confirm);
        dialog.getRootPane().registerKeyboardAction(
                e -> dialog.dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.pack();
        dialog.setMinimumSize(new Dimension(360, dialog.getPreferredSize().height));
        dialog.setResizable(false);
        dialog.setLocationRelativeTo(parent);
        dialog.setVisible(true);
        return result[0];
    }

    private static String toHtml(String message) {
        String escaped = message == null ? "" : message
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\n", "<br>");
        return "<html><div style='width:340px; line-height:1.55'>" + escaped + "</div></html>";
    }
}
