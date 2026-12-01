import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;

/** 非阻塞读取子进程输出，限制最大保留量，并持续把剩余内容排空。 */
final class ProcessCapture implements Runnable {
    static final int DEFAULT_LIMIT_CHARS = 256 * 1024;

    private final InputStream input;
    private final StringBuilder text = new StringBuilder();
    private final Thread thread;
    private final int limitChars;
    private volatile boolean truncated;

    ProcessCapture(InputStream input, String threadName) {
        this(input, threadName, DEFAULT_LIMIT_CHARS);
    }

    ProcessCapture(InputStream input, String threadName, int limitChars) {
        this.input = input;
        this.limitChars = Math.max(1024, limitChars);
        this.thread = new Thread(this, threadName);
        this.thread.setDaemon(true);
    }

    void start() {
        thread.start();
    }

    @Override
    public void run() {
        try (Reader reader = new BufferedReader(
                new InputStreamReader(input, StandardCharsets.UTF_8))) {
            char[] buffer = new char[8192];
            int count;
            while ((count = reader.read(buffer)) != -1) {
                synchronized (text) {
                    int room = limitChars - text.length();
                    if (room > 0) {
                        text.append(buffer, 0, Math.min(room, count));
                    }
                    if (room < count) {
                        truncated = true;
                    }
                }
            }
        } catch (IOException ignored) {
        }
    }

    void await(long millis) {
        try {
            thread.join(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    boolean truncated() {
        return truncated;
    }

    String text() {
        String value;
        synchronized (text) {
            value = text.toString();
        }
        return value.replace("\r\n", "\n").replace('\r', '\n');
    }
}
