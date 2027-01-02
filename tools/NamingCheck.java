import com.dudu.reader.ui.BookNaming;

/**
 * 自检：外部 URI 的书名挑选（BookNaming）——微信 c2c/opendata 随机名 → query 里的 displayName。
 * 全用合成 URI，不依赖真机。
 *
 * 用法：java -cp build/classes NamingCheck
 */
public class NamingCheck {
    static int pass = 0;
    static int fail = 0;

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

    public static void main(String[] args) {
        randomName();
        queryParam();
        pick();
        cleanAndPath();
        System.out.println("NamingCheck: pass=" + pass + " fail=" + fail);
        if (fail > 0) {
            System.exit(1);
        }
    }

    // 微信 c2c/opendata 随机名：32 位 hex + 下划线 + 数字 + _m（可带扩展名）
    static void randomName() {
        ok("随机名 .txt", BookNaming.isWechatRandomName(
                "9e20f478899dc29eb19741386f9343c8_4944031949028817964_m.txt"));
        ok("随机名无扩展名", BookNaming.isWechatRandomName(
                "9e20f478899dc29eb19741386f9343c8_4944031949028817964_m"));
        ok("随机名 .step", BookNaming.isWechatRandomName(
                "797081705d8bd6513ebcb6e68f248e2f_8751236847546629642_m.step"));
        ok("大写 hex 也算", BookNaming.isWechatRandomName(
                "9E20F478899DC29EB19741386F9343C8_4944031949028817964_m.txt"));
        ok("正常中文名不算", !BookNaming.isWechatRandomName("五代风华.txt"));
        ok("短 hex 不算", !BookNaming.isWechatRandomName("abc123_4944031949028817964_m.txt"));
        ok("hex 后少 _m 不算", !BookNaming.isWechatRandomName(
                "9e20f478899dc29eb19741386f9343c8_4944031949028817964.txt"));
        ok("数字段不是数字不算", !BookNaming.isWechatRandomName(
                "9e20f478899dc29eb19741386f9343c8_abc_m.txt"));
        ok("null 不算", !BookNaming.isWechatRandomName(null));
    }

    static void queryParam() {
        String wx = "content://com.tencent.mm.external.fileprovider/c2c/opendata/9e/64/"
                + "9e20f478899dc29eb19741386f9343c8_4944031949028817964_m.txt"
                + "?displayName=%E4%BA%94%E4%BB%A3%E9%A3%8E%E5%8D%8E.txt";
        ok("displayName 解码成中文", "五代风华.txt".equals(BookNaming.displayNameFromQuery(wx)),
                BookNaming.displayNameFromQuery(wx));
        ok("displayName 是第一个参数", "五代风华.txt".equals(BookNaming.displayNameFromQuery(
                "content://x/y?displayName=%E4%BA%94%E4%BB%A3%E9%A3%8E%E5%8D%8E.txt&foo=1")));
        ok("displayName 是第二个参数", "五代风华.txt".equals(BookNaming.displayNameFromQuery(
                "content://x/y?foo=1&displayName=%E4%BA%94%E4%BB%A3%E9%A3%8E%E5%8D%8E.txt")));
        ok("参数名大小写不敏感", "五代风华.txt".equals(BookNaming.displayNameFromQuery(
                "content://x/y?DISPLAYNAME=%E4%BA%94%E4%BB%A3%E9%A3%8E%E5%8D%8E.txt")));
        ok("加号不变成空格", "a+b.txt".equals(BookNaming.displayNameFromQuery(
                "content://x/y?displayName=a+b.txt")));
        ok("带 # 片段也能解", "五代风华.txt".equals(BookNaming.displayNameFromQuery(
                "content://x/y?displayName=%E4%BA%94%E4%BB%A3%E9%A3%8E%E5%8D%8E.txt#frag")));
        ok("displayName 带路径前缀会去掉", "五代风华.txt".equals(BookNaming.displayNameFromQuery(
                "content://x/y?displayName=%2Fstorage%2F0%2F%E4%BA%94%E4%BB%A3%E9%A3%8E%E5%8D%8E.txt")));
        ok("displayName 带 0@ 前缀会去掉", "五代风华.txt".equals(BookNaming.displayNameFromQuery(
                "content://x/y?displayName=0%40%E4%BA%94%E4%BB%A3%E9%A3%8E%E5%8D%8E.txt")));
        ok("没有 displayName 参数返回 null", BookNaming.displayNameFromQuery("content://x/y?foo=1") == null);
        ok("空 displayName 返回 null", BookNaming.displayNameFromQuery("content://x/y?displayName=") == null);
        ok("没有 query 返回 null", BookNaming.displayNameFromQuery("content://x/y") == null);
        ok("null 返回 null", BookNaming.displayNameFromQuery(null) == null);
    }

    static void pick() {
        String randomBase = "9e20f478899dc29eb19741386f9343c8_4944031949028817964_m.txt";
        String randomUri = "content://com.tencent.mm.external.fileprovider/c2c/opendata/9e/64/" + randomBase;
        String withQuery = randomUri + "?displayName=%E4%BA%94%E4%BB%A3%E9%A3%8E%E5%8D%8E.txt";
        // 1. 微信随机名 + query 带 displayName → 用 displayName
        ok("随机名+displayName → 原名",
                "五代风华.txt".equals(BookNaming.pick(withQuery, randomBase, "未知书籍.txt")),
                BookNaming.pick(withQuery, randomBase, "未知书籍.txt"));
        // 2. 正常 cursor 名优先于路径
        ok("正常 DISPLAY_NAME 优先",
                "原书.epub".equals(BookNaming.pick(
                        "content://x/record/record2/sub10/510213/11/%E5%8E%9F%E4%B9%A6.epub",
                        "原书.epub", "未知书籍.txt")),
                BookNaming.pick("content://x/record/record2/sub10/510213/11/%E5%8E%9F%E4%B9%A6.epub",
                        "原书.epub", "未知书籍.txt"));
        // 3. cursor 名是随机名、路径带原名 → 用路径
        ok("cursor 随机名 → 用路径原名",
                "PRS2012-BT3040通用刀库支架.STEP".equals(BookNaming.pick(
                        "content://com.tencent.mm.external.fileprovider/record/record2/sub10/510213/11/"
                                + "PRS2012-BT3040%E9%80%9A%E7%94%A8%E5%88%80%E5%BA%93%E6%94%AF%E6%9E%B6.STEP",
                        randomBase, "未知书籍.txt")));
        // 4. 随机名 + 无 displayName → 当无名处理，用 fallback（顺延成「未知书籍 2」）
        ok("随机名无 displayName → fallback",
                "未知书籍.txt".equals(BookNaming.pick(randomUri, randomBase, "未知书籍.txt")),
                BookNaming.pick(randomUri, randomBase, "未知书籍.txt"));
        ok("随机名 + 空 cursor → fallback",
                "未知书籍.txt".equals(BookNaming.pick(randomUri, "", "未知书籍.txt")));
        ok("随机名 + null cursor → fallback",
                "未知书籍.txt".equals(BookNaming.pick(randomUri, null, "未知书籍.txt")));
        // 5. 无名（cursor null、路径无扩展名）→ fallback
        ok("无名 → fallback",
                "未知书籍.txt".equals(BookNaming.pick("content://x/y/12345", null, "未知书籍.txt")));
        // 6. 只有路径 → 用路径
        ok("只有路径 → 路径名",
                "书.pdf".equals(BookNaming.pick("content://x/y/%E4%B9%A6.pdf", null, "未知书籍.txt")),
                BookNaming.pick("content://x/y/%E4%B9%A6.pdf", null, "未知书籍.txt"));
        // 7. displayName 本身是随机名（微信没给真名）→ 当无名
        ok("displayName 也是随机名 → fallback",
                "未知书籍.txt".equals(BookNaming.pick(randomUri + "?displayName=" + randomBase,
                        randomBase, "未知书籍.txt")));
    }

    static void cleanAndPath() {
        ok("clean 去路径", "书.pdf".equals(BookNaming.clean("/storage/0/Download/书.pdf")));
        ok("clean 去 0@ 前缀", "书.pdf".equals(BookNaming.clean("0@书.pdf")));
        ok("clean 去 0@ 前缀+路径", "书.pdf".equals(BookNaming.clean("0@/sdcard/书.pdf")));
        ok("clean 去 NUL", "书.pdf".equals(BookNaming.clean("书\u0000.pdf")));
        ok("clean 空串", "".equals(BookNaming.clean("   ")));
        ok("clean null", "".equals(BookNaming.clean(null)));
        ok("nameFromPath 解码末段", "五代风华.txt".equals(BookNaming.nameFromPath(
                "content://x/9e/64/%E4%BA%94%E4%BB%A3%E9%A3%8E%E5%8D%8E.txt?displayName=x")));
        ok("nameFromPath 随机名原样返回", "9e20f478899dc29eb19741386f9343c8_4944031949028817964_m.txt"
                .equals(BookNaming.nameFromPath(
                        "content://x/9e/64/9e20f478899dc29eb19741386f9343c8_4944031949028817964_m.txt?displayName=x")));
        ok("nameFromPath 跳过没有点的段", "书.epub".equals(BookNaming.nameFromPath("content://x/a/123/书.epub/")));
        ok("nameFromPath 没有带点的段返回空", "".equals(BookNaming.nameFromPath("content://x/a/123")));
    }
}
