import javax.swing.SwingUtilities;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 点“编译检查”按钮时手动运行 g++ -fsyntax-only，把错误位置交给编辑器画波浪线。
 *
 * - checkNow() 立即取消旧检查并启动新检查，不再随编辑自动触发；
 * - 真正的写文件和编译在一个后台线程执行，结果带版本号，过期结果直接丢弃；
 * - cancel() 用于编辑代码后作废旧结果，关闭窗口时 close() 取消正在跑的 g++。
 */
final class SyntaxChecker {
    interface Listener {
        void diagnostics(List<CppDiagnostic> diagnostics);
    }

    private static final int CHECK_TIMEOUT_SECONDS = 10;
    private static final List<String> FLAGS = List.of(
            "-std=c++17",
            "-fsyntax-only",
            "-pipe",
            "-fdiagnostics-color=never",
            "-finput-charset=UTF-8",
            "-fexec-charset=UTF-8");

    private final Workspace workspace;
    private final Listener listener;
    private final ExecutorService executor;
    private final AtomicLong version = new AtomicLong();

    private volatile CppCompiler activeCompiler;
    private volatile boolean closed;

    SyntaxChecker(Workspace workspace, Listener listener) {
        this.workspace = workspace;
        this.listener = listener;
        this.executor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "cppstudio-syntax-check");
            thread.setDaemon(true);
            return thread;
        });
    }

    /** 由“编译检查”按钮调用：立即检查，不再等待编辑停顿。 */
    void checkNow(String code) {
        if (closed) {
            return;
        }
        long checkVersion = version.incrementAndGet();
        CppCompiler compiler = activeCompiler;
        if (compiler != null) {
            compiler.cancel();
        }
        String source = code == null ? "" : code;
        if (source.isBlank()) {
            return;
        }
        executor.submit(() -> runCheck(checkVersion, source));
    }

    /** 编辑代码后让正在进行的检查作废，避免旧波浪线贴到新代码上。 */
    void cancel() {
        version.incrementAndGet();
        CppCompiler compiler = activeCompiler;
        if (compiler != null) {
            compiler.cancel();
        }
    }

    void close() {
        if (closed) {
            return;
        }
        closed = true;
        version.incrementAndGet();
        CppCompiler compiler = activeCompiler;
        if (compiler != null) {
            compiler.cancel();
        }
        executor.shutdownNow();
    }

    private void runCheck(long checkVersion, String code) {
        if (closed || checkVersion != version.get()) {
            return;
        }
        Path gpp = Toolchain.findGpp();
        if (gpp == null) {
            return;
        }
        Path dir = workspace.checkBuildDir();
        try {
            Files.createDirectories(dir);
            if (checkVersion != version.get()) {
                return;
            }
            Files.writeString(dir.resolve("main.cpp"), code, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return;
        }

        CppCompiler compiler = new CppCompiler(gpp, dir);
        activeCompiler = compiler;
        CppCompiler.Result result;
        try {
            result = compiler.compile(FLAGS, List.of("main.cpp"),
                    "syntax-check.out", CHECK_TIMEOUT_SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        } catch (IOException e) {
            return;
        } finally {
            if (activeCompiler == compiler) {
                activeCompiler = null;
            }
        }

        if (closed || checkVersion != version.get()) {
            return;
        }
        List<CppDiagnostic> diagnostics = result.success
                ? List.of()
                : CppDiagnosticsParser.parse(result.stderr, code);
        deliver(checkVersion, diagnostics);
    }

    private void deliver(long checkVersion, List<CppDiagnostic> diagnostics) {
        Runnable publish = () -> {
            if (!closed && checkVersion == version.get()) {
                listener.diagnostics(diagnostics);
            }
        };
        if (SwingUtilities.isEventDispatchThread()) {
            publish.run();
        } else {
            SwingUtilities.invokeLater(publish);
        }
    }
}
