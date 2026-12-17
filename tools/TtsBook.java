import com.dudu.reader.data.DataLoader;
import com.dudu.reader.data.PinyinData;
import com.dudu.reader.service.BookParser;
import com.dudu.reader.service.Chapter;
import com.dudu.reader.service.ChapterBuilder;
import com.dudu.reader.tts.SpeechAnnotator;
import com.dudu.reader.tts.TextSplitter;

import java.io.File;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * 从真实书籍里取一章，走完整朗读管线导出音素，用于验证真实文本下的切句与定音。
 * 只导出前若干句，避免一次合成过长。
 */
public class TtsBook {

    /** 每章最多导出多少句 */
    private static final int MAX_SENTENCES = 12;
    /** 正文长度下限，跳过版权页、前言这类短章 */
    private static final int MIN_CHAPTER_CHARS = 800;

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.out.println("用法: TtsBook <assets/pinyin 目录> <书籍文件> <输出音素文件>");
            return;
        }
        Path dir = Paths.get(args[0]);
        File book = new File(args[1]);
        DataLoader loader = new DataLoader() {
            @Override
            public String read(String name) {
                try {
                    Path path = dir.resolve(name);
                    if (!Files.exists(path)) {
                        return null;
                    }
                    return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
                } catch (Exception e) {
                    return null;
                }
            }
        };
        SpeechAnnotator annotator = new SpeechAnnotator(new PinyinData(loader));
        BookParser.Parsed parsed = BookParser.parse(book, book.getName());
        List<Chapter> chapters = ChapterBuilder.build(parsed.mText, parsed.mHeadings);
        System.out.println("书名 " + parsed.mTitle + "，章节 " + chapters.size());

        Chapter target = null;
        for (Chapter chapter : chapters) {
            if (chapter.mCharEnd - chapter.mCharStart > MIN_CHAPTER_CHARS) {
                target = chapter;
                break;
            }
        }
        if (target == null) {
            System.out.println("没有找到足够长的章节");
            return;
        }
        String text = parsed.mText.substring(target.mCharStart, target.mCharEnd);
        System.out.println("章节 " + target.mTitle + "，" + text.length() + " 字");

        List<TextSplitter.Sentence> sentences = TextSplitter.splitWithOffset(text);
        System.out.println("切成 " + sentences.size() + " 句");

        PrintWriter out = new PrintWriter(new OutputStreamWriter(
                Files.newOutputStream(Paths.get(args[2])), StandardCharsets.UTF_8));
        int written = 0;
        int chars = 0;
        for (TextSplitter.Sentence sentence : sentences) {
            if (written >= MAX_SENTENCES) {
                break;
            }
            String[] tokens = annotator.toTokens(sentence.mText, null);
            if (tokens.length == 0) {
                continue;
            }
            out.println("#TEXT " + sentence.mText);
            out.println(String.join(" ", tokens));
            written++;
            chars += sentence.mText.length();
        }
        out.flush();
        out.close();
        System.out.println("已导出 " + written + " 句 / " + chars + " 字到 " + args[2]);
    }
}
