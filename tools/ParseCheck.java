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
        checkFb2(new File(dir, "sample.fb2"));
        checkHtml(new File(dir, "sample.html"));
        checkRtf(new File(dir, "sample.rtf"));
        checkOdt(new File(dir, "sample.odt"));
        checkMarkdown(new File(dir, "sample.md"));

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

    private static void checkFb2(File file) {
        ok("FB2 样本存在", file.isFile(), file.getPath());
        BookParser.Parsed parsed = BookParser.parse(file, "sample.fb2");
        ok("FB2 书名取 book-title", "雾港手记".equals(parsed.mTitle), parsed.mTitle);
        ok("FB2 正文非空", !parsed.isEmpty(), String.valueOf(parsed.mText.length()));
        ok("FB2 段落分行", parsed.mText.contains("港口在雾里只剩轮廓。")
                && parsed.mText.contains("潮水退去，滩上留下贝壳。"), parsed.mText);
        ok("FB2 去标签与实体", !parsed.mText.contains("<") && !parsed.mText.contains("&"),
                parsed.mText);
        ok("FB2 丢掉 base64 图片", !parsed.mText.contains("AAAAQkJCQ0ND"), parsed.mText);
        ok("FB2 章节标题 2 条", parsed.mHeadings.size() == 2,
                String.valueOf(parsed.mHeadings.size()));
        if (parsed.mHeadings.size() == 2) {
            ok("FB2 章节标题正确",
                    "第一章 起雾".equals(parsed.mHeadings.get(0).mTitle)
                            && "第二章 退潮".equals(parsed.mHeadings.get(1).mTitle),
                    parsed.mHeadings.get(0).mTitle);
            ok("FB2 章节偏移递增",
                    parsed.mHeadings.get(0).mCharOffset < parsed.mHeadings.get(1).mCharOffset,
                    parsed.mHeadings.get(0).mCharOffset + "/" + parsed.mHeadings.get(1).mCharOffset);
        }
        ok("FB2 解析不抛异常", true);
    }

    private static void checkHtml(File file) {
        ok("HTML 样本存在", file.isFile(), file.getPath());
        BookParser.Parsed parsed = BookParser.parse(file, "sample.html");
        ok("HTML 书名取 title", "灯下漫笔".equals(parsed.mTitle), parsed.mTitle);
        ok("HTML 正文非空", !parsed.isEmpty(), String.valueOf(parsed.mText.length()));
        ok("HTML head / script / style 不进正文",
                !parsed.mText.contains("<title>") && !parsed.mText.contains("不该出现")
                        && !parsed.mText.contains("color:red"), parsed.mText);
        ok("HTML 去标签并解实体",
                parsed.mText.contains("窗外下着细雨，灯影在纸上摇晃。")
                        && parsed.mText.contains("他说：\"夜还长。\"")
                        && parsed.mText.contains("中间歇一会儿"),
                parsed.mText);
        ok("HTML br 变换行", parsed.mText.contains("摇晃。\n远处传来更声。"), parsed.mText);
        ok("HTML 章节标题 2 条", parsed.mHeadings.size() == 2,
                String.valueOf(parsed.mHeadings.size()));
        if (parsed.mHeadings.size() == 2) {
            ok("HTML 章节标题正确",
                    "第一章 灯下".equals(parsed.mHeadings.get(0).mTitle)
                            && "第二章 夜读".equals(parsed.mHeadings.get(1).mTitle),
                    parsed.mHeadings.get(0).mTitle);
            ok("HTML 章节偏移指向标题所在位置",
                    parsed.mText.startsWith("第一章 灯下",
                            parsed.mHeadings.get(0).mCharOffset)
                            && parsed.mText.startsWith("第二章 夜读",
                            parsed.mHeadings.get(1).mCharOffset),
                    parsed.mHeadings.get(0).mCharOffset + "/" + parsed.mHeadings.get(1).mCharOffset);
        }
    }

    private static void checkRtf(File file) {
        ok("RTF 样本存在", file.isFile(), file.getPath());
        BookParser.Parsed parsed = BookParser.parse(file, "sample.rtf");
        ok("RTF 书名取 title 组", "灯下漫笔".equals(parsed.mTitle), parsed.mTitle);
        ok("RTF 正文非空", !parsed.isEmpty(), String.valueOf(parsed.mText.length()));
        ok("RTF Unicode 转义还原成中文",
                parsed.mText.contains("窗外下着细雨，灯影在纸上摇晃。")
                        && parsed.mText.contains("书页翻动，像风穿过竹林。"), parsed.mText);
        ok("RTF 按 ansicpg 解单字节（GBK）", parsed.mText.contains("他说：中文 也能解。"),
                parsed.mText);
        ok("RTF 无控制字残留", !parsed.mText.contains("\\") && !parsed.mText.contains("fonttbl")
                && !parsed.mText.contains("pict") && !parsed.mText.contains("89504e47"),
                parsed.mText);
        ok("RTF 段落分开", parsed.mText.contains("第一章 灯下\n")
                && parsed.mText.contains("第二章 夜读\n"), parsed.mText.replace("\n", "\\n"));
        ok("RTF 无内嵌目录时退回行首识别",
                TextParser.parse(parsed.mText).size() >= 2,
                String.valueOf(TextParser.parse(parsed.mText).size()));
    }

    private static void checkOdt(File file) {
        ok("ODT 样本存在", file.isFile(), file.getPath());
        BookParser.Parsed parsed = BookParser.parse(file, "sample.odt");
        ok("ODT 书名取 dc:title", "山行记".equals(parsed.mTitle), parsed.mTitle);
        ok("ODT 正文非空", !parsed.isEmpty(), String.valueOf(parsed.mText.length()));
        ok("ODT 段落分行", parsed.mText.contains("清晨的露水打湿了鞋面。")
                && parsed.mText.contains("溪水很清。"), parsed.mText);
        ok("ODT span / s / line-break 处理",
                parsed.mText.contains("他停下脚步 看了看天色\n继续走。"), parsed.mText);
        ok("ODT 脚注不进正文", !parsed.mText.contains("这是脚注"), parsed.mText);
        ok("ODT 无 XML 残留", !parsed.mText.contains("<text:") && !parsed.mText.contains("office:"),
                parsed.mText);
        ok("ODT 章节标题 2 条", parsed.mHeadings.size() == 2,
                String.valueOf(parsed.mHeadings.size()));
        if (parsed.mHeadings.size() == 2) {
            ok("ODT 章节标题正确",
                    "第一章 山行".equals(parsed.mHeadings.get(0).mTitle)
                            && "第二节 溪边".equals(parsed.mHeadings.get(1).mTitle),
                    parsed.mHeadings.get(0).mTitle);
            ok("ODT 章节偏移指向标题所在位置",
                    parsed.mText.startsWith("第一章 山行", parsed.mHeadings.get(0).mCharOffset)
                            && parsed.mText.startsWith("第二节 溪边",
                            parsed.mHeadings.get(1).mCharOffset),
                    parsed.mHeadings.get(0).mCharOffset + "/" + parsed.mHeadings.get(1).mCharOffset);
        }
    }

    private static void checkMarkdown(File file) {
        ok("Markdown 样本存在", file.isFile(), file.getPath());
        BookParser.Parsed parsed = BookParser.parse(file, "sample.md");
        ok("Markdown 书名取首个一级标题", "星夜札记".equals(parsed.mTitle), parsed.mTitle);
        ok("Markdown 正文非空", !parsed.isEmpty(), String.valueOf(parsed.mText.length()));
        ok("Markdown 去标题井号", parsed.mText.contains("第一节 观星\n")
                && !parsed.mText.contains("#"), parsed.mText);
        ok("Markdown 去强调与反引号",
                parsed.mText.contains("风很凉，星星很亮。") && parsed.mText.contains("code 样式"),
                parsed.mText);
        ok("Markdown 去列表 / 引用 / 分隔线标记",
                parsed.mText.contains("第一颗星") && parsed.mText.contains("引用一句：天上有星。")
                        && !parsed.mText.contains("---"), parsed.mText);
        ok("Markdown 链接留文字、图片留 alt",
                parsed.mText.contains("官网 和 插图 都只是文字。")
                        && !parsed.mText.contains("https://example.com"), parsed.mText);
        ok("Markdown 代码块内容保留", parsed.mText.contains("let x = 1;"), parsed.mText);
        ok("Markdown 章节标题 3 条", parsed.mHeadings.size() == 3,
                String.valueOf(parsed.mHeadings.size()));
        if (parsed.mHeadings.size() == 3) {
            ok("Markdown 章节标题正确",
                    "星夜札记".equals(parsed.mHeadings.get(0).mTitle)
                            && "第一节 观星".equals(parsed.mHeadings.get(1).mTitle)
                            && "小标题".equals(parsed.mHeadings.get(2).mTitle),
                    parsed.mHeadings.get(0).mTitle);
            ok("Markdown 章节偏移递增",
                    parsed.mHeadings.get(0).mCharOffset < parsed.mHeadings.get(1).mCharOffset
                            && parsed.mHeadings.get(1).mCharOffset
                            < parsed.mHeadings.get(2).mCharOffset,
                    parsed.mHeadings.get(0).mCharOffset + "/"
                            + parsed.mHeadings.get(1).mCharOffset);
        }
    }
}
