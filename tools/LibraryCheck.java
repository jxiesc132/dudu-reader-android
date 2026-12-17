import com.dudu.reader.data.DictData;
import com.dudu.reader.data.DataLoader;
import com.dudu.reader.service.BookmarkService;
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
        ok("未导入完整字典包", !dict.hasFullPack());
        DictData.Entry entry = dict.lookup('一');
        ok("释义字段解析", entry != null && "yī".equals(entry.mPinyin)
                && entry.mDef.contains("数词") && entry.mWords.size() == 3,
                entry == null ? "null" : entry.mPinyin + "/" + entry.mDef + "/" + entry.mWords);
        ok("未收录字返回 null", dict.lookup('翀') == null);
        ok("部首字段解析", dict.lookup('一').mRadical.equals("一"));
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
        ok("内置释义自动带入", entry.mDef.contains("数词"), entry.mDef);
        ok("例词带入", entry.mWords.size() == 3, entry.mWords.toString());

        svc.add('翀', "chōng", "测试书");
        VocabService.Entry rare = findEntry(svc, '翀');
        ok("未收录字释义为空", rare != null && rare.mDef.isEmpty());
        ok("未收录字拼音保留", rare != null && "chōng".equals(rare.mPinyin));

        svc.update('翀', "chōng", "鸟向上飞");
        VocabService.Entry edited = findEntry(svc, '翀');
        ok("手写释义生效", "鸟向上飞".equals(edited.mDef));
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
        ok("删除单个字", svc.remove('翀') && svc.list().isEmpty());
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
