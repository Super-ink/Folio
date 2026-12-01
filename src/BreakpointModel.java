import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.NavigableSet;
import java.util.Set;
import java.util.TreeSet;

/**
 * 编辑器断点的唯一数据源。
 *
 * 只保存 1-based 行号，不依赖 Swing，也不保存 GDB 的断点编号。
 * 调试开始时会取一份快照，因此调试期间模型的变化不会影响正在运行的会话。
 */
final class BreakpointModel {
    private final NavigableSet<Integer> lines = new TreeSet<>();
    private final List<Runnable> listeners = new ArrayList<>();

    void addListener(Runnable listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    boolean add(int line) {
        if (line < 1 || !lines.add(line)) {
            return false;
        }
        fireChanged();
        return true;
    }

    boolean remove(int line) {
        if (!lines.remove(line)) {
            return false;
        }
        fireChanged();
        return true;
    }

    /** 切换一行；返回切换后是否为断点。 */
    boolean toggle(int line) {
        if (line < 1) {
            return false;
        }
        boolean present;
        if (lines.contains(line)) {
            lines.remove(line);
            present = false;
        } else {
            lines.add(line);
            present = true;
        }
        fireChanged();
        return present;
    }

    void clear() {
        if (lines.isEmpty()) {
            return;
        }
        lines.clear();
        fireChanged();
    }

    boolean contains(int line) {
        return lines.contains(line);
    }

    NavigableSet<Integer> lines() {
        return Collections.unmodifiableNavigableSet(new TreeSet<>(lines));
    }

    Set<Integer> snapshot() {
        return Collections.unmodifiableSet(new TreeSet<>(lines));
    }

    boolean isEmpty() {
        return lines.isEmpty();
    }

    int size() {
        return lines.size();
    }

    private void fireChanged() {
        for (Runnable listener : new ArrayList<>(listeners)) {
            try {
                listener.run();
            } catch (RuntimeException ignored) {
            }
        }
    }
}
