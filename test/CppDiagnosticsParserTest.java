import java.util.List;

/** 开发期用：验证 g++ 诊断行到编辑器范围的映射。 */
public final class CppDiagnosticsParserTest {
    private CppDiagnosticsParserTest() {
    }

    public static void main(String[] args) {
        String source = """
                #include <iostream>
                int main() {
                    int x = ;
                    std::cout << "hi" << std::endl;
                }
                """;
        int semi = source.indexOf(';');
        String output = """
                main.cpp: In function 'int main()':
                main.cpp:3:13: error: expected primary-expression before ';' token
                    3 |     int x = ;
                      |             ^
                C:\\work\\main.cpp:4:5: warning: unused variable 'x'
                C:\\msys64\\ucrt64\\include\\bits\\stl_algobase.h:10:2: error: bad header
                main.cpp:4:10: error: duplicate message
                main.cpp:4:10: error: duplicate message
                """;

        List<CppDiagnostic> diagnostics = CppDiagnosticsParser.parse(output, source);
        check(diagnostics.size() == 2, "expected 2 errors, got " + diagnostics.size());
        CppDiagnostic first = diagnostics.get(0);
        check(first.line() == 3 && first.column() == 13, "line/column of first error");
        check(first.startOffset() == semi && first.endOffset() == semi + 1,
                "semicolon span");
        check(first.message().contains("expected primary-expression"), "message");

        CppDiagnostic second = diagnostics.get(1);
        check(second.line() == 4, "second error line");
        check(second.startOffset() == source.indexOf("std::cout") + 5, "second error offset");
        check(second.endOffset() - second.startOffset() == 4,
                "token underlining should cover cout: " + second);

        CppDiagnostic windowsPath = CppDiagnosticsParser.parse(
                "C:\\Users\\me\\main.cpp:2:2: error: expected ';'", source).stream()
                .findFirst().orElseThrow();
        check(windowsPath.line() == 2 && windowsPath.column() == 2,
                "windows absolute path should be recognized");

        List<CppDiagnostic> noColumn = CppDiagnosticsParser.parse(
                "main.cpp:4: error: missing something", source);
        check(noColumn.size() == 1 && noColumn.get(0).line() == 4,
                "diagnostic without column should still load");
        check(noColumn.get(0).startOffset() == source.indexOf("std::cout"),
                "column defaults to first non-space token");

        CppDiagnostic eof = CppDiagnosticsParser.parse(
                "main.cpp:5:999: error: expected '}' at end of input", source).get(0);
        check(eof.startOffset() < source.length() && eof.endOffset() > eof.startOffset(),
                "out-of-range column should clamp into the line");

        check(CppDiagnosticsParser.parse("", source).isEmpty(), "empty output");
        check(CppDiagnosticsParser.parse("main.cpp:1:1: note: help", source).isEmpty(),
                "notes should be ignored");
        check(CppDiagnosticsParser.parse(
                "C:\\msys64\\ucrt64\\include\\bits\\stl_algobase.h:1:1: error: bad", source)
                .isEmpty(), "header errors should be ignored");

        System.out.println("CppDiagnosticsParserTest: ALL PASSED");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("FAILED: " + message);
        }
    }
}
