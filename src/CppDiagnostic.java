/**
 * 一条编译器诊断在当前编辑器文本中对应的范围。
 * startOffset/endOffset 是 0-based 半开区间；line/column 是 1-based，供 tooltip 和测试使用。
 */
record CppDiagnostic(int startOffset, int endOffset, int line, int column, String message) {
}
