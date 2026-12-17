import com.dudu.reader.data.DataLoader;
import com.dudu.reader.data.PinyinData;
import com.dudu.reader.tts.SpeechAnnotator;
import com.dudu.reader.tts.TextSplitter;

import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * 把一段文本按朗读管线切成句子并输出音素序列，供宿主侧用真实模型合成验证。
 * 输出格式：每行一句，句内音素用空格分隔。
 */
public class TtsTokens {

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.out.println("用法: TtsTokens <assets/pinyin 目录> <文本文件>");
            return;
        }
        Path dir = Paths.get(args[0]);
        String text = new String(Files.readAllBytes(Paths.get(args[1])), StandardCharsets.UTF_8);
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
        List<TextSplitter.Sentence> sentences = TextSplitter.splitWithOffset(text);
        PrintWriter out = new PrintWriter(new OutputStreamWriter(System.out, StandardCharsets.UTF_8));
        out.println("#SENTENCES " + sentences.size());
        for (TextSplitter.Sentence sentence : sentences) {
            String[] tokens = annotator.toTokens(sentence.mText, null);
            out.println("#TEXT " + sentence.mText);
            out.println(String.join(" ", tokens));
        }
        out.flush();
    }
}
