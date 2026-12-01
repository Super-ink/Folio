import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.regex.Pattern;

/** 工具链查找和进程级公共操作。不依赖 Swing。 */
final class Toolchain {
    private Toolchain() {
    }

    static Path findGpp() {
        String configured = System.getProperty("cppstudio.gpp");
        if (configured == null || configured.isBlank()) {
            configured = System.getenv("CPPSTUDIO_GPP");
        }
        Path explicit = regularFile(configured);
        if (explicit != null) {
            return explicit;
        }

        Path fromPath = findInPath("g++.exe");
        if (fromPath == null) {
            fromPath = findInPath("g++");
        }
        if (fromPath != null) {
            return fromPath;
        }

        String[] common = {
                "C:\\msys64\\ucrt64\\bin\\g++.exe",
                "C:\\msys64\\mingw64\\bin\\g++.exe",
                "C:\\msys64\\clang64\\bin\\g++.exe",
                "C:\\mingw64\\bin\\g++.exe",
                "C:\\MinGW\\bin\\g++.exe"
        };
        return firstRegular(common);
    }

    static Path findGdb() {
        String configured = System.getProperty("cppstudio.gdb");
        if (configured == null || configured.isBlank()) {
            configured = System.getenv("CPPSTUDIO_GDB");
        }
        Path explicit = regularFile(configured);
        if (explicit != null) {
            return explicit;
        }

        // 优先使用和 g++ 同一套工具链里的 GDB，避免不同运行时混用。
        Path gpp = findGpp();
        if (gpp != null && gpp.getParent() != null) {
            Path besideGpp = firstRegular(new String[]{
                    gpp.getParent().resolve("gdb.exe").toString(),
                    gpp.getParent().resolve("gdb").toString()
            });
            if (besideGpp != null) {
                return besideGpp;
            }
        }

        Path fromPath = findInPath("gdb.exe");
        if (fromPath == null) {
            fromPath = findInPath("gdb");
        }
        if (fromPath != null) {
            return fromPath;
        }

        String[] common = {
                "C:\\msys64\\ucrt64\\bin\\gdb.exe",
                "C:\\msys64\\mingw64\\bin\\gdb.exe",
                "C:\\msys64\\clang64\\bin\\gdb.exe",
                "C:\\mingw64\\bin\\gdb.exe",
                "C:\\MinGW\\bin\\gdb.exe"
        };
        return firstRegular(common);
    }

    static Path regularFile(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            Path path = Paths.get(value.trim());
            return Files.isRegularFile(path) ? path.toAbsolutePath().normalize() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static Path findInPath(String exeName) {
        String path = System.getenv("PATH");
        if (path == null) {
            return null;
        }
        for (String entry : path.split(Pattern.quote(File.pathSeparator))) {
            String clean = entry.trim();
            if (clean.startsWith("\"") && clean.endsWith("\"") && clean.length() > 1) {
                clean = clean.substring(1, clean.length() - 1);
            }
            if (clean.isEmpty()) {
                continue;
            }
            Path candidate;
            try {
                candidate = Paths.get(clean, exeName);
            } catch (Exception e) {
                continue;
            }
            if (Files.isRegularFile(candidate)) {
                return candidate.toAbsolutePath().normalize();
            }
        }
        return null;
    }

    private static Path firstRegular(String[] candidates) {
        for (String candidate : candidates) {
            Path path = Paths.get(candidate);
            if (Files.isRegularFile(path)) {
                return path.toAbsolutePath().normalize();
            }
        }
        return null;
    }

    /** 把工具所在目录放到子进程 PATH 最前面，确保同工具链的 DLL 能被找到。 */
    static void addToPath(ProcessBuilder builder, Path tool) {        Map<String, String> environment = builder.environment();
        String key = "PATH";
        for (String name : environment.keySet()) {
            if (name.equalsIgnoreCase("PATH")) {
                key = name;
                break;
            }
        }
        Path bin = tool.toAbsolutePath().getParent();
        if (bin == null) {
            return;
        }
        String previous = environment.get(key);
        environment.put(key, previous == null || previous.isBlank()
                ? bin.toString()
                : bin + File.pathSeparator + previous);
    }

    /**
     * 让子进程把临时文件写到指定目录。
     *
     * g++ 会通过 TMP/TEMP 创建中间文件；系统 Temp 目录权限异常时（常见于
     * 清理工具/安全软件改动 ACL），编译会报 “Cannot create temporary file”。
     * 这里统一指到工作区里必定可写的目录，避免依赖机器环境。
     */
    static void useTempDirectory(ProcessBuilder builder, Path tempDir) {
        try {
            Files.createDirectories(tempDir);
        } catch (IOException ignored) {
        }
        Map<String, String> environment = builder.environment();
        String value = tempDir.toAbsolutePath().toString();
        for (String name : new java.util.ArrayList<>(environment.keySet())) {
            if (name.equalsIgnoreCase("TMP")
                    || name.equalsIgnoreCase("TEMP")
                    || name.equalsIgnoreCase("TMPDIR")) {
                environment.put(name, value);
            }
        }
        environment.putIfAbsent("TMP", value);
        environment.putIfAbsent("TEMP", value);
    }

    /** 杀掉一个进程及其所有后代；Windows 上 GDB 必须连同 inferior 一起回收。 */
    static void killTree(Process process) {
        if (process == null) {
            return;
        }
        try {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
        } catch (Exception ignored) {
        }
        try {
            process.destroyForcibly();
        } catch (Exception ignored) {
        }
    }
}
