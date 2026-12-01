import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 一个持续运行的 GDB/MI2 进程。
 *
 * 线程约定：
 * - 一个读取线程解析 stdout，完成命令 future 并派发异步事件；
 * - stderr 单独排空；
 * - command() 是阻塞 API，调用方（DebugSession 的命令线程）必须串行调用，
 *   绝不要在读取线程或 EDT 上调用。
 */
final class GdbMiSession {
    enum StreamKind {
        CONSOLE, TARGET, LOG
    }

    interface Listener {
        void asyncRecord(MiParser.Record record);

        void stream(String text, StreamKind kind);

        void stderr(String text);

        void terminated(int exitCode);
    }

    static final class GdbException extends IOException {
        GdbException(String message) {
            super(message);
        }
    }

    private static final long READY_TIMEOUT_MS = 12_000;
    // -gdb-exit 正常几十毫秒就退出；等太久会拖慢“程序结束 → 界面回到可编辑”的反馈。
    private static final long EXIT_WAIT_MS = 600;

    private final Path gdb;
    private final Path workDir;
    private final Listener listener;
    private final AtomicLong nextToken = new AtomicLong();
    private final Map<Long, CompletableFuture<MiParser.Record>> pending = new ConcurrentHashMap<>();
    private final ReentrantLock commandLock = new ReentrantLock();
    private final Object writeLock = new Object();
    private final CountDownLatch ready = new CountDownLatch(1);
    private final AtomicBoolean closing = new AtomicBoolean(false);
    private final AtomicBoolean terminatedNotified = new AtomicBoolean(false);

    private Process process;
    private BufferedWriter input;
    private Thread stdoutThread;
    private Thread stderrThread;

    GdbMiSession(Path gdb, Path workDir, Listener listener) {
        this.gdb = gdb;
        this.workDir = workDir;
        this.listener = listener;
    }

    void start() throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(
                gdb.toString(),
                "--interpreter=mi2",
                "--quiet",
                "--nh");
        builder.directory(workDir.toFile());
        Toolchain.addToPath(builder, gdb);
        Toolchain.useTempDirectory(builder, workDir.resolve("tmp"));
        process = builder.start();
        input = new BufferedWriter(new OutputStreamWriter(
                process.getOutputStream(), StandardCharsets.UTF_8));

        stdoutThread = new Thread(this::readStdout, "cppstudio-gdb-stdout");
        stdoutThread.setDaemon(true);
        stdoutThread.start();
        stderrThread = new Thread(this::readStderr, "cppstudio-gdb-stderr");
        stderrThread.setDaemon(true);
        stderrThread.start();

        boolean isReady;
        try {
            isReady = ready.await(READY_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            close();
            throw e;
        }
        if (!isReady || !process.isAlive()) {
            String message = "GDB 启动超时或提前退出";
            close();
            throw new IOException(message);
        }
    }

    MiParser.Record command(String command, long timeoutMs)
            throws IOException, InterruptedException, TimeoutException {
        commandLock.lock();
        try {
            if (closing.get()) {
                throw new IOException("GDB 会话已关闭");
            }
            long token = nextToken.incrementAndGet();
            CompletableFuture<MiParser.Record> future = new CompletableFuture<>();
            pending.put(token, future);
            try {
                writeLine(token + command);
            } catch (IOException e) {
                pending.remove(token);
                throw e;
            }

            MiParser.Record record;
            try {
                record = future.get(Math.max(100, timeoutMs), TimeUnit.MILLISECONDS);
            } catch (ExecutionException e) {
                Throwable cause = e.getCause();
                if (cause instanceof IOException io) {
                    throw io;
                }
                throw new IOException(cause == null ? "GDB 命令失败" : cause.getMessage(), cause);
            } catch (TimeoutException e) {
                pending.remove(token);
                throw e;
            } catch (InterruptedException e) {
                pending.remove(token);
                throw e;
            }

            if ("error".equals(record.recordClass)) {
                String msg = record.field("msg");
                throw new GdbException(msg == null || msg.isBlank()
                        ? "GDB 命令失败：" + command : msg);
            }
            return record;
        } finally {
            commandLock.unlock();
        }
    }

    boolean isAlive() {
        Process p = process;
        return p != null && p.isAlive();
    }

    Process process() {
        return process;
    }

    /** 优雅关闭，超时后强杀整个 GDB 进程树。可重复调用。 */
    void close() {
        if (!closing.compareAndSet(false, true)) {
            return;
        }
        try {
            writeLine("-gdb-exit");
        } catch (Exception ignored) {
        }
        Process p = process;
        if (p != null) {
            try {
                if (!p.waitFor(EXIT_WAIT_MS, TimeUnit.MILLISECONDS)) {
                    Toolchain.killTree(p);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                Toolchain.killTree(p);
            } catch (Exception ignored) {
                Toolchain.killTree(p);
            }
        }
        try {
            if (input != null) {
                input.close();
            }
        } catch (IOException ignored) {
        }
        completePending(new IOException("GDB 会话已关闭"));
        notifyTerminated(exitCode());
        joinThread(stdoutThread);
        joinThread(stderrThread);
    }

    private void readStdout() {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty()) {
                    continue;
                }
                MiParser.Record record = MiParser.parse(line);
                if (record.kind == MiParser.Kind.PROMPT) {
                    ready.countDown();
                    continue;
                }
                if (record.kind == MiParser.Kind.RESULT) {
                    CompletableFuture<MiParser.Record> future =
                            record.token >= 0 ? pending.remove(record.token) : null;
                    if (future != null) {
                        future.complete(record);
                    } else if (record.token < 0) {
                        // 没有 token 的结果记录一般不会出现，保留在日志中便于排查。
                        notifyStream(record.raw + "\n", StreamKind.LOG);
                    }
                    continue;
                }
                if (record.kind == MiParser.Kind.CONSOLE
                        || record.kind == MiParser.Kind.TARGET
                        || record.kind == MiParser.Kind.LOG) {
                    StreamKind kind = record.kind == MiParser.Kind.CONSOLE
                            ? StreamKind.CONSOLE
                            : record.kind == MiParser.Kind.TARGET
                            ? StreamKind.TARGET : StreamKind.LOG;
                    notifyStream(record.text, kind);
                    continue;
                }
                if (record.kind == MiParser.Kind.UNKNOWN) {
                    notifyStream(line + "\n", StreamKind.LOG);
                    continue;
                }
                if (!closing.get()) {
                    notifyAsync(record);
                }
            }
        } catch (IOException ignored) {
        } finally {
            ready.countDown();
            completePending(new IOException("GDB 进程已结束"));
            notifyTerminated(exitCode());
        }
    }

    private void readStderr() {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getErrorStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                try {
                    listener.stderr(line + "\n");
                } catch (RuntimeException ignored) {
                }
            }
        } catch (IOException ignored) {
        }
    }

    private void writeLine(String line) throws IOException {
        synchronized (writeLock) {
            BufferedWriter out = input;
            if (out == null) {
                throw new IOException("GDB stdin 不可用");
            }
            out.write(line);
            out.write('\n');
            out.flush();
        }
    }

    private void notifyAsync(MiParser.Record record) {
        try {
            listener.asyncRecord(record);
        } catch (RuntimeException ignored) {
        }
    }

    private void notifyStream(String text, StreamKind kind) {
        if (text == null || text.isEmpty()) {
            return;
        }
        try {
            listener.stream(text, kind);
        } catch (RuntimeException ignored) {
        }
    }

    private void notifyTerminated(int code) {
        if (terminatedNotified.compareAndSet(false, true)) {
            try {
                listener.terminated(code);
            } catch (RuntimeException ignored) {
            }
        }
    }

    private int exitCode() {
        Process p = process;
        if (p == null) {
            return -1;
        }
        try {
            return p.exitValue();
        } catch (IllegalThreadStateException e) {
            return -1;
        }
    }

    private void completePending(IOException error) {
        for (Map.Entry<Long, CompletableFuture<MiParser.Record>> entry : pending.entrySet()) {
            CompletableFuture<MiParser.Record> future = pending.remove(entry.getKey());
            if (future != null) {
                future.completeExceptionally(error);
            }
        }
        ready.countDown();
    }

    private static void joinThread(Thread thread) {
        if (thread == null || thread == Thread.currentThread()) {
            return;
        }
        try {
            thread.join(500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
