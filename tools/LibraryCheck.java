import com.dudu.reader.data.DictData;
import com.dudu.reader.data.DataLoader;
import com.dudu.reader.service.BookmarkService;
import com.dudu.reader.service.VocabReview;
import com.dudu.reader.service.VocabService;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** 纯 JDK 校验：书签去重与定位、生字本收录与释义补全 */
public class LibraryCheck {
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

    public static void main(String[] args) throws Exception {
        String assets = args.length > 0 ? args[0] : "app/src/main/assets";
        Path tmp = Files.createTempDirectory("dudu-lib");
        DictData dict = new DictData(new DataLoader.Local(assets));

        checkDict(dict);
        checkBookmark(tmp);
        checkVocab(tmp, dict);

        System.out.println("===== 书签与生字本 通过 " + sPass + " / 失败 " + sFail + " =====");
        if (sFail > 0) {
            System.exit(1);
        }
    }

    private static void checkDict(DictData dict) {
        ok("内置释义表 759 字", dict.builtinSize() == 759, String.valueOf(dict.builtinSize()));
        ok("内置完整字典包", dict.hasFullPack());
        ok("完整字典包 14809 字", dict.fullPackSize() == 14809, String.valueOf(dict.fullPackSize()));
        ok("补充字典包 6010 字", dict.supplementSize() == 6010, String.valueOf(dict.supplementSize()));
        ok("字形表 20928 字", dict.glyphSize() == 20928, String.valueOf(dict.glyphSize()));
        DictData.Entry entry = dict.lookup('一');
        ok("完整字典优先", entry != null && entry.mDef.startsWith("⒈数目字")
                && dict.isFromFullPack('一'), entry == null ? "null" : entry.mDef.substring(0, 20));
        ok("释义里的波浪号换成字", entry != null && !entry.mDef.contains("～") && entry.mDef.contains("一龙一猪"),
                entry == null ? "null" : entry.mDef.substring(0, 60));
        ok("释义里保留例词", entry != null && entry.mWords.size() == 3, entry == null ? "null" : entry.mWords.toString());
        ok("部首字段解析", "一".equals(entry.mRadical) && "1".equals(entry.mStrokes),
                entry.mRadical + "/" + entry.mStrokes);
        DictData.Entry rare = dict.lookup('翀');
        ok("生僻字可查", rare != null && rare.mDef.contains("向上直飞") && "羽".equals(rare.mRadical),
                rare == null ? "null" : rare.mDef);
        ok("拼音字母 ɡ 归一成 g", rare != null && "chōng".equals(rare.mPinyin), rare == null ? "null" : rare.mPinyin);
        ok("完整包没收录时回落内置表", dict.lookup('丳') != null && !dict.isFromFullPack('丳')
                && "串（古字）".equals(dict.lookup('丳').mDef), dict.lookup('丳') == null ? "null" : dict.lookup('丳').mDef);
        ok("两边都没收录返回 null", dict.lookup('㐀') == null);

        // 补充字典包：拼音表有读音、新华字典没收录的字
        DictData.Entry fu = dict.lookup('胕');
        ok("补充包可查（胕）", fu != null && fu.mDef.contains("皮肤") && "月".equals(fu.mRadical)
                && "9".equals(fu.mStrokes), fu == null ? "null" : fu.mDef);
        ok("补充包多音写成另读", fu != null && fu.mDef.contains("另读fú") && fu.mDef.contains("浮肿"),
                fu == null ? "null" : fu.mDef);
        ok("补充包主读音沿用拼音表", fu != null && "fū".equals(fu.mPinyin), fu == null ? "null" : fu.mPinyin);
        ok("补充包波浪号换成字", fu != null && !fu.mDef.contains("～"), fu == null ? "null" : fu.mDef);
        ok("补充包一级字可查（铝/屎/囱/啰）", dict.lookup('铝') != null && dict.lookup('屎') != null
                && dict.lookup('囱') != null && dict.lookup('啰') != null);
        DictData.Entry zhi = dict.lookup('製');
        ok("补充包只有回链时写成同字", zhi != null && zhi.mDef.startsWith("同“制”"),
                zhi == null ? "null" : zhi.mDef);
        ok("补充包释义来源", dict.sourceOf('胕') == DictData.SOURCE_SUPPLEMENT
                && dict.sourceOf('一') == DictData.SOURCE_FULL
                && dict.sourceOf('丳') == DictData.SOURCE_BUILTIN
                && dict.sourceOf('㐀') == DictData.SOURCE_NONE,
                dict.sourceOf('胕') + "/" + dict.sourceOf('一') + "/" + dict.sourceOf('丳') + "/" + dict.sourceOf('㐀'));
        ok("补充包不算完整包", !dict.isFromFullPack('胕') && dict.hasDef('胕') && !dict.hasDef('㐀'));
        ok("补充包例词兜底", dict.lookup('圞') != null && dict.lookup('圞').mDef.startsWith("例词："),
                dict.lookup('圞') == null ? "null" : dict.lookup('圞').mDef);

        // 字形表：完整包部首为空的行用字形表补齐，查不到释义也能给出部首笔画
        DictData.Entry empty = dict.lookup('丂');
        ok("完整包空部首用字形表补齐", empty != null && "一".equals(empty.mRadical) && "2".equals(empty.mStrokes),
                empty == null ? "null" : empty.mRadical + "/" + empty.mStrokes);
        String[] glyph = dict.glyphOf('㐀');
        ok("字形表未收录返回 null", glyph == null);
        String[] glyph2 = dict.glyphOf('猋');
        ok("字形表可查（猋）", glyph2 != null && "犬".equals(glyph2[0]) && "12".equals(glyph2[1]),
                glyph2 == null ? "null" : glyph2[0] + "/" + glyph2[1]);
        ok("字形表与释义独立", dict.lookup('猋') != null && dict.sourceOf('猋') == DictData.SOURCE_SUPPLEMENT);
    }

    private static void checkBookmark(Path tmp) {
        BookmarkService svc = new BookmarkService(tmp.toString());
        String bookId = "bk_test";
        ok("初始无书签", svc.countOf(bookId) == 0);
        ok("首次添加成功", svc.add(bookId, 2, 100, 12.5, "第3章", "  这是   一段\n摘要  "));
        ok("同位置重复添加被拒", !svc.add(bookId, 2, 100, 12.5, "第3章", "重复"));
        ok("不同位置可添加", svc.add(bookId, 3, 0, 20.0, "第4章", "另一段"));
        ok("数量正确", svc.countOf(bookId) == 2, String.valueOf(svc.countOf(bookId)));
        ok("位置命中查询", svc.hasAt(bookId, 2, 100) && !svc.hasAt(bookId, 2, 101));

        List<BookmarkService.Bookmark> list = svc.list(bookId);
        ok("列表按时间倒序", list.get(0).mCharOffset == 0, String.valueOf(list.get(0).mCharOffset));
        BookmarkService.Bookmark first = list.get(1);
        ok("摘要折叠空白并截断", "这是 一段 摘要".equals(first.mExcerpt), first.mExcerpt);
        ok("章节名与百分比持久化", "第3章".equals(first.mChapterTitle) && first.mPercent == 12.5);

        svc.removeAt(bookId, 2, 100);
        ok("按位置删除", svc.countOf(bookId) == 1 && !svc.hasAt(bookId, 2, 100));
        svc.remove(bookId, svc.list(bookId).get(0).mId);
        ok("按 id 删除", svc.countOf(bookId) == 0);
        svc.add(bookId, 0, 0, 0, "第1章", "开头");
        svc.removeBookOf(bookId);
        ok("删书清整组书签", svc.countOf(bookId) == 0);
    }

    private static void checkVocab(Path tmp, DictData dict) {
        VocabService svc = new VocabService(tmp.toString(), dict);
        ok("初始生字本为空", svc.list().isEmpty());
        ok("收录新字", svc.add('一', "yī", "测试书"));
        ok("重复收录不新增", !svc.add('一', "yī", "第二本"));
        VocabService.Entry entry = svc.list().get(0);
        ok("重复收录累加来源", entry.mSources.size() == 2, entry.mSources.toString());
        ok("收录时带入新华字典释义", entry.mDef.contains("数目字"), entry.mDef);
        ok("例词带入", entry.mWords.size() == 3, entry.mWords.toString());

        svc.add('㐀', "qiū", "测试书");
        VocabService.Entry rare = findEntry(svc, '㐀');
        ok("未收录字释义为空", rare != null && rare.mDef.isEmpty());
        ok("未收录字拼音保留", rare != null && "qiū".equals(rare.mPinyin));

        svc.update('㐀', "qiū", "古同丘");
        VocabService.Entry edited = findEntry(svc, '㐀');
        ok("手写释义生效", "古同丘".equals(edited.mDef));
        ok("手写标记为 custom", "custom".equals(edited.defSource()));

        ok("补释义不覆盖手写", svc.fillMissingDefs() == 0);

        svc.review('一');
        ok("复习计数累加", findEntry(svc, '一').mReviewCount == 1);
        svc.setLearned('一', true);
        ok("标记学会", findEntry(svc, '一').mIsLearned);
        ok("待复习队列排除已学会", svc.reviewQueue().size() == 1, String.valueOf(svc.reviewQueue().size()));
        int[] stats = svc.stats();
        ok("统计正确", stats[0] == 2 && stats[1] == 1 && stats[2] == 1 && stats[3] == 0,
                stats[0] + "/" + stats[1] + "/" + stats[2] + "/" + stats[3]);
        ok("列表待复习在前", !svc.list().get(0).mIsLearned);

        ok("清空已学会", svc.clearLearned() == 1);
        ok("清空后只剩一个字", svc.list().size() == 1);
        ok("删除单个字", svc.remove('㐀') && svc.list().isEmpty());

        // 复习抽卡：只抽未学会的字，认识了标记学会并累计复习次数，再练一次只累计次数
        VocabService rv = new VocabService(tmp.resolve("review").toString(), dict);
        rv.add('一', "yī", "测试书");
        rv.add('二', "èr", "测试书");
        rv.add('三', "sān", "测试书");
        rv.setLearned('二', true);
        VocabReview review = new VocabReview(rv);
        ok("复习队列只含未学会的字", review.total() == 2, String.valueOf(review.total()));
        ok("初始在队首且未结束", review.position() == 0 && !review.isDone()
                && review.current() != null);
        String firstCh = review.current().mChar;
        review.practiceAgain();
        ok("再练一次只累计复习次数、不标记学会",
                review.position() == 1 && findEntry(rv, firstCh.charAt(0)).mReviewCount == 1
                        && !findEntry(rv, firstCh.charAt(0)).mIsLearned);
        String secondCh = review.current().mChar;
        review.markLearned();
        ok("认识了标记学会并累计复习次数",
                findEntry(rv, secondCh.charAt(0)).mIsLearned
                        && findEntry(rv, secondCh.charAt(0)).mReviewCount == 1
                        && review.learnedCount() == 1);
        ok("队列走完", review.isDone() && review.current() == null && review.position() == 2);
        ok("再练一次的字留在待复习队列", rv.reviewQueue().size() == 1
                && firstCh.equals(rv.reviewQueue().get(0).mChar), String.valueOf(rv.reviewQueue().size()));
        ok("认识了的不进下一轮", new VocabReview(rv).total() == 1);
    }

    private static VocabService.Entry findEntry(VocabService svc, char ch) {
        for (VocabService.Entry entry : svc.list()) {
            if (!entry.mChar.isEmpty() && entry.mChar.charAt(0) == ch) {
                return entry;
            }
        }
        return null;
    }
}
