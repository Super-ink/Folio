import javax.swing.SwingUtilities;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** 开发期用：验证手动编译检查真的会调用 g++ 并产出诊断。 */
public final class SyntaxCheckerTest {
    private SyntaxCheckerTest() {
    }

    public static void main(String[] args) {
        int exit = 0;
        try {
            run();
            System.out.println("SyntaxCheckerTest: ALL PASSED");
        } catch (Throwable error) {
            error.printStackTrace();
            exit = 1;
        } finally {
            System.exit(exit);
        }
    }

    private static void run() throws Exception {
        Path data = Paths.get("build", "syntax-checker-test");
        deleteTree(data);
        Workspace workspace = new Workspace(data);
        BlockingQueue<List<CppDiagnostic>> results = new LinkedBlockingQueue<>();
        SyntaxChecker checker = new SyntaxChecker(workspace, results::add);
        try {
            SwingUtilities.invokeAndWait(() ->
                    checker.checkNow("int main() { int x = ; return 0; }\n"));
            List<CppDiagnostic> invalid = waitForNonEmpty(results);
            check(!invalid.isEmpty(), "invalid code should produce diagnostics");
            check(invalid.get(0).line() == 1, "error should be on line 1");
            check(invalid.get(0).message().contains("error")
                            || !invalid.get(0).message().isBlank(),
                    "diagnostic message should not be blank");

            results.clear();
            SwingUtilities.invokeAndWait(() ->
                    checker.checkNow("int main() { int x = 1; return 0; }\n"));
            List<CppDiagnostic> completed = waitForNext(results);
            check(completed.isEmpty(), "valid code should finish with no diagnostics");

            // cancel 之后到达的旧结果必须被丢弃。
            results.clear();
            SwingUtilities.invokeAndWait(() -> {
                checker.checkNow("int main() { int x = ; return 0; }\n");
                checker.cancel();
            });
            List<CppDiagnostic> cancelled = results.poll(1500, TimeUnit.MILLISECONDS);
            check(cancelled == null || cancelled.isEmpty(),
                    "cancelled check should not publish diagnostics: " + cancelled);
        } finally {
            SwingUtilities.invokeAndWait(checker::close);
        }
    }

    private static List<CppDiagnostic> waitForNonEmpty(
            BlockingQueue<List<CppDiagnostic>> results) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (System.nanoTime() < deadline) {
            List<CppDiagnostic> result = results.poll(200, TimeUnit.MILLISECONDS);
            if (result != null && !result.isEmpty()) {
                return result;
            }
        }
        throw new AssertionError("FAILED: timed out waiting for diagnostics");
    }

    private static List<CppDiagnostic> waitForNext(
            BlockingQueue<List<CppDiagnostic>> results) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (System.nanoTime() < deadline) {
            List<CppDiagnostic> result = results.poll(200, TimeUnit.MILLISECONDS);
            if (result != null) {
                return result;
            }
        }
        throw new AssertionError("FAILED: timed out waiting for checker result");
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
