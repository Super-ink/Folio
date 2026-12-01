import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** 开发期用：验证编译、样例逐份输入、异常退出、超时和停止。 */
public final class RunnerSmokeTest {
    private RunnerSmokeTest() {
    }

    public static void main(String[] args) throws Exception {
        Path data = Paths.get("build", "runner-test-data");
        if (Files.exists(data)) {
            try (var walk = Files.walk(data)) {
                walk.sorted((a, b) -> b.getNameCount() - a.getNameCount())
                        .forEach(p -> {
                            try {
                                Files.deleteIfExists(p);
                            } catch (Exception ignored) {
                            }
                        });
            }
        }
        Workspace workspace = new Workspace(data);
        testSequentialSamples(workspace);
        testCompileError(workspace);
        testRuntimeError(workspace);
        testTimeout(workspace);
        testStop(workspace);
        testChineseWorkspacePath();
        testUtf8Output(workspace);
        System.out.println("RunnerSmokeTest: ALL PASSED");
        System.exit(0);
    }

    private static void testUtf8Output(Workspace workspace) throws Exception {
        String code = """
                #include <iostream>
                int main() {
                    std::cout << "中文输出：你好，世界！" << std::endl;
                }
                """;
        Probe probe = run(workspace, code, List.of(""), null);
        check(probe.summary.reason == Runner.FinishReason.SUCCESS, "utf8: reason");
        check(probe.outcomes.size() == 1, "utf8: outcome");
        check(probe.outcomes.get(0).stdout.contains("中文输出：你好，世界！"),
                "utf8: stdout encoding");
        System.out.println("  UTF-8 output ok");
    }

    private static void testChineseWorkspacePath() throws Exception {
        Path data = Paths.get("build", "中文路径数据");
        if (Files.exists(data)) {
            try (var walk = Files.walk(data)) {
                walk.sorted((a, b) -> b.getNameCount() - a.getNameCount())
                        .forEach(p -> {
                            try {
                                Files.deleteIfExists(p);
                            } catch (Exception ignored) {
                            }
                        });
            }
        }
        Workspace workspace = new Workspace(data);
        String code = """
                #include <iostream>
                int main() {
                    int x;
                    std::cin >> x;
                    std::cout << x * 2 << std::endl;
                }
                """;
        Probe probe = run(workspace, code, List.of("21\n"), null);
        check(probe.summary.reason == Runner.FinishReason.SUCCESS, "chinese path: reason");
        check(probe.outcomes.size() == 1, "chinese path: outcome");
        check(probe.outcomes.get(0).stdout.trim().equals("42"), "chinese path: output");
        System.out.println("  Chinese workspace path ok");
    }

    private static void testSequentialSamples(Workspace workspace) throws Exception {
        String code = """
                #include <bits/stdc++.h>
                using namespace std;
                int main() {
                    long long a, b;
                    while (cin >> a >> b) cout << a + b << '\\n';
                    return 0;
                }
                """;
        Probe probe = run(workspace, code, List.of("1 2\n", "10 20\n", "100 250\n"), null);
        check(probe.summary.reason == Runner.FinishReason.SUCCESS, "sequential: reason");
        check(probe.summary.completed == 3 && probe.summary.failed == 0, "sequential: count");
        check(probe.outcomes.size() == 3, "sequential: outcomes");
        check(probe.outcomes.get(0).stdout.trim().equals("3"), "sequential: output 1");
        check(probe.outcomes.get(1).stdout.trim().equals("30"), "sequential: output 2");
        check(probe.outcomes.get(2).stdout.trim().equals("350"), "sequential: output 3");
        System.out.println("  sequential samples ok");
    }

    private static void testCompileError(Workspace workspace) throws Exception {
        Probe probe = run(workspace, "int main() { this is definitely not c++ }",
                List.of(""), null);
        check(probe.summary.reason == Runner.FinishReason.COMPILE_ERROR, "compile error: reason");
        check(probe.outcomes.isEmpty(), "compile error: no samples");
        System.out.println("  compile error ok");
    }

    private static void testRuntimeError(Workspace workspace) throws Exception {
        String code = """
                #include <cstdio>
                int main() {
                    std::printf("boom\\n");
                    return 3;
                }
                """;
        Probe probe = run(workspace, code, List.of(""), null);
        check(probe.summary.reason == Runner.FinishReason.SUCCESS, "runtime: reason");
        check(probe.summary.failed == 1, "runtime: failed count");
        check(probe.outcomes.size() == 1, "runtime: outcome count");
        check(probe.outcomes.get(0).exitCode == 3, "runtime: exit code");
        check(probe.outcomes.get(0).stdout.contains("boom"), "runtime: stdout");
        System.out.println("  runtime error capture ok");
    }

    private static void testTimeout(Workspace workspace) throws Exception {
        String code = """
                int main() {
                    volatile unsigned long long x = 0;
                    while (true) x++;
                    return 0;
                }
                """;
        Probe probe = run(workspace, code, List.of(""), null);
        check(probe.summary.reason == Runner.FinishReason.SUCCESS, "timeout: reason");
        check(probe.summary.failed == 1, "timeout: failed count");
        check(!probe.outcomes.isEmpty() && probe.outcomes.get(0).timedOut, "timeout: flagged");
        System.out.println("  timeout ok");
    }

    private static void testStop(Workspace workspace) throws Exception {
        String code = """
                #include <bits/stdc++.h>
                using namespace std;
                int main() {
                    for (long long i = 0; ; i++) {
                        cout << i << '\\n';
                    }
                }
                """;
        Probe probe = run(workspace, code, List.of(""), runner -> {
            try {
                Thread.sleep(900);
            } catch (InterruptedException ignored) {
            }
            runner.stop();
        });
        check(probe.summary.reason == Runner.FinishReason.STOPPED, "stop: reason");
        System.out.println("  stop ok");
    }

    private static Probe run(Workspace workspace, String code, List<String> samples,
                             java.util.function.Consumer<Runner> afterStart) throws Exception {
        Probe probe = new Probe();
        Runner runner = new Runner(workspace, code, samples, probe);
        runner.start();
        if (afterStart != null) {
            afterStart.accept(runner);
        }
        check(probe.done.await(75, TimeUnit.SECONDS), "runner did not finish in time");
        return probe;
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("FAILED: " + message);
        }
    }

    private static final class Probe implements Runner.Listener {
        final CountDownLatch done = new CountDownLatch(1);
        final List<Runner.SampleOutcome> outcomes = new CopyOnWriteArrayList<>();
        volatile Runner.Summary summary;

        @Override
        public void log(String message, Runner.Level level) {
            if (level == Runner.Level.ERROR) {
                System.out.println("  [runner ERROR] " + message);
            }
        }

        @Override
        public void sampleDone(Runner.SampleOutcome outcome) {
            outcomes.add(outcome);
        }

        @Override
        public void finished(Runner.Summary summary) {
            this.summary = summary;
            done.countDown();
        }
    }
}
