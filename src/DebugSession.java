import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 一次完整的调试会话：写调试构建 → g++ -g3 -O0 编译 → 启动 GDB/MI → 断点与单步。
 *
 * 这个类不依赖 Swing。所有监听器回调都发生在调试线程上，由 MainFrame 切回 EDT。
 * GDB 的命令线程与“UI 命令”通过同一个队列串行化，避免在 EDT 上阻塞等待 GDB。
 *
 * 输入输出的隔离方式见 DEBUG_IO_SOURCE：GDB 的 stdin 必须是 MI 命令通道，
 * 所以 inferior 的 fd 0/1/2 在静态构造器里重定向到文件，而不是给 GDB 做 stdin 重定向。
 */
final class DebugSession {
    enum FinishReason {
        SUCCESS, COMPILE_ERROR, STOPPED, ERROR
    }

    enum Command {
        CONTINUE, NEXT, STEP, FINISH
    }

    static final class Variable {
        final String name;
        final String value;
        final String type;
        /** 当前暂停行上自动求值的表达式（例如 dp[l][r]）。 */
        final boolean currentLine;

        Variable(String name, String value, String type) {
            this(name, value, type, false);
        }

        Variable(String name, String value, String type, boolean currentLine) {
            this.name = name;
            this.value = value;
            this.type = type;
            this.currentLine = currentLine;
        }
    }

    static final class StopInfo {
        final String file;
        final int line;
        final String function;
        final String reason;

        StopInfo(String file, int line, String function, String reason) {
            this.file = file == null ? "" : file;
            this.line = Math.max(0, line);
            this.function = function == null || function.isBlank() ? "?" : function;
            this.reason = reason == null || reason.isBlank() ? "unknown" : reason;
        }

        boolean hasLine() {
            return line > 0;
        }

        boolean isMainSource() {
            String normalized = file.replace('\\', '/');
            return hasLine() && (normalized.equals("main.cpp")
                    || normalized.endsWith("/main.cpp"));
        }

        String locationText() {
            if (isMainSource()) {
                return "main.cpp:" + line;
            }
            if (!file.isBlank()) {
                return file + (hasLine() ? ":" + line : "");
            }
            return function + "()";
        }
    }

    static final class Summary {
        final FinishReason reason;
        final int exitCode;
        final long millis;
        final String message;

        Summary(FinishReason reason, int exitCode, long millis, String message) {
            this.reason = reason;
            this.exitCode = exitCode;
            this.millis = millis;
            this.message = message;
        }
    }

    interface Listener {
        void log(String message, Runner.Level level);

        /** 程序开始运行或从暂停点继续。 */
        void running(String message);

        /** 程序暂停在某个位置，附带当前作用域变量。 */
        void paused(StopInfo info, List<Variable> variables);

        /** 暂停/结束时读取到的新增 inferior 输出。 */
        void output(String stdout, String stderr);

        void finished(Summary summary);
    }

    private static final int GDB_COMMAND_TIMEOUT_MS = 12_000;
    private static final int STARTUP_TIMEOUT_MS = 20_000;
    private static final int EXPRESSION_TIMEOUT_MS = 3_000;
    private static final int MAX_LINE_EXPRESSIONS = 6;
    // 只抓带下标/成员访问的表达式，例如 dp[l][r]、a[i]、node.left；
    // 普通局部变量已经由变量表覆盖，不需要重复求值。
    private static final Pattern LINE_EXPRESSION = Pattern.compile(
            "\\b[A-Za-z_]\\w*(?:(?:\\s*\\[[^\\]\\n]+\\])"
                    + "|(?:\\s*(?:->|\\.)\\s*[A-Za-z_]\\w*))+");
    private static final int MAX_OUTPUT_BYTES = 256 * 1024;
    // 程序运行期间也要定期取新增输出，否则 printf 调试要等到下一次暂停才看得到。
    private static final long OUTPUT_REFRESH_NANOS = TimeUnit.MILLISECONDS.toNanos(250);
    private static final Pattern GDB_INTERNAL_LINE = Pattern.compile("\\d+\\s.*");
    private static final Object WAKE = new Object();

    private static final List<String> DEBUG_FLAGS = List.of(
            "-std=c++17",
            "-g3",
            "-O0",
            "-static",
            "-pipe",
            "-Wall",
            "-Wextra",
            "-fdiagnostics-color=never",
            "-finput-charset=UTF-8",
            "-fexec-charset=UTF-8");

    private static final String DEBUG_IO_SOURCE = """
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
            """;

    private final Workspace workspace;
    private final String code;
    // 暂停时按行取源码求表达式；切一次就够，不必每次暂停都 split 整篇。
    private final String[] sourceLines;
    private final String sampleInput;
    private final List<Integer> breakpoints;
    private final Listener listener;
    private final BlockingQueue<Object> events = new LinkedBlockingQueue<>();
    private final AtomicBoolean stopRequested = new AtomicBoolean(false);
    private final AtomicBoolean finished = new AtomicBoolean(false);
    private final AtomicBoolean started = new AtomicBoolean(false);

    private volatile Thread thread;
    private volatile CppCompiler activeCompiler;
    private volatile GdbMiSession gdb;
    private volatile boolean paused;
    private long startedAt;
    private int shownStdout;
    private int shownStderr;
    // GDB 在 Windows 下无法用含中文的路径创建 inferior，必要时改用纯 ASCII 临时目录。
    private Path runtimeDir;
    private boolean runtimeDirIsTemporary;

    DebugSession(Workspace workspace, String code, String sampleInput,
                 Set<Integer> breakpoints, Listener listener) {
        this.workspace = workspace;
        this.code = code == null ? "" : code;
        this.sourceLines = this.code.split("\n", -1);
        this.sampleInput = sampleInput == null ? "" : sampleInput;
        this.breakpoints = new ArrayList<>(breakpoints == null ? Set.of() : breakpoints);
        this.breakpoints.sort(Integer::compareTo);
        this.listener = listener;
    }

    void start() {
        if (!started.compareAndSet(false, true)) {
            throw new IllegalStateException("DebugSession can only be started once");
        }
        thread = new Thread(this::execute, "cppstudio-debugger");
        thread.setDaemon(true);
        thread.start();
    }

    boolean isRunning() {
        Thread current = thread;
        return current != null && current.isAlive();
    }

    /** 立即停止：编译中的进程取消，GDB 进程树连同 inferior 一起强制回收。 */
    void stop() {
        if (finished.get()) {
            return;
        }
        stopRequested.set(true);
        CppCompiler compiler = activeCompiler;
        if (compiler != null) {
            compiler.cancel();
        }
        GdbMiSession session = gdb;
        if (session != null) {
            Toolchain.killTree(session.process());
        }
        events.add(WAKE);
    }

    /** 关闭窗口时使用：停掉会话，并给调试线程一点时间清理临时目录。 */
    void shutdown() {
        stop();
        Thread current = thread;
        if (current == null || current == Thread.currentThread()) {
            return;
        }
        try {
            current.join(700);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    void continueRun() {
        enqueueCommand(Command.CONTINUE);
    }

    void stepOver() {
        enqueueCommand(Command.NEXT);
    }

    void stepInto() {
        enqueueCommand(Command.STEP);
    }

    void stepOut() {
        enqueueCommand(Command.FINISH);
    }

    private void enqueueCommand(Command command) {
        if (!finished.get() && !stopRequested.get()) {
            events.add(command);
        }
    }

    private void execute() {
        startedAt = System.nanoTime();
        try {
            Path gpp = Toolchain.findGpp();
            if (gpp == null) {
                listener.log("没有找到 g++，无法编译调试版本。", Runner.Level.ERROR);
                finish(FinishReason.ERROR, -1, "没有找到 g++");
                return;
            }
            Path gdbExe = Toolchain.findGdb();
            if (gdbExe == null) {
                listener.log("没有找到 GDB。调试需要 MSYS2 的 GDB，例如：", Runner.Level.ERROR);
                listener.log("  pacman -S mingw-w64-ucrt-x86_64-gdb", Runner.Level.WARN);
                listener.log("也可以设置环境变量 CPPSTUDIO_GDB 指向 gdb.exe。", Runner.Level.MUTED);
                finish(FinishReason.ERROR, -1, "没有找到 GDB");
                return;
            }

            Path debugDir = prepareDebugDir();
            listener.log("调试目录 " + debugDir
                    + (runtimeDirIsTemporary ? "（临时目录）" : ""), Runner.Level.MUTED);
            Files.writeString(debugDir.resolve("main.cpp"), code, StandardCharsets.UTF_8);
            Files.writeString(debugDir.resolve("debug_io.cpp"), DEBUG_IO_SOURCE,
                    StandardCharsets.UTF_8);
            Files.writeString(debugDir.resolve("input.in"), sampleInput, StandardCharsets.UTF_8);
            deleteQuietly(debugDir.resolve("program.out"));
            deleteQuietly(debugDir.resolve("program.err"));
            deleteQuietly(debugDir.resolve("main-debug.exe"));

            ensureNotStopped();
            listener.log("调试构建 · g++ -g3 -O0 -static", Runner.Level.MUTED);
            CppCompiler compiler = new CppCompiler(gpp, debugDir);
            activeCompiler = compiler;
            CppCompiler.Result compile;
            try {
                compile = compiler.compile(DEBUG_FLAGS,
                        List.of("main.cpp", "debug_io.cpp"), "main-debug.exe",
                        CppCompiler.DEFAULT_TIMEOUT_SECONDS);
            } finally {
                if (activeCompiler == compiler) {
                    activeCompiler = null;
                }
            }
            if (stopRequested.get()) {
                finish(FinishReason.STOPPED, -1, "已停止调试");
                return;
            }
            if (!compile.success) {
                listener.log(compile.timedOut ? "调试编译超时。" : "调试编译失败。",
                        Runner.Level.ERROR);
                if (!compile.stderr.isBlank()) {
                    listener.log(compile.stderr.stripTrailing(), Runner.Level.ERROR);
                }
                if (!compile.stdout.isBlank()) {
                    listener.log(compile.stdout.stripTrailing(), Runner.Level.WARN);
                }
                if (compile.stderr.isBlank() && compile.stdout.isBlank()) {
                    listener.log("编译器没有返回具体的错误信息。", Runner.Level.ERROR);
                }
                finish(FinishReason.COMPILE_ERROR, -1, "调试编译失败");
                return;
            }
            listener.log("调试构建成功 · " + formatMillis(compile.millis), Runner.Level.SUCCESS);
            if (!compile.stderr.isBlank()) {
                listener.log("编译器警告：", Runner.Level.WARN);
                listener.log(compile.stderr.stripTrailing(), Runner.Level.WARN);
            }

            ensureNotStopped();
            listener.log("GDB      " + gdbExe, Runner.Level.MUTED);
            GdbMiSession session = new GdbMiSession(gdbExe, debugDir, new GdbEvents());
            gdb = session;
            try {
                session.start();
            } catch (IOException e) {
                if (stopRequested.get()) {
                    finish(FinishReason.STOPPED, -1, "已停止调试");
                } else {
                    listener.log("GDB 启动失败：" + message(e), Runner.Level.ERROR);
                    listener.log("请确认 MSYS2 的 UCRT64 工具链完整，并且 gdb.exe 可以单独运行。",
                            Runner.Level.MUTED);
                    finish(FinishReason.ERROR, -1, "GDB 启动失败");
                }
                return;
            }

            setup(session);
            ensureNotStopped();

            if (breakpoints.isEmpty()) {
                listener.log("没有设置断点，程序会直接运行到结束；可在代码中按 F9 设置断点。",
                        Runner.Level.WARN);
            } else {
                int inserted = 0;
                for (Integer line : breakpoints) {
                    ensureNotStopped();
                    try {
                        session.command("-break-insert main.cpp:" + line,
                                GDB_COMMAND_TIMEOUT_MS);
                        inserted++;
                    } catch (GdbMiSession.GdbException e) {
                        listener.log("第 " + line + " 行断点设置失败：" + message(e),
                                Runner.Level.WARN);
                    }
                }
                listener.log("已设置 " + inserted + "/" + breakpoints.size() + " 个断点",
                        inserted == breakpoints.size() ? Runner.Level.MUTED : Runner.Level.WARN);
            }

            ensureNotStopped();
            listener.log("启动程序 · 标准输入使用当前样例", Runner.Level.MUTED);
            eventLoopAfterRun(session);
        } catch (StopRequestedException e) {
            finish(FinishReason.STOPPED, -1, "已停止调试");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (stopRequested.get()) {
                finish(FinishReason.STOPPED, -1, "已停止调试");
            } else {
                listener.log("调试线程被中断。", Runner.Level.ERROR);
                finish(FinishReason.ERROR, -1, "调试被中断");
            }
        } catch (Exception e) {
            if (stopRequested.get()) {
                finish(FinishReason.STOPPED, -1, "已停止调试");
            } else {
                listener.log("调试失败：" + message(e), Runner.Level.ERROR);
                finish(FinishReason.ERROR, -1, message(e));
            }
        } finally {
            CppCompiler compiler = activeCompiler;
            if (compiler != null) {
                compiler.cancel();
                activeCompiler = null;
            }
            if (!finished.get()) {
                finish(FinishReason.ERROR, -1, "调试意外结束");
            }
        }
    }

    private void setup(GdbMiSession session)
            throws IOException, InterruptedException, TimeoutException, StopRequestedException {
        send(session, "-gdb-set confirm off");
        send(session, "-gdb-set pagination off");
        send(session, "-gdb-set width 0");
        send(session, "-gdb-set height 0");
        send(session, "-gdb-set charset UTF-8");
        send(session, "-gdb-set host-charset UTF-8");
        send(session, "-gdb-set mi-async on");
        send(session, "-file-exec-and-symbols main-debug.exe");
    }

    private void send(GdbMiSession session, String command)
            throws IOException, InterruptedException, TimeoutException, StopRequestedException {
        ensureNotStopped();
        session.command(command, GDB_COMMAND_TIMEOUT_MS);
    }

    private void eventLoopAfterRun(GdbMiSession session)
            throws IOException, InterruptedException, TimeoutException {
        session.command("-exec-run", STARTUP_TIMEOUT_MS);
        paused = false;
        listener.running("程序已启动");

        long nextOutputRefresh = System.nanoTime() + OUTPUT_REFRESH_NANOS;
        while (!finished.get()) {
            if (stopRequested.get()) {
                finish(FinishReason.STOPPED, -1, "已停止调试");
                return;
            }
            if (!paused) {
                long now = System.nanoTime();
                if (now >= nextOutputRefresh) {
                    nextOutputRefresh = now + OUTPUT_REFRESH_NANOS;
                    emitOutput();
                }
            }
            Object event = events.poll(150, TimeUnit.MILLISECONDS);
            if (event == null || event == WAKE) {
                continue;
            }
            if (event instanceof Command command) {
                handleCommand(command);
            } else if (event instanceof MiParser.Record record) {
                handleRecord(record);
            } else if (event instanceof StreamEvent stream) {
                handleStream(stream);
            } else if (event instanceof StderrEvent stderr) {
                String text = stderr.text.stripTrailing();
                if (!text.isBlank()) {
                    listener.log(text, Runner.Level.MUTED);
                }
            } else if (event instanceof TerminatedEvent terminated) {
                if (!finished.get()) {
                    if (stopRequested.get()) {
                        finish(FinishReason.STOPPED, -1, "已停止调试");
                    } else {
                        listener.log("GDB 意外退出（退出码 " + terminated.exitCode + "）。",
                                Runner.Level.ERROR);
                        finish(FinishReason.ERROR, terminated.exitCode, "GDB 意外退出");
                    }
                }
            }
        }
    }

    private void handleCommand(Command command)
            throws IOException, InterruptedException, TimeoutException {
        if (!paused) {
            return;
        }
        GdbMiSession session = gdb;
        if (session == null) {
            return;
        }
        String gdbCommand;
        String message;
        switch (command) {
            case CONTINUE -> {
                gdbCommand = "-exec-continue";
                message = "继续运行…";
            }
            case NEXT -> {
                gdbCommand = "-exec-next";
                message = "单步跳过…";
            }
            case STEP -> {
                gdbCommand = "-exec-step";
                message = "单步进入…";
            }
            case FINISH -> {
                gdbCommand = "-exec-finish";
                message = "跳出函数…";
            }
            default -> {
                return;
            }
        }
        paused = false;
        try {
            session.command(gdbCommand, GDB_COMMAND_TIMEOUT_MS);
            listener.running(message);
        } catch (GdbMiSession.GdbException e) {
            if (stopRequested.get()) {
                finish(FinishReason.STOPPED, -1, "已停止调试");
            } else {
                listener.log("调试命令失败：" + message(e), Runner.Level.ERROR);
                finish(FinishReason.ERROR, -1, "调试命令失败");
            }
        }
    }

    private void handleRecord(MiParser.Record record) throws IOException, InterruptedException {
        if (record.kind == MiParser.Kind.EXEC && "stopped".equals(record.recordClass)) {
            handleStopped(record);
            return;
        }
        if (record.kind == MiParser.Kind.NOTIFY
                && "thread-group-exited".equals(record.recordClass)) {
            int exitCode = parseInt(record.field("exit-code"), 0);
            emitOutput();
            if (stopRequested.get()) {
                finish(FinishReason.STOPPED, exitCode, "已停止调试");
            } else {
                listener.log("程序结束 · 退出码 " + exitCode, exitCode == 0
                        ? Runner.Level.SUCCESS : Runner.Level.WARN);
                finish(FinishReason.SUCCESS, exitCode, null);
            }
        }
    }

    private void handleStopped(MiParser.Record record)
            throws IOException, InterruptedException {
        String reason = record.field("reason");
        if (reason != null && reason.startsWith("exited")) {
            int exitCode = parseInt(record.field("exit-code"), 0);
            emitOutput();
            if ("exited-signaled".equals(reason)) {
                listener.log("程序收到信号后退出。", Runner.Level.ERROR);
                finish(FinishReason.ERROR, exitCode, "程序收到信号退出");
            } else {
                listener.log("程序结束 · 退出码 " + exitCode, exitCode == 0
                        ? Runner.Level.SUCCESS : Runner.Level.WARN);
                finish(FinishReason.SUCCESS, exitCode, null);
            }
            return;
        }

        if (stopRequested.get()) {
            finish(FinishReason.STOPPED, -1, "已停止调试");
            return;
        }

        paused = true;
        Map<String, Object> frame = record.tuple("frame");
        String file = text(frame.get("file"));
        if (file.isBlank()) {
            file = text(frame.get("fullname"));
        }
        int line = parseInt(frame.get("line"), 0);
        String function = text(frame.get("func"));
        StopInfo info = new StopInfo(file, line, function, reason);

        List<Variable> variables = queryVariables(record);
        if (stopRequested.get()) {
            finish(FinishReason.STOPPED, -1, "已停止调试");
            return;
        }
        List<Variable> lineExpressions = queryLineExpressions(info);
        if (stopRequested.get()) {
            finish(FinishReason.STOPPED, -1, "已停止调试");
            return;
        }
        if (!lineExpressions.isEmpty()) {
            List<Variable> combined = new ArrayList<>(
                    lineExpressions.size() + variables.size());
            combined.addAll(lineExpressions);
            combined.addAll(variables);
            variables = combined;
        }
        emitOutput();
        listener.log("暂停 · " + info.locationText() + " · " + reasonText(reason),
                Runner.Level.INFO);
        listener.paused(info, variables);
    }

    private List<Variable> queryVariables(MiParser.Record stopped) {
        GdbMiSession session = gdb;
        if (session == null) {
            return List.of();
        }
        String thread = stopped.field("thread-id");
        String threadOption = thread == null || thread.isBlank()
                ? "" : " --thread " + thread;

        // GDB 16+ 的 MI 语法：PRINT_VALUES 是位置参数，且必须放在 --thread/--frame 之后。
        // 1 = 所有变量的值（含数组/字符串等聚合类型），2 = 值 + 类型，
        // 但 2 对聚合类型只返回类型、不返回值，所以两条命令合并使用。
        try {
            MiParser.Record values = session.command(
                    "-stack-list-variables" + threadOption + " --frame 0 1",
                    GDB_COMMAND_TIMEOUT_MS);
            MiParser.Record types = session.command(
                    "-stack-list-variables" + threadOption + " --frame 0 2",
                    GDB_COMMAND_TIMEOUT_MS);
            return mergeVariables(parseVariableList(values), parseVariableList(types));
        } catch (GdbMiSession.GdbException modernFailure) {
            // 兼容 GDB 8~15 的旧 MI 选项；同样是“所有值 + 类型”两条命令合并。
            try {
                MiParser.Record values = session.command(
                        "-stack-list-variables --all-values" + threadOption + " --frame 0",
                        GDB_COMMAND_TIMEOUT_MS);
                MiParser.Record types = session.command(
                        "-stack-list-variables --simple-values" + threadOption + " --frame 0",
                        GDB_COMMAND_TIMEOUT_MS);
                return mergeVariables(parseVariableList(values), parseVariableList(types));
            } catch (Exception legacyFailure) {
                listener.log("读取变量失败：" + message(legacyFailure), Runner.Level.WARN);
                return List.of();
            }
        } catch (Exception e) {
            listener.log("读取变量失败：" + message(e), Runner.Level.WARN);
            return List.of();
        }
    }

    private static List<Variable> parseVariableList(MiParser.Record result) {
        List<Variable> variables = new ArrayList<>();
        if (result == null) {
            return variables;
        }
        for (Object item : result.list("variables")) {
            if (!(item instanceof Map<?, ?> map)) {
                continue;
            }
            String name = text(map.get("name"));
            if (name.isBlank()) {
                continue;
            }
            variables.add(new Variable(name, text(map.get("value")), text(map.get("type"))));
        }
        return variables;
    }

    /** 值优先用 --all-values 的结果，类型优先用 --simple-values 的结果。 */
    private static List<Variable> mergeVariables(List<Variable> values,
                                                 List<Variable> typed) {
        Map<String, Variable> typedByName = new java.util.HashMap<>();
        for (Variable variable : typed) {
            typedByName.put(variable.name, variable);
        }
        List<Variable> merged = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Variable valueVariable : values) {
            Variable typedVariable = typedByName.get(valueVariable.name);
            String value = firstNonBlank(valueVariable.value,
                    typedVariable == null ? "" : typedVariable.value);
            String type = firstNonBlank(typedVariable == null ? "" : typedVariable.type,
                    valueVariable.type);
            merged.add(new Variable(valueVariable.name,
                    value.isBlank() ? "<未初始化>" : value,
                    type.isBlank() ? "?" : type));
            seen.add(valueVariable.name);
        }
        for (Variable typedVariable : typed) {
            if (seen.add(typedVariable.name)) {
                merged.add(new Variable(typedVariable.name,
                        typedVariable.value.isBlank() ? "<未初始化>" : typedVariable.value,
                        typedVariable.type.isBlank() ? "?" : typedVariable.type));
            }
        }
        return merged;
    }

    private static String firstNonBlank(String first, String second) {
        return first != null && !first.isBlank() ? first : second == null ? "" : second;
    }

    /**
     * 求当前暂停行里出现的下标/成员表达式，例如 dp[l][r]、dist[u]。
     * 只读求值，不调用函数，避免改变程序状态。
     */
    private List<Variable> queryLineExpressions(StopInfo info) {
        GdbMiSession session = gdb;
        if (session == null || info == null || !info.isMainSource()) {
            return List.of();
        }
        String sourceLine = sourceLine(info.line);
        if (sourceLine.isBlank()) {
            return List.of();
        }
        String masked = maskCommentsAndLiterals(sourceLine);
        Matcher matcher = LINE_EXPRESSION.matcher(masked);
        Set<String> seen = new LinkedHashSet<>();
        List<Variable> result = new ArrayList<>();
        while (matcher.find() && result.size() < MAX_LINE_EXPRESSIONS) {
            int next = matcher.end();
            while (next < masked.length() && Character.isWhitespace(masked.charAt(next))) {
                next++;
            }
            // v.size() 这类成员函数调用不在这里求值。
            if (next < masked.length() && masked.charAt(next) == '(') {
                continue;
            }
            String expression = sourceLine.substring(matcher.start(), matcher.end()).strip();
            if (expression.isEmpty() || !seen.add(expression)) {
                continue;
            }
            // 不在调试器里执行赋值、自增或函数调用，避免改变程序状态。
            if (expression.contains("++") || expression.contains("--")
                    || expression.contains("=") || expression.contains("(")
                    || expression.contains(")")) {
                continue;
            }
            if (stopRequested.get()) {
                break;
            }
            String variableName = null;
            try {
                MiParser.Record record = session.command(
                        "-var-create - * " + quoteMi(expression), EXPRESSION_TIMEOUT_MS);
                variableName = text(record.field("name"));
                String value = text(record.field("value"));
                String type = text(record.field("type"));
                result.add(new Variable(expression,
                        value.isBlank() ? "<不可用>" : value,
                        type.isBlank() ? "?" : type, true));
            } catch (Exception ignored) {
                // 表达式可能引用当前还不可见的变量；静默跳过，不打断调试。
            } finally {
                if (variableName != null && !variableName.isBlank()) {
                    try {
                        session.command("-var-delete " + variableName, EXPRESSION_TIMEOUT_MS);
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        return result;
    }

    private String sourceLine(int oneBasedLine) {
        if (oneBasedLine <= 0) {
            return "";
        }
        return oneBasedLine <= sourceLines.length ? sourceLines[oneBasedLine - 1] : "";
    }

    /** 把字符串/字符字面量和 // 注释替换成等长空格，保持表达式偏移不变。 */
    private static String maskCommentsAndLiterals(String line) {
        char[] chars = line.toCharArray();
        boolean inString = false;
        boolean inChar = false;
        boolean escaped = false;
        for (int i = 0; i < chars.length; i++) {
            char c = chars[i];
            if (inString || inChar) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if ((inString && c == '"') || (inChar && c == '\'')) {
                    inString = false;
                    inChar = false;
                }
                chars[i] = ' ';
                continue;
            }
            if (c == '"') {
                inString = true;
                chars[i] = ' ';
            } else if (c == '\'') {
                // C++14 数字分隔符 1'000 不是字符字面量。
                if (i > 0 && Character.isDigit(chars[i - 1])) {
                    continue;
                }
                inChar = true;
                chars[i] = ' ';
            } else if (c == '/' && i + 1 < chars.length && chars[i + 1] == '/') {
                for (int j = i; j < chars.length; j++) {
                    chars[j] = ' ';
                }
                break;
            }
        }
        return new String(chars);
    }

    private static String quoteMi(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private void handleStream(StreamEvent stream) {
        String text = stream.text;
        if (text == null || text.isBlank()) {
            return;
        }
        if (stream.kind == GdbMiSession.StreamKind.TARGET) {
            // 正常情况下 inferior 输出已重定向到文件；这是兜底。
            listener.output(text, "");
            return;
        }
        String trimmed = text.stripTrailing();
        if (trimmed.isBlank()) {
            return;
        }
        for (String line : trimmed.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            // 这些只是 GDB 的启动/停点噪声，暂停信息已由 *stopped 单独展示。
            if (line.startsWith("[New Thread") || line.startsWith("[Thread ")
                    || line.startsWith("[Inferior ")
                    || line.startsWith("Reading symbols")
                    || line.contains("hit Breakpoint")
                    || GDB_INTERNAL_LINE.matcher(line).matches()) {
                continue;
            }
            listener.log(line, Runner.Level.MUTED);
        }
    }

    private void emitOutput() {
        String stdout = readNewText("program.out", true);
        String stderr = readNewText("program.err", false);
        if (!stdout.isEmpty() || !stderr.isEmpty()) {
            listener.output(stdout, stderr);
        }
    }

    private String readNewText(String name, boolean stdout) {
        if (runtimeDir == null) {
            return "";
        }
        Path file = runtimeDir.resolve(name);
        if (!Files.isRegularFile(file)) {
            return "";
        }
        try {
            byte[] bytes = Files.readAllBytes(file);
            int length = Math.min(bytes.length, MAX_OUTPUT_BYTES);
            // 运行中读取时文件末尾可能正好停在多字节 UTF-8 字符中间，
            // 截断到完整字符再把剩余字节留给下一次刷新，避免出现半个字。
            length = completeUtf8Prefix(bytes, length);
            String text = new String(bytes, 0, length, StandardCharsets.UTF_8);
            int previous = stdout ? shownStdout : shownStderr;
            if (text.length() <= previous) {
                return "";
            }
            String delta = text.substring(previous);
            if (stdout) {
                shownStdout = text.length();
            } else {
                shownStderr = text.length();
            }
            return delta;
        } catch (IOException e) {
            return "";
        }
    }

    /** 返回不包含半个多字节字符的最大前缀长度。 */
    private static int completeUtf8Prefix(byte[] bytes, int length) {
        if (length <= 0) {
            return 0;
        }
        int start = length - 1;
        int steps = 0;
        while (start >= 0 && (bytes[start] & 0xC0) == 0x80 && steps < 3) {
            start--;
            steps++;
        }
        if (start < 0) {
            return length;
        }
        int lead = bytes[start] & 0xFF;
        int expected = lead < 0x80 ? 1
                : (lead & 0xE0) == 0xC0 ? 2
                : (lead & 0xF0) == 0xE0 ? 3
                : (lead & 0xF8) == 0xF0 ? 4 : 0;
        if (expected == 0) {
            return length;
        }
        return start + expected <= length ? length : start;
    }

    private void finish(FinishReason reason, int exitCode, String message) {
        if (!finished.compareAndSet(false, true)) {
            return;
        }
        // 在关闭 GDB 之前把已经落盘的程序输出交给界面。
        emitOutput();
        GdbMiSession session = gdb;
        if (session != null) {
            session.close();
        }
        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);
        switch (reason) {
            case STOPPED -> listener.log("已停止调试。", Runner.Level.WARN);
            case ERROR -> {
                if (message != null && !message.isBlank()) {
                    listener.log("调试未完成：" + message, Runner.Level.ERROR);
                }
            }
            default -> {
            }
        }
        if (runtimeDirIsTemporary && runtimeDir != null) {
            deleteTreeQuietly(runtimeDir);
        }
        listener.finished(new Summary(reason, exitCode, millis, message));
    }

    /**
     * 优先放在工作区 data/build/debug；如果那里含非 ASCII 字符，Windows GDB 无法创建
     * inferior，于是换到可写的 ASCII 临时目录。编译和运行都只使用相对文件名。
     */
    private Path prepareDebugDir() throws IOException {
        Path preferred = workspace.debugBuildDir();
        if (isAsciiPath(preferred)) {
            runtimeDir = preferred;
            runtimeDirIsTemporary = false;
            Files.createDirectories(preferred);
            return preferred;
        }

        String pid = Long.toString(ProcessHandle.current().pid());
        String[] bases = {
                System.getProperty("java.io.tmpdir"),
                System.getenv("PUBLIC"),
                System.getenv("ProgramData"),
                System.getenv("WINDIR") == null ? null
                        : System.getenv("WINDIR") + "\\Temp"
        };
        for (String base : bases) {
            if (base == null || base.isBlank()) {
                continue;
            }
            Path candidate;
            try {
                candidate = Paths.get(base, "CppWorkbench-debug-" + pid);
            } catch (Exception e) {
                continue;
            }
            if (!isAsciiPath(candidate)) {
                continue;
            }
            try {
                Files.createDirectories(candidate);
                if (!Files.isWritable(candidate)) {
                    continue;
                }
                runtimeDir = candidate;
                runtimeDirIsTemporary = true;
                return candidate;
            } catch (IOException ignored) {
            }
        }

        // 兜底：仍然使用原目录，至少把明确的错误留给用户。
        runtimeDir = preferred;
        runtimeDirIsTemporary = false;
        Files.createDirectories(preferred);
        return preferred;
    }

    private static boolean isAsciiPath(Path path) {
        String value = path.toAbsolutePath().normalize().toString();
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) > 0x7F) {
                return false;
            }
        }
        return true;
    }

    private void deleteTreeQuietly(Path root) {
        try (var stream = Files.walk(root)) {
            stream.sorted((a, b) -> b.getNameCount() - a.getNameCount())
                    .forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (IOException ignored) {
                        }
                    });
        } catch (IOException ignored) {
        }
    }

    private void ensureNotStopped() throws StopRequestedException {
        if (stopRequested.get()) {
            throw new StopRequestedException();
        }
    }

    private void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
        }
    }

    private static String reasonText(String reason) {
        if (reason == null) {
            return "已暂停";
        }
        return switch (reason) {
            case "breakpoint-hit" -> "命中断点";
            case "end-stepping-range" -> "单步完成";
            case "function-finished" -> "函数返回";
            case "signal-received" -> "收到信号";
            case "watchpoint-hit" -> "监视点命中";
            case "exited-normally" -> "程序结束";
            default -> reason;
        };
    }

    private static String text(Object value) {
        if (value == null) {
            return "";
        }
        return value.toString();
    }

    private static int parseInt(Object value, int fallback) {
        String text = text(value);
        if (text.isBlank()) {
            return fallback;
        }
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static String message(Exception error) {
        String text = error.getMessage();
        return text == null || text.isBlank() ? error.getClass().getSimpleName() : text;
    }

    private static String formatMillis(long millis) {
        return String.format(Locale.ROOT, "%.2f s", millis / 1000.0);
    }

    private static final class StopRequestedException extends Exception {
    }

    private record StreamEvent(String text, GdbMiSession.StreamKind kind) {
    }

    private record StderrEvent(String text) {
    }

    private record TerminatedEvent(int exitCode) {
    }

    /** GDB 读取线程只负责入队，真正的处理全部在调试线程上串行执行。 */
    private final class GdbEvents implements GdbMiSession.Listener {
        @Override
        public void asyncRecord(MiParser.Record record) {
            events.add(record);
        }

        @Override
        public void stream(String text, GdbMiSession.StreamKind kind) {
            events.add(new StreamEvent(text, kind));
        }

        @Override
        public void stderr(String text) {
            events.add(new StderrEvent(text));
        }

        @Override
        public void terminated(int exitCode) {
            events.add(new TerminatedEvent(exitCode));
        }
    }
}
