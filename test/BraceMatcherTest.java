import java.util.List;

/** 开发期用：验证大括号配对和字符串/注释排除。 */
public final class BraceMatcherTest {
    private BraceMatcherTest() {
    }

    public static void main(String[] args) {
        String code = """
                int main() {
                    if (x) {
                        const char* s = "}";
                        // }
                        char c = '{';
                        x++;
                    }
                    return 0;
                }
                """;
        List<BraceMatcher.Pair> pairs = BraceMatcher.pairs(code);
        check(pairs.size() == 2, "expected 2 pairs, got " + pairs.size());

        int outerOpen = code.indexOf('{');
        int outerClose = code.lastIndexOf('}');
        int innerOpen = code.indexOf('{', outerOpen + 1);
        int innerClose = code.lastIndexOf('}', outerClose - 1);

        BraceMatcher.Pair outer = pairAt(pairs, outerOpen);
        check(outer.closeOffset() == outerClose, "outer close");
        check(outer.depth() == 0, "outer depth");

        BraceMatcher.Pair inner = pairAt(pairs, innerOpen);
        check(inner.closeOffset() == innerClose, "inner close");
        check(inner.depth() == 1, "inner depth");

        List<BraceMatcher.Pair> unmatched = BraceMatcher.pairs("{" + "}".repeat(0));
        check(unmatched.isEmpty(), "unmatched opening brace should not pair");

        check(BraceMatcher.pairs("").isEmpty(), "empty text");
        System.out.println("BraceMatcherTest: ALL PASSED");
    }

    private static BraceMatcher.Pair pairAt(List<BraceMatcher.Pair> pairs, int open) {
        return pairs.stream()
                .filter(pair -> pair.openOffset() == open)
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing pair at " + open));
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("FAILED: " + message);
        }
    }
}
