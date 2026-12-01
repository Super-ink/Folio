import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 一次 g++ 编译的可复用基础服务。
 * 普通运行和调试分别传入不同的优化/调试 flags 与产物名，共享超时、输出捕获和取消逻辑。
 */
final class CppCompiler {
    static final int DEFAULT_TIMEOUT_SECONDS = 60;

    static final class Result {
        final boolean success;
        final int exitCode;
        final String stdout;
        final String stderr;
        final long millis;
        final boolean timedOut;
        final boolean truncated;

        Result(boolean success, int exitCode, String stdout, String stderr,
               long millis, boolean timedOut, boolean truncated) {
            this.success = success;
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
            this.millis = millis;
            this.timedOut = timedOut;
            this.truncated = truncated;
        }
    }

    private final Path gpp;
    private final Path workDir;
    private final AtomicReference<Process> active = new AtomicReference<>();
    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    CppCompiler(Path gpp, Path workDir) {
        this.gpp = gpp;
        this.workDir = workDir;
    }

    Result compile(List<String> options, List<String> sourceNames, String outputName,
                   int timeoutSeconds) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add(gpp.toString());
        command.addAll(options);
        command.addAll(sourceNames);
        command.add("-o");
        command.add(outputName);

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(workDir.toFile());
        Toolchain.addToPath(builder, gpp);
        // 不依赖系统 Temp：g++ 的中间文件一律放在工作目录下。
        Toolchain.useTempDirectory(builder, workDir.resolve("tmp"));

        Process process = builder.start();
        active.set(process);
        try {
            process.getOutputStream().close();
        } catch (IOException ignored) {
        }

        ProcessCapture stdout = new ProcessCapture(process.getInputStream(),
                "cppstudio-compile-capture");
        ProcessCapture stderr = new ProcessCapture(process.getErrorStream(),
                "cppstudio-compile-capture");
        stdout.start();
        stderr.start();

        long started = System.nanoTime();
        boolean finished;
        try {
            finished = process.waitFor(Math.max(1, timeoutSeconds), TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Toolchain.killTree(process);
            active.compareAndSet(process, null);
            throw e;
        }

        boolean timedOut = !finished;
        if (timedOut || cancelled.get()) {
            Toolchain.killTree(process);
        }

        int exitCode = -1;
        try {
            if (process.waitFor(2, TimeUnit.SECONDS)) {
                exitCode = process.exitValue();
            }
        } catch (InterruptedException e) {
            Toolchain.killTree(process);
            active.compareAndSet(process, null);
            throw e;
        }
        stdout.await(1500);
        stderr.await(1500);
        active.compareAndSet(process, null);

        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        boolean success = !timedOut && !cancelled.get() && exitCode == 0;
        return new Result(success, exitCode, stdout.text(), stderr.text(),
                millis, timedOut, stdout.truncated() || stderr.truncated());
    }

    void cancel() {
        cancelled.set(true);
        Toolchain.killTree(active.get());
    }
}
