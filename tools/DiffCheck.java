import com.dudu.reader.data.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** 纯 JDK 差分校验：Java 注音结果 vs JS 导出的 TSV 期望 */
public class DiffCheck {
    static String unquote(String s) {
        if (s.length() < 2 || s.charAt(0) != '"') return s;
        // 只处理本测试用到的简单 JSON 字符串转义
        StringBuilder b = new StringBuilder();
        for (int i = 1; i < s.length() - 1; i++) {
            char c = s.charAt(i);
            if (c == '\\') {
                char n = s.charAt(++i);
                switch (n) {
                    case 'n': b.append('\n'); break;
                    case 't': b.append('\t'); break;
                    case 'r': b.append('\r'); break;
                    case '"': b.append('"'); break;
                    case '\\': b.append('\\'); break;
                    default: b.append(n);
                }
            } else b.append(c);
        }
        return b.toString();
    }

    public static void main(String[] args) throws Exception {
        String assets = args.length > 0 ? args[0] : "app/src/main/assets";
        String tsv = args.length > 1 ? args[1] : "build/js-expect.tsv";
        PinyinData data = new PinyinData(new DataLoader.Local(assets));
        PinyinEngine engine = new PinyinEngine(data);

        List<String> lines = Files.readAllLines(Paths.get(tsv), StandardCharsets.UTF_8);
        int pass = 0, fail = 0;
        for (String line : lines) {
            if (line.isEmpty()) continue;
            // 用制表符切，但字符串里的 \t 被 JSON 转义成 \\t，不会真切开
            String[] cols = line.split("\t", 4);
            String text = unquote(cols[0]);
            int level = Integer.parseInt(cols[1]);
            boolean once = cols[2].equals("1");
            String expect = cols[3];

            PinyinEngine.Options o = new PinyinEngine.Options();
            o.mLevel = level; o.mIsOnce = once;
            StringBuilder actual = new StringBuilder();
            List<PinyinEngine.Segment> segs = engine.annotate(text, o);
            for (int i = 0; i < segs.size(); i++) {
                PinyinEngine.Segment s = segs.get(i);
                if (i > 0) actual.append('|');
                actual.append('"').append(s.mText.replace("\\", "\\\\").replace("\"", "\\\""))
                      .append("\"=\"").append(s.mPinyin.replace("\\", "\\\\").replace("\"", "\\\""))
                      .append("\"=").append(s.mPos).append('=').append(s.mIsRuby ? 1 : 0);
            }
            if (actual.toString().equals(expect)) {
                pass++;
            } else {
                fail++;
                System.out.println("FAIL text=" + text + " level=" + level + " once=" + once);
                System.out.println("  expect: " + expect);
                System.out.println("  actual: " + actual);
                if (fail > 8) break;
            }
        }
        System.out.println("===== 注音差分 通过 " + pass + " / 失败 " + fail + " =====");
        if (fail > 0) System.exit(1);
    }
}
