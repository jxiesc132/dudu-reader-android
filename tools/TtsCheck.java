import com.dudu.reader.data.DataLoader;
import com.dudu.reader.data.PinyinData;
import com.dudu.reader.service.Chapter;
import com.dudu.reader.service.LayoutEngine;
import com.dudu.reader.tts.BuiltinVoices;
import com.dudu.reader.tts.PageTurnPlan;
import com.dudu.reader.tts.PinyinPhones;
import com.dudu.reader.tts.SpeechAnnotator;
import com.dudu.reader.tts.SpeechCursor;
import com.dudu.reader.tts.SpeechHighlight;
import com.dudu.reader.tts.SpeechNormalizer;
import com.dudu.reader.tts.SpeechPace;
import com.dudu.reader.tts.TextSplitter;
import com.dudu.reader.tts.VoiceGuide;
import com.dudu.reader.tts.VoiceTrim;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 朗读文本管线的纯 JDK 校验：切句、数字字母规范化、参考音裁剪、多音字定音、拼音到音素。
 * 期望值取自 sherpa-onnx ZipVoice 模型 lexicon.txt 的真实音素写法。
 */
public class TtsCheck {

    private static int pass = 0;
    private static int fail = 0;

    private static void ok(String name, boolean cond, String detail) {
        if (cond) {
            pass++;
        } else {
            fail++;
            System.out.println("FAIL " + name + (detail.isEmpty() ? "" : " | " + detail));
        }
    }

    private static void eq(String name, String expect, String actual) {
        ok(name, expect.equals(actual), "期望 [" + expect + "] 实际 [" + actual + "]");
    }

    public static void main(String[] args) throws Exception {
        checkPhones();
        checkSplit();
        checkPace();
        checkNormalize();
        checkTrim();
        checkPageTurnPlan();
        checkSpeechCursor();
        checkSpeechHighlight();
        if (args.length > 0) {
            checkAnnotate(args[0]);
        }
        System.out.println("===== 朗读管线 通过 " + pass + " / 失败 " + fail + " =====");
        if (fail > 0) {
            System.exit(1);
        }
    }

    /** 拼音到音素：全部期望值来自模型 lexicon.txt 原文 */
    private static void checkPhones() {
        eq("银", "y0 in2", PinyinPhones.of("yín"));
        eq("行", "h0 ang2", PinyinPhones.of("háng"));
        eq("长", "zh0 ang3", PinyinPhones.of("zhǎng"));
        eq("重", "zh0 ong4", PinyinPhones.of("zhòng"));
        eq("是", "sh0 i4", PinyinPhones.of("shì"));
        eq("四", "s0 i4", PinyinPhones.of("sì"));
        eq("知", "zh0 i1", PinyinPhones.of("zhī"));
        eq("句", "j0 u4", PinyinPhones.of("jù"));
        eq("去", "q0 u4", PinyinPhones.of("qù"));
        eq("需", "x0 u1", PinyinPhones.of("xū"));
        eq("略", "l0 ve4", PinyinPhones.of("lüè"));
        eq("学", "x0 ue2", PinyinPhones.of("xué"));
        eq("月", "y0 ue4", PinyinPhones.of("yuè"));
        eq("云", "y0 un2", PinyinPhones.of("yún"));
        eq("文", "w0 en2", PinyinPhones.of("wén"));
        eq("我", "w0 o3", PinyinPhones.of("wǒ"));
        eq("用", "y0 ong4", PinyinPhones.of("yòng"));
        eq("为", "w0 ei4", PinyinPhones.of("wèi"));
        eq("对", "d0 ui4", PinyinPhones.of("duì"));
        eq("论", "l0 un4", PinyinPhones.of("lùn"));
        eq("女", "n0 v3", PinyinPhones.of("nǚ"));
        eq("一", "y0 i1", PinyinPhones.of("yī"));
        // 零声母在 lexicon 里是「空格 + 韵母」，转换结果首段为空
        eq("儿", " er2", PinyinPhones.of("ér"));
        eq("哦", " o2", PinyinPhones.of("ó"));
        eq("嗯", "n0 n2", PinyinPhones.of("ń"));
        // 数字调号写法与带调符号等价
        eq("数字调号", "y0 in2", PinyinPhones.of("yin2"));
        eq("轻声", "d0 e5", PinyinPhones.of("de"));
    }

    /** 切句：句末标点断开、过短合并、超长按逗号切 */
    private static void checkSplit() {
        List<String> one = TextSplitter.split("他说完了。");
        ok("单句", one.size() == 1, one.toString());

        List<String> two = TextSplitter.split("第一句足够长了吧。第二句也足够长了吧。");
        ok("两句", two.size() == 2, two.toString());

        List<String> merged = TextSplitter.split("好。今天天气不错，我们出门走走吧。");
        ok("短句合并", merged.size() == 1, merged.toString());

        StringBuilder buf = new StringBuilder();
        for (int i = 0; i < 12; i++) {
            buf.append("这是一段用来测试超长句切分的文字，");
        }
        buf.append("结束。");
        List<String> longSplit = TextSplitter.split(buf.toString());
        boolean isAllShort = true;
        for (String s : longSplit) {
            if (s.length() > 80) {
                isAllShort = false;
            }
        }
        ok("超长句切分", longSplit.size() > 1 && isAllShort, "段数 " + longSplit.size());

        List<String> lines = TextSplitter.split("第一行写得足够长了吧。\n第二行也写得足够长了吧。\n\n第三行同样写得足够长了吧。");
        ok("换行断句", lines.size() == 3, lines.toString());

        // 跨段短句合并：段间只有空白时并成一句，合并文本保留原空白
        String crossSrc = "“哦？”\n\n  杨钊笑问道：“今日是谁来见右相？”";
        List<TextSplitter.Sentence> cross = TextSplitter.splitWithOffset(crossSrc);
        ok("跨段短句合并", cross.size() == 1 && cross.get(0).mText.equals(crossSrc)
                && cross.get(0).mIsParagraphEnd, cross.toString());

        List<String> shortLines = TextSplitter.split("第一行\n第二行\n\n第三行");
        ok("连续短行并成一句", shortLines.size() == 1 && shortLines.get(0).length() == 12,
                shortLines.toString());

        // 短句并入下一句的上限是 88 字（80 + 8，含中间空白），88 字能并、89 字不并
        StringBuilder fit = new StringBuilder();
        for (int i = 0; i < 79; i++) {
            fit.append('长');
        }
        fit.append("。\n\n  哈哈哈！");
        List<String> mergedFit = TextSplitter.split(fit.toString());
        ok("合并后不超上限", mergedFit.size() == 1 && mergedFit.get(0).length() == 88,
                String.valueOf(mergedFit.size()));

        StringBuilder over = new StringBuilder();
        for (int i = 0; i < 79; i++) {
            over.append('长');
        }
        over.append("。\n\n  好呀好呀！");
        List<String> mergedOver = TextSplitter.split(over.toString());
        ok("超上限不合并", mergedOver.size() == 2, String.valueOf(mergedOver.size()));

        ok("空串", TextSplitter.split("").isEmpty(), "");

        // 偏移必须指回原文，读音覆盖靠它换算。句子要够长，否则会被短句合并规则吃掉
        String src = "第一句话写得足够长了。第二句话也写得足够长了。";
        List<TextSplitter.Sentence> withOffset = TextSplitter.splitWithOffset(src);
        boolean isOffsetOk = true;
        for (TextSplitter.Sentence s : withOffset) {
            if (!src.startsWith(s.mText, s.mStart)) {
                isOffsetOk = false;
            }
        }
        ok("偏移正确", isOffsetOk && withOffset.size() == 2, withOffset.toString());

        // 段尾标记：同段只有最后一句是段尾，换行后两段各自最后一句都是段尾
        List<TextSplitter.Sentence> pieces = TextSplitter.splitWithOffset(
                "第一段写得足够长了吧。第二段也写得足够长了吧。");
        boolean isMarkOk = pieces.size() == 2
                && !pieces.get(0).mIsParagraphEnd
                && pieces.get(1).mIsParagraphEnd;
        ok("同段只有末句是段尾", isMarkOk, pieces.toString());

        List<TextSplitter.Sentence> twoPara = TextSplitter.splitWithOffset(
                "第一段写得足够长了吧。\n第二段也写得足够长了吧。");
        boolean isTwoParaOk = twoPara.size() == 2
                && twoPara.get(0).mIsParagraphEnd
                && twoPara.get(1).mIsParagraphEnd;
        ok("换行后各自段尾", isTwoParaOk, twoPara.toString());

        // 句末的右引号并回前一句，不能单独成句
        List<String> quoted = TextSplitter.split(
                "“我已经把要说的话都说完了。”他转身走了出去，没有再回头。");
        boolean isQuoteOk = quoted.size() == 2 && quoted.get(0).equals("“我已经把要说的话都说完了。”");
        ok("右引号并入前句", isQuoteOk, quoted.toString());

        List<String> tailQuote = TextSplitter.split("“打偏了。不过我觉得应该有把握了。”");
        boolean isTailOk = tailQuote.size() == 1 && tailQuote.get(0).endsWith("”");
        ok("句末引号不单独成句", isTailOk, tailQuote.toString());

        // 分号只算停顿，不再断句
        List<String> semi = TextSplitter.split(
                "他将所有战争责任归咎于一个不知道天高地厚的傻瓜；然后冷笑着指出了别的问题。");
        ok("分号不断句", semi.size() == 1, semi.toString());

        // 超长句按逗号切，切完不能留下短于下限的碎片
        StringBuilder tail = new StringBuilder();
        for (int i = 0; i < 9; i++) {
            tail.append("这是一段用来测试超长句切分的文字，");
        }
        tail.append("结束。");
        List<String> tailSplit = TextSplitter.split(tail.toString());
        boolean isTailLongOk = true;
        for (String s : tailSplit) {
            if (s.length() > 80 || s.length() < 8) {
                isTailLongOk = false;
            }
        }
        ok("超长句不留碎句", tailSplit.size() > 1 && isTailLongOk, tailSplit.toString());

        // 放宽上限后，80 字以内（含 80）的句子不再被切
        StringBuilder mid = new StringBuilder();
        for (int i = 0; i < 5; i++) {
            mid.append("这是一段用来测试断句上限的文字，");
        }
        List<String> midSplit = TextSplitter.split(mid.toString());
        ok("80 字内不切", midSplit.size() == 1 && midSplit.get(0).length() == 80,
                midSplit.toString());
    }

    /** 语速与停顿档位：按句尾标点分档，再乘停顿倍率 */
    private static void checkPace() {
        ok("逗号后停顿短于句号", SpeechPace.gapMs("他走了，", false, 1.0f)
                        < SpeechPace.gapMs("他走了。", false, 1.0f),
                SpeechPace.gapMs("他走了，", false, 1.0f) + " / "
                        + SpeechPace.gapMs("他走了。", false, 1.0f));
        ok("句号后停顿短于段末", SpeechPace.gapMs("他走了。", false, 1.0f)
                        < SpeechPace.gapMs("他走了。", true, 1.0f),
                SpeechPace.gapMs("他走了。", false, 1.0f) + " / "
                        + SpeechPace.gapMs("他走了。", true, 1.0f));
        eq("句号标准停顿", "260", String.valueOf(SpeechPace.gapMs("他走了。", false, 1.0f)));
        eq("段末标准停顿", "520", String.valueOf(SpeechPace.gapMs("他走了。", true, 1.0f)));
        eq("逗号标准停顿", "130", String.valueOf(SpeechPace.gapMs("他走了，", false, 1.0f)));
        eq("右引号不影响句号判定", "260",
                String.valueOf(SpeechPace.gapMs("他说：“走吧。”", false, 1.0f)));
        eq("段末右引号同样加长", "520",
                String.valueOf(SpeechPace.gapMs("他说：“走吧。”", true, 1.0f)));
        eq("逗号右引号按逗号算", "130",
                String.valueOf(SpeechPace.gapMs("他说“走吧”，", false, 1.0f)));
        eq("硬切无标点按逗号算", "130", String.valueOf(SpeechPace.gapMs("他走", false, 1.0f)));
        ok("停顿倍率 0.6 缩短", SpeechPace.gapMs("他走了。", false, 0.6f)
                        < SpeechPace.gapMs("他走了。", false, 1.0f),
                String.valueOf(SpeechPace.gapMs("他走了。", false, 0.6f)));
        ok("停顿倍率 1.8 加长", SpeechPace.gapMs("他走了。", false, 1.8f)
                        > SpeechPace.gapMs("他走了。", false, 1.0f),
                String.valueOf(SpeechPace.gapMs("他走了。", false, 1.8f)));
        ok("停顿不低于下限", SpeechPace.gapMs("他走了，", false, 0.01f) >= 40,
                String.valueOf(SpeechPace.gapMs("他走了，", false, 0.01f)));
        ok("停顿随倍率落在范围",
                SpeechPace.gapMs("他走了。", true, 0.6f) == 312
                        && SpeechPace.gapMs("他走了。", true, 1.8f) == 936,
                SpeechPace.gapMs("他走了。", true, 0.6f) + " / "
                        + SpeechPace.gapMs("他走了。", true, 1.8f));
        ok("silence_scale 随停顿放大",
                SpeechPace.silenceScaleOf(0.6f) < SpeechPace.silenceScaleOf(1.0f)
                        && SpeechPace.silenceScaleOf(1.8f) > SpeechPace.silenceScaleOf(1.0f),
                SpeechPace.silenceScaleOf(0.6f) + " / " + SpeechPace.silenceScaleOf(1.0f)
                        + " / " + SpeechPace.silenceScaleOf(1.8f));
        ok("silence_scale 在模型允许区间",
                SpeechPace.silenceScaleOf(0.6f) >= 0.01f
                        && SpeechPace.silenceScaleOf(1.8f) <= 10.0f,
                String.valueOf(SpeechPace.silenceScaleOf(1.8f)));
        eq("默认语速档是 1.0", "1.0", String.valueOf(SpeechPace.DEFAULT_SPEED));
        ok("语速档升序", SpeechPace.SPEED_VALUES[0] < SpeechPace.SPEED_VALUES[1]
                        && SpeechPace.SPEED_VALUES[1] < SpeechPace.SPEED_VALUES[2],
                java.util.Arrays.toString(SpeechPace.SPEED_VALUES));
        ok("停顿档升序", SpeechPace.PAUSE_VALUES[0] < SpeechPace.PAUSE_VALUES[1]
                        && SpeechPace.PAUSE_VALUES[1] < SpeechPace.PAUSE_VALUES[2],
                java.util.Arrays.toString(SpeechPace.PAUSE_VALUES));
        ok("档位名称与取值等长",
                SpeechPace.SPEED_NAMES.length == SpeechPace.SPEED_VALUES.length
                        && SpeechPace.PAUSE_NAMES.length == SpeechPace.PAUSE_VALUES.length, "");
    }

    /** 数字与字母的读法转换 */
    private static void checkNormalize() {
        eq("整数", "八百零九", SpeechNormalizer.normalize("809").mText);
        eq("两位", "十六", SpeechNormalizer.normalize("16").mText);
        eq("整十", "十", SpeechNormalizer.normalize("10").mText);
        eq("整百", "一百四十", SpeechNormalizer.normalize("140").mText);
        eq("整千", "一千", SpeechNormalizer.normalize("1000").mText);
        eq("带零", "一千零一", SpeechNormalizer.normalize("1001").mText);
        eq("万", "一万零一", SpeechNormalizer.normalize("10001").mText);
        eq("十万", "十万", SpeechNormalizer.normalize("100000").mText);
        eq("小数", "十二点七", SpeechNormalizer.normalize("12.7").mText);
        eq("百分数", "百分之六十", SpeechNormalizer.normalize("60%").mText);
        eq("年份", "一九八七年", SpeechNormalizer.normalize("1987年").mText);
        eq("字母", "提九十", SpeechNormalizer.normalize("T90").mText);
        eq("字母小写", "提九十", SpeechNormalizer.normalize("t90").mText);
        eq("多字母", "艾姆凯艾", SpeechNormalizer.normalize("MKI").mText);
        eq("汉字不变", "卡汗总理", SpeechNormalizer.normalize("卡汗总理").mText);
        eq("混合文本", "第八百零九章 胆怯的总理", SpeechNormalizer.normalize("第809章 胆怯的总理").mText);

        // 映射表要指回原文字符在规范文本里的位置，供读音覆盖换算
        SpeechNormalizer.Result r = SpeechNormalizer.normalize("第809章");
        boolean isMapOk = r.mMap.length == 5 && r.mMap[0] == 0 && r.mMap[1] == 1
                && r.mMap[4] == 5;
        ok("下标映射", isMapOk, java.util.Arrays.toString(r.mMap));

        // 全角数字不做转换，原样保留
        eq("全角原样", "８０９", SpeechNormalizer.normalize("８０９").mText);
    }

    /** 参考音裁剪：首尾静音去掉，语音段保留，全静音原样返回 */
    private static void checkTrim() {
        int rate = 24000;
        float[] tone = new float[rate * 4];
        for (int i = 0; i < tone.length; i++) {
            tone[i] = (float) Math.sin(2 * Math.PI * 220 * i / rate) * 0.3f;
        }
        float[] padded = new float[rate * 6];
        System.arraycopy(tone, 0, padded, rate, tone.length);
        float[] trimmed = VoiceTrim.trim(padded, rate);
        float seconds = trimmed.length / (float) rate;
        ok("裁掉首尾静音", seconds > 3.8f && seconds < 4.4f, "裁剪后 " + seconds + "s");

        float[] silent = new float[rate * 2];
        float[] same = VoiceTrim.trim(silent, rate);
        ok("全静音原样返回", same.length == silent.length, String.valueOf(same.length));

        float[] empty = VoiceTrim.trim(new float[0], rate);
        ok("空数组", empty.length == 0, String.valueOf(empty.length));
    }

    /** 自动翻页计划：按字数比例给出句内跨页的翻页延迟 */
    private static void checkPageTurnPlan() {
        LayoutEngine.Capacity cap = LayoutEngine.calcCapacity(750, 40f, 48f, 1200f, 0, 2.0f, true, 20f);
        StringBuilder buf = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            buf.append("第").append(i).append("段用来测试自动翻页分页。");
        }
        String text = buf.toString();
        List<LayoutEngine.Line> lines = LayoutEngine.wrapLines(text, cap, -1, false, true, 1);
        List<LayoutEngine.Page> pages = LayoutEngine.splitPages(text, cap, lines);
        ok("测试文本至少两页", pages.size() >= 2, "页数 " + pages.size());

        int from = pages.get(0).mStart;
        int to = pages.get(1).mEnd;
        List<PageTurnPlan.Turn> turns = PageTurnPlan.plan(pages, from, to, 10000, 0);
        ok("跨页给两次翻页", turns.size() == 2, turns.toString());
        ok("起始页立即翻", turns.get(0).mDelayMs == 0 && turns.get(0).mPageIndex == 0,
                turns.toString());
        int boundary = pages.get(0).mEnd;
        int expect = (int) ((long) 10000 * (boundary - from) / (to - from));
        ok("翻页时间按字数比例", Math.abs(turns.get(1).mDelayMs - expect) <= 1
                && turns.get(1).mPageIndex == 1, turns + " 期望 " + expect);

        List<PageTurnPlan.Turn> withLead = PageTurnPlan.plan(pages, from, to, 10000, 300);
        ok("缓冲提前量加到延迟上", withLead.get(0).mDelayMs == 300
                && withLead.get(1).mDelayMs == expect + 300, withLead.toString());

        List<PageTurnPlan.Turn> single = PageTurnPlan.plan(pages, from, pages.get(0).mEnd, 3000, 0);
        ok("句内不跨页只给起始页", single.size() == 1, single.toString());

        List<PageTurnPlan.Turn> none = PageTurnPlan.plan(pages, from, to, 0, 0);
        ok("时长为 0 不跨页", none.size() == 1, none.toString());
    }

    /** 朗读高亮：按句子区间与播放时长换算当前读到的位置，跨句按开始时刻切换 */
    private static void checkSpeechHighlight() {
        eq("未开始读取句首", "10", String.valueOf(
                SpeechHighlight.progressAt(10, 30, 1000, 0)));
        eq("读一半取句中", "20", String.valueOf(
                SpeechHighlight.progressAt(10, 30, 1000, 500)));
        eq("读满取句尾", "30", String.valueOf(
                SpeechHighlight.progressAt(10, 30, 1000, 1000)));
        eq("超时不超过句尾", "30", String.valueOf(
                SpeechHighlight.progressAt(10, 30, 1000, 5000)));
        eq("负时长取句首", "10", String.valueOf(
                SpeechHighlight.progressAt(10, 30, 0, 500)));
        eq("负已读时长取句首", "10", String.valueOf(
                SpeechHighlight.progressAt(10, 30, 1000, -200)));
        eq("空区间取句尾", "30", String.valueOf(
                SpeechHighlight.progressAt(30, 30, 1000, 500)));
        eq("按比例取整", "15", String.valueOf(
                SpeechHighlight.progressAt(10, 30, 1000, 250)));

        SpeechHighlight highlight = new SpeechHighlight();
        ok("空进度没有高亮", highlight.markAt(1000) == null, "");
        highlight.add(0, 100, 120, 1000, 1000);
        highlight.add(0, 120, 140, 1000, 2000);
        SpeechHighlight.Mark before = highlight.markAt(900);
        ok("开始前没有高亮", before == null, String.valueOf(before));
        SpeechHighlight.Mark first = highlight.markAt(1500);
        ok("第一句读一半", first != null && first.mChapterIndex == 0
                && first.mStart == 100 && first.mPos == 110, String.valueOf(first.mPos));
        SpeechHighlight.Mark second = highlight.markAt(2500);
        ok("到点切到第二句", second != null && second.mStart == 120 && second.mPos == 130,
                String.valueOf(second.mPos));
        SpeechHighlight.Mark late = highlight.markAt(9999);
        ok("第二句读满停在句尾", late != null && late.mPos == 140, String.valueOf(late.mPos));

        highlight.add(1, 0, 20, 500, 3000);
        for (int i = 0; i < 8; i++) {
            highlight.add(1, 20 + i * 20, 40 + i * 20, 500, 3500 + i * 500);
        }
        SpeechHighlight.Mark oldest = highlight.markAt(500);
        ok("超出上限后丢弃最旧的句子", oldest == null, String.valueOf(oldest));
        SpeechHighlight.Mark latest = highlight.markAt(3500 + 7 * 500 + 100);
        ok("保留最近的句子", latest != null && latest.mChapterIndex == 1
                && latest.mStart == 160 && latest.mPos == 164
                && latest.highlightEnd() == 165, String.valueOf(latest.mPos));
        SpeechHighlight.Mark last = highlight.markAt(3500 + 7 * 500 + 500);
        ok("读满后高亮停在句尾", last != null && last.mPos == 180 && last.highlightEnd() == 180,
                String.valueOf(last.mPos));

        highlight.clear();
        ok("清空后没有高亮", highlight.markAt(4600) == null, "");
    }

    /** 朗读游标：跨章产出文本、换算读音覆盖、到末尾返回 null */
    private static void checkSpeechCursor() {
        String ch1 = "第一章的正文内容写得足够长了。";
        String ch2 = "第二章的正文内容也写得足够长了。";
        String full = ch1 + ch2;
        List<Chapter> chapters = new ArrayList<>();
        chapters.add(new Chapter("第一章", 0, ch1.length()));
        chapters.add(new Chapter("第二章", ch1.length(), full.length()));
        Map<Integer, String> manualCh2 = new HashMap<>();
        manualCh2.put(3, "xíng");
        SpeechCursor cursor = new SpeechCursor(full, chapters, 0, 0,
                index -> index == 1 ? manualCh2 : null);

        SpeechCursor.Segment first = cursor.next();
        ok("第一段取第一章", first != null && first.mChapterIndex == 0
                && first.mStart == 0 && first.mText.equals(ch1), String.valueOf(first.mText));
        ok("第一章无读音覆盖", first.mManual == null, "");

        SpeechCursor.Segment second = cursor.next();
        ok("第二段取第二章", second != null && second.mChapterIndex == 1
                && second.mText.equals(ch2), String.valueOf(second.mText));
        ok("读音覆盖换算成段内偏移", second.mManual != null
                && "xíng".equals(second.mManual.get(3)) && second.mManual.size() == 1,
                String.valueOf(second.mManual));

        ok("读完返回 null", cursor.next() == null, "");

        SpeechCursor mid = new SpeechCursor(full, chapters, 0, 5, null);
        SpeechCursor.Segment part = mid.next();
        ok("从偏移 5 起取本章剩余", part != null && part.mStart == 5
                && part.mText.equals(ch1.substring(5)), String.valueOf(part.mText));
    }

    /** 注音管线：用真实字典验证多音字定音 */
    private static void checkAnnotate(String assetDir) throws Exception {
        Path dir = Paths.get(assetDir);
        if (!Files.exists(dir)) {
            System.out.println("SKIP 注音校验：assets 目录不存在 " + assetDir);
            return;
        }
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
        PinyinData data = new PinyinData(loader);
        SpeechAnnotator annotator = new SpeechAnnotator(data);

        String[] bank = annotator.annotate("银行行长说银行很重要");
        eq("银行-银", "yín", bank[0]);
        eq("银行-行", "háng", bank[1]);
        eq("行长-行", "háng", bank[2]);
        eq("行长-长", "zhǎng", bank[3]);
        eq("重要-重", "zhòng", bank[8]);
        eq("重要-要", "yào", bank[9]);

        String[] grow = annotator.annotate("他长大了");
        eq("长大-长", "zhǎng", grow[1]);

        String[] music = annotator.annotate("我喜欢音乐");
        eq("音乐-乐", "yuè", music[4]);

        String[] tokens = annotator.toTokens("银行行长说，银行很重要。", null);
        ok("音素非空", tokens.length > 0, String.valueOf(tokens.length));
        String joined = String.join(" ", tokens);
        ok("含银行音素", joined.contains("y0 in2 h0 ang2"), joined);
        // 全角标点原样保留，模型内部会统一替换成半角再切子句
        ok("标点保留", joined.contains("，") && joined.contains("。"), joined);

        // 合并后的句子带换行与缩进空白，空白不能变成空 token
        String[] spaced = annotator.toTokens("“哦？”\n\n  杨钊笑问道。", null);
        boolean isSpacedOk = spaced.length > 0;
        for (String token : spaced) {
            if (token.isEmpty() || token.trim().isEmpty()) {
                isSpacedOk = false;
            }
        }
        ok("空白不产生空 token", isSpacedOk, Arrays.toString(spaced));

        // 手改读音覆盖：把「行」改成 xíng
        java.util.Map<Integer, String> manual = new java.util.HashMap<>();
        manual.put(1, "xíng");
        String[] fixed = annotator.annotate("银行", manual);
        eq("手改覆盖", "xíng", fixed[1]);

        // 参考音素必须覆盖整段引导语：只给一部分会让模型按错误的字音比推时长
        String[] guide = annotator.toTokens(VoiceGuide.TEXT, null);
        ok("引导语音素非空", guide.length > 0, String.valueOf(guide.length));
        ok("引导语无空段", !String.join(" ", guide).contains("  "), String.join(" ", guide));

        checkBuiltinVoices(annotator, dir.getParent());
    }

    /** 内置音色：参考文本音素要与引擎一致（标点换成模型词表的半角写法） */
    private static void checkBuiltinVoices(SpeechAnnotator annotator, Path assetRoot) {
        Path voiceDir = assetRoot.resolve("voice");
        ok("内置音色两个", BuiltinVoices.ids().length == 2, String.valueOf(BuiltinVoices.ids().length));
        ok("女声是内置", BuiltinVoices.isBuiltin(BuiltinVoices.ID_FEMALE), "");
        ok("男声是内置", BuiltinVoices.isBuiltin(BuiltinVoices.ID_MALE), "");
        ok("录音色不是内置", !BuiltinVoices.isBuiltin("v1797328181578"), "");
        for (String id : BuiltinVoices.ids()) {
            String text = BuiltinVoices.textOf(id);
            String[] tokens = BuiltinVoices.tokensOf(id);
            ok("内置音色有参考文本 " + id, text != null && !text.isEmpty(), text);
            ok("内置音色有音素 " + id, tokens.length > 0, String.valueOf(tokens.length));
            ok("内置音色有参考音频 " + id,
                    Files.exists(voiceDir.resolve(BuiltinVoices.assetOf(id)
                            .substring("voice/".length()))), BuiltinVoices.assetOf(id));
            String[] expect = annotator.toTokens(text, null);
            for (int i = 0; i < expect.length; i++) {
                expect[i] = halfWidth(expect[i]);
            }
            ok("内置音色音素与引擎一致 " + id, java.util.Arrays.equals(expect, tokens),
                    String.join(" ", tokens) + " ≠ " + String.join(" ", expect));
        }
    }

    /** 全角标点换成模型词表里的半角写法 */
    private static String halfWidth(String token) {
        switch (token) {
            case "，":
                return ",";
            case "。":
                return ".";
            case "！":
                return "!";
            case "？":
                return "?";
            case "；":
                return ";";
            case "：":
                return ":";
            default:
                return token;
        }
    }
}
