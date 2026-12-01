import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** 开发期用：验证 DebugSession 的单步进入 / 跳出命令与函数帧。 */
public final class DebugSteppingTest {
    private static final class Pause {
        final DebugSession.StopInfo info;
        final List<DebugSession.Variable> variables;

        Pause(DebugSession.StopInfo info, List<DebugSession.Variable> variables) {
            this.info = info;
            this.variables = variables;
        }
    }

    private DebugSteppingTest() {
    }

    public static void main(String[] args) {
        int exit = 0;
        try {
            run();
            System.out.println("DebugSteppingTest: ALL PASSED");
        } catch (Throwable error) {
            error.printStackTrace();
            exit = 1;
        } finally {
            System.exit(exit);
        }
    }

    private static void run() throws Exception {
        Path data = Paths.get("build", "debug-stepping-data");
        deleteTree(data);
        Workspace workspace = new Workspace(data);
        String code = """
                #include <iostream>

                int add(int x, int y) {
                    int r = x + y;
                    return r;
                }

                int main() {
                    int a = 3, b = 5;
                    int sum = add(a, b);
                    std::cout << sum << std::endl;
                    return 0;
                }
                """;
        workspace.save("", code, new ArrayList<>(List.of("")), false);

        BlockingQueue<Pause> pauses = new LinkedBlockingQueue<>();
        CountDownLatch finished = new CountDownLatch(1);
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
                               List<DebugSession.Variable> variables) {
                System.out.println("[PAUSE] " + info.locationText()
                        + " func=" + info.function);
                pauses.add(new Pause(info, variables));
            }

            @Override
            public void output(String stdout, String stderr) {
            }

            @Override
            public void finished(DebugSession.Summary summary) {
                System.out.println("[FINISH] " + summary.reason);
                finished.countDown();
            }
        };

        DebugSession session = new DebugSession(workspace, code, "", Set.of(10), listener);
        session.start();
        try {
            Pause callSite = takePause(pauses);
            check(callSite.info.line == 10, "initial breakpoint line");
            check("main".equals(callSite.info.function), "initial function");

            session.stepInto();
            Pause inside = takePause(pauses);
            check(inside.info.isMainSource(), "step into should stop in main.cpp");
            check(inside.info.line == 4, "step into should reach line 4: " + inside.info.line);
            check("add".equals(inside.info.function),
                    "step into should enter add(): " + inside.info.function);
            check(hasVariable(inside.variables, "x", "3"),
                    "x should be 3: " + inside.variables);
            check(hasVariable(inside.variables, "y", "5"),
                    "y should be 5: " + inside.variables);

            session.stepOut();
            Pause caller = takePause(pauses);
            check(caller.info.isMainSource(), "step out should return to main.cpp");
            check(caller.info.line >= 10, "step out should return near the call site: "
                    + caller.info.line);
            check("main".equals(caller.info.function),
                    "step out should return to main(): " + caller.info.function);
            check(hasVariable(caller.variables, "a", "3"),
                    "a should be visible after step out: " + caller.variables);
        } finally {
            session.stop();
            check(finished.await(20, TimeUnit.SECONDS), "session should finish");
        }
    }

    private static Pause takePause(BlockingQueue<Pause> pauses) throws InterruptedException {
        Pause pause = pauses.poll(60, TimeUnit.SECONDS);
        if (pause == null) {
            throw new AssertionError("FAILED: timed out waiting for pause");
        }
        return pause;
    }

    private static boolean hasVariable(List<DebugSession.Variable> variables,
                                       String name, String value) {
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
