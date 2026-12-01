import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 最小 GDB/MI2 行协议解析器。无外部依赖，只解析 CppWorkbench 调试器需要的结构。
 * 解析失败不会抛异常，而是返回 UNKNOWN，由调用方记录原始行。
 */
final class MiParser {
    private MiParser() {
    }

    enum Kind {
        RESULT, EXEC, STATUS, NOTIFY, CONSOLE, TARGET, LOG, PROMPT, UNKNOWN
    }

    static final class Record {
        final Kind kind;
        final long token;
        final String recordClass;
        final Map<String, Object> fields;
        final String text;
        final String raw;

        Record(Kind kind, long token, String recordClass,
               Map<String, Object> fields, String text, String raw) {
            this.kind = kind;
            this.token = token;
            this.recordClass = recordClass == null ? "" : recordClass;
            this.fields = fields == null ? Collections.emptyMap() : fields;
            this.text = text;
            this.raw = raw;
        }

        String field(String key) {
            Object value = fields.get(key);
            return value instanceof String s ? s : null;
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> tuple(String key) {
            Object value = fields.get(key);
            return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Collections.emptyMap();
        }

        @SuppressWarnings("unchecked")
        List<Object> list(String key) {
            Object value = fields.get(key);
            return value instanceof List<?> list ? (List<Object>) list : Collections.emptyList();
        }
    }

    static Record parse(String raw) {
        if (raw == null) {
            return new Record(Kind.UNKNOWN, -1, "", null, null, "");
        }
        String line = raw.stripTrailing();
        if (line.isBlank()) {
            return new Record(Kind.UNKNOWN, -1, "", null, null, raw);
        }
        if (line.startsWith("(gdb)")) {
            return new Record(Kind.PROMPT, -1, "", null, null, raw);
        }

        int index = 0;
        while (index < line.length() && Character.isDigit(line.charAt(index))) {
            index++;
        }
        long token = -1;
        if (index > 0) {
            try {
                token = Long.parseLong(line.substring(0, index));
            } catch (NumberFormatException ignored) {
                token = -1;
            }
        }
        if (index >= line.length()) {
            return new Record(Kind.UNKNOWN, token, "", null, null, raw);
        }

        char marker = line.charAt(index);
        Kind kind;
        switch (marker) {
            case '^' -> kind = Kind.RESULT;
            case '*' -> kind = Kind.EXEC;
            case '+' -> kind = Kind.STATUS;
            case '=' -> kind = Kind.NOTIFY;
            case '~' -> kind = Kind.CONSOLE;
            case '@' -> kind = Kind.TARGET;
            case '&' -> kind = Kind.LOG;
            default -> {
                return new Record(Kind.UNKNOWN, token, "", null, null, raw);
            }
        }

        String rest = line.substring(index + 1);
        if (kind == Kind.CONSOLE || kind == Kind.TARGET || kind == Kind.LOG) {
            return new Record(kind, token, "", null, parseCString(rest.trim()), raw);
        }

        String recordClass;
        String fieldText = "";
        int comma = findTopLevelComma(rest, 0);
        if (comma < 0) {
            recordClass = rest.trim();
        } else {
            recordClass = rest.substring(0, comma).trim();
            fieldText = rest.substring(comma + 1);
        }
        Map<String, Object> fields;
        try {
            fields = fieldText.isEmpty() ? Collections.emptyMap() : parseFields(fieldText);
        } catch (RuntimeException e) {
            return new Record(Kind.UNKNOWN, token, recordClass, null, null, raw);
        }
        return new Record(kind, token, recordClass, fields, null, raw);
    }

    /** 解析形如 name="x",frame={...},variables=[{...}] 的字段列表。 */
    static Map<String, Object> parseFields(String body) {
        Map<String, Object> fields = new LinkedHashMap<>();
        for (String part : splitTopLevel(body)) {
            String piece = part.trim();
            if (piece.isEmpty()) {
                continue;
            }
            int equals = findTopLevelEquals(piece);
            if (equals < 0) {
                fields.put(piece, "");
                continue;
            }
            String key = piece.substring(0, equals).trim();
            String valueText = piece.substring(equals + 1).trim();
            fields.put(key, parseValue(valueText));
        }
        return fields;
    }

    private static Object parseValue(String valueText) {
        if (valueText.isEmpty()) {
            return "";
        }
        char first = valueText.charAt(0);
        if (first == '"') {
            return parseCString(valueText);
        }
        if (first == '{') {
            String inner = valueText.length() >= 2
                    ? valueText.substring(1, valueText.length() - 1) : "";
            return parseFields(inner);
        }
        if (first == '[') {
            String inner = valueText.length() >= 2
                    ? valueText.substring(1, valueText.length() - 1) : "";
            List<Object> values = new ArrayList<>();
            for (String part : splitTopLevel(inner)) {
                String item = part.trim();
                if (!item.isEmpty()) {
                    values.add(parseValue(item));
                }
            }
            return values;
        }
        return valueText;
    }

    private static List<String> splitTopLevel(String body) {
        List<String> parts = new ArrayList<>();
        int start = 0;
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '{' || c == '[') {
                depth++;
            } else if (c == '}' || c == ']') {
                if (depth > 0) {
                    depth--;
                }
            } else if (c == ',' && depth == 0) {
                parts.add(body.substring(start, i));
                start = i + 1;
            }
        }
        parts.add(body.substring(start));
        return parts;
    }

    private static int findTopLevelComma(String body, int start) {
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = start; i < body.length(); i++) {
            char c = body.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '{' || c == '[') {
                depth++;
            } else if (c == '}' || c == ']') {
                if (depth > 0) {
                    depth--;
                }
            } else if (c == ',' && depth == 0) {
                return i;
            }
        }
        return -1;
    }

    private static int findTopLevelEquals(String value) {
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '{' || c == '[') {
                depth++;
            } else if (c == '}' || c == ']') {
                if (depth > 0) {
                    depth--;
                }
            } else if (c == '=' && depth == 0) {
                return i;
            }
        }
        return -1;
    }

    /** 解析 MI 的 C 字符串（带引号，或裸字符串用于 stream 内容）。 */
    static String parseCString(String text) {
        if (text == null) {
            return "";
        }
        String value = text.trim();
        if (value.length() >= 2 && value.charAt(0) == '"'
                && value.charAt(value.length() - 1) == '"') {
            value = value.substring(1, value.length() - 1);
        }
        StringBuilder out = new StringBuilder(value.length());
        boolean escaped = false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (!escaped) {
                if (c == '\\') {
                    escaped = true;
                } else {
                    out.append(c);
                }
                continue;
            }
            escaped = false;
            switch (c) {
                case 'n' -> out.append('\n');
                case 'r' -> out.append('\r');
                case 't' -> out.append('\t');
                case 'b' -> out.append('\b');
                case 'f' -> out.append('\f');
                case 'v' -> out.append((char) 0x0B);
                case 'a' -> out.append((char) 0x07);
                case '\\' -> out.append('\\');
                case '"' -> out.append('"');
                default -> {
                    if (c >= '0' && c <= '7') {
                        int valueCode = c - '0';
                        int digits = 1;
                        while (digits < 3 && i + 1 < value.length()
                                && value.charAt(i + 1) >= '0'
                                && value.charAt(i + 1) <= '7') {
                            valueCode = valueCode * 8 + (value.charAt(++i) - '0');
                            digits++;
                        }
                        out.append((char) valueCode);
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }
}
