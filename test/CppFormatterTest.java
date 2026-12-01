/** 开发期用：验证格式整理的缩进、空格和“不改写字符串/注释/预处理行”。 */
public final class CppFormatterTest {
    private CppFormatterTest() {
    }

    public static void main(String[] args) {
        int exit = 0;
        try {
            run();
            System.out.println("CppFormatterTest: ALL PASSED");
        } catch (Throwable error) {
            error.printStackTrace();
            exit = 1;
        } finally {
            System.exit(exit);
        }
    }

    private static void run() {
        String messy = """
                #include<bits/stdc++.h>
                using namespace std;
                int main(){
                int n;   cin>>n;
                for(int i=0;i<n;i++){
                cin>>a[i];
                }
                if(n>0){cout<<"a  =  b\\n";} // 行尾注释
                switch(n){
                case 1:
                cout<<'x';
                break;
                }
                return 0;
                }
                """;
        String formatted = CppFormatter.format(messy);

        check(formatted.contains("\nint main() {\n"), "main 的括号前应有空格");
        check(formatted.contains("    for (int i = 0; i<n; i++) {\n"),
                "for 应缩进且控制关键字后有空隙");
        check(formatted.contains("        cin>>a[i];\n"), "循环体缩进");
        check(formatted.contains("    if (n>0) { cout<<\"a  =  b\\n\"; } // 行尾注释\n"),
                "单行块、字符串内容和行尾注释");
        check(formatted.contains("    switch (n) {\n        case 1:\n            cout<<'x';\n"),
                "switch/case 缩进");
        check(formatted.contains("#include<bits/stdc++.h>\n"), "预处理行保持原样");

        check(formatted.equals(CppFormatter.format(formatted)), "整理应当幂等");
        check(messy.split("\n", -1).length == formatted.split("\n", -1).length,
                "整理不应改变行数");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("FAILED: " + message);
        }
    }
}
