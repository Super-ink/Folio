/** 开发期用：验证 AC/WA 的空白规范化与匹配规则。 */
public final class OutputVerifierTest {
    private OutputVerifierTest() {
    }

    public static void main(String[] args) {
        check(!OutputVerifier.hasExpected(""), "blank expected is unset");
        check(!OutputVerifier.hasExpected("  \n\t"), "whitespace expected is unset");
        check(OutputVerifier.hasExpected("0\n"), "nonblank expected is set");

        check(OutputVerifier.accepted("8\n", "8\r\n", 0, false, false, false),
                "trailing newline / CRLF should match");
        check(OutputVerifier.accepted("a \nb\t\n", "a\nb\n\n", 0, false, false, false),
                "trailing spaces and blank lines should be ignored");
        check(!OutputVerifier.accepted(" 8\n", "8\n", 0, false, false, false),
                "leading spaces should be significant");
        check(!OutputVerifier.accepted("8\n", "9\n", 0, false, false, false),
                "different output should not match");
        check(!OutputVerifier.accepted("8\n", "8\n", 1, false, false, false),
                "nonzero exit should not be AC");
        check(!OutputVerifier.accepted("8\n", "8\n", 0, true, false, false),
                "timeout should not be AC");
        check(!OutputVerifier.accepted("8\n", "8\n", 0, false, true, false),
                "stopped should not be AC");
        check(!OutputVerifier.accepted("8\n", "8\n", 0, false, false, true),
                "truncated output should not be AC");
        check(!OutputVerifier.accepted("", "", 0, false, false, false),
                "unconfigured empty expected should not create AC");

        check("line1\nline2".equals(OutputVerifier.normalize("﻿line1  \r\nline2\r\n\r\n")),
                "normalize BOM, CRLF, trailing spaces and blank lines");
        System.out.println("OutputVerifierTest: ALL PASSED");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("FAILED: " + message);
        }
    }
}
