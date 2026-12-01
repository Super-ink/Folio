import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 参考代码模板的持久化。每个模板是 data/templates 下的一个 UTF-8 .txt 文件，
 * 文件名就是菜单里显示的名字。
 *
 * 这一层只负责文件和名字校验，不依赖 Swing；菜单和输入框由 TemplateMenu/Dialogs 负责。
 */
final class TemplateStore {
    private static final int MAX_NAME_LENGTH = 40;
    private static final Pattern ILLEGAL_CHARS = Pattern.compile("[\\\\/:*?\"<>|\\x00-\\x1F]");
    private static final Pattern RESERVED = Pattern.compile(
            "CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9]", Pattern.CASE_INSENSITIVE);

    record Template(String name, String content) {
    }

    private final Path dir;

    TemplateStore(Path dir) {
        this.dir = dir;
    }

    Path dir() {
        return dir;
    }

    List<Template> load() throws IOException {
        Files.createDirectories(dir);
        List<Template> templates = new ArrayList<>();
        List<Path> files = new ArrayList<>();
        try (var stream = Files.list(dir)) {
            stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString()
                            .toLowerCase(Locale.ROOT).endsWith(".txt"))
                    .forEach(files::add);
        }
        for (Path file : files) {
            String fileName = file.getFileName().toString();
            String name = fileName.substring(0, fileName.length() - 4);
            if (validateName(name) != null) {
                // 手工放进来的非法文件名不参与菜单，避免后续删除/覆盖时发生意外。
                continue;
            }
            String content = Files.readString(file, StandardCharsets.UTF_8);
            if (!content.isEmpty() && content.charAt(0) == 0xFEFF) {
                content = content.substring(1);
            }
            content = content.replace("\r\n", "\n").replace('\r', '\n');
            templates.add(new Template(name, content));
        }
        templates.sort(Comparator.comparing(Template::name, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(Template::name));
        return templates;
    }

    boolean exists(String rawName) {
        String name = normalizeName(rawName);
        return name != null && !name.isEmpty() && Files.isRegularFile(fileForUnchecked(name));
    }

    void save(String rawName, String content) throws IOException {
        String name = requireValidName(rawName);
        Files.createDirectories(dir);
        Files.writeString(fileForUnchecked(name),
                content == null ? "" : content, StandardCharsets.UTF_8);
    }

    void delete(String rawName) throws IOException {
        String name = requireValidName(rawName);
        Files.deleteIfExists(fileForUnchecked(name));
    }

    Path fileFor(String rawName) {
        return fileForUnchecked(requireValidName(rawName));
    }

    private Path fileForUnchecked(String name) {
        return dir.resolve(name + ".txt");
    }

    private String requireValidName(String rawName) {
        String name = normalizeName(rawName);
        String error = validateName(name);
        if (error != null) {
            throw new IllegalArgumentException(error);
        }
        return name;
    }

    static String normalizeName(String rawName) {
        if (rawName == null) {
            return "";
        }
        String name = rawName.trim();
        if (name.toLowerCase(Locale.ROOT).endsWith(".txt")) {
            name = name.substring(0, name.length() - 4).trim();
        }
        return name;
    }

    /** 返回中文错误信息；null 表示名字可用。 */
    static String validateName(String rawName) {
        String name = normalizeName(rawName);
        if (name.isEmpty()) {
            return "模板名称不能为空。";
        }
        if (name.length() > MAX_NAME_LENGTH) {
            return "模板名称不能超过 " + MAX_NAME_LENGTH + " 个字符。";
        }
        if (".".equals(name) || "..".equals(name)) {
            return "模板名称不能是 . 或 ..。";
        }
        if (name.endsWith(".")) {
            return "模板名称不能以英文句号结尾。";
        }
        if (ILLEGAL_CHARS.matcher(name).find()) {
            return "模板名称不能包含 \\ / : * ? \" < > | 或控制字符。";
        }
        if (RESERVED.matcher(name).matches()) {
            return "该名称是 Windows 保留文件名，请换一个名字。";
        }
        return null;
    }
}
