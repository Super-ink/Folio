import java.io.IOException;
import java.io.Writer;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;

/** 管理参考代码、当前代码、样例文件和少量 UI 状态。 */
final class Workspace {
    private static final String REFERENCE_FILE = "reference.txt";
    private static final String SOLUTION_FILE = "solution.cpp";
    private static final String STATE_FILE = "state.properties";
    private static final String LOCK_KEY = "referenceLocked";

    private final Path dataDir;
    private final Path samplesDir;
    private final Path templatesDir;
    private final Path buildDir;

    Workspace(Path dataDir) throws IOException {
        this.dataDir = dataDir.toAbsolutePath().normalize();
        this.samplesDir = this.dataDir.resolve("samples");
        this.templatesDir = this.dataDir.resolve("templates");
        this.buildDir = this.dataDir.resolve("build");
        Files.createDirectories(this.dataDir);
        Files.createDirectories(samplesDir);
        Files.createDirectories(templatesDir);
    }

    static Workspace locate() throws IOException {
        String override = System.getProperty("cppstudio.home");
        Path base;
        if (override != null && !override.isBlank()) {
            base = Paths.get(override).toAbsolutePath().normalize();
        } else {
            base = appBaseDir();
        }
        return new Workspace(base.resolve("data"));
    }

    private static Path appBaseDir() {
        try {
            URI location = Workspace.class.getProtectionDomain().getCodeSource().getLocation().toURI();
            Path path = Paths.get(location).toAbsolutePath().normalize();
            if (Files.isRegularFile(path)) {
                Path parent = path.getParent();
                return parent != null ? parent : Paths.get(System.getProperty("user.dir"));
            }
            if (path.getFileName() != null && "classes".equals(path.getFileName().toString())) {
                Path build = path.getParent();
                if (build != null && build.getFileName() != null
                        && "build".equals(build.getFileName().toString())) {
                    Path project = build.getParent();
                    if (project != null) {
                        return project;
                    }
                }
            }
            return path;
        } catch (Exception e) {
            return Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize();
        }
    }

    static final class Data {
        final String reference;
        final String code;
        final List<String> samples;
        final List<String> expectedOutputs;
        final boolean referenceLocked;

        Data(String reference, String code, List<String> samples,
             List<String> expectedOutputs, boolean referenceLocked) {
            this.reference = reference;
            this.code = code;
            this.samples = samples;
            this.expectedOutputs = expectedOutputs;
            this.referenceLocked = referenceLocked;
        }
    }

    Data load() throws IOException {
        String reference = readText(dataDir.resolve(REFERENCE_FILE));
        String code = readText(dataDir.resolve(SOLUTION_FILE));
        List<String> samples = new ArrayList<>();
        List<String> expectedOutputs = new ArrayList<>();

        List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(samplesDir, "*.in")) {
            for (Path file : stream) {
                if (Files.isRegularFile(file)) {
                    files.add(file);
                }
            }
        }
        files.sort(Comparator.comparing(path -> path.getFileName().toString()));
        for (Path file : files) {
            samples.add(readText(file));
            expectedOutputs.add(readText(expectedFileFor(file)));
        }
        if (samples.isEmpty()) {
            samples.add("");
            expectedOutputs.add("");
        }

        return new Data(reference, code, samples, expectedOutputs, loadLockedState());
    }

    private boolean loadLockedState() {
        Path state = dataDir.resolve(STATE_FILE);
        if (!Files.isRegularFile(state)) {
            return false;
        }
        Properties properties = new Properties();
        try (java.io.Reader reader = Files.newBufferedReader(state, StandardCharsets.UTF_8)) {
            properties.load(reader);
            return Boolean.parseBoolean(properties.getProperty(LOCK_KEY, "false"));
        } catch (IOException e) {
            return false;
        }
    }

    synchronized void save(String reference, String code, List<String> samples,
                           boolean referenceLocked) throws IOException {
        // 兼容旧调用：不显式提供预期输出时，保留已有的 001.out、002.out…
        List<String> expectedOutputs = new ArrayList<>();
        for (int i = 0; i < samples.size(); i++) {
            expectedOutputs.add(readText(expectedFile(i + 1)));
        }
        save(reference, code, samples, expectedOutputs, referenceLocked);
    }

    synchronized void save(String reference, String code, List<String> samples,
                           List<String> expectedOutputs,
                           boolean referenceLocked) throws IOException {
        writeText(dataDir.resolve(REFERENCE_FILE), reference == null ? "" : reference);
        writeText(dataDir.resolve(SOLUTION_FILE), code == null ? "" : code);

        Properties properties = new Properties();
        properties.setProperty(LOCK_KEY, Boolean.toString(referenceLocked));
        try (Writer writer = Files.newBufferedWriter(dataDir.resolve(STATE_FILE),
                StandardCharsets.UTF_8)) {
            properties.store(writer, "CppWorkbench state");
        }

        Set<Path> keepInputs = new HashSet<>();
        Set<Path> keepExpected = new HashSet<>();
        for (int i = 0; i < samples.size(); i++) {
            Path input = sampleFile(i + 1);
            Path expected = expectedFile(i + 1);
            keepInputs.add(input);
            keepExpected.add(expected);
            writeText(input, samples.get(i) == null ? "" : samples.get(i));
            String expectedText = expectedOutputs != null && i < expectedOutputs.size()
                    ? expectedOutputs.get(i) : "";
            writeText(expected, expectedText == null ? "" : expectedText);
        }

        deleteStale(keepInputs, "*.in");
        deleteStale(keepExpected, "*.out");
    }

    /**
     * 先写同目录的临时文件再原子替换，避免自动保存写到一半时把原文件截断成空文件。
     * 临时文件留在同一分区，ATOMIC_MOVE 才可用；极少数文件系统不支持时退回普通替换。
     */
    private static void writeText(Path file, String text) throws IOException {
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(temp, text, StandardCharsets.UTF_8);
        try {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void deleteStale(Set<Path> keep, String glob) throws IOException {
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(samplesDir, glob)) {
            for (Path file : stream) {
                if (!keep.contains(file.toAbsolutePath().normalize())) {
                    Files.deleteIfExists(file);
                }
            }
        }
    }

    private static String readText(Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            return "";
        }
        String text = Files.readString(file, StandardCharsets.UTF_8);
        if (!text.isEmpty() && text.charAt(0) == 0xFEFF) {
            text = text.substring(1);
        }
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    Path sampleFile(int oneBasedIndex) {
        return samplesDir.resolve(String.format("%03d.in", oneBasedIndex));
    }

    Path expectedFile(int oneBasedIndex) {
        return samplesDir.resolve(String.format("%03d.out", oneBasedIndex));
    }

    private static Path expectedFileFor(Path input) {
        String name = input.getFileName().toString();
        if (name.toLowerCase(java.util.Locale.ROOT).endsWith(".in")) {
            name = name.substring(0, name.length() - 3) + ".out";
        }
        return input.resolveSibling(name);
    }

    Path dataDir() {
        return dataDir;
    }

    Path samplesDir() {
        return samplesDir;
    }

    Path templatesDir() {
        return templatesDir;
    }

    Path buildDir() {
        return buildDir;
    }

    /** 语法检查使用独立目录，避免和普通运行、调试构建互相覆盖。 */
    Path checkBuildDir() {
        return buildDir.resolve("check");
    }

    /** 调试使用单独的构建目录，避免和普通运行的 -O2 产物互相覆盖。 */
    Path debugBuildDir() {
        return buildDir.resolve("debug");
    }
}
