import com.dudu.reader.service.BookParser;
import com.dudu.reader.service.Chapter;
import com.dudu.reader.service.TextParser;

import java.io.File;
import java.util.List;

/** 纯 JDK 校验：EPUB / DOCX 解析出的正文与目录 */
public class ParseCheck {
    private static int sPass;
    private static int sFail;

    private static void ok(String name, boolean cond) {
        ok(name, cond, "");
    }

    private static void ok(String name, boolean cond, String detail) {
        if (cond) {
            sPass++;
            System.out.println("PASS  " + name);
        } else {
            sFail++;
            System.out.println("FAIL  " + name + "  " + detail);
        }
    }

    public static void main(String[] args) {
        String dir = args.length > 0 ? args[0] : "build/samples";

        checkEpub2(new File(dir, "sample.epub"));
        checkEpub3(new File(dir, "sample3.epub"));
        checkDocx(new File(dir, "sample.docx"));

        System.out.println("===== 多格式解析 通过 " + sPass + " / 失败 " + sFail + " =====");
        if (sFail > 0) {
            System.exit(1);
        }
    }

    private static void checkEpub2(File file) {
        ok("EPUB2 样本存在", file.isFile(), file.getPath());
        BookParser.Parsed parsed = BookParser.parse(file, "sample.epub");
        ok("EPUB2 书名取自 dc:title", "雾起时分".equals(parsed.mTitle), parsed.mTitle);
        ok("EPUB2 正文非空", !parsed.isEmpty(), String.valueOf(parsed.mText.length()));
        ok("EPUB2 head 里的 title 不进正文",
                !parsed.mText.contains("<title>") && !parsed.mText.contains("<?xml"),
                parsed.mText.substring(0, Math.min(40, parsed.mText.length())));
        ok("EPUB2 目录 3 条", parsed.mHeadings.size() == 3, String.valueOf(parsed.mHeadings.size()));
        if (parsed.mHeadings.size() == 3) {
            ok("EPUB2 目录标题正确",
                    "第一章 雾起".equals(parsed.mHeadings.get(0).mTitle)
                            && "第二章 云涌".equals(parsed.mHeadings.get(1).mTitle)
                            && "第三章 雨落".equals(parsed.mHeadings.get(2).mTitle),
                    parsed.mHeadings.get(0).mTitle);
            ok("EPUB2 目录偏移递增",
                    parsed.mHeadings.get(0).mCharOffset < parsed.mHeadings.get(1).mCharOffset
                            && parsed.mHeadings.get(1).mCharOffset < parsed.mHeadings.get(2).mCharOffset,
                    parsed.mHeadings.get(0).mCharOffset + "/" + parsed.mHeadings.get(1).mCharOffset);
        }
        ok("EPUB2 裁掉封面页",
                !parsed.mText.startsWith("封面") && parsed.mText.contains("清晨的雾"),
                parsed.mText.substring(0, Math.min(20, parsed.mText.length())));
        // 数字实体 &#x4e2d; &#38388; &#160; 要解成「中间\u00a0」（v1.8.6 在 Leaf3 上就崩在这条路径）
        ok("EPUB2 十六进制 / 十进制数字实体解码",
                parsed.mText.contains("中间\u00a0歇一会儿")
                        && !parsed.mText.contains("&#x") && !parsed.mText.contains("&#"),
                parsed.mText.substring(Math.max(0, parsed.mText.indexOf("雨点落在")),
                        Math.min(parsed.mText.length(), parsed.mText.indexOf("雨点落在") + 40)));

        List<Chapter> chapters = TextParser.fromHeadings(parsed.mText, parsed.mHeadings);
        ok("EPUB2 章节数 3", chapters.size() == 3, String.valueOf(chapters.size()));
        if (chapters.size() == 3) {
            ok("EPUB2 首章从 0 开始", chapters.get(0).mCharStart == 0,
                    String.valueOf(chapters.get(0).mCharStart));
            ok("EPUB2 章节连续覆盖全文",
                    chapters.get(0).mCharEnd == chapters.get(1).mCharStart
                            && chapters.get(2).mCharEnd == parsed.mText.length(),
                    chapters.get(2).mCharEnd + " vs " + parsed.mText.length());
            String firstText = parsed.mText.substring(chapters.get(0).mCharStart,
                    chapters.get(0).mCharEnd);
            ok("EPUB2 首章含本章正文", firstText.contains("清晨的雾"), firstText);
            String secondText = parsed.mText.substring(chapters.get(1).mCharStart,
                    chapters.get(1).mCharEnd);
            ok("EPUB2 次章不含首章正文", !secondText.contains("清晨的雾") && secondText.contains("云从山后"));
        }
    }

    private static void checkEpub3(File file) {
        ok("EPUB3 样本存在", file.isFile(), file.getPath());
        BookParser.Parsed parsed = BookParser.parse(file, "sample3.epub");
        ok("EPUB3 书名正确", "竹梢听雨".equals(parsed.mTitle), parsed.mTitle);
        ok("EPUB3 走 nav.xhtml 目录", parsed.mHeadings.size() == 2,
                String.valueOf(parsed.mHeadings.size()));
        if (parsed.mHeadings.size() == 2) {
            ok("EPUB3 目录标题正确",
                    "第1章 竹梢".equals(parsed.mHeadings.get(0).mTitle)
                            && "第2章 听雨".equals(parsed.mHeadings.get(1).mTitle),
                    parsed.mHeadings.get(0).mTitle);
        }
        ok("EPUB3 正文含生僻字", parsed.mText.contains("翀"), parsed.mText);
    }

    private static void checkDocx(File file) {
        ok("DOCX 样本存在", file.isFile(), file.getPath());
        BookParser.Parsed parsed = BookParser.parse(file, "sample.docx");
        ok("DOCX 正文非空", !parsed.isEmpty(), String.valueOf(parsed.mText.length()));
        ok("DOCX 段落按行分隔",
                parsed.mText.contains("第一章 风起\n") && parsed.mText.contains("云层压得很低。"),
                parsed.mText.replace("\n", "\\n"));
        ok("DOCX 无 XML 残留", !parsed.mText.contains("<w:"), parsed.mText);
        ok("DOCX 无内嵌目录时退回行首识别",
                TextParser.parse(parsed.mText).size() >= 2,
                String.valueOf(TextParser.parse(parsed.mText).size()));
    }
}
