import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** 开发期用：验证 GDB 能显示数组、vector、string 等聚合类型的值。 */
public final class DebugVariableTypesTest {
    private DebugVariableTypesTest() {
    }

    public static void main(String[] args) {
        int exit = 0;
        try {
            run();
            System.out.println("DebugVariableTypesTest: ALL PASSED");
        } catch (Throwable error) {
            error.printStackTrace();
            exit = 1;
        } finally {
            System.exit(exit);
        }
    }

    private static void run() throws Exception {
        Path data = Paths.get("build", "debug-variable-types-data");
        deleteTree(data);
        Workspace workspace = new Workspace(data);
        String code = """
                #include <bits/stdc++.h>
                using namespace std;
                int main() {
                    int arr[3] = {1, 2, 3};
                    vector<int> v = {4, 5, 6};
                    string s = "hello";
                    vector<vector<int>> dp = {{10, 20}, {30, 40}};
                    int l = 1, r = 0;
                    int x = 7;
                    int picked = dp[l][r] + arr[l + 0];
                    cout << arr[0] << v[0] << s << picked << x << endl;
                    return 0;
                }
                """;
        workspace.save("", code, new ArrayList<>(List.of("")), false);

        CountDownLatch paused = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(1);
        List<DebugSession.Variable> variables = new ArrayList<>();
        DebugSession.Listener listener = new DebugSession.Listener() {
            @Override
            public void log(String message, Runner.Level level) {
                System.out.println("[" + level + "] " + message);
            }

            @Override
            public void running(String message) {
            }

            @Override
            public void paused(DebugSession.StopInfo info,
                               List<DebugSession.Variable> vars) {
                variables.addAll(vars);
                paused.countDown();
            }

            @Override
            public void output(String stdout, String stderr) {
            }

            @Override
            public void finished(DebugSession.Summary summary) {
                finished.countDown();
            }
        };

        DebugSession session = new DebugSession(workspace, code, "", Set.of(10), listener);
        session.start();
        try {
            check(paused.await(60, TimeUnit.SECONDS), "timed out waiting for breakpoint");
            checkValue(variables, "x", "7");
            checkContains(variables, "arr", "1, 2, 3");
            checkContains(variables, "v", "4, 5, 6");
            checkContains(variables, "s", "hello");
            checkType(variables, "arr", "int [3]");
            checkType(variables, "s", "std::string");

            DebugSession.Variable expression = findExpression(variables, "dp[l][r]");
            check("30".equals(expression.value),
                    "current line dp[l][r] should be 30, got " + expression.value);
            check(expression.type.contains("int"),
                    "current line expression type should be int-like, got " + expression.type);
            DebugSession.Variable spacedExpression = findExpression(variables, "arr[l + 0]");
            check("2".equals(spacedExpression.value),
                    "expressions with spaces should evaluate: " + spacedExpression.value);
            check(!find(variables, "dp").currentLine,
                    "ordinary locals should not be marked as current line expressions");
        } finally {
            session.stop();
            check(finished.await(20, TimeUnit.SECONDS), "session should finish");
        }
    }

    private static DebugSession.Variable find(List<DebugSession.Variable> variables,
                                              String name) {
        for (DebugSession.Variable variable : variables) {
            if (name.equals(variable.name)) {
                return variable;
            }
        }
        throw new AssertionError("FAILED: missing variable " + name
                + " in " + names(variables));
    }

    private static DebugSession.Variable findExpression(List<DebugSession.Variable> variables,
                                                        String name) {
        for (DebugSession.Variable variable : variables) {
            if (variable.currentLine && name.equals(variable.name)) {
                return variable;
            }
        }
        throw new AssertionError("FAILED: missing current-line expression " + name
                + " in " + names(variables));
    }

    private static void checkValue(List<DebugSession.Variable> variables,
                                   String name, String value) {
        DebugSession.Variable variable = find(variables, name);
        check(value.equals(variable.value),
                name + " should be " + value + ", got " + variable.value);
    }

    private static void checkContains(List<DebugSession.Variable> variables,
                                      String name, String expected) {
        DebugSession.Variable variable = find(variables, name);
        check(variable.value.contains(expected),
                name + " should contain " + expected + ", got " + variable.value);
        check(!"<未初始化>".equals(variable.value),
                name + " should not be reported uninitialized");
    }

    private static void checkType(List<DebugSession.Variable> variables,
                                  String name, String expected) {
        DebugSession.Variable variable = find(variables, name);
        check(variable.type.contains(expected),
                name + " type should contain " + expected + ", got " + variable.type);
    }

    private static String names(List<DebugSession.Variable> variables) {
        List<String> names = new ArrayList<>();
        for (DebugSession.Variable variable : variables) {
            names.add(variable.name);
        }
        return names.toString();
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
