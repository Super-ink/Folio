import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** 真实 GDB 的底层 MI 冒烟测试：断点、变量、stdin 隔离、退出清理。 */
public final class GdbSmokeTest {
    private GdbSmokeTest() {
    }

    public static void main(String[] args) throws Exception {
        Path dir = Paths.get("build", "gdb-session-test");
        deleteTree(dir);
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("main.cpp"), """
                #include <iostream>

                int main() {
                    std::ios::sync_with_stdio(false);
                    std::cin.tie(nullptr);
                    int a, b;
                    std::cin >> a >> b;
                    int sum = a + b;
                    std::cout << "sum=" << sum << std::endl;
                    return 0;
                }
                """, StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("debug_io.cpp"), """
                #include <io.h>
                #include <fcntl.h>
                #include <sys/stat.h>
                #include <cstdlib>

                namespace cppworkbench_debug {
                struct DebugIo {
                    DebugIo() {
                        int in = _open("input.in", _O_RDONLY | _O_BINARY);
                        int out = _open("program.out", _O_WRONLY | _O_CREAT | _O_TRUNC | _O_BINARY,
                                        _S_IREAD | _S_IWRITE);
                        int err = _open("program.err", _O_WRONLY | _O_CREAT | _O_TRUNC | _O_BINARY,
                                        _S_IREAD | _S_IWRITE);
                        if (in < 0 || out < 0 || err < 0) std::_Exit(97);
                        _dup2(in, 0);
                        _dup2(out, 1);
                        _dup2(err, 2);
                        _close(in);
                        _close(out);
                        _close(err);
                    }
                } instance;
                }
                """, StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("input.in"), "3 5\n", StandardCharsets.UTF_8);

        Path gpp = Toolchain.findGpp();
        Path gdb = Toolchain.findGdb();
        check(gpp != null, "g++ not found");
        check(gdb != null, "gdb not found");
        System.out.println("g++: " + gpp);
        System.out.println("gdb: " + gdb);

        CppCompiler compiler = new CppCompiler(gpp, dir);
        CppCompiler.Result compiled = compiler.compile(
                List.of("-std=c++17", "-g3", "-O0", "-static", "-pipe", "-Wall", "-Wextra",
                        "-fdiagnostics-color=never", "-finput-charset=UTF-8",
                        "-fexec-charset=UTF-8"),
                List.of("main.cpp", "debug_io.cpp"), "main-debug.exe", 60);
        check(compiled.success, "debug compile failed: " + compiled.stderr);
        System.out.println("debug compile ok");

        Probe probe = new Probe();
        GdbMiSession session = new GdbMiSession(gdb, dir, probe);
        try {
            session.start();
            session.command("-gdb-set confirm off", 5000);
            session.command("-gdb-set pagination off", 5000);
            session.command("-gdb-set width 0", 5000);
            session.command("-gdb-set height 0", 5000);
            session.command("-gdb-set charset UTF-8", 5000);
            session.command("-gdb-set host-charset UTF-8", 5000);
            session.command("-gdb-set mi-async on", 5000);
            session.command("-file-exec-and-symbols main-debug.exe", 10000);
            MiParser.Record bp = session.command("-break-insert main.cpp:9", 10000);
            check("9".equals(bp.tuple("bkpt").get("line")), "breakpoint line");

            session.command("-exec-run", 10000);
            MiParser.Record stopped = probe.takeStopped(30);
            check(stopped != null, "no breakpoint stop");
            Map<String, Object> frame = stopped.tuple("frame");
            check("main.cpp".equals(frame.get("file")), "stop file");
            check("9".equals(frame.get("line")), "stop line");
            System.out.println("stopped at " + frame.get("file") + ":" + frame.get("line"));

            String thread = stopped.field("thread-id");
            // GDB 16+ 的 MI 改成了位置参数 PRINT_VALUES（0/1/2），不再接受
            // 旧文档里的 --all-values / --simple-values。2 表示同时返回类型和值，
            // 且 PRINT_VALUES 必须放在 --thread/--frame 之后。
            String varsCommand = "-stack-list-variables"
                    + (thread == null ? "" : " --thread " + thread) + " --frame 0 2";
            MiParser.Record vars = session.command(varsCommand, 10000);
            List<Object> values = vars.list("variables");
            check(values.size() >= 3, "variables count");
            if (!hasVar(values, "a", "3") || !hasVar(values, "b", "5")
                    || !hasVar(values, "sum", "8")) {
                throw new AssertionError("unexpected variables: " + values);
            }
            System.out.println("variables ok");

            session.command("-exec-continue", 10000);
            String inferiorExit = probe.takeInferiorExitCode(20);
            check(inferiorExit != null, "program did not exit");
            check("0".equals(inferiorExit), "program exit code " + inferiorExit);
            check(!probe.terminated.await(2, TimeUnit.SECONDS), "GDB should stay alive");
            session.close();
        } finally {
            session.close();
        }

        String out = Files.readString(dir.resolve("program.out"), StandardCharsets.UTF_8);
        String err = Files.readString(dir.resolve("program.err"), StandardCharsets.UTF_8);
        check(out.contains("sum=8"), "stdout isolation: " + out);
        check(err.isBlank(), "stderr should be empty: " + err);
        check(!session.isAlive(), "gdb still alive");
        System.out.println("program output ok");
        System.out.println("GdbSmokeTest: ALL PASSED");
    }

    private static boolean hasVar(List<Object> values, String name, String value) {
        for (Object item : values) {
            if (!(item instanceof Map<?, ?> map)) {
                continue;
            }
            if (name.equals(map.get("name")) && value.equals(map.get("value"))) {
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

    private static void deleteTree(Path path) throws IOException {
        if (!Files.exists(path)) {
            return;
        }
        try (var stream = Files.walk(path)) {
            stream.sorted((a, b) -> b.getNameCount() - a.getNameCount()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            });
        }
    }

    private static final class Probe implements GdbMiSession.Listener {
        final BlockingQueue<MiParser.Record> async = new LinkedBlockingQueue<>();
        final CountDownLatch terminated = new CountDownLatch(1);
        volatile int terminatedCode = Integer.MIN_VALUE;

        @Override
        public void asyncRecord(MiParser.Record record) {
            async.add(record);
        }

        @Override
        public void stream(String text, GdbMiSession.StreamKind kind) {
        }

        @Override
        public void stderr(String text) {
            System.err.print(text);
        }

        @Override
        public void terminated(int exitCode) {
            terminatedCode = exitCode;
            terminated.countDown();
        }

        MiParser.Record takeStopped(long seconds) throws InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
            while (System.nanoTime() < deadline) {
                long remaining = deadline - System.nanoTime();
                MiParser.Record record = async.poll(Math.max(1, remaining),
                        TimeUnit.NANOSECONDS);
                if (record == null) {
                    return null;
                }
                if (record.kind == MiParser.Kind.EXEC
                        && "stopped".equals(record.recordClass)) {
                    String reason = record.field("reason");
                    if (reason != null && reason.startsWith("exited")) {
                        return null;
                    }
                    return record;
                }
            }
            return null;
        }

        String takeInferiorExitCode(long seconds) throws InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
            while (System.nanoTime() < deadline) {
                long remaining = deadline - System.nanoTime();
                MiParser.Record record = async.poll(Math.max(1, remaining),
                        TimeUnit.NANOSECONDS);
                if (record == null) {
                    return null;
                }
                if (record.kind == MiParser.Kind.NOTIFY
                        && "thread-group-exited".equals(record.recordClass)) {
                    return record.field("exit-code");
                }
            }
            return null;
        }
    }
}
