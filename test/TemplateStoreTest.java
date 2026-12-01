import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/** 开发期用：验证参考模板的保存、读取、覆盖删除和名称校验。 */
public final class TemplateStoreTest {
    private TemplateStoreTest() {
    }

    public static void main(String[] args) throws Exception {
        Path dir = Paths.get("build", "template-store-test", "templates");
        deleteTree(Paths.get("build", "template-store-test"));
        TemplateStore store = new TemplateStore(dir);

        check(store.load().isEmpty(), "new store should be empty");
        check("并查集".equals(TemplateStore.normalizeName("  并查集.txt  ")),
                "normalize should trim and strip .txt");
        check("A".equals(TemplateStore.normalizeName("A.TXT")),
                "normalize should strip .TXT");
        check(TemplateStore.validateName("") != null, "empty name should be invalid");
        check(TemplateStore.validateName("a/b") != null, "slash should be invalid");
        check(TemplateStore.validateName("CON") != null, "reserved name should be invalid");
        check(TemplateStore.validateName("x".repeat(41)) != null,
                "overlong name should be invalid");
        check(TemplateStore.validateName("并查集") == null, "Chinese name should be valid");

        String unionFind = "#include <bits/stdc++.h>\n// 并查集\n";
        store.save("并查集", unionFind);
        check(store.exists("并查集"), "saved template should exist");
        List<TemplateStore.Template> templates = store.load();
        check(templates.size() == 1, "one template expected");
        check("并查集".equals(templates.get(0).name()), "template name");
        check(unionFind.equals(templates.get(0).content()), "template content");

        store.save("高精度", "// big integer\n");
        templates = store.load();
        check(templates.size() == 2, "two templates expected");
        check(templates.stream().anyMatch(t -> "高精度".equals(t.name())),
                "second template should load");

        // 手工写入带 BOM 和 CRLF 的模板，读取时应去掉 BOM 并统一换行。
        Files.writeString(dir.resolve("手动模板.txt"),
                "﻿line1\r\nline2\r\n", StandardCharsets.UTF_8);
        templates = store.load();
        TemplateStore.Template manual = templates.stream()
                .filter(t -> "手动模板".equals(t.name()))
                .findFirst().orElseThrow();
        check("line1\nline2\n".equals(manual.content()), "BOM and CRLF should be normalized");

        store.save("并查集", "updated\n");
        templates = store.load();
        check(templates.size() == 3, "overwrite should not create another template");
        check("updated\n".equals(templates.stream()
                        .filter(t -> "并查集".equals(t.name()))
                        .findFirst().orElseThrow().content()),
                "overwrite should replace content");

        store.delete("高精度");
        check(!store.exists("高精度"), "deleted template should not exist");
        check(store.load().size() == 2, "delete should remove only one template");

        try {
            store.save("bad/name", "x");
            throw new AssertionError("invalid save should throw");
        } catch (IllegalArgumentException expected) {
            // expected
        }

        System.out.println("TemplateStoreTest: ALL PASSED");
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
