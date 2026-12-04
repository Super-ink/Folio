import javax.swing.JPanel;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Insets;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.util.ArrayList;
import java.util.List;

/** 样例管理：每个标签对应一份输入和一份预期输出，随时可编辑、增加或删除。 */
final class SamplePanel extends JPanel {
    private static final String INPUT_PLACEHOLDER = "编辑样例输入，运行时会自动喂给程序…";
    private static final String EXPECTED_PLACEHOLDER = "填写预期输出；留空则不判定 AC…";
    private static final String MODE_INPUT = "input";
    private static final String MODE_EXPECTED = "expected";

    private final CardLayout cards = new CardLayout();
    private final JPanel cardHost = new JPanel(cards);
    private final JPanel tabStrip = new JPanel(new WrapFlowLayout(FlowLayout.LEFT, 6, 4));
    private final List<Sample> samples = new ArrayList<>();
    private final List<UiComponents.Tab> tabButtons = new ArrayList<>();
    private javax.swing.ButtonGroup tabGroup = new javax.swing.ButtonGroup();

    private int currentIndex;
    private int cardSequence;
    private boolean loading;
    private boolean showExpected;
    private Runnable onChange = () -> {
    };

    private static final class Sample {
        final String cardName;
        final CodeEditor input;
        final CodeEditor expected;
        final CardLayout modeCards = new CardLayout();
        final JPanel modeHost;

        Sample(String cardName, CodeEditor input, CodeEditor expected) {
            this.cardName = cardName;
            this.input = input;
            this.expected = expected;
            modeHost = new JPanel(modeCards);
            modeHost.setOpaque(false);
            modeHost.add(input, MODE_INPUT);
            modeHost.add(expected, MODE_EXPECTED);
        }
    }

    SamplePanel() {
        super(new BorderLayout());
        setOpaque(false);

        tabStrip.setOpaque(false);
        tabStrip.setBorder(new EmptyBorder(2, 0, 3, 0));
        cardHost.setOpaque(false);

        add(tabStrip, BorderLayout.NORTH);
        add(UiComponents.roundedSurface(cardHost), BorderLayout.CENTER);
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                tabStrip.revalidate();
            }
        });
    }

    void setOnChange(Runnable onChange) {
        this.onChange = onChange == null ? () -> {
        } : onChange;
    }

    void setSamples(List<String> contents) {
        setSamples(contents, List.of());
    }

    void setSamples(List<String> contents, List<String> expectedContents) {
        loading = true;
        cardHost.removeAll();
        samples.clear();
        tabButtons.clear();
        currentIndex = 0;

        if (contents == null || contents.isEmpty()) {
            createSample("", "");
        } else {
            for (int i = 0; i < contents.size(); i++) {
                createSample(contents.get(i) == null ? "" : contents.get(i),
                        expectedContents != null && i < expectedContents.size()
                                ? expectedContents.get(i) : "");
            }
        }

        rebuildTabs();
        select(currentIndex, false);
        loading = false;
        revalidate();
        repaint();
    }

    private void createSample(String inputContent, String expectedContent) {
        CodeEditor input = new CodeEditor(INPUT_PLACEHOLDER, false, 13);
        input.setText(inputContent);
        trackChanges(input);

        CodeEditor expected = new CodeEditor(EXPECTED_PLACEHOLDER, false, 13);
        expected.setText(expectedContent);
        trackChanges(expected);

        String cardName = "sample-card-" + (++cardSequence);
        Sample sample = new Sample(cardName, input, expected);
        sample.modeCards.show(sample.modeHost, showExpected ? MODE_EXPECTED : MODE_INPUT);
        cardHost.add(sample.modeHost, cardName);
        samples.add(sample);
    }

    private void trackChanges(CodeEditor editor) {
        editor.addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                fireChanged();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                fireChanged();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                fireChanged();
            }
        });
    }

    private void rebuildTabs() {
        tabStrip.removeAll();
        tabButtons.clear();
        tabGroup = new javax.swing.ButtonGroup();
        for (int i = 0; i < samples.size(); i++) {
            final int index = i;
            UiComponents.Tab tab = new UiComponents.Tab("样例 " + (i + 1)).chip();
            tab.setSelected(i == currentIndex);
            tab.addActionListener(e -> select(index, true));
            tabGroup.add(tab);
            tabButtons.add(tab);
            tabStrip.add(tab);
        }
        tabStrip.revalidate();
        tabStrip.repaint();
    }

    void select(int index, boolean focusEditor) {
        if (index < 0 || index >= samples.size()) {
            return;
        }
        currentIndex = index;
        cards.show(cardHost, samples.get(index).cardName);
        for (int i = 0; i < tabButtons.size(); i++) {
            tabButtons.get(i).setSelected(i == index);
        }
        if (focusEditor) {
            focusEditor(samples.get(index));
        }
    }

    void addSample() {
        loading = true;
        createSample("", "");
        currentIndex = samples.size() - 1;
        rebuildTabs();
        select(currentIndex, false);
        loading = false;
        revalidate();
        repaint();
        fireChanged();
        focusSelected();
    }

    boolean removeCurrentSample() {
        if (samples.size() <= 1) {
            return false;
        }
        int index = Math.max(0, Math.min(currentIndex, samples.size() - 1));
        Sample target = samples.get(index);
        String content = target.input.getText() + target.expected.getText();
        if (!content.isBlank()) {
            boolean confirmed = Dialogs.confirm(this, "删除样例",
                    "确定删除「样例 " + (index + 1) + "」吗？\n其中的输入和预期输出会一并删除，且无法撤销。",
                    "删除");
            if (!confirmed) {
                return false;
            }
        }

        cardHost.remove(target.modeHost);
        samples.remove(index);
        if (currentIndex >= samples.size()) {
            currentIndex = samples.size() - 1;
        }
        rebuildTabs();
        select(currentIndex, false);
        revalidate();
        repaint();
        fireChanged();
        focusSelected();
        return true;
    }

    /** 清空全部样例，恢复到只有一个空样例；有内容时先确认。 */
    boolean clearAllSamples() {
        boolean hasContent = false;
        for (Sample sample : samples) {
            if (!sample.input.getText().isBlank() || !sample.expected.getText().isBlank()) {
                hasContent = true;
                break;
            }
        }
        if (hasContent && !Dialogs.confirm(this, "清空样例",
                "确定清空全部样例吗？\n所有输入和预期输出都会被删除，且无法撤销。", "清空")) {
            return false;
        }
        setSamples(List.of(""), List.of(""));
        fireChanged();
        focusSelected();
        return true;
    }

    private void fireChanged() {
        if (!loading) {
            onChange.run();
        }
    }

    void setEditable(boolean editable) {
        for (Sample sample : samples) {
            sample.input.setEditable(editable);
            sample.expected.setEditable(editable);
        }
    }

    /** 输入编辑器和预期输出编辑器之间的切换。 */
    void setShowExpected(boolean showExpected) {
        this.showExpected = showExpected;
        for (Sample sample : samples) {
            sample.modeCards.show(sample.modeHost,
                    showExpected ? MODE_EXPECTED : MODE_INPUT);
        }
        focusSelected();
        revalidate();
        repaint();
    }

    boolean isShowingExpected() {
        return showExpected;
    }

    List<String> contents() {
        List<String> result = new ArrayList<>(samples.size());
        for (Sample sample : samples) {
            result.add(sample.input.getText());
        }
        return result;
    }

    List<String> expectedContents() {
        List<String> result = new ArrayList<>(samples.size());
        for (Sample sample : samples) {
            result.add(sample.expected.getText());
        }
        return result;
    }

    int sampleCount() {
        return samples.size();
    }

    /** 当前选中的样例序号，0-based。 */
    int currentSampleIndex() {
        return currentIndex;
    }

    /** 调试会把当前样例作为标准输入。 */
    String currentSampleContent() {
        if (currentIndex < 0 || currentIndex >= samples.size()) {
            return "";
        }
        return samples.get(currentIndex).input.getText();
    }

    void focusSelected() {
        if (currentIndex >= 0 && currentIndex < samples.size()) {
            focusEditor(samples.get(currentIndex));
        }
    }

    private void focusEditor(Sample sample) {
        CodeEditor editor = showExpected ? sample.expected : sample.input;
        editor.requestFocusInEditor();
    }

    /**
     * FlowLayout 在换行时会正确摆第二排，但 preferredLayoutSize 的高度不可靠，
     * 导致第二排被卡片遮住。这里按当前可用宽度单独算高度，保证所有标签都露出来。
     */
    private static final class WrapFlowLayout extends FlowLayout {
        WrapFlowLayout(int align, int hgap, int vgap) {
            super(align, hgap, vgap);
        }

        @Override
        public Dimension preferredLayoutSize(Container target) {
            synchronized (target.getTreeLock()) {
                // 优先用父容器宽度：窗口缩放时目标组件自己的宽度还是旧值。
                int width = 0;
                if (target.getParent() != null) {
                    width = target.getParent().getWidth();
                }
                if (width <= 0) {
                    width = target.getWidth();
                }
                if (width <= 0) {
                    return super.preferredLayoutSize(target);
                }
                Insets insets = target.getInsets();
                int usable = Math.max(1, width - insets.left - insets.right - getHgap() * 2);
                int rowWidth = 0;
                int rowHeight = 0;
                int contentWidth = 0;
                int contentHeight = 0;
                boolean hasRow = false;
                for (int i = 0; i < target.getComponentCount(); i++) {
                    Component component = target.getComponent(i);
                    if (!component.isVisible()) {
                        continue;
                    }
                    Dimension size = component.getPreferredSize();
                    int needed = (rowWidth == 0 ? 0 : getHgap()) + size.width;
                    if (hasRow && rowWidth + needed > usable) {
                        contentWidth = Math.max(contentWidth, rowWidth);
                        contentHeight += rowHeight + getVgap();
                        rowWidth = 0;
                        rowHeight = 0;
                    }
                    rowWidth += (rowWidth == 0 ? 0 : getHgap()) + size.width;
                    rowHeight = Math.max(rowHeight, size.height);
                    hasRow = true;
                }
                contentWidth = Math.max(contentWidth, rowWidth);
                contentHeight += rowHeight;
                return new Dimension(contentWidth + insets.left + insets.right + getHgap() * 2,
                        contentHeight + insets.top + insets.bottom + getVgap() * 2);
            }
        }
    }
}
