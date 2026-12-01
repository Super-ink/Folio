import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** 调用 g++ 编译，并把样例逐个通过标准输入喂给程序。 */
final class Runner {
    enum Level {
        INFO, MUTED, SUCCESS, WARN, ERROR
    }

    enum FinishReason {
        SUCCESS, COMPILE_ERROR, STOPPED, ERROR
    }

    interface Listener {
        void log(String message, Level level);

        void sampleDone(SampleOutcome outcome);

        void finished(Summary summary);
    }

    static final class SampleOutcome {
        final int index;
        final int total;
        final String stdout;
        final String stderr;
        final int exitCode;
        final long millis;
        final boolean timedOut;
        final boolean stopped;
        final boolean truncated;

        SampleOutcome(int index, int total, String stdout, String stderr, int exitCode,
                      long millis, boolean timedOut, boolean stopped, boolean truncated) {
            this.index = index;
            this.total = total;
            this.stdout = stdout;
            this.stderr = stderr;
            this.exitCode = exitCode;
            this.millis = millis;
            this.timedOut = timedOut;
            this.stopped = stopped;
            this.truncated = truncated;
        }
    }

    static final class Summary {
        final FinishReason reason;
        final int total;
        final int completed;
        final int failed;
        final long millis;
        final String fatalMessage;

        Summary(FinishReason reason, int total, int completed, int failed,
                long millis, String fatalMessage) {
            this.reason = reason;
            this.total = total;
            this.completed = completed;
            this.failed = failed;
            this.millis = millis;
            this.fatalMessage = fatalMessage;
        }
    }

    private static final int TIMEOUT_SECONDS = 5;

    private final Workspace workspace;
    private final Listener listener;
    private final String code;
    private final List<String> samples;
    private final AtomicBoolean stopped = new AtomicBoolean(false);
    private Thread thread;
    private volatile Process activeProcess;
    private volatile CppCompiler activeCompiler;

    Runner(Workspace workspace, String code, List<String> samples, Listener listener) {
        this.workspace = workspace;
        this.code = code == null ? "" : code;
        this.samples = new ArrayList<>(samples);
        this.listener = listener;
    }

    void start() {
        if (thread != null) {
            throw new IllegalStateException("Runner can only be started once");
        }
        thread = new Thread(this::execute, "cppstudio-runner");
        thread.setDaemon(true);
        thread.start();
    }

    boolean isRunning() {
        Thread t = thread;
        return t != null && t.isAlive();
    }

    void stop() {
        stopped.set(true);
        CppCompiler compiler = activeCompiler;
        if (compiler != null) {
            compiler.cancel();
        }
        Toolchain.killTree(activeProcess);
    }

    static int timeoutSeconds() {
        return TIMEOUT_SECONDS;
    }

    static Path findGpp() {
        return Toolchain.findGpp();
    }

    private void execute() {
        long started = System.nanoTime();
        int completed = 0;
        int failed = 0;
        FinishReason reason = FinishReason.ERROR;
        String fatalMessage = null;

        try {
            Path gpp = findGpp();
            if (gpp == null) {
                fatalMessage = "没有找到 g++";
                listener.log("没有找到 g++。请安装 MSYS2 的 g++，或把 g++.exe 所在目录加入 PATH。",
                        Level.ERROR);
                reason = FinishReason.ERROR;
                return;
            }

            Files.createDirectories(workspace.buildDir());
            Path source = workspace.buildDir().resolve("main.cpp");
            Path executable = workspace.buildDir().resolve("main.exe");
            Files.writeString(source, code, StandardCharsets.UTF_8);
            for (int i = 0; i < samples.size(); i++) {
                Files.writeString(workspace.buildDir().resolve("sample-" + (i + 1) + ".in"),
                        samples.get(i), StandardCharsets.UTF_8);
            }

            try {
                Files.deleteIfExists(executable);
            } catch (IOException ignored) {
                // 无法删除旧产物时，g++ 会给出更具体的错误。
            }

            if (stopped.get()) {
                reason = FinishReason.STOPPED;
                return;
            }

            listener.log("编译中 · g++ · -std=c++17 -O2 -Wall", Level.MUTED);
            CppCompiler compiler = new CppCompiler(gpp, workspace.buildDir());
            activeCompiler = compiler;
            CppCompiler.Result compile;
            try {
                compile = compiler.compile(
                        List.of(
                                "-std=c++17",
                                "-O2",
                                "-pipe",
                                "-Wall",
                                "-Wextra",
                                "-fdiagnostics-color=never",
                                "-finput-charset=UTF-8",
                                "-fexec-charset=UTF-8"),
                        List.of("main.cpp"),
                        "main.exe",
                        CppCompiler.DEFAULT_TIMEOUT_SECONDS);
            } finally {
                if (activeCompiler == compiler) {
                    activeCompiler = null;
                }
            }
            if (stopped.get()) {
                listener.log("已停止。", Level.WARN);
                reason = FinishReason.STOPPED;
                return;
            }
            if (!compile.success) {
                listener.log(compile.timedOut ? "编译超时。" : "编译失败。", Level.ERROR);
                String stderr = compile.stderr.stripTrailing();
                String stdout = compile.stdout.stripTrailing();
                if (!stderr.isBlank()) {
                    listener.log(stderr, Level.ERROR);
                }
                if (!stdout.isBlank()) {
                    listener.log(stdout, Level.WARN);
                }
                if (stderr.isBlank() && stdout.isBlank()) {
                    listener.log("编译器没有返回具体的错误信息。", Level.ERROR);
                }
                reason = FinishReason.COMPILE_ERROR;
                fatalMessage = "编译失败";
                return;
            }

            listener.log("编译成功 · " + formatMillis(compile.millis), Level.SUCCESS);
            if (!compile.stderr.isBlank()) {
                listener.log("编译器警告：", Level.WARN);
                listener.log(compile.stderr.stripTrailing(), Level.WARN);
            }
            if (!compile.stdout.isBlank()) {
                listener.log(compile.stdout.stripTrailing(), Level.MUTED);
            }

            listener.log("开始逐个运行 " + samples.size() + " 个样例（单个超时 "
                    + TIMEOUT_SECONDS + " 秒）", Level.MUTED);

            for (int i = 0; i < samples.size(); i++) {
                if (stopped.get()) {
                    listener.log("已停止。", Level.WARN);
                    reason = FinishReason.STOPPED;
                    return;
                }
                int oneBased = i + 1;
                listener.log("样例 " + oneBased + "/" + samples.size() + " 运行中…", Level.MUTED);
                Path input = workspace.buildDir().resolve("sample-" + oneBased + ".in");
                SampleOutcome outcome = runSample(oneBased, samples.size(), executable, input, gpp);
                listener.sampleDone(outcome);
                completed++;

                if (outcome.stopped) {
                    listener.log("已停止。", Level.WARN);
                    reason = FinishReason.STOPPED;
                    return;
                }
                if (outcome.timedOut) {
                    failed++;
                    listener.log("样例 " + oneBased + " 超时，进程已终止。", Level.WARN);
                } else if (outcome.exitCode != 0) {
                    failed++;
                    listener.log("样例 " + oneBased + " 异常结束，退出码 " + outcome.exitCode + "。",
                            Level.ERROR);
                } else {
                    listener.log("样例 " + oneBased + " 完成 · " + formatMillis(outcome.millis),
                            Level.SUCCESS);
                }
                if (!outcome.stderr.isBlank()) {
                    listener.log("样例 " + oneBased + " 产生了 stderr 输出，详情见输出栏。",
                            Level.WARN);
                }
            }

            reason = FinishReason.SUCCESS;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (stopped.get()) {
                listener.log("已停止。", Level.WARN);
                reason = FinishReason.STOPPED;
            } else {
                fatalMessage = "运行被中断";
                listener.log("运行被中断。", Level.ERROR);
                reason = FinishReason.ERROR;
            }
        } catch (Exception e) {
            fatalMessage = e.getMessage() == null || e.getMessage().isBlank()
                    ? e.getClass().getSimpleName()
                    : e.getMessage();
            listener.log("运行器出错：" + fatalMessage, Level.ERROR);
            reason = FinishReason.ERROR;
        } finally {
            CppCompiler compiler = activeCompiler;
            if (compiler != null) {
                compiler.cancel();
                activeCompiler = null;
            }
            if (activeProcess != null) {
                Toolchain.killTree(activeProcess);
                activeProcess = null;
            }
            long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
            listener.finished(new Summary(reason, samples.size(), completed, failed,
                    elapsed, fatalMessage));
        }
    }

    private SampleOutcome runSample(int index, int total, Path executable,
                                    Path input, Path gpp)
            throws IOException, InterruptedException {
        long started = System.nanoTime();
        ProcessBuilder builder = new ProcessBuilder(executable.toAbsolutePath().toString());
        builder.directory(workspace.buildDir().toFile());
        builder.redirectInput(input.toFile());
        Toolchain.addToPath(builder, gpp);

        Process process = builder.start();
        activeProcess = process;
        ProcessCapture stdout = new ProcessCapture(process.getInputStream(),
                "cppstudio-run-capture");
        ProcessCapture stderr = new ProcessCapture(process.getErrorStream(),
                "cppstudio-run-capture");
        stdout.start();
        stderr.start();

        boolean finished;
        boolean timedOut;
        try {
            finished = process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Toolchain.killTree(process);
            throw e;
        }
        timedOut = !finished;
        if (timedOut) {
            Toolchain.killTree(process);
        }

        boolean wasStopped = stopped.get();
        if (wasStopped) {
            Toolchain.killTree(process);
        }

        int exitCode = -1;
        try {
            if (process.waitFor(2, TimeUnit.SECONDS)) {
                exitCode = process.exitValue();
            }
        } catch (InterruptedException e) {
            Toolchain.killTree(process);
            throw e;
        }
        stdout.await(1200);
        stderr.await(1200);
        if (activeProcess == process) {
            activeProcess = null;
        }

        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        return new SampleOutcome(index, total, stdout.text(), stderr.text(), exitCode,
                millis, timedOut, wasStopped,
                stdout.truncated() || stderr.truncated());
    }

    private static String formatMillis(long millis) {
        return String.format(Locale.ROOT, "%.2f s", millis / 1000.0);
    }
}
