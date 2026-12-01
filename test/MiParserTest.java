import java.util.List;
import java.util.Map;

public final class MiParserTest {
    private MiParserTest() {
    }

    public static void main(String[] args) {
        MiParser.Record stopped = MiParser.parse(
                "*stopped,reason=\"breakpoint-hit\",bkptno=\"1\",frame={addr=\"0x401000\","
                        + "func=\"main\",file=\"main.cpp\",fullname=\"C:\\work\\main.cpp\","
                        + "line=\"9\",arch=\"i386:x86-64\"},thread-id=\"1\",stopped-threads=\"all\"");
        check(stopped.kind == MiParser.Kind.EXEC, "stopped kind");
        check("stopped".equals(stopped.recordClass), "stopped class");
        check("breakpoint-hit".equals(stopped.field("reason")), "reason");
        Map<String, Object> frame = stopped.tuple("frame");
        check("main.js".length() > 0, "noop");
        check("main".equals(frame.get("func")), "frame func");
        check("9".equals(frame.get("line")), "frame line");

        MiParser.Record vars = MiParser.parse(
                "7^done,variables=[{name=\"a\",value=\"3\"},{name=\"b\",value=\"5\"},"
                        + "{name=\"s\",value=\"\\\"hi\\\"\"}]");
        check(vars.kind == MiParser.Kind.RESULT, "vars kind");
        check(vars.token == 7, "token");
        check("done".equals(vars.recordClass), "done");
        List<Object> values = vars.list("variables");
        check(values.size() == 3, "variables size");
        @SuppressWarnings("unchecked")
        Map<String, Object> first = (Map<String, Object>) values.get(0);
        check("a".equals(first.get("name")), "var name");
        check("3".equals(first.get("value")), "var value");

        MiParser.Record stream = MiParser.parse("~\"Thread 1 hit Breakpoint 1, main () at main.cpp:9\n\"");
        check(stream.kind == MiParser.Kind.CONSOLE, "stream kind");
        check(stream.text.contains("main.cpp:9") && stream.text.endsWith("\n"), "stream decode");

        MiParser.Record error = MiParser.parse("12^error,msg=\"No symbol \\\"x\\\" in current context.\"");
        check(error.token == 12, "error token");
        check("No symbol \"x\" in current context.".equals(error.field("msg")), "error msg");

        MiParser.Record exited = MiParser.parse("=thread-group-exited,id=\"i1\",exit-code=\"0\"");
        check(exited.kind == MiParser.Kind.NOTIFY, "notify kind");
        check("0".equals(exited.field("exit-code")), "exit code");

        MiParser.Record prompt = MiParser.parse("(gdb) ");
        check(prompt.kind == MiParser.Kind.PROMPT, "prompt");

        System.out.println("MiParserTest: ALL PASSED");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("FAILED: " + message);
        }
    }
}
