import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/** 开发期用：验证每个样例的预期输出会单独持久化并在删除样例时清理。 */
public final class WorkspaceExpectedTest {
    private WorkspaceExpectedTest() {
    }

    public static void main(String[] args) throws Exception {
        Path data = Paths.get("build", "workspace-expected-test");
        deleteTree(data);
        Workspace workspace = new Workspace(data);
        workspace.save("ref", "code",
                new ArrayList<>(List.of("3 5\n", "1 2\n")),
                new ArrayList<>(List.of("8\n", "3\n")), false);

        Workspace.Data loaded = workspace.load();
        check(loaded.samples.size() == 2, "sample count");
        check(loaded.expectedOutputs.size() == 2, "expected count");
        check("8\n".equals(loaded.expectedOutputs.get(0)), "expected 1");
        check("3\n".equals(loaded.expectedOutputs.get(1)), "expected 2");
        check(Files.isRegularFile(workspace.expectedFile(1)), "001.out exists");
        check(Files.isRegularFile(workspace.expectedFile(2)), "002.out exists");

        workspace.save("ref", "code",
                new ArrayList<>(List.of("3 5\n")),
                new ArrayList<>(List.of("8\n")), false);
        loaded = workspace.load();
        check(loaded.samples.size() == 1, "sample count after delete");
        check(loaded.expectedOutputs.size() == 1, "expected count after delete");
        check(!Files.exists(workspace.expectedFile(2)), "stale 002.out should be deleted");

        // 旧的 4 参数保存仍可用，并保留已有的预期输出。
        workspace.save("ref", "code", new ArrayList<>(List.of("1 2\n")), false);
        loaded = workspace.load();
        check(loaded.expectedOutputs.size() == 1, "legacy save expected count");
        check("8\n".equals(loaded.expectedOutputs.get(0)),
                "legacy save should preserve existing expected output");

        System.out.println("WorkspaceExpectedTest: ALL PASSED");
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
