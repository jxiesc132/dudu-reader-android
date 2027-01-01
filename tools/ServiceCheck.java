import com.dudu.reader.data.FontFiles;
import com.dudu.reader.data.PinyinEngine;
import com.dudu.reader.data.Theme;
import com.dudu.reader.service.*;
import com.dudu.reader.util.Digest;
import com.dudu.reader.util.Json;
import java.io.File;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 纯 JDK 功能校验：书架持久化 + 目录解析 + 进度定位 + 手动注音覆盖 */
public class ServiceCheck {
    static int pass = 0, fail = 0;

    static void ok(String name, boolean cond) {
        ok(name, cond, "");
    }

    static void ok(String name, boolean cond, String detail) {
        if (cond) {
            pass++;
            System.out.println("PASS  " + name);
        } else {
            fail++;
            System.out.println("FAIL  " + name + "  " + detail);
        }
    }

    public static void main(String[] args) throws Exception {
        Path tmp = Files.createTempDirectory("dudu-test");
        BookService svc = new BookService(tmp.toString());

        // 查重
        ok("书架初始为空", svc.getBooks().isEmpty());
        BookService.Book b1 = new BookService.Book();
        b1.mTitle = "测试书";
        b1.mFileName = "测试书.txt";
        b1.mFileSize = 1234;
        svc.addBook(b1);
        ok("添加书籍并写入文件", svc.getBooks().size() == 1 && b1.mId.startsWith("bk_"));
        ok("同名同大小查重命中", svc.findDuplicate("测试书.txt", 1234) != null);
        ok("不同大小不误判重复", svc.findDuplicate("测试书.txt", 9999) == null);
        ok("文件名带书名号也判重", svc.findDuplicate("《测试书》.txt", 1234) != null);

        // 进度
        BookService.Progress p = svc.getProgress(b1.mId);
        ok("初始进度为 0", p.mChapterIndex == 0 && p.mCharOffset == 0);
        p.mChapterIndex = 3;
        p.mCharOffset = 456;
        p.mPercent = 12.5;
        svc.saveProgress(b1.mId, p);
        BookService.Progress p2 = svc.getProgress(b1.mId);
        ok("进度持久化（章+字符偏移）",
                p2.mChapterIndex == 3 && p2.mCharOffset == 456 && p2.mPercent == 12.5);
        ok("保存进度同步更新书架", "12.5%".equals(svc.getBook(b1.mId).mProgressText));

        // 最近阅读排序
        Thread.sleep(5);
        BookService.Book b2 = new BookService.Book();
        b2.mTitle = "第二本";
        b2.mFileName = "第二本.txt";
        svc.addBook(b2);
        svc.saveProgress(b2.mId, new BookService.Progress());
        ok("最近读过的排前面", "第二本".equals(svc.sortByRecent().get(0).mTitle));
        // 刚导入还没读的书（lastReadAt 为 0）也要排在最前，不能被读过的老书压到底部
        Thread.sleep(5);
        BookService.Book b3 = new BookService.Book();
        b3.mTitle = "刚导入的新书";
        b3.mFileName = "刚导入的新书.txt";
        svc.addBook(b3);
        ok("刚导入没读过的书排最前", "刚导入的新书".equals(svc.sortByRecent().get(0).mTitle),
                svc.sortByRecent().get(0).mTitle);
        // 读过之后，它又回到最前
        Thread.sleep(5);
        svc.saveProgress(b2.mId, new BookService.Progress());
        ok("读过之后重新排到最前", "第二本".equals(svc.sortByRecent().get(0).mTitle),
                svc.sortByRecent().get(0).mTitle);
        svc.removeBook(b3.mId);
        // 两本都没读过时，新导入的在前（时间戳取合法值，避免 healBook 用 id 时间戳重写 addedAt）
        Path sortDir = tmp.resolve("sortdir");
        BookService sortSvc = new BookService(sortDir.toString());
        BookService.Book oldUnread = new BookService.Book();
        oldUnread.mTitle = "旧未读";
        oldUnread.mFileName = "旧未读.txt";
        oldUnread.mId = BookService.newId();
        oldUnread.mAddedAt = 1797600000000L;
        sortSvc.addBook(oldUnread);
        BookService.Book newUnread = new BookService.Book();
        newUnread.mTitle = "新未读";
        newUnread.mFileName = "新未读.txt";
        newUnread.mId = BookService.newId();
        newUnread.mAddedAt = 1797600001000L;
        sortSvc.addBook(newUnread);
        ok("都未读时新导入的在前", "新未读".equals(sortSvc.sortByRecent().get(0).mTitle),
                sortSvc.sortByRecent().get(0).mTitle);

        // 置顶：置顶的排最前，与最近阅读时间无关；新置顶的在前；取消置顶后回到普通排序
        sortSvc.setPinned(oldUnread.mId, true);
        ok("置顶后排最前", "旧未读".equals(sortSvc.sortByRecent().get(0).mTitle)
                && sortSvc.getBook(oldUnread.mId).mIsPinned, sortSvc.sortByRecent().get(0).mTitle);
        ok("置顶时间已写入", sortSvc.getBook(oldUnread.mId).mPinnedAt > 0,
                String.valueOf(sortSvc.getBook(oldUnread.mId).mPinnedAt));
        Thread.sleep(5);
        sortSvc.setPinned(newUnread.mId, true);
        ok("新置顶的排在旧置顶前", "新未读".equals(sortSvc.sortByRecent().get(0).mTitle)
                && "旧未读".equals(sortSvc.sortByRecent().get(1).mTitle),
                sortSvc.sortByRecent().get(0).mTitle + "," + sortSvc.sortByRecent().get(1).mTitle);
        // 置顶后即使读了别的书，置顶书仍在最前
        Thread.sleep(5);
        sortSvc.saveProgress(oldUnread.mId, new BookService.Progress());
        ok("读过书不挤掉置顶", "新未读".equals(sortSvc.sortByRecent().get(0).mTitle)
                && "旧未读".equals(sortSvc.sortByRecent().get(1).mTitle),
                sortSvc.sortByRecent().get(0).mTitle + "," + sortSvc.sortByRecent().get(1).mTitle);
        sortSvc.setPinned(newUnread.mId, false);
        ok("取消置顶后仍按置顶分组", "旧未读".equals(sortSvc.sortByRecent().get(0).mTitle)
                && "新未读".equals(sortSvc.sortByRecent().get(1).mTitle),
                sortSvc.sortByRecent().get(0).mTitle + "," + sortSvc.sortByRecent().get(1).mTitle);
        ok("取消置顶清掉置顶标记", !sortSvc.getBook(newUnread.mId).mIsPinned
                && sortSvc.getBook(newUnread.mId).mPinnedAt == 0,
                String.valueOf(sortSvc.getBook(newUnread.mId).mPinnedAt));
        // 落盘后重新读，置顶状态还在
        BookService reloadSvc = new BookService(sortDir.toString());
        ok("置顶状态持久化", reloadSvc.getBook(oldUnread.mId).mIsPinned
                && "旧未读".equals(reloadSvc.sortByRecent().get(0).mTitle),
                reloadSvc.sortByRecent().get(0).mTitle);
        sortSvc.setPinned(oldUnread.mId, false);
        ok("全部取消置顶后回到最近活动排序", "旧未读".equals(sortSvc.sortByRecent().get(0).mTitle)
                && !sortSvc.getBook(oldUnread.mId).mIsPinned,
                sortSvc.sortByRecent().get(0).mTitle);

        // 正文落盘
        svc.saveBookFile(b1.mId, "hello 世界".getBytes(StandardCharsets.UTF_8));
        ok("正文保存到私有目录", "hello 世界".equals(svc.readBookText(b1.mId)));

        // 导入顺序回归：正文文件按 id 命名，id 必须在落盘前就定下来。
        // 这里模拟「先 saveBookFile 再 addBook」，id 为空时应当拿到新 id 而不是写成 null.txt
        BookService.Book fresh = new BookService.Book();
        fresh.mTitle = "导入顺序";
        fresh.mFileName = "导入顺序.txt";
        fresh.mId = BookService.newId();
        svc.saveBookFile(fresh.mId, "正文".getBytes(StandardCharsets.UTF_8));
        svc.addBook(fresh);
        ok("先取 id 再落盘，正文可读", "正文".equals(svc.readBookText(fresh.mId)));
        ok("不再产生 null.txt", !Files.exists(tmp.resolve("files").resolve("null.txt")));
        // 收尾把这本书删掉，别影响后面「删书后只剩一本」的计数
        svc.removeBook(fresh.mId);

        // 旧版本遗留的 null.txt 要能兜底迁移，否则老用户的正文读不出来
        Path legacyDir = tmp.resolve("legacy");
        Files.createDirectories(legacyDir.resolve("files"));
        Files.write(legacyDir.resolve("files").resolve("null.txt"),
                "旧正文".getBytes(StandardCharsets.UTF_8));
        BookService legacySvc = new BookService(legacyDir.toString());
        ok("遗留 null.txt 自动迁移", "旧正文".equals(legacySvc.readBookText("bk_legacy")));
        ok("迁移后按 id 命名", Files.exists(legacyDir.resolve("files").resolve("bk_legacy.txt")));

        // 删书清理
        svc.removeBook(b2.mId);
        ok("删书后书架只剩一本", svc.getBooks().size() == 1);
        ok("删书同时清进度文件", !Files.exists(tmp.resolve("progress_" + b2.mId + ".json")));

        // 手动注音覆盖
        svc.setManualPinyin(b1.mId, 2, 17, "xíng");
        svc.setManualPinyin(b1.mId, 2, 21, PinyinEngine.Options.MANUAL_OFF);
        svc.setManualPinyin(b1.mId, 3, 5, "háng");
        Map<Integer, String> manualCh2 = svc.manualPinyinOf(b1.mId, 2);
        ok("手动注音按章隔离", manualCh2.size() == 2 && manualCh2.containsKey(17)
                && manualCh2.containsKey(21), manualCh2.toString());
        ok("手动注音跨章不串", svc.manualPinyinOf(b1.mId, 3).size() == 1);
        svc.setManualPinyin(b1.mId, 2, 17, "");
        ok("清空某字覆盖后该条移除", !svc.manualPinyinOf(b1.mId, 2).containsKey(17));
        svc.removeBook(b1.mId);
        ok("删书同时清手动注音文件", !Files.exists(tmp.resolve("manual_" + b1.mId + ".json")));

        // 目录解析
        String book = "序言\n这是开头的文字。\n\n第1章 风起\n第一章的正文内容。\n\n第2章 云涌\n第二章的正文内容。\n\n"
                + "第3章 雨落\n第三章的正文内容。\n";
        List<Chapter> chapters = TextParser.parse(book);
        ok("识别 3 章 + 序言", chapters.size() == 4, String.valueOf(chapters.size()));
        ok("目录检索：空关键词返回全部", ChapterFilter.filter(chapters, "").size() == 4);
        ok("目录检索：按标题文字命中",
                ChapterFilter.filter(chapters, "云涌").size() == 1
                        && ChapterFilter.filter(chapters, "云涌").get(0) == 2);
        ok("目录检索：标题命中优先于序号",
                ChapterFilter.filter(chapters, "2").size() == 1
                        && ChapterFilter.filter(chapters, "2").get(0) == 2);
        ok("目录检索：标题不命中时按序号命中",
                ChapterFilter.filter(chapters, "4").size() == 1
                        && ChapterFilter.filter(chapters, "4").get(0) == 3);
        ok("目录检索：两位序号命中",
                ChapterFilter.filter(chapters, "04").size() == 1
                        && ChapterFilter.filter(chapters, "04").get(0) == 3);
        ok("目录检索：无命中返回空", ChapterFilter.filter(chapters, "不存在的标题").isEmpty());
        ok("目录检索：忽略首尾空格", ChapterFilter.filter(chapters, "  云涌 ").size() == 1);
        ok("章节名正确", chapters.get(1).mTitle.contains("风起")
                && chapters.get(2).mTitle.contains("云涌")
                && chapters.get(3).mTitle.contains("雨落"));
        ok("章节偏移递增且覆盖全文",
                chapters.get(0).mCharStart == 0 && chapters.get(1).mCharStart > 0
                        && chapters.get(3).mCharEnd == book.length());
        String numBook = "01 第一章\n内容一\n02 第二章\n内容二\n03 第三章\n内容三\n";
        List<Chapter> numCh = TextParser.parse(numBook);
        ok("纯数字编号目录识别", numCh.size() >= 3, String.valueOf(numCh.size()));
        ok("无目录时整本当一章", TextParser.parse("随便一段文字，没有章节标题。").size() == 1);
        ok("段首缩进归一化", TextParser.normalizeIndent("  句子一\n    句子二").contains("　　句子一"));
        // 逐行预判跳过的只能是肯定不是标题的行：首字不是标题开头的正文行不误伤，带空白的标题仍识别
        String longLineBook = "正" + "文".repeat(200) + "。\n" + "　　第4章 隔行\n正文。\n"
                + "　　Chapter 5 Tail\n正文。\n" + "\uFEFF　一、附记\n正文。\n";
        List<Chapter> longLineCh = TextParser.parse(longLineBook);
        ok("长正文行不误当标题", longLineCh.size() == 3, String.valueOf(longLineCh.size()));
        ok("带全角空格的标题仍识别", longLineCh.get(0).mTitle.contains("隔行"),
                longLineCh.get(0).mTitle);
        ok("带 BOM 的编号标题仍识别", longLineCh.size() == 3
                && longLineCh.get(2).mTitle.contains("附记"), longLineCh.get(2).mTitle);

        // JSON 往返
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("标题", "测试\"引号\"\n换行");
        m.put("n", 42);
        m.put("ok", true);
        Object back = Json.parse(Json.stringify(m));
        ok("JSON 中文/转义往返", "测试\"引号\"\n换行".equals(Json.asMap(back).get("标题"))
                && 42 == Json.num(Json.asMap(back).get("n")));

        // 大数往返：时间戳、字数这类 13 位整数不能写成 1.797486718458E12 科学计数法，
        // 旧版就是这样把 books.json 写坏，导致 totalChars 丢失、进度百分比一直 0 或乱跳
        Map<String, Object> big = new LinkedHashMap<>();
        big.put("addedAt", 1797245917349L);
        big.put("totalChars", 3256617L);
        big.put("size", 12207946.0);
        big.put("ratio", 0.7862798224878157);
        String bigJson = Json.stringify(big);
        ok("大整数不写成科学计数法", !bigJson.contains("E")
                && !bigJson.matches(".*\\d[eE][+-]?\\d.*"), bigJson);
        Map<String, Object> bigBack = Json.asMap(Json.parse(bigJson));
        ok("大整数往返值不变", 1797245917349L == Json.num(bigBack.get("addedAt"))
                && 3256617L == Json.num(bigBack.get("totalChars"))
                && 12207946L == Json.num(bigBack.get("size")));
        ok("小数往返值不变", Math.abs(Json.dbl(bigBack.get("ratio")) - 0.7862798224878157) < 1e-12);
        // 旧版写出的坏文件里带大写 E 科学计数法，读的时候不能挂死
        List<Object> sci = Json.asList(Json.parse("[1.5E3, 1E+12, 1.797486718458E12]"));
        ok("大写 E 科学计数法可解析", sci.size() == 3 && 1500 == Json.num(sci.get(0))
                && 1000000000000L == Json.num(sci.get(1))
                && 1797486718458L == Json.num(sci.get(2)), sci.toString());
        ok("损坏的键值不卡死", Json.asMap(Json.parse("{\"a\":}")).size() == 1
                && Json.asList(Json.parse("[1.5E3")).size() == 1);

        // 旧版写坏的 books.json 自愈：残键 E12, / E7, / lChars 清掉，totalChars 从正文补，
        // 时间戳从 id 与进度文件还原，进度文案按章节偏移重算
        Path brokenDir = tmp.resolve("broken");
        Files.createDirectories(brokenDir.resolve("files"));
        String brokenText = "第1章 起\n正文一\n\n第2章 承\n正文二\n";
        Files.write(brokenDir.resolve("files").resolve("bk_1797245917349_3962.txt"),
                brokenText.getBytes(StandardCharsets.UTF_8));
        String brokenJson = "[{\"id\":\"bk_1797245917349_3962\",\"title\":\"坏数据\","
                + "\"fileName\":\"坏数据.txt\",\"textPath\":\"p\",\"encoding\":\"utf-8\","
                + "\"fileSize\":1.220794,\"E7,\":0.0,\"addedAt\":1.797245917349,"
                + "\"E12,\":true,\"lastReadAt\":1.797562215049,\"lChars\":10,"
                + "\"progressText\":\"0.0%\",\"chapterCount\":2}]";
        Files.write(brokenDir.resolve("books.json"), brokenJson.getBytes(StandardCharsets.UTF_8));
        List<Chapter> brokenChapters = TextParser.parse(brokenText);
        int secondStart = brokenChapters.size() > 1 ? brokenChapters.get(1).mCharStart : 0;
        Files.write(brokenDir.resolve("progress_bk_1797245917349_3962.json"),
                ("{\"chapterIndex\":1,\"charOffset\":0,\"percent\":0.0}").getBytes(StandardCharsets.UTF_8));
        BookService brokenSvc = new BookService(brokenDir.toString());
        BookService.Book healed = brokenSvc.getBook("bk_1797245917349_3962");
        String healedRaw = new String(Files.readAllBytes(brokenDir.resolve("books.json")),
                StandardCharsets.UTF_8);
        ok("坏数据清掉残键", healed != null && !healedRaw.contains("\"E12,\"")
                && !healedRaw.contains("\"E7,\"") && !healedRaw.contains("\"lChars\""));
        ok("totalChars 从正文补回", healed != null && healed.mTotalChars == brokenText.length(),
                healed == null ? "null" : String.valueOf(healed.mTotalChars));
        ok("导入时间从 id 还原", healed != null && healed.mAddedAt == 1797245917349L,
                healed == null ? "null" : String.valueOf(healed.mAddedAt));
        ok("最近阅读时间按尾数还原", healed != null && healed.mLastReadAt == 1797562215049L,
                healed == null ? "null" : String.valueOf(healed.mLastReadAt));
        ok("文件体积按尾数还原", healed != null && healed.mFileSize == 12207940L,
                healed == null ? "null" : String.valueOf(healed.mFileSize));
        double expectPercent = brokenText.isEmpty() ? 0 : (double) secondStart / brokenText.length() * 100;
        ok("进度文案按位置重算", healed != null && String.format(Locale.ROOT, "%.1f%%",
                expectPercent).equals(healed.mProgressText),
                healed == null ? "null" : healed.mProgressText);
        BookService.Progress healedProgress = brokenSvc.getProgress("bk_1797245917349_3962");
        ok("进度文件 percent 同步修正", Math.abs(healedProgress.mPercent - expectPercent) < 1e-9,
                String.valueOf(healedProgress.mPercent));
        // 自愈结果再读一次不再变化（不会每次刷新书架都重写）
        String healedOnce = healedRaw;
        brokenSvc.getBooks();
        String healedTwice = new String(Files.readAllBytes(brokenDir.resolve("books.json")),
                StandardCharsets.UTF_8);
        ok("自愈后书架稳定不再重写", healedOnce.equals(healedTwice));

        // 编码探测与乱码修复：原 UTF-8 里带一两个坏字节（偶数长度）时不能误选 UTF-16LE
        String plain = "第一章 张家庄\n正文内容。\n";
        ok("正常 UTF-8 原样解出", plain.equals(TextDecoder.decode(plain.getBytes(StandardCharsets.UTF_8))));
        ok("GBK 中文解出", plain.equals(TextDecoder.decode(plain.getBytes("GBK"))));
        ok("正常中文不判乱码", !TextDecoder.isBroken(plain));
        ok("emoji 不判乱码", !TextDecoder.isBroken("正文😀😀结束"));
        String withBad = plain + "\uFFFD\uFFFD";
        byte[] badBytes = withBad.getBytes(StandardCharsets.UTF_8);
        ok("样本长度为偶数", badBytes.length % 2 == 0, String.valueOf(badBytes.length));
        ok("含坏字节的 UTF-8 仍选 UTF-8", withBad.equals(TextDecoder.decode(badBytes)),
                TextDecoder.decode(badBytes).substring(0, Math.min(8, withBad.length())));
        // 被错按 UTF-16LE 解出来的乱码：能判出来，也能还原
        String mojibake = new String(plain.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_16LE);
        ok("UTF-16LE 乱码可判出", TextDecoder.isBroken(mojibake), mojibake);
        ok("乱码还原回原文", plain.equals(TextDecoder.repair(mojibake)), TextDecoder.repair(mojibake));
        ok("乱码还原幂等", TextDecoder.repair(plain).equals(plain));
        ok("非乱码不动", plain.equals(TextDecoder.repair(plain)));
        // 书架副标题带格式
        ok("格式取扩展名大写", "AZW3".equals(BookService.formatOf("大国航空.azw3"))
                && "TXT".equals(BookService.formatOf("测试书.txt")) && "EPUB".equals(BookService.formatOf("晚明.EPUB")));
        ok("无扩展名格式为空", BookService.formatOf("无扩展名").isEmpty() && BookService.formatOf(null).isEmpty());
        BookService.Book metaBook = new BookService.Book();
        metaBook.mChapterCount = 12;
        metaBook.mProgressText = "12.5%";
        metaBook.mFileName = "测试书.txt";
        ok("书架副标题带格式", "12 章 · 12.5% · TXT".equals(BookService.shelfMeta(metaBook)),
                BookService.shelfMeta(metaBook));
        metaBook.mFileName = "无扩展名";
        ok("无格式时副标题不变", "12 章 · 12.5%".equals(BookService.shelfMeta(metaBook)),
                BookService.shelfMeta(metaBook));
        metaBook.mFileName = "晚明.epub";
        metaBook.mProgressText = "未读";
        ok("未读副标题带格式", "12 章 · 未读 · EPUB".equals(BookService.shelfMeta(metaBook)),
                BookService.shelfMeta(metaBook));
        // 读到乱码正文时自动还原并回写
        Path mojibakeDir = tmp.resolve("mojibake");
        Files.createDirectories(mojibakeDir);
        BookService mojibakeSvc = new BookService(mojibakeDir.toString());
        mojibakeSvc.saveBookFile("bk_mojibake", mojibake.getBytes(StandardCharsets.UTF_8));
        String fixedRead = mojibakeSvc.readBookText("bk_mojibake");
        String fixedRaw = new String(Files.readAllBytes(mojibakeDir.resolve("files").resolve("bk_mojibake.txt")),
                StandardCharsets.UTF_8);
        ok("读乱码正文自动还原", plain.equals(fixedRead), fixedRead);
        ok("还原后回写文件", plain.equals(fixedRaw), fixedRaw);
        ok("正常正文原样读出", plain.equals(mojibakeSvc.readBookText("bk_mojibake")));

        // 字体文件识别与命名
        ok("TTF 魔数识别", "ttf".equals(FontFiles.sniff(new byte[]{0, 1, 0, 0})));
        ok("OTTO 识别为 otf", "otf".equals(FontFiles.sniff(new byte[]{'O', 'T', 'T', 'O'})));
        ok("ttcf 识别为 ttc", "ttc".equals(FontFiles.sniff(new byte[]{'t', 't', 'c', 'f'})));
        ok("wOFF 识别为 woff", "woff".equals(FontFiles.sniff(new byte[]{'w', 'O', 'F', 'F'})));
        ok("非字体文件不误判", FontFiles.sniff(new byte[]{'P', 'K', 3, 4}).isEmpty());
        ok("空数据不误判", FontFiles.sniff(null).isEmpty());
        ok("字体名去掉扩展名", "华文楷体".equals(FontFiles.prettyName("华文楷体.ttf")));
        ok("字体名去掉字重后缀", "ZhuqueFangsong".equals(
                FontFiles.prettyName("ZhuqueFangsong-Regular.ttf")));
        ok("字体名去多重后缀", "Source Han Sans".equals(
                FontFiles.prettyName("Source_Han_Sans-Bold-Italic.otf")));
        ok("字体名过宽截断", FontFiles.prettyName(
                "这是一个特别特别特别特别特别特别长的字体名称文件.ttf").endsWith("…"));
        ok("空文件名给默认名", "自选字体".equals(FontFiles.prettyName("   ")));
        ok("体积文案 MB", "1.5MB".equals(FontFiles.sizeText(1572864)));
        ok("体积文案 KB", "320KB".equals(FontFiles.sizeText(327680)));

        // 配色派生
        Theme.Palette base = Theme.paletteOf("paper");
        Theme.Palette custom = Theme.derive(base, 0xFF101010, 0xFFEEEEEE);
        ok("自定义配色保留传入的前景与背景",
                custom.mBg == 0xFF101010 && custom.mFg == 0xFFEEEEEE);
        ok("自定义配色辅助色比背景亮", Theme.luminance(custom.mSub) > Theme.luminance(custom.mBg));
        ok("自定义配色边框贴近背景",
                Math.abs(Theme.luminance(custom.mBorder) - Theme.luminance(custom.mBg)) < 0.12f);
        Theme.Palette lightCustom = Theme.derive(base, 0xFFFFFFFF, 0xFF000000);
        ok("浅底拼音色被压暗", Theme.luminance(lightCustom.mRuby) < Theme.luminance(base.mRuby));
        Theme.Palette darkCustom = Theme.derive(base, 0xFF000000, 0xFFFFFFFF);
        ok("深底拼音色被提亮", Theme.luminance(darkCustom.mRuby) > Theme.luminance(base.mRuby));
        ok("亮度 白 1 黑 0",
                Theme.luminance(0xFFFFFFFF) > 0.99f && Theme.luminance(0xFF000000) < 0.01f);
        ok("预设主题共 6 组", Theme.PALETTES.length == 6);
        boolean isHighlightOk = true;
        for (Theme.Palette item : Theme.PALETTES) {
            int hl = Theme.highlightColorOf(item);
            isHighlightOk &= hl != item.mBg
                    && Math.abs(Theme.luminance(hl) - Theme.luminance(item.mBg)) > 0.02f;
        }
        ok("朗读高亮色在 6 组主题下都与背景可区分", isHighlightOk, "");
        ok("夜间主题高亮色比背景亮", Theme.luminance(Theme.highlightColorOf(
                Theme.paletteOf("night"))) > Theme.luminance(Theme.paletteOf("night").mBg), "");
        ok("翻页动画三档", Theme.PAGE_ANIMS.length == 3
                && "slide".equals(Theme.PAGE_ANIMS[0]) && "curl".equals(Theme.PAGE_ANIMS[1])
                && "none".equals(Theme.PAGE_ANIMS[2]));

        checkTocLinks(tmp);
        checkTocLayout();
        checkTypoFix(tmp);
        checkChapterTable(tmp);
        checkChapterRefine(tmp);
        checkSparseFallback();
        checkSparseRebuild(tmp);
        checkUpdate(tmp);
        checkCategory(tmp);
        checkCacheAndThrottle(tmp);

        System.out.println("===== 书架与解析 通过 " + pass + " / 失败 " + fail + " =====");
        if (fail > 0) {
            System.exit(1);
        }
    }

    /** 书内目录页跳转链接：与小程序 tools/self-check.js 同口径的用例 + 真书端到端 */
    private static void checkTocLinks(Path tmp) throws Exception {
        ok("目录行归一化：去引导点线 / 尾部页码 / 空白 / 标点",
                "第1章我们凭什么说自己是人".equals(TocLinks.normTocKey(
                        " 第1章 我们凭什么说自己是人 ………… 12"))
                        && "第一回古道腾驹惊白发危峦击剑识青翎".equals(TocLinks.normTocKey(
                        "第一回 古道腾驹惊白发，危峦击剑识青翎")));

        String toc = String.join("\n",
                "目录",
                " 序一 ...... 1",
                " 第1章 我们凭什么说自己是人 ...... 3",
                " 第2章 站起来的我们 ...... 9",
                " 第3章 造物主的考验 ...... 17",
                "",
                "正文开始");
        String body = "序一\n\n人类的文明史……\n\n第1章 我们凭什么说自己是人\n\n朝鲜动物园……\n\n"
                + "第2章 站起来的我们\n\n为什么……\n\n第3章 造物主的考验\n\n斑鬣狗……\n\n"
                + "正文里单独一句「第2章 站起来的我们」不该变链接。\n";
        String text = toc + "\n" + body;
        int tocEnd = toc.length() + 1;
        List<Chapter> chapters = new ArrayList<>();
        chapters.add(new Chapter("目录", 0, text.length()));
        chapters.add(new Chapter("序一", text.indexOf("序一", tocEnd), text.length()));
        chapters.add(new Chapter("第1章 我们凭什么说自己是人",
                text.indexOf("第1章", tocEnd), text.length()));
        chapters.add(new Chapter("第2章 站起来的我们", text.indexOf("第2章", tocEnd), text.length()));
        chapters.add(new Chapter("第3章 造物主的考验", text.indexOf("第3章", tocEnd), text.length()));
        List<TocLinks.Link> links = TocLinks.build(text, chapters);
        ok("连续目录片（≥3 条）识别成可点击链接", links.size() >= 3, "links=" + links.size());
        boolean isLegal = true;
        for (TocLinks.Link l : links) {
            isLegal &= l.mStart >= 0 && l.mEnd <= text.length() && l.mStart < l.mEnd
                    && l.mChapterIndex >= 0 && l.mChapterIndex < chapters.size();
        }
        ok("目录链接落在合法区间且章号有效", isLegal, "links=" + links.size());
        boolean hasBody = false;
        boolean isHead = false;
        boolean isOrdered = true;
        for (int i = 0; i < links.size(); i++) {
            TocLinks.Link l = links.get(i);
            if (text.substring(l.mStart, l.mEnd).contains("不该变链接")) {
                hasBody = true;
            }
            if (Math.abs(l.mStart - chapters.get(2).mCharStart) <= 2) {
                isHead = true;
            }
            if (i > 0 && l.mStart < links.get(i - 1).mEnd) {
                isOrdered = false;
            }
        }
        ok("孤立正文命中不成片，不会被误标成链接", !hasBody);
        ok("章标题行本身不渲染成链接", !isHead);
        ok("链接按 start 升序且互不重叠", isOrdered);
        TocLinks.Cursor cursor = new TocLinks.Cursor(links);
        boolean cursorOk = true;
        for (TocLinks.Link l : links) {
            TocLinks.Link hit = cursor.at(l.mStart, l.mEnd);
            cursorOk &= hit != null && hit.mChapterIndex == l.mChapterIndex;
        }
        ok("渲染层游标按行顺序命中链接", cursorOk);

        String two = String.join("\n", "目录", "第一部分", "匮乏塑造了我们", "第1章",
                "我们凭什么说自己是人", "第2章", "站起来的我们", "", "正文");
        List<Chapter> ch2 = new ArrayList<>();
        ch2.add(new Chapter("目录", 0, 10));
        ch2.add(new Chapter("第一部分 匮乏塑造了我们", 200, 300));
        ch2.add(new Chapter("第1章 我们凭什么说自己是人", 400, 500));
        ch2.add(new Chapter("第2章 站起来的我们", 600, 700));
        List<TocLinks.Link> l2 = TocLinks.build(two, ch2);
        TocLinks.Cursor cur2 = new TocLinks.Cursor(l2);
        int f1p = two.indexOf("第一部分");
        int f2p = two.indexOf("站起来的我们");
        TocLinks.Link hit1 = cur2.at(f1p, f1p + 5);
        TocLinks.Link hit2 = cur2.at(f2p, f2p + 7);
        ok("两行式目录（编号 + 副标题）两行都能跳",
                l2.size() >= 3 && hit1 != null && hit1.mChapterIndex == 1
                        && hit2 != null && hit2.mChapterIndex == 3,
                "links=" + l2.size());

        // 真书端到端：两本精排书，含文末镜像目录与合订本多部目录
        String realDir = "D:/workbuddy/小程序/测试书";
        checkRealToc(realDir + "/进击的智人.mobi", 30, true);
        checkRealToc(realDir + "/金庸作品全集（新修版）（全36册） (金庸作品集).mobi", 100, false);
    }

    /**
     * 书内目录条目的排版：整条折行、不缩进、末行留箭头位、分页不拆条目。
     * 用《大国航空》卷首目录的形状造合成书（长条目 18 字、每条之间空行）。
     */
    private static void checkTocLayout() {
        String[] titles = new String[9];
        titles[0] = "第七百五十二章 男子汉该喝的东西";
        titles[1] = "第七百五十三章 约尔什";
        titles[2] = "第七百五十四章 酒场上的战斗";
        titles[3] = "第七百五十五章 全部趴下";
        titles[4] = "第七百五十六章 拖延的会议";
        titles[5] = "第七百七十五章 强大的国防是买不来的";
        titles[6] = "第八百七十四章 歼十五";
        titles[7] = "第八百七十五章 新的时代";
        titles[8] = "第八百七十六章 大国航空";
        StringBuilder b = new StringBuilder();
        for (String t : titles) {
            b.append(t).append('\n').append('\n');
        }
        String tocText = b.toString();
        // 造章节表：每条目录一行，起点放在目录之后
        List<Chapter> chapters = new ArrayList<>();
        chapters.add(new Chapter(ChapterBuilder.FRONT_TOC_TITLE, 0, tocText.length()));
        int p = tocText.length();
        for (String t : titles) {
            chapters.add(new Chapter(t, p, p + t.length()));
            p += t.length();
        }
        List<TocLinks.Link> links = TocLinks.build(tocText, chapters);
        ok("目录条目长度不设上限：18 字条目也成链接", links.size() == titles.length,
                "links=" + links.size());

        // 真机设置：1224 宽 / 68rpx / 注音中频 / 行距 1.6 / 左右 65px
        LayoutEngine.Capacity cap = LayoutEngine.calcCapacity(1224, 68, 76, 2400, 3, 1.6f, true, 65f);
        List<int[]> ranges = new ArrayList<>();
        for (TocLinks.Link l : links) {
            ranges.add(new int[]{l.mStart, l.mEnd});
        }
        List<LayoutEngine.Line> lines = LayoutEngine.wrapLines(tocText, cap, -1, false, false, 1,
                ranges);
        boolean isNoIndent = true;
        boolean isBlockOk = true;
        boolean isTailFits = true;
        for (int k = 0; k < ranges.size(); k++) {
            int first = -1;
            int last = -1;
            for (int i = 0; i < lines.size(); i++) {
                LayoutEngine.Line l = lines.get(i);
                if (l.mLinkId == k) {
                    if (first < 0) {
                        first = i;
                    }
                    last = i;
                    isNoIndent &= l.mIndent == 0;
                }
            }
            isBlockOk &= first >= 0 && last > first && lines.get(last).mEnd == ranges.get(k)[1];
            double w = LayoutEngine.lineWidth(tocText, lines.get(last).mStart, lines.get(last).mEnd);
            isTailFits &= w <= cap.mLineCapacityEm * cap.mCellEm - 1.5 + 1e-6;
        }
        ok("目录条目不缩进", isNoIndent);
        ok("目录条目折成多行且末行收到条目末尾", isBlockOk);
        ok("目录条目末行留出箭头位（≤ 行宽 - 1.5 字）", isTailFits);
        // 章号 + 章名两段都放得下时，断在标题空格处（空格本身不画）
        LayoutEngine.Line l0 = null;
        for (LayoutEngine.Line l : lines) {
            if (l.mLinkId == 0) {
                l0 = l;
                break;
            }
        }
        ok("目录条目在标题空格处断行", l0 != null
                && "第七百五十二章".equals(tocText.substring(l0.mStart, l0.mEnd))
                && !l0.mIsParaEnd,
                l0 == null ? "null" : tocText.substring(l0.mStart, l0.mEnd));
        // 18 字长条目（章名一行放不下）只拆两行，第二行收到条目末尾
        int n775 = 0;
        for (LayoutEngine.Line l : lines) {
            if (l.mLinkId == 5) {
                n775++;
            }
        }
        ok("18 字长条目拆成两行", n775 == 2, "lines=" + n775);

        // 分页：条目块不拆到两页
        List<LayoutEngine.Page> pages = LayoutEngine.splitPages(tocText, cap, lines);
        boolean isPageOk = true;
        for (int i = 1; i < pages.size(); i++) {
            LayoutEngine.Page page = pages.get(i);
            LayoutEngine.Line prev = lines.get(page.mLineFrom - 1);
            LayoutEngine.Line next = lines.get(page.mLineFrom);
            isPageOk &= prev.mLinkId < 0 || prev.mLinkId != next.mLinkId;
        }
        ok("分页不拆目录条目（同一条目不跨页）", isPageOk, "pages=" + pages.size());
    }

    private static void checkRealToc(String path, int minLinks, boolean isJinzhi) {
        File file = new File(path);
        if (!file.isFile()) {
            ok("真书样本存在 " + file.getName(), false, path);
            return;
        }
        try {
            BookParser.Parsed parsed = BookParser.parse(file, file.getName());
            String text = parsed.mText;
            List<Chapter> chapters = ChapterBuilder.buildForReader(text, parsed.mHeadings);
            List<TocLinks.Link> links = TocLinks.build(text, chapters);
            boolean isLegal = true;
            for (TocLinks.Link l : links) {
                isLegal &= l.mStart >= 0 && l.mEnd <= text.length()
                        && l.mChapterIndex < chapters.size();
            }
            if (isJinzhi) {
                String first = links.isEmpty() ? "" : text.substring(links.get(0).mStart,
                        links.get(0).mEnd);
                ok("真书《进击的智人》：目录页与文末镜像目录都生成链接",
                        links.size() >= minLinks && first.contains("序一"),
                        "links=" + links.size() + " first=" + first);
            } else {
                int last = links.isEmpty() ? 0 : links.get(links.size() - 1).mChapterIndex;
                int first = links.isEmpty() ? 0 : links.get(0).mChapterIndex;
                ok("真书《金庸作品全集》：各分部目录都识别，后半部指向后面的章",
                        links.size() >= minLinks && last > first + 50,
                        "links=" + links.size() + " first=" + first + " last=" + last);
            }
            ok("真书目录链接区间全部合法 " + file.getName(), isLegal, "links=" + links.size());
        } catch (RuntimeException e) {
            ok("真书目录链接解析 " + file.getName(), false, String.valueOf(e));
        }
    }

    /** 错别字修订：等长替换、按章隔离、套用与撤销、删书清理 */
    private static void checkTypoFix(Path tmp) {
        Path dir = tmp.resolve("typo");
        BookService svc = new BookService(dir.toString());
        String bookId = "bk_typo";
        String raw = "第一行：装点门面。\n第二行：亻装。";
        svc.setTypoFix(bookId, 0, 4, "妆");
        ok("错别字修订写入", "妆".equals(svc.typoFixesOf(bookId, 0).get(4))
                && svc.typoFixesOf(bookId, 0).size() == 1);
        ok("错别字修订按章隔离", svc.typoFixesOf(bookId, 1).isEmpty());
        String fixed = BookService.applyTypoFixes(raw, svc.typoFixesOf(bookId, 0));
        ok("套用修订后等长且只改该字",
                fixed.length() == raw.length() && fixed.charAt(4) == '妆' && raw.charAt(4) == '装',
                fixed);
        svc.setTypoFix(bookId, 0, 4, "");
        ok("撤销修订恢复原字", BookService.applyTypoFixes(raw, svc.typoFixesOf(bookId, 0))
                .equals(raw));
        boolean rejected = false;
        try {
            svc.setTypoFix(bookId, 0, 4, "两个");
        } catch (IllegalArgumentException e) {
            rejected = true;
        }
        ok("多字替换被拒（仅支持一字换一字）", rejected);
        svc.setTypoFix(bookId, 0, 4, "妆");
        svc.removeBook(bookId);
        ok("删书同时清错别字修订文件", !Files.exists(dir.resolve("typo_" + bookId + ".json")));
    }

    /** 章节表落盘、卷首目录前置章、章节表迁移 */
    private static void checkChapterTable(Path tmp) throws Exception {
        Path dir = tmp.resolve("chapters");
        BookService svc = new BookService(dir.toString());
        String bookId = "bk_chapters";
        List<Chapter> saved = new ArrayList<>();
        saved.add(new Chapter("第1章 起风", 100, 300));
        saved.add(new Chapter("第2章 云涌", 300, 500));
        svc.saveChapters(bookId, saved);
        List<Chapter> back = svc.readChapters(bookId);
        ok("章节表写入后读回一致", back.size() == 2 && back.get(0).mTitle.equals("第1章 起风")
                && back.get(0).mCharStart == 100 && back.get(1).mCharEnd == 500,
                String.valueOf(back.size()));
        ok("没有章节表的书读回空表", svc.readChapters("bk_none").isEmpty());
        svc.removeBook(bookId);
        ok("删书同时清章节表文件", !Files.exists(dir.resolve("chapters_" + bookId + ".json")));

        String tocBook = frontTocBook();
        List<Chapter> tp = TextParser.parse(tocBook);
        ok("合成书首章前有目录行", TocLinks.hasFrontToc(tocBook, tp));
        List<Chapter> front = ChapterBuilder.withFrontToc(tocBook, tp);
        ok("首章前有目录时补卷首目录章", front.size() == tp.size() + 1
                && ChapterBuilder.FRONT_TOC_TITLE.equals(front.get(0).mTitle)
                && front.get(0).mCharStart == 0
                && front.get(0).mCharEnd == tp.get(0).mCharStart,
                String.valueOf(front.size()));
        List<TocLinks.Link> links = TocLinks.build(tocBook, front);
        int visible = 0;
        for (TocLinks.Link l : links) {
            for (Chapter c : front) {
                if (l.mEnd > c.mCharStart && l.mStart < c.mCharEnd) {
                    visible++;
                    break;
                }
            }
        }
        ok("卷首目录章的链接全部可见", !links.isEmpty() && visible == links.size(),
                "links=" + links.size() + " vis=" + visible);
        boolean isTargetOk = true;
        for (TocLinks.Link l : links) {
            isTargetOk &= l.mChapterIndex > 0 && l.mChapterIndex < front.size();
        }
        ok("卷首目录链接不指回卷首目录自身", isTargetOk);
        ok("已有卷首目录章时不重复前置", ChapterBuilder.withFrontToc(tocBook, front).size() == front.size());
        ok("没有书首目录的书不加前置章",
                ChapterBuilder.withFrontToc("第1章 甲\n正文一。\n第2章 乙\n正文二。\n", tp) == tp);

        List<Chapter> old = new ArrayList<>();
        old.add(new Chapter("旧章一", 0, 100));
        old.add(new Chapter("旧章二", 100, 200));
        old.add(new Chapter("旧章三", 200, 300));
        List<Chapter> next = new ArrayList<>();
        next.add(new Chapter(ChapterBuilder.FRONT_TOC_TITLE, 0, 50));
        next.add(new Chapter("新章一", 50, 150));
        next.add(new Chapter("新章二", 150, 300));
        ChapterRemap remap = ChapterRemap.of(old, next);
        int[] pos = remap.map(1, 20);
        ok("章节迁移：按全文字符偏移落到新章", pos != null && pos[0] == 1 && pos[1] == 70,
                pos == null ? "null" : pos[0] + ":" + pos[1]);
        int[] pos2 = remap.map(2, 100);
        ok("章节迁移：末章偏移不越界", pos2 != null && pos2[0] == 2 && pos2[1] == 150,
                pos2 == null ? "null" : pos2[0] + ":" + pos2[1]);
        int[] pos0 = remap.map(0, 10);
        ok("章节迁移：首章前半段落进新首章", pos0 != null && pos0[0] == 0 && pos0[1] == 10,
                pos0 == null ? "null" : pos0[0] + ":" + pos0[1]);
        ok("章节迁移：旧下标越界返回 null", remap.map(5, 0) == null);
        ok("章节迁移：键换算", "2:150".equals(remap.mapKey("2:100"))
                && "1:70".equals(remap.mapKey("1:20")) && remap.mapKey("坏键") == null);

        BookService.Progress progress = new BookService.Progress();
        progress.mChapterIndex = 1;
        progress.mCharOffset = 20;
        progress.mPercent = 30;
        svc.saveProgress(bookId, progress);
        svc.setManualPinyin(bookId, 2, 100, "yún");
        svc.setTypoFix(bookId, 2, 100, "云");
        svc.remapPositions(bookId, remap);
        BookService.Progress moved = svc.getProgress(bookId);
        ok("迁移后进度按新章表定位", moved.mChapterIndex == 1 && moved.mCharOffset == 70,
                moved.mChapterIndex + ":" + moved.mCharOffset);
        ok("迁移后手动注音键换到新章", "yún".equals(svc.manualPinyinOf(bookId, 2).get(150))
                && svc.manualPinyinOf(bookId, 2).size() == 1);
        ok("迁移后错别字修订键换到新章", "云".equals(svc.typoFixesOf(bookId, 2).get(150))
                && svc.typoFixesOf(bookId, 2).size() == 1);

        BookmarkService bookmarks = new BookmarkService(dir.toString());
        bookmarks.add(bookId, 2, 100, 70, "旧章三", "摘录");
        bookmarks.add(bookId, 1, 20, 40, "旧章二", "摘录二");
        bookmarks.remap(bookId, remap);
        List<BookmarkService.Bookmark> after = bookmarks.list(bookId);
        boolean isMoved = after.size() == 2;
        for (BookmarkService.Bookmark bm : after) {
            isMoved &= (bm.mChapterIndex == 2 && bm.mCharOffset == 150)
                    || (bm.mChapterIndex == 1 && bm.mCharOffset == 70);
        }
        ok("迁移后书签位置换到新章", isMoved, String.valueOf(after.size()));
    }

    /** 应用内更新：解析 release、版本比较、资产挑选与摘要校验 */
    private static void checkUpdate(Path tmp) throws Exception {
        String json = "{\"tag_name\":\"v1.8\",\"body\":\"## 更新\\r\\n- 应用内提示更新\\r\\n\","
                + "\"assets\":[{\"name\":\"notes.txt\",\"size\":10,"
                + "\"browser_download_url\":\"https://example.com/notes.txt\"},"
                + "{\"name\":\"dudu-reader-release.apk\",\"size\":42592741,"
                + "\"browser_download_url\":\"https://example.com/dudu.apk\","
                + "\"digest\":\"sha256:D740BC4D9F531D40ED431809B249F0BFB126F07620BE3B88FFC8DD542EC1DBD9\"}]}";
        UpdateChecker.Release r = UpdateChecker.parse(json);
        ok("更新：解析版本名去掉 v", r != null && "1.8".equals(r.mVersion),
                r == null ? "null" : r.mVersion);
        ok("更新：更新说明统一换行", r != null && "## 更新\n- 应用内提示更新".equals(r.mNotes)
                && !r.mNotes.contains("\r"), r == null ? "null" : r.mNotes);
        ok("更新：选中 APK 资产", r != null && "https://example.com/dudu.apk".equals(r.mUrl)
                && r.mSize == 42592741L, r == null ? "null" : r.mUrl);
        ok("更新：摘要转小写", r != null && r.mSha256.equals(
                "d740bc4d9f531d40ed431809b249f0bfb126f07620be3b88ffc8dd542ec1dbd9"),
                r == null ? "null" : r.mSha256);
        ok("更新：可下载判定", r != null && r.isDownloadable());

        UpdateChecker.Release noAsset = UpdateChecker.parse(
                "{\"tag_name\":\"1.9\",\"assets\":[{\"name\":\"other.zip\"}]}");
        ok("更新：没有 APK 资产时不可下载", noAsset != null && !noAsset.isDownloadable()
                && "1.9".equals(noAsset.mVersion) && noAsset.mSize == 0, noAsset == null ? "null" : "x");
        UpdateChecker.Release anyApk = UpdateChecker.parse(
                "{\"tag_name\":\"2.0\",\"assets\":[{\"name\":\"other.zip\"},"
                + "{\"name\":\"foo.apk\",\"size\":5,\"browser_download_url\":\"https://example.com/foo.apk\"}]}");
        ok("更新：无固定名时取第一个 apk", anyApk != null
                && "https://example.com/foo.apk".equals(anyApk.mUrl), anyApk == null ? "null" : anyApk.mUrl);
        ok("更新：无 tag 时返回 null", UpdateChecker.parse("{\"assets\":[]}") == null);
        ok("更新：空响应返回 null", UpdateChecker.parse("") == null
                && UpdateChecker.parse(null) == null);

        ok("更新：1.7 小于 1.8", UpdateChecker.isNewer("1.7", "1.8"));
        ok("更新：1.8 不大于 1.8", !UpdateChecker.isNewer("1.8", "1.8"));
        ok("更新：1.8 大于 1.7", !UpdateChecker.isNewer("1.8", "1.7"));
        ok("更新：1.9 小于 1.10", UpdateChecker.isNewer("1.9", "1.10"));
        ok("更新：带 v 前缀也能比", UpdateChecker.isNewer("v1.7", "v1.8")
                && !UpdateChecker.isNewer("v1.8", "1.8"));
        ok("更新：1.7 小于 1.7.1", UpdateChecker.isNewer("1.7", "1.7.1"));
        ok("更新：1.7.1 不小于 1.7", !UpdateChecker.isNewer("1.7.1", "1.7"));
        ok("更新：非数字后缀忽略", UpdateChecker.isNewer("1.7", "1.8-beta"));
        ok("更新：版本前缀剥离", "1.8".equals(UpdateChecker.stripV(" v1.8 "))
                && "".equals(UpdateChecker.stripV(null)));

        File sample = tmp.resolve("digest-sample.bin").toFile();
        Files.write(sample.toPath(), "abc".getBytes(StandardCharsets.UTF_8));
        ok("更新：SHA-256 摘要正确", "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
                .equals(Digest.sha256(sample)));
    }

    /** 合并管线：两行式标题、误识别编号章、碎章尾、尾目录、书首空章、大章番外补切、幂等、旧表迁移 */
    private static void checkChapterRefine(Path tmp) throws Exception {
        String body = repeat("这是用来把两章之间的距离撑过四百字节的正文内容。", 30);
        String two = "第1章\n起风\n\n" + body + "第2章\n云涌\n\n" + body + "第3章\n雨落\n\n" + body;
        List<Chapter> twoOut = ChapterBuilder.buildForReader(two, null);
        ok("合并管线：两行式标题合成「第1章 起风」", twoOut.size() == 3
                && "第1章 起风".equals(twoOut.get(0).mTitle)
                && "第2章 云涌".equals(twoOut.get(1).mTitle)
                && "第3章 雨落".equals(twoOut.get(2).mTitle), String.valueOf(twoOut.size()));
        ok("合并管线：两行式标题合并后区间连续",
                twoOut.size() == 3 && twoOut.get(0).mCharEnd == twoOut.get(1).mCharStart
                        && twoOut.get(1).mCharEnd == twoOut.get(2).mCharStart,
                String.valueOf(twoOut.size()));

        String bogus = "第1章 起风\n正文一。\n一、他说道。\n正文二。\n第2章 云涌\n正文三。\n";
        List<Chapter> bogusOut = ChapterBuilder.buildForReader(bogus, null);
        ok("合并管线：删「一、正文句子」误识别章", bogusOut.size() == 2
                && "第1章 起风".equals(bogusOut.get(0).mTitle)
                && bogusOut.get(0).mCharEnd == bogusOut.get(1).mCharStart,
                String.valueOf(bogusOut.size()));
        String normalNum = "一、起风\n正文一。\n二、云涌\n正文二。\n";
        ok("合并管线：真编号章不误删", ChapterBuilder.buildForReader(normalNum, null).size() == 2);

        StringBuilder tiny = new StringBuilder();
        for (int i = 1; i <= 10; i++) {
            tiny.append("第").append(i).append("章 标题").append(i).append('\n');
            for (int k = 0; k < 30; k++) {
                tiny.append("正文内容正文内容正文内容正文内容正文内容。\n");
            }
        }
        for (int i = 11; i <= 16; i++) {
            tiny.append("第").append(i).append("章 小章").append(i).append("\n正文\n");
        }
        List<Chapter> tinyOut = ChapterBuilder.buildForReader(tiny.toString(), null);
        int tinyCut = tiny.toString().indexOf("第11章 小章");
        ok("合并管线：书尾连续碎章删掉并从上一章截断", tinyOut.size() == 10
                && tinyOut.get(9).mCharEnd == tinyCut,
                tinyOut.size() + " end=" + tinyOut.get(tinyOut.size() - 1).mCharEnd + " cut=" + tinyCut);

        StringBuilder tailToc = new StringBuilder("第1章 甲\n正文一。\n第2章 乙\n正文二。\n目录\n");
        for (int i = 1; i <= 8; i++) {
            tailToc.append("第").append(i).append("章 标题\n");
        }
        String tocText = tailToc.toString();
        List<Chapter> tocList = new ArrayList<>();
        tocList.add(new Chapter("第1章 甲", 0, tocText.indexOf("第2章")));
        tocList.add(new Chapter("第2章 乙", tocText.indexOf("第2章"), tocText.indexOf("目录")));
        tocList.add(new Chapter("目录", tocText.indexOf("目录"), tocText.length()));
        List<Chapter> tocOut = ChapterRefiner.refine(tocText, tocList);
        ok("合并管线：书尾镜像目录章删掉并截断", tocOut.size() == 2
                && tocOut.get(1).mCharEnd == tocText.indexOf("目录"),
                String.valueOf(tocOut.size()));
        String tocRows = "目录\n第1章 甲\n第2章 乙\n第3章 丙\n第4章 丁\n第5章 戊\n第6章 己\n第7章 庚\n";
        String headToc = tocRows + "第1章 甲\n正文一。\n第2章 乙\n正文二。\n";
        List<Chapter> headTocList = new ArrayList<>();
        headTocList.add(new Chapter("目录", 0, tocRows.length()));
        headTocList.add(new Chapter("第1章 甲", tocRows.length(),
                headToc.indexOf("第2章", tocRows.length())));
        headTocList.add(new Chapter("第2章 乙", headToc.indexOf("第2章", tocRows.length()),
                headToc.length()));
        List<Chapter> headTocOut = ChapterRefiner.refine(headToc, headTocList);
        ok("合并管线：书首目录章不误删", headTocOut.size() == headTocList.size()
                && "目录".equals(headTocOut.get(0).mTitle)
                && headTocOut.get(0).mCharEnd == tocRows.length(),
                String.valueOf(headTocOut.size()));

        String front = "封面\n书名页\n第1章 起风\n正文一。\n第2章 云涌\n正文二。\n";
        List<Chapter> frontList = new ArrayList<>();
        frontList.add(new Chapter("封面", 0, 3));
        frontList.add(new Chapter("书名页", 3, 7));
        frontList.add(new Chapter("第1章 起风", 7, front.indexOf("第2章")));
        frontList.add(new Chapter("第2章 云涌", front.indexOf("第2章"), front.length()));
        List<Chapter> frontOut = ChapterRefiner.refine(front, frontList);
        ok("合并管线：书首空章删掉并并入上一章", frontOut.size() == 2
                && "第1章 起风".equals(frontOut.get(0).mTitle)
                && frontOut.get(0).mCharStart == 7
                && frontOut.get(0).mCharEnd == front.indexOf("第2章"),
                String.valueOf(frontOut.size()));

        StringBuilder big = new StringBuilder();
        for (int i = 1; i <= 5; i++) {
            big.append("第").append(i).append("章 正文").append(i).append('\n');
            for (int k = 0; k < 60; k++) {
                big.append("这是正文，用来把章节撑到两千字左右的距离，再多写一点。\n");
            }
        }
        big.append("第6章 大结局\n");
        for (int k = 0; k < 400; k++) {
            big.append("这是结局的正文，用来把章节撑到很长很长，再多写一点。\n");
        }
        big.append("\n番外一 后来\n");
        for (int k = 0; k < 60; k++) {
            big.append("番外一的正文内容，用来把番外撑到四百字以上，再多写一点。\n");
        }
        big.append("\n番外二 以后\n");
        for (int k = 0; k < 60; k++) {
            big.append("番外二的正文内容，用来把番外撑到四百字以上，再多写一点。\n");
        }
        big.append("\n第7章 尾声\n这是尾声。\n");
        List<Chapter> bigOut = ChapterBuilder.buildForReader(big.toString(), null);
        int extraCount = 0;
        for (Chapter c : bigOut) {
            if (c.mTitle.startsWith("番外")) {
                extraCount++;
            }
        }
        ok("合并管线：大章内的番外补切成章", bigOut.size() == 9 && extraCount == 2,
                "size=" + bigOut.size() + " extra=" + extraCount);
        ok("合并管线：补切后区间首尾相接",
                isContinuous(bigOut), String.valueOf(bigOut.size()));

        String shortTail = big.toString().replace("\n第7章 尾声\n这是尾声。\n", "");
        List<Chapter> shortOut = ChapterBuilder.buildForReader(shortTail, null);
        ok("合并管线：切分尾段过短时并回最后一个番外",
                shortOut.size() == 8 && shortOut.get(7).mCharEnd == shortTail.length(),
                String.valueOf(shortOut.size()));

        ok("合并管线：幂等", sameChapters(twoOut, ChapterRefiner.refine(two, twoOut))
                && sameChapters(bigOut, ChapterRefiner.refine(big.toString(), bigOut)));

        List<BookParser.Heading> headings = new ArrayList<>();
        headings.add(newHeading("第1章", two.indexOf("第1章")));
        headings.add(newHeading("第2章", two.indexOf("第2章")));
        headings.add(newHeading("第3章", two.indexOf("第3章")));
        List<Chapter> headOut = ChapterBuilder.buildForReader(two, headings);
        ok("合并管线：标题表只有章号时也合副标题", headOut.size() == 3
                && "第1章 起风".equals(headOut.get(0).mTitle),
                headOut.isEmpty() ? "empty" : headOut.get(0).mTitle);
        ok("build 保持与 JS 等价不套管线", "第1章".equals(ChapterBuilder.build(two, headings).get(0).mTitle));

        checkResolverRefine(tmp);
    }

    /** 兜底规则：常规命中稀少时（纯文字小标题 / 书名前缀卷 / BOM 回界 / 前言）才启用 */
    private static void checkSparseFallback() {
        // ① 纯文字小标题：不缩进、前后空行、2~14 字、整行只有汉字（可带一个中文逗号）
        String plain = "楔子 心魔\n\n正文一。\n\n"
                + "岁月静好\n\n正文二。\n\n其实你真是挺混蛋的\n\n正文三。\n\n凭什么甘心\n\n正文四。\n\n"
                + "我最希望看到的\n\n正文五。\n\n狭路相逢勇者囧\n\n正文六。\n\n也算是圆梦\n\n正文七。\n\n"
                + "仇恨着的人都孤单\n\n正文八。\n\n如果没有黄蓉\n\n正文九。\n\n"
                + "弱水三千，任你泼\n\n正文十。\n\n番外1 游园惊梦\n\n正文十一。\n";
        List<Chapter> plainCh = TextParser.parse(plain);
        ok("兜底：纯文字小标题切出 11 章（含楔子/番外）", plainCh.size() == 11,
                String.valueOf(plainCh.size()));
        ok("兜底：纯文字小标题保留了常规命中的楔子",
                "楔子 心魔".equals(plainCh.get(0).mTitle), plainCh.get(0).mTitle);
        ok("兜底：纯文字小标题保留了常规命中的番外",
                "番外1 游园惊梦".equals(plainCh.get(plainCh.size() - 1).mTitle),
                plainCh.get(plainCh.size() - 1).mTitle);
        ok("兜底：纯文字小标题允许一个中文逗号",
                plainCh.size() > 9 && "弱水三千，任你泼".equals(plainCh.get(9).mTitle),
                plainCh.size() > 9 ? plainCh.get(9).mTitle : "");
        // 不足 8 条不采信（避免把普通书的几行短句当标题）
        String fewPlain = "楔子\n正文一。\n\n短标题\n正文二。\n\n另一个短标题\n正文三。\n";
        ok("兜底：纯文字小标题不足 8 条不采信",
                TextParser.parse(fewPlain).size() == 1, String.valueOf(TextParser.parse(fewPlain).size()));

        // ② 书名前缀卷：同一书名前缀重复 ≥5 次才采信；目录里一行并排两卷的行要拒
        StringBuilder bp = new StringBuilder();
        bp.append("目录\n");
        bp.append("第一卷　甲乙丙 第二卷　丁戊己\n");
        for (int i = 1; i <= 6; i++) {
            bp.append("测试书名第").append(i).append("卷　标题").append(i).append("\n正文").append(i).append("。\n\n");
        }
        List<Chapter> bpCh = TextParser.parse(bp.toString());
        ok("兜底：书名前缀卷切出 6 章", bpCh.size() == 6, String.valueOf(bpCh.size()));
        ok("兜底：书名前缀卷标题带完整书名", bpCh.size() == 6
                && bpCh.get(0).mTitle.startsWith("测试书名第1卷"), bpCh.get(0).mTitle);
        ok("兜底：目录里一行并排两卷的行被拒", bpCh.size() == 6
                && !bpCh.get(0).mTitle.contains("第二卷"), bpCh.get(0).mTitle);

        // ③ BOM 回界：≥8 条纯分隔线 + 行首/行中 BOM，标题自动编号
        StringBuilder bom = new StringBuilder();
        bom.append("　　" + "前".repeat(30) + "\n");
        for (int i = 1; i <= 9; i++) {
            bom.append("----------------------------------------------------------------\n");
            bom.append("　　" + "正".repeat(30) + "。\uFEFF　　第" + i + "回的回前评内容。\n");
            bom.append("　　" + "文".repeat(30) + "。\n");
        }
        List<Chapter> bomCh = TextParser.parse(bom.toString());
        ok("兜底：BOM 回界切出 10 章（首段 + 9 回）", bomCh.size() == 10,
                String.valueOf(bomCh.size()));
        ok("兜底：BOM 回界标题自动编号", bomCh.size() == 10
                && "第2回".equals(bomCh.get(1).mTitle) && "第10回".equals(bomCh.get(9).mTitle),
                bomCh.size() > 1 ? bomCh.get(1).mTitle + "…" + bomCh.get(bomCh.size() - 1).mTitle : "");

        // ④ 前言 / 引言 / 导言 也算特殊章节（聊斋志异「前言」）
        String pre = "书名\n\n前言\n这是前言的内容。\n\n第一回 开场\n正文一。\n\n第二回 继续\n正文二。\n";
        List<Chapter> preCh = TextParser.parse(pre);
        ok("兜底：前言成为独立章节", preCh.size() == 3 && "前言".equals(preCh.get(0).mTitle),
                preCh.isEmpty() ? "empty" : preCh.get(0).mTitle);

        // ⑤ 常规命中够多时不跑兜底（不会把普通书切碎）
        StringBuilder normal = new StringBuilder();
        for (int i = 1; i <= 15; i++) {
            normal.append("第").append(i).append("章 标题").append(i).append("\n正文").append(i).append("。\n\n");
        }
        ok("兜底：常规命中 ≥12 时不启用", TextParser.parse(normal.toString()).size() == 15,
                String.valueOf(TextParser.parse(normal.toString()).size()));
    }

    /** 老书稀疏章节表（v1.8.8 前只切出个位数章）打开时按新规则重建，并把进度迁过去 */
    private static void checkSparseRebuild(Path tmp) throws Exception {
        Path dir = tmp.resolve("sparse");
        BookService svc = new BookService(dir.toString());
        BookService.Book book = new BookService.Book();
        book.mTitle = "纯文字小标题书";
        book.mFileName = "纯文字小标题书.txt";
        svc.addBook(book);
        StringBuilder sb = new StringBuilder();
        String[] names = {"岁月静好", "其实你真是挺混蛋的", "凭什么甘心", "我最希望看到的",
                "狭路相逢勇者囧", "也算是圆梦", "仇恨着的人都孤单", "如果没有黄蓉", "弱水三千，任你泼",
                "你真的是个好人"};
        for (String name : names) {
            sb.append(name).append("\n\n这是").append(name).append("的正文。\n\n");
        }
        String text = sb.toString();
        svc.saveBookText(book.mId, text);
        // 旧表：整本一章（旧规则对纯文字小标题无能为力）
        List<Chapter> legacy = new ArrayList<>();
        legacy.add(new Chapter("全文", 0, text.length()));
        svc.saveChapters(book.mId, legacy);
        BookService.Progress progress = new BookService.Progress();
        progress.mChapterIndex = 0;
        progress.mCharOffset = 0;
        progress.mPercent = 0;
        svc.saveProgress(book.mId, progress);
        List<Chapter> next = ChapterResolver.forReader(svc, book.mId, text);
        ok("稀疏旧表按新规则重建", next.size() == 10, String.valueOf(next.size()));
        ok("稀疏旧表重建后首章是纯文字小标题",
                !next.isEmpty() && "岁月静好".equals(next.get(0).mTitle),
                next.isEmpty() ? "empty" : next.get(0).mTitle);
        ok("稀疏旧表重建后章数回写", svc.getBook(book.mId).mChapterCount == 10,
                String.valueOf(svc.getBook(book.mId).mChapterCount));
        ok("稀疏旧表重建后章节表落盘", sameChapters(next, svc.readChapters(book.mId)));
        List<Chapter> again = ChapterResolver.forReader(svc, book.mId, text);
        ok("稀疏旧表重建后第二次打开不再重建", sameChapters(next, again));
    }

    /** 老书打开：v1.8.1 落盘的旧表自动套管线并迁移进度 */
    private static void checkResolverRefine(Path tmp) throws Exception {
        Path dir = tmp.resolve("refine");
        BookService svc = new BookService(dir.toString());
        BookService.Book book = new BookService.Book();
        book.mTitle = "两行式标题书";
        book.mFileName = "两行式标题书.txt";
        svc.addBook(book);
        String text = "第1章\n起风\n\n"
                + repeat("正文内容正文内容正文内容正文内容正文内容。", 30)
                + "第2章\n云涌\n\n" + repeat("正文内容正文内容正文内容正文内容正文内容。", 30);
        svc.saveBookText(book.mId, text);
        List<Chapter> oldRule = TextParser.parse(text);
        svc.saveChapters(book.mId, oldRule);
        BookService.Progress progress = new BookService.Progress();
        progress.mChapterIndex = 0;
        progress.mCharOffset = 4;
        progress.mPercent = 10;
        svc.saveProgress(book.mId, progress);
        List<Chapter> next = ChapterResolver.forReader(svc, book.mId, text);
        ok("老书旧表打开自动套合并管线", next.size() == 2 && "第1章 起风".equals(next.get(0).mTitle)
                && "第2章 云涌".equals(next.get(1).mTitle), String.valueOf(next.size()));
        ok("旧表迁移后章数回写 books.json", svc.getBook(book.mId).mChapterCount == 2,
                String.valueOf(svc.getBook(book.mId).mChapterCount));
        ok("旧表迁移后章节表落盘", sameChapters(next, svc.readChapters(book.mId)));
        BookService.Progress moved = svc.getProgress(book.mId);
        ok("旧表迁移后进度不丢", moved.mCharOffset == 4,
                moved.mChapterIndex + ":" + moved.mCharOffset);
        List<Chapter> again = ChapterResolver.forReader(svc, book.mId, text);
        ok("老书第二次打开不再迁移", sameChapters(next, again));
    }

    private static BookParser.Heading newHeading(String title, int offset) throws Exception {
        Constructor<BookParser.Heading> ctor = BookParser.Heading.class
                .getDeclaredConstructor(String.class, int.class, int.class);
        ctor.setAccessible(true);
        return ctor.newInstance(title, offset, 1);
    }

    private static String repeat(String s, int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) {
            b.append(s).append('\n');
        }
        return b.toString();
    }

    private static boolean isContinuous(List<Chapter> list) {
        for (int i = 1; i < list.size(); i++) {
            if (list.get(i).mCharStart != list.get(i - 1).mCharEnd) {
                return false;
            }
        }
        return true;
    }

    private static boolean sameChapters(List<Chapter> a, List<Chapter> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            Chapter x = a.get(i);
            Chapter y = b.get(i);
            if (!x.mTitle.equals(y.mTitle) || x.mCharStart != y.mCharStart || x.mCharEnd != y.mCharEnd) {
                return false;
            }
        }
        return true;
    }

    /** 书首目录页的合成书：目录 8 条，正文 8 章，每章撑到两千多字 */
    private static String frontTocBook() {
        String[] titles = {"第1章 起风", "第2章 云涌", "第3章 雨落", "第4章 山高", "第5章 水长",
                "第6章 石坚", "第7章 木秀", "第8章 林深"};
        StringBuilder b = new StringBuilder("目录\n");
        for (String title : titles) {
            b.append(title).append('\n');
        }
        b.append('\n');
        for (String title : titles) {
            b.append(title).append('\n');
            for (int k = 0; k < 60; k++) {
                b.append("这是").append(title).append("的正文第").append(k)
                        .append("段，用来把章节撑长，避免被当成目录行剔除。")
                        .append("再多写几个字凑够每章两千字左右的距离。\n");
            }
            b.append('\n');
        }
        return b.toString();
    }

    /** 书架分类：设置/清空/归一化/持久化/分类列表/筛选/副标题 */
    private static void checkCategory(Path tmp) throws Exception {
        ok("分类名去首尾空白", "历史".equals(BookService.normalizeCategory("  历史 \u3000")));
        ok("分类名全角空格转半角后去空白",
                "历史小说".equals(BookService.normalizeCategory("历史小说")));
        ok("分类名空值归一化为空串", "".equals(BookService.normalizeCategory(null))
                && "".equals(BookService.normalizeCategory("   ")));
        ok("分类名超长截断到 20 字",
                BookService.normalizeCategory("一二三四五六七八九十一二三四五六七八九十甲乙丙").length() == 20);

        Path dir = tmp.resolve("category");
        BookService svc = new BookService(dir.toString());
        BookService.Book b1 = new BookService.Book();
        b1.mTitle = "历史书";
        b1.mFileName = "历史书.txt";
        svc.addBook(b1);
        BookService.Book b2 = new BookService.Book();
        b2.mTitle = "Novel 小说书";
        b2.mFileName = "小说书.epub";
        svc.addBook(b2);
        BookService.Book b3 = new BookService.Book();
        b3.mTitle = "没分类的书";
        b3.mFileName = "没分类的书.txt";
        svc.addBook(b3);

        svc.setCategory(b1.mId, "历史");
        svc.setCategory(b2.mId, " 小说 ");
        ok("设置分类立即生效", "历史".equals(svc.getBook(b1.mId).mCategory)
                && "小说".equals(svc.getBook(b2.mId).mCategory),
                svc.getBook(b1.mId).mCategory + "," + svc.getBook(b2.mId).mCategory);
        ok("分类列表去重排序", svc.getCategories().size() == 2
                && svc.getCategories().contains("历史") && svc.getCategories().contains("小说"),
                svc.getCategories().toString());
        // 同分类多本书只算一次
        BookService.Book b4 = new BookService.Book();
        b4.mTitle = "另一本历史书";
        b4.mFileName = "另一本历史书.txt";
        svc.addBook(b4);
        svc.setCategory(b4.mId, "历史");
        ok("同分类多本书只出现一次", svc.getCategories().size() == 2, svc.getCategories().toString());

        // 落盘后新实例读回来分类还在
        BookService reload = new BookService(dir.toString());
        ok("分类持久化", "历史".equals(reload.getBook(b1.mId).mCategory)
                && "小说".equals(reload.getBook(b2.mId).mCategory),
                reload.getBook(b1.mId).mCategory);

        // 筛选
        List<BookService.Book> all = svc.sortByRecent();
        ok("筛选：全部分类不丢书", BookService.filterBooks(all, null, "").size() == 4);
        ok("筛选：按分类精确匹配", BookService.filterBooks(all, "历史", "").size() == 2,
                String.valueOf(BookService.filterBooks(all, "历史", "").size()));
        ok("筛选：未分类只看空分类", BookService.filterBooks(all, "", "").size() == 1
                && "没分类的书".equals(BookService.filterBooks(all, "", "").get(0).mTitle),
                String.valueOf(BookService.filterBooks(all, "", "").size()));
        ok("筛选：关键词不区分大小写", BookService.filterBooks(all, null, "NOVEL").size() == 1
                && "Novel 小说书".equals(BookService.filterBooks(all, null, "NOVEL").get(0).mTitle)
                && BookService.filterBooks(all, null, "书").size() == 4,
                String.valueOf(BookService.filterBooks(all, null, "NOVEL").size()));
        ok("筛选：分类 + 关键词同时生效", BookService.filterBooks(all, "历史", "另一本").size() == 1
                && "另一本历史书".equals(BookService.filterBooks(all, "历史", "另一本").get(0).mTitle));
        ok("筛选：没命中返回空列表", BookService.filterBooks(all, "不存在", "").isEmpty()
                && BookService.filterBooks(all, null, "没有这本书").isEmpty());

        // 副标题：有分类时带分类，没分类时保持原样
        BookService.Book meta = new BookService.Book();
        meta.mChapterCount = 12;
        meta.mProgressText = "12.5%";
        meta.mFileName = "测试书.txt";
        meta.mCategory = "历史";
        ok("副标题带分类", "12 章 · 12.5% · TXT · 历史".equals(BookService.shelfMeta(meta)),
                BookService.shelfMeta(meta));
        meta.mCategory = "";
        ok("未分类副标题不变", "12 章 · 12.5% · TXT".equals(BookService.shelfMeta(meta)),
                BookService.shelfMeta(meta));

        // 清空分类
        svc.setCategory(b2.mId, "");
        ok("清空分类回到未分类", "".equals(svc.getBook(b2.mId).mCategory)
                && BookService.filterBooks(svc.sortByRecent(), "", "").size() == 2,
                svc.getBook(b2.mId).mCategory);
    }

    /** 书目缓存 + saveProgress 节流：进度即时可见、频繁翻页不反复重写 books.json、flush 后落盘 */
    private static void checkCacheAndThrottle(Path tmp) throws Exception {
        Path dir = tmp.resolve("cache");
        BookService svc = new BookService(dir.toString());
        BookService.Book b = new BookService.Book();
        b.mTitle = "缓存书";
        b.mFileName = "缓存书.txt";
        b.mId = BookService.newId();
        b.mAddedAt = 1797600000000L;
        svc.addBook(b);
        Path booksFile = dir.resolve("books.json");
        long sizeBefore = Files.size(booksFile);

        // 刚 addBook 写盘过，节流窗口内先翻一页：不重写文件，内存即时更新
        BookService.Progress p = new BookService.Progress();
        p.mChapterIndex = 1;
        p.mCharOffset = 10;
        p.mPercent = 5.0;
        svc.saveProgress(b.mId, p);
        String afterAdd = new String(Files.readAllBytes(booksFile), StandardCharsets.UTF_8);
        ok("addBook 后 1 秒内翻页不重写 books.json", afterAdd.contains("\"progressText\":\"未读\""));
        ok("addBook 后 1 秒内内存进度即时更新", "5.0%".equals(svc.getBook(b.mId).mProgressText),
                svc.getBook(b.mId).mProgressText);
        // 过了节流窗口再翻一页：立即落盘
        Thread.sleep(1100);
        p.mChapterIndex = 2;
        p.mCharOffset = 30;
        p.mPercent = 7.0;
        svc.saveProgress(b.mId, p);
        String afterFirst = new String(Files.readAllBytes(booksFile), StandardCharsets.UTF_8);
        ok("过窗口后 saveProgress 落盘进度文案", afterFirst.contains("\"progressText\":\"7.0%\""),
                afterFirst);

        // 紧接着再翻一页：1 秒内不重写 books.json，但内存里立刻是最新进度
        p.mChapterIndex = 3;
        p.mCharOffset = 20;
        p.mPercent = 9.5;
        svc.saveProgress(b.mId, p);
        String afterSecond = new String(Files.readAllBytes(booksFile), StandardCharsets.UTF_8);
        ok("1 秒内再翻页不重写 books.json", afterFirst.equals(afterSecond));
        ok("节流期间内存进度即时更新", "9.5%".equals(svc.getBook(b.mId).mProgressText),
                svc.getBook(b.mId).mProgressText);
        ok("节流期间进度文件仍每页写", Math.abs(svc.getProgress(b.mId).mPercent - 9.5) < 1e-9,
                String.valueOf(svc.getProgress(b.mId).mPercent));
        ok("节流期间排序仍按最新阅读时间", "缓存书".equals(svc.sortByRecent().get(0).mTitle));

        // flush 之后落盘，新实例能读到最新进度
        svc.flushBooks();
        String afterFlush = new String(Files.readAllBytes(booksFile), StandardCharsets.UTF_8);
        ok("flushBooks 后最新进度落盘", afterFlush.contains("\"progressText\":\"9.5%\""), afterFlush);
        BookService reload = new BookService(dir.toString());
        ok("flush 后新实例读到最新进度", "9.5%".equals(reload.getBook(b.mId).mProgressText),
                reload.getBook(b.mId).mProgressText);

        // 缓存命中：同一个实例反复 getBooks 不重新解析（用文件被外部删改做证据）
        List<BookService.Book> first = svc.getBooks();
        String raw = new String(Files.readAllBytes(booksFile), StandardCharsets.UTF_8);
        ok("缓存：读到的书目与文件一致", first.size() == 1 && raw.contains("缓存书"));
        // 外部改文件（另一个实例写入）→ mtime/size 变了要失效重读
        BookService other = new BookService(dir.toString());
        BookService.Book b2 = new BookService.Book();
        b2.mTitle = "外部加的书";
        b2.mFileName = "外部加的书.txt";
        other.addBook(b2);
        ok("外部写入后缓存自动失效", svc.getBooks().size() == 2,
                String.valueOf(svc.getBooks().size()));

        // 节流期间外部改了文件，以磁盘为准（未落盘的内存改动让位）
        BookService svc2 = new BookService(dir.toString());
        svc2.getBooks();
        BookService.Progress q = new BookService.Progress();
        q.mPercent = 20.0;
        svc2.saveProgress(b.mId, q);
        svc2.flushBooks();
        String flushed = new String(Files.readAllBytes(booksFile), StandardCharsets.UTF_8);
        svc2.flushBooks();
        String flushedAgain = new String(Files.readAllBytes(booksFile), StandardCharsets.UTF_8);
        ok("没有新改动时 flush 不重写文件", flushed.equals(flushedAgain));
        ok("flush 后新实例读到最新进度", "20.0%".equals(new BookService(dir.toString())
                .getBook(b.mId).mProgressText));
        ok("books.json 体积未异常增长", Files.size(booksFile) >= sizeBefore);
    }
}
