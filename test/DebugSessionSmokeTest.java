import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** 开发期用：不经过 Swing，验证 DebugSession 在含中文路径的工作区里能暂停与停止。 */
public final class DebugSessionSmokeTest {
    private DebugSessionSmokeTest() {
    }

    public static void main(String[] args) throws Exception {
        int exit = 0;
        try {
            run();
            System.out.println("DebugSessionSmokeTest: ALL PASSED");
        } catch (Throwable error) {
            error.printStackTrace();
            exit = 1;
        } finally {
            System.exit(exit);
        }
    }

    private static void run() throws Exception {
        Path data = Paths.get("build", "调试-session-test");
        deleteTree(data);
        Workspace workspace = new Workspace(data);
        String code = """
                #include <iostream>

                int main() {
                    int a = 0, b = 0;
                    std::cin >> a >> b;
                    int sum = a + b;
                    std::cout << "sum=" << sum << std::endl;
                    return 0;
                }
                """;
        workspace.save("", code, new ArrayList<>(List.of("3 5\n")), false);

        CountDownLatch pausedLatch = new CountDownLatch(1);
        CountDownLatch finishedLatch = new CountDownLatch(1);
        AtomicReference<DebugSession.StopInfo> stopInfo = new AtomicReference<>();
        AtomicReference<List<DebugSession.Variable>> variables = new AtomicReference<>();
        AtomicReference<DebugSession.Summary> summary = new AtomicReference<>();

        DebugSession.Listener listener = new DebugSession.Listener() {
            @Override
            public void log(String message, Runner.Level level) {
                System.out.println("[" + level + "] " + message);
            }

            @Override
            public void running(String message) {
                System.out.println("[RUN] " + message);
            }

            @Override
            public void paused(DebugSession.StopInfo info,
                               List<DebugSession.Variable> vars) {
                System.out.println("[PAUSE] " + info.locationText());
                stopInfo.set(info);
                variables.set(vars);
                pausedLatch.countDown();
            }

            @Override
            public void output(String stdout, String stderr) {
                if (!stdout.isEmpty()) {
                    System.out.print("[OUT] " + stdout);
                }
                if (!stderr.isEmpty()) {
                    System.err.print("[ERR] " + stderr);
                }
            }

            @Override
            public void finished(DebugSession.Summary result) {
                System.out.println("[FINISH] " + result.reason + " exit=" + result.exitCode);
                summary.set(result);
                finishedLatch.countDown();
            }
        };

        DebugSession session = new DebugSession(workspace, code, "3 5\n", Set.of(7), listener);
        session.start();
        check(pausedLatch.await(120, TimeUnit.SECONDS), "debug did not pause");
        check(stopInfo.get() != null && stopInfo.get().line == 7, "stop line");
        check(hasVariable(variables.get(), "a", "3"), "a=3");
        check(hasVariable(variables.get(), "b", "5"), "b=5");
        session.stop();
        check(finishedLatch.await(20, TimeUnit.SECONDS), "stop did not finish");
        check(summary.get() != null && summary.get().reason == DebugSession.FinishReason.STOPPED,
                "finish reason should be STOPPED");
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (session.isRunning() && System.nanoTime() < deadline) {
            Thread.sleep(50);
        }
        check(!session.isRunning(), "debug thread should stop");
    }

    private static boolean hasVariable(List<DebugSession.Variable> variables,
                                       String name, String value) {
        if (variables == null) {
            return false;
        }
        for (DebugSession.Variable variable : variables) {
            if (name.equals(variable.name) && value.equals(variable.value)) {
                return true;
            }
        }
        return false;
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
