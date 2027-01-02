# 嘟嘟阅读 · 安卓版

由微信小程序「嘟嘟注音工坊」移植而来。**小程序项目保留在 `D:\workbuddy\小程序\嘟嘟阅读`，两边独立、互不影响。**

## 当前状态（v1.9.10 正式版，2027-01-02）

`bash tools/check.sh` 全绿（10 套 / 2864 条 + PdfCheck 24 条 + FrameCheck 109 条 + Comic c heck 36 条 + DjvuCheck 59 条 + NamingCheck 40 条，失败 0）。v1.9.10 两件事：**微信文件名**（微信 c2c/opendata 的 URI 里路径末段与 `DISPLAY_NAME` 都是随机串 `<32位hex>_<数字>_m.txt`，真实文件名在 query 的 `displayName` 参数里；新增 `BookNaming` 按 cursor → `displayName` → 路径 → 兜底的顺序挑，随机名不摆上书架）、**长按重命名**（书架卡片菜单加「重命名…」，老版本用随机名导入的条目可以改回原名）。

### v1.9.10 变更（2027-01-02）

- **起因**：用户「在微信打开的文件被命名为一个随机名字. 应该改为在微信对话中的名字，比如手机上“文件传输助手”中的“五代风华.txt”」
- **根因（真机 `dumpsys activity activities` 的 `readUriPermissions` 实证）**：微信给的真实 intent URI 是
  `content://com.tencent.mm.external.fileprovider/c2c/opendata/9e/64/9e20f478899dc29eb19741386f9343c8_4944031949028817964_m.txt?displayName=%E4%BA%94%E4%BB%A3%E9%A3%8E%E5%8D%8E.txt`
  —— cursor 的 `DISPLAY_NAME` 与路径末段都是随机串，**真实文件名在 query 的 `displayName` 参数里（URL 编码）**；「用嘟嘟阅读打开」与「更多打开方式」两条入口的 URI 形态一致
- **新增 `ui/BookNaming.java`**（纯 Java，可进自检）：`isWechatRandomName`（`^[0-9a-fA-F]{32}_\d+_m(\.[A-Za-z0-9]+)?$`）、`displayNameFromQuery`（`&` 分割、key 大小写不敏感、`#` 片段截断、`URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")` 不把 `+` 当空格、解完再 `clean`）、`nameFromPath`、`pick(uriString, cursorName, fallback)`（cursor 非随机名 → query `displayName` 非随机名 → 路径末段非随机名 → fallback）、`clean`（去 NUL 用删除不是换空格、去路径前缀、去 `0@` / `1@` 前缀）
- **`ui/ShelfActivity.java`**：
  - `getDisplayName(Uri)` 改为把 cursor 的 `DISPLAY_NAME` 交给 `BookNaming.pick` 综合挑选，空则 `DEFAULT_BOOK_NAME`；加 `Log.d(TAG, "display name: cursor=… picked=…")` 便于真机核对；删除原 `nameFromUri` / `cleanName`（逻辑移入 `BookNaming`）
  - `showBookMenu` 菜单 4 项：`置顶/取消置顶 / 重命名… / 分类… / 删除本书`（原 `which==1` 分类顺延到 2）
  - 新增 `showRenameDialog(book)`（`EditText` 预填当前书名、`setSelectAllOnFocus(true)`、标题「重命名」、正按钮「保存」、负按钮「取消」、空名 Toast「书名不能为空」、`applyRename` 返回 true 才 dismiss）
  - 新增 `applyRename(book, newTitle)`：`fileName = newTitle + "." + 原扩展名`；`findDuplicate(newName, book.mFileSize)` 命中别的书 → Toast「书架上已有同名书籍：…」拒绝；否则 `updateBook` 写 `title` + `fileName`，Toast「已重命名为：…」并 `refresh()`
- **新增 `tools/NamingCheck.java`**（40 条）：随机名判定 9、query `displayName` 12、`pick` 10、`clean` / `nameFromPath` 9
- **`tools/check.sh`**：编译清单加 `BookNaming.java`；运行段加 `NamingCheck`
- **`app/build.gradle`**：`versionCode 30` / `versionName "1.9.10"`
- **HONOR 300 Pro 真机（`AB8DUT4B20000347`，Android 17 / SDK 37，1224×2700，微信 8.0.81）验证**：
  - 真实微信「文件传输助手」里的 `五代风华.txt`：「用嘟嘟阅读打开」与「更多打开方式」两条入口 → logcat `open intent: …content://com.tencent.mm.external.fileprovider/c2c/opendata/…_m.txt?displayName=%E4%BA%94%E4%BB%A3%E9%A3%8E%E5%8D%8E.txt`、`display name: cursor=五代风华.txt picked=五代风华.txt` → 命中查重，Toast「已在书架上：五代风华」并打开原条目，书架不新增随机名条目
  - adb 造随机名 URI：`am start -a android.intent.action.VIEW -d 'content://media/external/file/1000128076?displayName=%E5%BE%AE%E4%BF%A1%E6%94%B9%E5%90%8D%E6%B5%8B%E8%AF%95.txt' -t text/plain --grant-read-uri-permission -n com.dudu.reader/.ui.ShelfActivity`（该媒体条目 `_display_name` 是 `9e20…_m.txt`）→ logcat `display name: cursor=9e20…_m.txt picked=微信改名测试.txt` → 书架出现「微信改名测试」，未出现随机串
  - 重命名：长按随机名条目（414 章 TXT）→「重命名…」→ 输入「五代」保存 → 书架显示「五代」、随机名消失；再试改成「五代风华」→ 被查重拒绝 Toast「书架上已有同名书籍：五代风华」（与书架已有「五代风华」同大小，确认 `applyRename` 查重生效）；最后把该重复条目用「删除本书」清掉
  - 测完清理：删「微信改名测试」「五代」两个测试条目，删 `/sdcard/Download/9e20…_m.txt` 与媒体库记录（`content delete --uri content://media/external/file --where "_id=1000128076"`），书架恢复 8 本（满唐华彩 / 五代风华 / 印度对华战争 / 绍宋 / 二鬼子汉奸李富贵 / 晚明 / 终宋 / 初刻拍案惊奇）
  - **坑**：`uiautomator dump` 在微信界面取不到节点，靠截图定坐标；重命名对话框弹着输入法时「保存」在 (1020,1013)，收起时在 (1022,1540)；`adb input text` 不能输中文，用拼音 + 点候选 (180,1830) 拼出「五代风华」
- **未验证**：Leaf3（`6D6B80DF`）离线未装 v1.9.10；小米平板 6 Max 14（`256070d9`）未装 v1.9.10；真微信「发送到其他应用」带 content URI 的 `ACTION_SEND` 路径仍未实测
- **版本**：`versionCode 30` / `versionName 1.9.10`，release 包 42,969,880 B，md5 `c565a324381be4cee6a3f9ddabdef1a5`，sha256 `b3a9eacaa0c5ea84384a256f506266305b223a0f0c8a04ae133718577fc4e200`

### v1.9.9 变更（2027-01-02）

- **起因**：用户「希望能在手机上方便打开微信上的文件（比如微信文件传输助手或者其它微信对话)。另继续增加支持DjVu格式。如果同一文件已经在书架上就不要再导入」
- **新增 `service/DjvuDoc.java`**（纯 Java，可进自检）：移植自 obulat/go-djvu（MIT），IFF85 容器、INFO、DIRM（bundled 多页 DJVM）、INCL 共享字典、Z´-coder、BZZ、JB2 位图掩码、IW44 小波（背景 / 前景层）、FGbz 调色板、渲染（放大 / 缩小 / gamma / 旋转）；对外 `open(File)` / `pageCount()` / `pageInfo(i)` / `renderPage(i, w, h)` / `Image.toArgb()`；不支持间接多文件文档与 BGjp / FGjp / BG2k / FG2k / Smmr 层（明确抛 `DjvuException`）。逐像素与 Go 版对比 84 张 PNG 零差异
- **新增 `ui/DjvuReaderActivity.java`**：复用 `activity_pdf_reader.xml` 全部 id 与 `PdfPageView`、`PillButton`、`BatteryView`、`FlowBarLayout`；`mModeBtn` 隐藏（DjVu 没有「去留白」）；单线程 `djvu-decode` 按需解当前页；目标位图长边 `min(MAX_BITMAP_SIDE=2200, max(1400, 屏幕长边))`，按 `pageInfo` 宽高比算 w/h，`renderPage` → `Bitmap.createBitmap(w,h,ARGB_8888)` + `setPixels(toArgb())`；进度按页号存 `Progress`；顶栏「上一页 / 下一页 / 跳页」，点左 / 右 / 中与 PDF 同一套手势
- **`service/BookService.java`**：新增 `djvuFileOf(id)`（`files/<id>.djvu`）、`saveDjvu(id, source)`（流式 `.djvu.tmp` 再 rename）、`hasDjvu(id)`、`isDjvuBook(book)`；`isPageBook` 含 djvu；`shelfMeta` 对 DjVu 显示 `N 页`（页数 0 显示 `DJVU`）；`removeBook` 清 `.djvu` / `.djvu.tmp`；`findDuplicate(fileName, size)` 改按 `baseName`（去扩展名、去书名号空白、小写）+ 体积比对
- **`ui/ShelfActivity.java`**：
  - **查重跳过**：新增 `ImportOutcome{book, existed}`；`findExisting(name, size)` 先 `findDuplicate` 再校验原文件还在（pdf→`hasPdf`、漫画→`hasComic`、djvu→`hasDjvu`）；`importPdf` / `importComic` / `importDjvu` 加锁后再查一次；`saveImported` 命中 dup 直接返回 `existed=true`；`onImported(book, existed)` 用 `R.string.import_exists`（「已在书架上：%1$s」）提示并 `openBook(book)`，不再覆盖旧副本
  - **微信 / 其他应用入口**：`handleOpenIntent` 接 `ACTION_VIEW`（`getData()`）与 `ACTION_SEND`（`streamOf(intent)`：`EXTRA_STREAM` 的 Uri / List，末尾新增 `ClipData` 兜底）；去抖：同 uri 字符串且 `elapsedRealtime() - mLastOpenAt < 1500` 才忽略；导入中收到新 intent 存 `mPendingUri`，收尾后 `runPendingImport()` 接着导
  - **文件名兜底**：`getDisplayName` 的 query 包 try/catch `RuntimeException`；`nameFromUri(uri)`（pathSegments 末尾往前找含 `.` 的段并 `Uri.decode`）；`cleanName(name)`（去 NUL、去路径前缀、去 `0@` / `1@` 前缀）；空则 `DEFAULT_BOOK_NAME = "未知书籍.txt"`
  - **无文件名唯一化**：`uniqueUnknownName(name)` 顺延「未知书籍 2.djvu」「未知书籍 3.djvu」…（按 `BookService.baseName` 对比书架上所有 `mFileName` 与 `mTitle`）；`unnamed` 时跳过 `findExisting`，避免所有无名文件互相误判为同一本
  - **魔数嗅探** `sniffExtension(File)`：`AT&T FORM` + **偏移 12** 的 `DJVU` / `DJVM` → djvu；`%PDF-` → pdf；`PK\x03\x04` → `sniffZipKind`（ZipFile 遍历：有 `mimetype` → epub，有图片后缀 → cbz）；`Rar!` → cbr；偏移 60 为 `BOOKMOBI` → mobi。在 `runImport` 中 `unnamed || BookParser.extOf(name).isEmpty()` 时调用，只改扩展名不动文件名
  - `openBook` 加 `isDjvuBook` → `DjvuReaderActivity`；文件选择器 MIME 加 4 个 djvu MIME；`ABOUT_LICENSES` 加 go-djvu（MIT）
- **`res/values/strings.xml`**：新增 `djvu_loading`、`djvu_open_failed`、`djvu_no_page`、`djvu_reimport`、`djvu_unknown_error`、`import_exists`
- **`AndroidManifest.xml`**：`ShelfActivity` 加 `android:launchMode="singleTask"`；VIEW filter 加 `image/vnd.djvu`、`image/x-djvu`、`application/x-djvu`、`application/vnd.djvu`；新增 `ACTION_SEND` filter（18 个 MIME，不含 zip / rar）；注册 `DjvuReaderActivity`（exported=false）
- **`tools/make-djvu.js`**（19.5 KB）：`ZpEnc`、`BzzEnc`、`Jb2Enc`、`IwComp`、IFF 工具；`node tools/make-djvu.js` 生成 `build/samples/`：`sample.djvu`（58 B 黑块 20×30@(10,20)）、`sample-gray.djvu`（78 B 灰底 0x7f）、`sample-palette.djvu`（112 B 红块 + 蓝块）、`sample-rot180.djvu`、`sample-multi.djvu`（232 B 3 页 DJVM）、`broken.djvu`、`broken-trunc.djvu`
- **新增 `tools/DjvuCheck.java`**：59 条断言——像素 / 尺寸 / DPI / 旋转 / 多页 / 坏包 / `isDjvuBook` / `isPageBook` / `shelfMeta` / `saveDjvu` / `hasDjvu` / `findDuplicate` / `removeBook`
- **`tools/check.sh`**：新增 `5e. 生成 DjVu 测试样本`；编译清单加 `DjvuDoc.java`；跑 `DjvuCheck build/samples`
- **小米平板 6 Max 14 真机（`256070d9`，Android 15，横屏 2880×1800）v1.9.9 验证**：
  - `am start -a android.intent.action.VIEW -d 'content://media/external/file/<id>' -t application/octet-stream --grant-read-uri-permission -n com.dudu.reader/.ui.ShelfActivity`（`content query --uri content://media/external/file --projection _id:_display_name --where "_display_name LIKE '%final_check%'"` 取 id）→ 日志 `onNewIntent` → `open intent` → `importBook: start` → 进 `DjvuReaderActivity`，截图 `1/3 · 33.3%`、白底黑块；返回书架条目「final_check · 3 页 · 33.3% · DJVU」
  - 同一 URI 第二次触发（App 在前台）→ `onNewIntent` 正常回调，Toast「已在书架上：final_check」，直接进阅读页，书架仍只有 1 条
  - 无扩展名文件（`/data/local/tmp/noext4` = sample-gray）→ 嗅探成 djvu 进 `DjvuReaderActivity`（灰底黑块）；noext5 → 「未知书籍 3」；无扩展名 pdf → 「未知书籍 4 · 3 页 · PDF」；cbz → 「未知书籍 5 · 3 页 · CBZ」；epub → 「未知书籍 6 · 3 章 · EPUB」，各走对应阅读页
  - `ACTION_SEND` 用 `file:///data/local/tmp/xxx.djvu` 验证通过（`am start -a android.intent.action.SEND -t application/octet-stream --eu android.intent.extra.STREAM file:///data/local/tmp/xxx.djvu -n com.dudu.reader/.ui.ShelfActivity`）；SEND 带 media content URI 时 shell 授权不生效（`com.dudu.reader has no access to content://media/...`），真微信手点 content URI 未实测
  - 测完清理：删 final_check 条目、`/sdcard/Download/final_check.djvu`（并 `content delete` 清媒体库记录）、`/data/local/tmp` 测试文件，书架恢复为 覆汉 / 印度对华战争 / 大国航空
  - **坑**：`sniffExtension` 最初读偏移 8 的「表单类型」（实际是长度 `0x00000042`）导致无扩展名 djvu 恒判 null，应为偏移 12；`ShelfActivity` 原 `launchMode="standard"` 时任务根 intent 与后来 intent `filterEquals` 系统只把任务提到前台、**不调 `onNewIntent`** 且会新建第二个 ShelfActivity 实例，改 `singleTask` 后正常；`am start` 模拟 `content://com.android.externalstorage.documents/...` 报 `SecurityException: UID 2000 does not have permission`，改用 MediaStore 的 `content://media/external/file/<id>` 可读
- **未验证**：Leaf3（`6D6B80DF`）、HONOR 300 Pro（`AB8DUT4B20000347`）离线未装 v1.9.9；真微信「用其他应用打开 / 发送到其他应用」手点（`content://com.tencent.mm.external.fileprovider/...`）未实测
- **版本**：`versionCode 29` / `versionName 1.9.9`，release 包 42,969,880 B，md5 `22399185f1590f843a1cb143ff90bfaa`，sha256 `1b8f8bce0b335d5b263943bde7441fe17fe0b2652169a348606ee8258a6ffabc`

### v1.9.8 变更（2027-01-02）

- **起因**：用户「继续 CBZ/CBR 漫画 功能」
- **新增 `service/ComicDoc.java`**（纯 Java，可进自检）：`open(File)` 按扩展名 / 魔数分派 zip（`ZipFile`）或 rar（junrar `Archive`）；`pageCount()`、`pageName(i)`、`pageBytes(i)`、`isEncrypted()`、`close()`；过滤目录、`__MACOSX/`、`.` 开头隐藏文件、扩展名不在 `jpg/jpeg/png/webp/gif/bmp` 的条目；自然排序（数字段去前导零后先比位数再比字面：`2 < 10`；非数字段不区分大小写字典序）；RAR 路径 `\` → `/`；`ArchiveOptions.maxDictionarySize(256 MB)` 防手机 OOM
- **新增 `ui/ComicReaderActivity.java`**：复用 `activity_pdf_reader.xml` 全部 id 与 `PdfPageView`、`PillButton`、`BatteryView`、`FlowBarLayout`、`UiStyle`；`mModeBtn` 隐藏（漫画没有「去留白」）；单线程 `comic-decode` 按需解当前页，`BitmapFactory` 先 `inJustDecodeBounds` 算 `inSampleSize`（长边上限 2200）再解码；点左 1/3 上一页、右 1/3 下一页、中 1/3 顶栏；顶栏「上一页 / 下一页 / 跳页」，3 秒自动收起；进度 `Progress.mChapterIndex = 页号`、`mPercent = (index+1)*100/pageCount`
- **`service/BookService.java`**：新增 `comicFileOf(id)`（`files/<id>.comic`）、`saveComic(id, source)`（流式拷到 `.comic.tmp` 再 rename）、`hasComic(id)`；`removeBook` 清理 `.comic` / `.comic.tmp`；新增 `isComicBook(book)`（cbz/cbr）、`isPageBook(book)`（pdf/cbz/cbr）；`shelfMeta` 对 `isPageBook` 显示 `N 页`，页数 0 时漫画显示格式大写、PDF 显示「PDF」
- **`ui/ShelfActivity.java`**：`openBook` 加 `isComicBook` → `ComicReaderActivity`；`runImport` 加 cbz/cbr 分支 → 新增 `importComic(name, title, temp)`（`ComicDoc.open` 探页数、查重、`saveComic`、清旧 txt/chapters、`addBook/updateBook`）；文件选择器 MIME 加 `application/vnd.comicbook+zip`、`application/vnd.comicbook-rar`、`application/x-cbz`、`application/x-cbr`、`application/x-comicbook`；`ABOUT_LICENSES` 加 junrar（UnRar License）、SLF4J（MIT）
- **`res/values/strings.xml`**：新增 `comic_loading`、`comic_open_failed`、`comic_no_page`、`comic_reimport`、`comic_unknown_error`
- **`AndroidManifest.xml`**：`ShelfActivity` VIEW filter 加 4 个漫画 MIME；新增 `ComicReaderActivity`（exported=false）
- **`app/libs/junrar-android-8.1.2.jar`**（211,207 B，146 个 class）+ **`app/libs/slf4j-api-1.7.30.jar`**：原版 junrar 8.1.2 用了 `FileTime` / `Instant` / `Integer.compareUnsigned` / `Class.getTypeName` 等 API 26 的东西，minSdk 24 上会 `NoSuchMethodError`。**改源码而不是开 desugar**：时间字段改 `Long` 毫秒、无符号比较换自写 `cmpUnsigned`、`getTypeName()` 换 `getName()`、删掉 `LocalFolderExtractor` / `Junrar` / `AnalyzeHeapDump`，`javac --release 8` 重编 124 个源文件；用 `api-versions.xml` 复扫无 API>24 引用；原版 `junrar-8.1.2.jar` 已删
- **`app/build.gradle`**：`versionCode 28` / `versionName "1.9.8"`；依赖加两个 jar
- **`app/proguard-rules.pro`**：`-keep class com.github.junrar.**`、`-keep class org.slf4j.**`、`-dontwarn org.slf4j.**`
- **`tools/make-samples.js`**：新增 `makePng`（64×96 调色板 PNG，底色 + 中部横条）、`sample.cbz`（`comic/p10.png`、`p2.png`、`p1.png` + `__MACOSX/._p1.png` + `.hidden.png` + `notes.txt`）、`sample.cbr`（手写 RAR4：MainHeader + 6 个 FileHeader（store）+ EndArc，块头 crc16 = crc32(块头[2..]) & 0xffff）、`sample-rar5.cbr`（手写 RAR5：`vint` 头 + crc32 覆盖 `[headSize..]`，MainBlock + FileBlock（`compInfo` method=0 store）+ EndArc）、`broken.cbz`
- **新增 `tools/Comic c heck.java`**：36 条断言——CBZ 页数 / 自然序 p1,p2,p10 / PNG 魔数 / 三页互异 / 调色板颜色 / 未加密；CBR（RAR4）同上 + 越界抛 `ComicException`；CBR（RAR5）同上；坏 cbz / 不存在文件抛 `ComicException`；`isComicBook` / `isPageBook` / `shelfMeta` 三条
- **`tools/check.sh`**：`LIB_CP="app/libs/junrar-android-8.1.2.jar;app/libs/slf4j-api-1.7.30.jar"`（Windows 原生 javac 只认分号）；编译清单加 `ComicDoc.java`；最后跑 `Comic c heck build/samples`
- **小米平板 6 Max 14 真机（`256070d9`，Android 15，横屏 2880×1800）v1.9.8 验证**：
  - `sample.cbz` 导入 → 书架「3 页 · 未读 · CBZ」；点开 `ComicReaderActivity`，阅读页显示第 1/3 页（PNG 底色 30,40,50），底栏 `1/3 · 33.3%`；点右侧翻到第 2 页（`2/3 · 66.7%`，底色变 20,30,40）、第 3 页（`3/3 · 100.0%`）；点中间呼出顶栏（书名 `sample`、`共 3 页`、按钮「上一页 / 下一页 / 跳页」，没有「版式」）；顶栏「下一页」按钮翻页 OK；「跳页」对话框预填 3、改 1 确定 → `1/3 · 33.3%`；退出书架显示「3 页 · 66.7% · CBZ」，重进回到第 2 页（进度恢复）
  - `sample.cbr`（RAR4）同样：书架「3 页 · 未读 · CBR」→ 阅读页第 1/3 页（底色 10,60,10）→ 翻到第 2 页（60,10,10）→ 第 3 页（10,10,60）→ 退出书架「3 页 · 100.0% · CBR」
  - `sample-rar5.cbr`（RAR5）同样：导入后直接进阅读页第 1/3 页（底色 20,20,90）→ 退出书架「3 页 · 33.3% · CBR」
  - `broken.cbz` 导入 → 弹「导入失败：这本 CBZ 漫画打不开：zip END header not found」，书架不新增条目
  - **坑**：真机点开漫画弹 toast 后 `finish()`——`ComicReaderActivity.onCreate` 里写成了 `pdfFileOf`（`.pdf` 槽），应为 `comicFileOf`（`.comic` 槽）；`am start -a android.intent.action.VIEW ... -n com.dudu.reader/.ui.ShelfActivity` 必须带 `--grant-read-uri-permission`（flg 0x1），否则 `openInputStream` 无权限、导入静默失败
  - 测完 `/sdcard/Documents` 留下 `sample.cbz` / `sample.cbr` / `sample-rar5.cbr` / `broken.cbz` / `fresh1-3.cbz`（测试样本）
- **未验证**：Leaf3（`6D6B80DF`）、HONOR 300 Pro（`AB8DUT4B20000347`）离线未装 v1.9.8；junrar 补丁源码已入库 `tools/junrar-android/src`（124 个 .java），`bash tools/junrar-android/build.sh` 可重编 `app/libs/junrar-android-8.1.2.jar`（重编后 146 个 class、与发布包逐文件一致，`check.sh` 全绿）
- **版本**：`versionCode 28` / `versionName 1.9.8`，release 包 42,949,400 B，md5 `ff4b7d20f20c65e0da0d7b55d860a5ee`，sha256 `4b5c630076556ad99a556e037f4544ee128146ae7389a361e6361fd791ae5997`

### v1.9.7 变更（2027-01-02）

- **起因**：用户「先做 FB2、HTML、RTF、ODT、Markdown 这五个」
- **`service/BookParser.java`**：
  - `parse(...)` 分派新增 `fb2`→`parseFb2`、`html/htm/xhtml`→`parseHtml`、`rtf`→`parseRtf`、`odt`→`parseOdt`、`md/markdown`→`parseMarkdown`
  - 新增 `isMarkupBook(name)`（fb2 / html / htm / xhtml / rtf / md / markdown）与 `isStructuredBook(name)`（`isZipBook || isMobiBook || isMarkupBook`）；`isZipBook` 加 `odt`
  - `parseFb2`：`<binary>` 整块去掉；`<body>` 里按 `section` 深度定标题层级、`<title>` 作章节标题（多个 `<p>` 合一行）、`<p>/<v>/<subtitle>/<cite>/<epigraph>/<text-author>/<annotation>` 各自成段（`cite/epigraph/annotation` 里套的 `<p>` 逐个拆开）、`<empty-line>` 空行；书名取 `<book-title>`；`decodeXml` 按 XML 声明 `encoding` 解码（非 UTF-8 时 `Charset.forName`，失败退回 `TextDecoder`）
  - `parseHtml`：`<title>` 作书名、复用 `htmlToText` 出正文、`<h1>~<h3>` 在成品正文里 `indexOf` 定位出章节偏移（不累加偏移，因为 `htmlToText` 会改空白）；`decodeHtml` 按 `<meta charset>` 解码
  - `parseRtf`：交给新增的 `service/RtfParser.java`
  - `parseOdt`：读 `content.xml`，`<text:h>` 标题（`text:outline-level` 定层级，默认 1）、`<text:p>` 段落；`<text:note>` 脚注整块去掉；`<text:s/>` 空格、`<text:line-break/>` 换行、`<text:tab/>` 制表、`<draw:frame>` 去掉；书名取 `meta.xml` 的 `<dc:title>`
  - `parseMarkdown`：逐行处理——围栏代码块（```` ``` ```` / `~~~`）原样保留、`#` 标题进 headings（首个 `#` 级标题同时作书名，同级的后续标题仍进目录）、`---` 分隔线与 `[x]: url` 引用定义去掉、`>` 引用与 `-/*/+`/`1.` 列表符号去掉、图片留 alt、链接留文字、`**bold**`/`*em*`/`~~del~~`/`` `code` `` 去标记、`\` 转义还原
- **新增 `service/RtfParser.java`**（纯 Java，可进自检）：`toText(rtf)` 用组栈（`{` / `}`）解析，支持 `\uN?`（负数按 16 位补码）、`\'hh` 单字节（攒成字节流后按 `\ansicpg` 代码页整段解，GBK / Big5 多字节才对）、`\par/\line/\sect/\page` 换行、`\tab`、`\emdash`/`\endash`/`\lquote`/`\rquote`/`\ldblquote`/`\rdblquote`/`\bullet`；`\fonttbl`/`\colortbl`/`\stylesheet`/`\info`/`\pict`/`\object`/`\header`/`\footer`/`\footnote`/`\listtable`/`\rsidtbl` 等目标组与 `{\*...}` 整组跳过；`title(rtf)` 取 `{\title ...}` 组作书名
- **`ui/ShelfActivity.java`**：`parseFile` 的分派条件 `isZipBook || isMobiBook` → `isStructuredBook`；导入 MIME 数组补 `application/x-fictionbook+xml`、`text/html`、`application/rtf`、`text/rtf`、`application/vnd.oasis.opendocument.text`、`text/markdown`、`application/octet-stream`；新增 `handleOpenIntent` + `onNewIntent`（`ACTION_VIEW` 进来的文件直接 `importBook`，`mLastOpenUri` 去重）
- **`AndroidManifest.xml`**：`ShelfActivity` 加 `VIEW` intent-filter（`content` / `file` scheme，`text/plain`、`application/xhtml+xml`、`application/octet-stream`、`application/x-fictionbook+xml`、`application/epub+zip`、`application/pdf`、`application/x-mobipocket-ebook`、`application/vnd.amazon.ebook`、`application/vnd.oasis.opendocument.text`、`application/rtf`、`text/rtf`、`text/html`、`text/markdown`）
- **`tools/BookBatch.java` / `BookDiff.java` / `BookSmoke.java`**：分派判断同步改 `isStructuredBook`
- **`tools/make-samples.js`**：新增 `sample.fb2`（2 section + epigraph + binary 图片）、`sample.html`（title + style/script 要丢 + `<br>` + 实体）、`sample.rtf`（`\uN?` 中文 + `\'hh` GBK 字节 + `\pict`）、`sample.odt`（`text:h`/`text:p` + span + line-break + 脚注）、`sample.md`（标题 / 强调 / 列表 / 引用 / 链接 / 图片 / 代码块）
- **`tools/ParseCheck.java`**：新增 `checkFb2` 9 条、`checkHtml` 9 条、`checkRtf` 8 条、`checkOdt` 9 条、`checkMarkdown` 10 条，24 → **72** 条，全绿
- **`tools/check.sh`**：编译清单加 `RtfParser.java`
- **HONOR 300 Pro 真机（`AB8DUT4B20000347`，Android 17 / SDK 37，1224×2700）v1.9.7 验证**（旧版 v1.9.6 覆盖装 v1.9.7，versionCode 26 → 27）：
  - 系统文件选择器导入 4 种：`灯下漫笔.html` → 书架「2 章 · 0.0% · HTML」；`夜读笔记.rtf` → 「2 章 · 0.0% · RTF」，阅读页正文「第一章 灯下 / 窗外下着细雨，灯影在纸上摇晃。/ 他说：中文 也能解。/ 第二章 夜读 / 书页翻动，像风穿过竹林。」（`\'d6\'d0\'ce\'c4` 正确解成「中文」、`\pict` 没漏出）；`山行记.odt` → 「2 章 · 0.0% · ODT」；`星夜札记.md` → 「2 章 · 5.8% · MD」
  - **FB2 坑**：荣耀系统把 `.fb2` 识别成 `application/octet-stream`，DocumentsUI 的「最近 / 文档」视图都不列它（即使显式传 `application/octet-stream` 也显示「无任何文件」）→ 加 `ACTION_VIEW` 入口后用 `am start -a android.intent.action.VIEW -d 'content://com.android.externalstorage.documents/document/primary%3ADocuments%2F雾港手记.fb2' -t application/octet-stream --grant-read-uri-permission -n com.dudu.reader/.ui.ShelfActivity` 打开成功 → 直接进 `ReaderActivity`，正文「第一章 起雾 / 海雾来时，钟声也哑了。/ 港口在雾里只剩轮廓。/ 灯塔的光转了一圈又一圈。」；回书架显示「2 章 · 0.0% · FB2」
  - 测完删 `/sdcard/ui.xml`、`/sdcard/Documents/测试.xyz`；5 本测试书留在书架（灯下漫笔 / 夜读笔记 / 山行记 / 星夜札记 / 雾港手记）
- **未验证**：Leaf3、小米平板 6 Max 14 离线未装 v1.9.7；FB2 在系统文件选择器里仍选不到（只能走「用其他应用打开」）
- **坑**：Java 注释里出现 `\u` 会被编译器当 Unicode 转义报「非法的 Unicode 转义」→ 注释里改写「反斜杠 u」；`text:(h|p)` 正则要写成 `([^>]*)>([\s\S]*?)` 三个组（组 1 标签、组 2 属性、组 3 内容）；RTF 的 `\'hh` 不能一个字节一个字节解（GBK 是双字节）→ 攒 `ByteArrayOutputStream` 后整段 `new String(bytes, charset)`
- **版本**：`versionCode 27` / `versionName 1.9.7`，release 包 42,834,712 B，md5 `dd6063e3f9cad9b76d1c0b94d2624d3e`，sha256 `a86511d69f5cd57714c6bfe927c85a59e78f551b4c99c74057e58b0d0adf4bea`

### v1.9.6 变更（2027-01-01）

- **起因**：用户「按钮风格就按此图（检查一下，所有按钮都按此风格，浅色底，深色字），按钮高度在此基础上增加20%，leaf3能触发即可（主界面的“关于”按钮能触发，也许跟这个按钮一样高或再加10个像素就可以触发），不要另起一行，除非空间不够。」
- **`ui/PillButton.java`**：新增 `ACCENT_STROKE_DP = 2`；`style(...)` 里 `fill = Theme.mix(palette.mFg, palette.mBg, isSolid ? 0.10f : 0.05f)`、`textColor = palette.mFg`（永远深色字）、`strokeDp = isSolid ? 2 : 1`、`strokeColor = isSolid ? palette.mRuby : palette.mBorder`；非 MaterialButton 分支无条件 `setStroke`（原来描边只有非实心才有）。`isSolid` 语义变为「强调（主操作）」——只换强调色描边，不再用深底浅字。调用点一处没动，书架 / 阅读页顶栏 / 目录 / 书签 / 生字本 / 设置 / 对话框的按钮和 chip 一起变
- **`ui/SettingsSheet.java`**：`styleChip` 选中态改为 `mix(fg, bg, 0.10)` 底 + `mRuby` 2dp 描边、未选中 `mix 0.05` + `mBorder` 1dp，文字一律 `mPalette.mFg`
- **新增 `ui/FlowBarMath.java`**（纯 Java，可进自检）：`MIN_TITLE_DP = 96`、`singleRow(available, rowWidth, minTitleWidth)`（`available - rowWidth >= minTitleWidth`）、`singleTitleWidth(available, rowWidth)`（`max(0, available - rowWidth)`）
- **新增 `ui/FlowBarLayout.java`**（`LinearLayout` 子类，`onMeasure` 里决定单行 / 折行）：第 0 个子 View 是标题块、第 1 个是按钮排。`naturalRowWidth` 逐个子 View 按 AT_MOST + UNSPECIFIED 量自然宽再加左右 margin；`FlowBarMath.singleRow(available, rowWidth, dp(MIN_TITLE_DP))` 为真 → HORIZONTAL、标题 `0dp + weight 1`、按钮排 `WRAP_CONTENT`、按钮 `WRAP_CONTENT`；否则 VERTICAL、标题 `MATCH_PARENT`、按钮排 `MATCH_PARENT`、每个按钮 `0dp + weight 1`、按钮排 topMargin 6dp。只改 LayoutParams 字段、不调 `setLayoutParams`（避免量布局时反复 requestLayout）
- **`res/layout/activity_pdf_reader.xml`**：根布局 `LinearLayout` → `com.dudu.reader.ui.FlowBarLayout`（`orientation="horizontal"`、`gravity="center_vertical"`、`paddingLeft 8dp / paddingRight 16dp / paddingTop / paddingBottom 6dp`、`background #EFE8D8`、`elevation 6dp`）；`pdfTitleBlock` `layout_width=0dp layout_weight=1`（`pdfBookLabel` 12sp、`pdfInfoLabel` 14sp）；`pdfButtonRow` `WRAP_CONTENT`；4 个 `AppCompatButton` `textSize 12sp`、`minWidth / minHeight 0`、`paddingLeft / Right 8dp`、`layout_width / height WRAP_CONTENT`，前 3 个 `layout_marginEnd 6dp`
- **`ui/PdfReaderActivity.java`**：`styleButton` → `PillButton.style(button, palette, false, true, 18, 10, 2, 12)`（18dp ≈ 截图 28px × 1.2 = 34px，12sp 字、padH 10dp、padV 2dp）；`showJumpDialog()` 末尾补 `UiStyle.styleDialog(dialog, palette)`
- **布局 `<Button>` → `androidx.appcompat.widget.AppCompatButton`**：`activity_reader.xml`(3)、`activity_shelf.xml`(3)、`activity_vocab.xml`(8)、`dialog_chapter_pager.xml`(3)、`dialog_custom_color.xml`(2)、`dialog_voice_record.xml`(2)、`item_vocab.xml`(1)。生字本「开始复习」按钮（`match_parent` 宽）在 MaterialButton 分支下整颗纯黑 (0,0,0)、文字被盖，换掉后填充 (227,221,207) + 强调描边 + 深色字正常
- **`tools/FrameCheck.java`**：新增 `topBarLayout()` 10 条（Leaf3 `674-8-16=650` / 行宽 202 单行、标题宽 448；360dp 单行；320dp 折行；刚好 96 单行；差 1 折行；标题宽不为负；大按钮 250 → 320dp / 360dp 折行、400dp 单行），99 → **109** 条
- **`tools/check.sh`**：编译清单加 `FlowBarMath.java`
- **Leaf3 真机（`6D6B80DF`，Android 11，1264×1680）v1.9.6 验证**：
  - PDF 顶栏单行：`pdfTopBar [0,0][1264,95]`、`pdfTitleBlock [15,11][829,80]`、`pdfButtonRow [829,28][1234,62]`、上一页 `[829,28][933,62]`、下一页 `[944,28][1048,62]`、跳页 `[1059,28][1141,62]`、版式 `[1152,28][1234,62]`（高 34px = 28px + 20%）；填充 (237,231,217)、文字最深 (58,50,40)
  - 4 个按钮点测：上一页 27→26、下一页 26→27、跳页对话框（27 预填、取消 / 确定浅底、确定强调描边）、版式对话框；切「整页」副标题「共 559 页 · 整页」，切回「去留白」恢复
  - 浅底深字全局：书架「导入书籍」填充 (227,221,207)（强调描边）、「关于」/「未分类」chip (237,231,217)、选中 chip 强调描边；阅读页顶栏「书签 ●」强调描边 + 圆点、「朗读 / 设置」普通；书签面板、目录面板（上一页 disabled 灰、下一页、跳转强调描边）、设置面板 chip 选中 / 未选中；生字本顶栏、学会 / 已学会 / 开始复习 / 显示答案 / 再练一次 / 认识了 / 退出复习全部正常
  - 窄屏折行：`wm size 560x1280` → `pdfTopBar [0,0][560,140]`、标题 `[15,11][530,80]`、按钮排 `[15,91][530,125]` 均分 4 个（两行）；`wm size 700x1280` → 单行 `[265,28][670,62]`；已 `wm size reset`，恢复后「关于」`[1159,119][1241,151]` 可触发
  - 测完清掉测试数据（书签取消、学会恢复、版式回「去留白」、删 `/sdcard/_t.png`、`/sdcard/_u.xml`），设备停在书架
- **HONOR 300 Pro 真机（`AB8DUT4B20000347`，Android 17 / SDK 37，1224×2700，density 520）v1.9.6 验证**（旧版 v1.9.2 覆盖装 v1.9.6，versionCode 22 → 26）：
  - 书架：「导入书籍」`[793,179][1015,252]`（73px，强调描边）、「关于」`[1041,182][1185,249]`（67px），填充 (215,206,186) / (224,215,194)、文字最深 (65,55,44)；「全部」选中 chip 强调描边
  - PDF 顶栏单行（《印度对华战争》第 22 页）：`pdfTopBar [0,123][1224,312]`、`pdfTitleBlock [26,143][458,286]`、`pdfButtonRow [458,181][1172,248]`、上一页 `[458,181][641,248]`、下一页 `[661,181][844,248]`、跳页 `[864,181][1008,248]`、版式 `[1028,181][1172,248]`（高 67px，与「关于」同高——HONOR 系统字体行高大，按钮被文字撑高）；填充 (217,205,179)（= 顶栏底色，mix 0.05）、文字 (65,55,44)
  - 4 按钮点测：上一页 22→21、下一页 21→22、跳页对话框（预填 22、取消普通 / 确定强调描边、深色字）、版式对话框（当前项打勾 → 选「整页」副标题「共 559 页 · 整页」→ 切回「去留白」）
  - 书架「关于」→ 对话框版本 1.9.6（检查更新普通、知道了强调描边）；阅读页顶栏（《满唐华彩》第 85 章）书签 / 朗读 / 设置 `[717,169][873,262]` 等浅底深字；设置面板 chip 选中（段首缩进）强调描边、未选中浅底；横向滑出「生字本（5 字）」进入生字本
  - 生字本「开始复习」`[39,2502][1185,2595]` 填充 (227,218,198) + 强调描边 + 深字（黑底问题已修）；「学会」/「全部」/「清已学会」正常；复习页「显示答案」强调描边、「退出复习」普通，翻面后「再练一次」普通 /「认识了」强调描边
  - 测完删 `/sdcard/_h.png`、`/sdcard/_u.xml`（`/data/local/tmp` 原有旧 apk 未动），设备停在书架
- **小米平板 6 Max 14 真机（`256070d9`，`2307BRPDCC`，Android 15 / SDK 35，物理 1800×2880 横屏 2880×1800，density 360）v1.9.6 验证**（旧版 v1.8.5 覆盖装 v1.9.6，versionCode 15 → 26）：
  - 书架：「导入书籍」`[2581,110][2735,164]`（54px，强调描边）、「关于」`[2753,112][2853,162]`（50px），文字 (57,50,41)；「全部」选中 chip 强调描边
  - PDF 顶栏单行（推送 `build/pdfs/india.pdf` → `/sdcard/Documents/印度对华战争.pdf` 后用系统文件选择器导入）：`pdfTopBar [0,0][2880,140]`、`pdfTitleBlock [18,14][2348,122]`、`pdfButtonRow [2348,43][2844,93]`、上一页 `[2348,43][2475,93]`、下一页 `[2489,43][2616,93]`、跳页 `[2630,43][2730,93]`、版式 `[2744,43][2844,93]`（高 50px）；填充 (225,216,196)、文字 (57,50,41)
  - 4 按钮点测：下一页 1→2、上一页 2→1、跳页对话框（预填 1，取消 `[1803,973][1914,1041]` / 确定 `[1914,973][2025,1041]`）、版式对话框（当前项打勾 → 选「整页」副标题「共 559 页 · 整页」→ 切回「去留白」）
  - 「关于」对话框版本 1.9.6（检查更新 (236,231,218) / 知道了 (226,221,208)+强调描边，文字 (57,50,41)）；《大国航空》阅读页顶栏书签 `[2529,34][2637,102]` / 朗读 `[2646,34][2754,102]` / 设置 `[2763,34][2871,102]` 浅底深字；设置面板 chip 选中（段首缩进、标准 40）强调描边、未选中浅底；书签面板（「＋ 在本页加书签」/「关闭」）、目录面板（上一页 disabled 灰字、下一页、清空 ruby 字）正常
  - 测完删 `/sdcard/_m.png`、`/sdcard/_u.xml`；平板原本没有任何 PDF，`/sdcard/Documents/印度对华战争.pdf` 与书架上的这本书保留
- **未验证**：更大字号下的折行只在单测里覆盖；Leaf3 上「导入书籍」没点开文件选择器（v1.9.5 测过流程）
- **坑**：`MaterialButton`（布局 `<Button>`）在 `layout_width=match_parent` 时背景 tint 失效、整颗变纯黑 → 布局里一律用 `AppCompatButton`；Leaf3 顶栏 3 秒自动收起，`input tap` 后要 `sleep 0.35~0.5` 立刻 `uiautomator dump` / `screencap`，sleep 太长 dump 到的是已隐藏的顶栏
- **版本**：`versionCode 26` / `versionName 1.9.6`，release 包 42,834,712 B，md5 `b9fb08579232ee18a5d4f8b9ac044084`，sha256 `b7a5842a2c0a8816512afdb9888d4e345cc3f3b0a265a039831374be7bc94e14`

### v1.9.5 变更（2027-01-01）

- **起因**：用户「在 leaf3 上“版式”按钮按不到，这组按钮放大一些，leaf3 在靠近屏幕边缘的位置触摸不太好。现在是自动去留白，没测到全页显示。希望整页时能自由放大或缩小页面」
- **`res/layout/activity_pdf_reader.xml`**：顶栏 `pdfTopBar` 改纵向两行——`pdfTitleBlock`（书名 12sp + 副标题 14sp，占满整行）在上，`pdfButtonRow` 在下：4 个按钮各 `layout_width=0dp` / `layout_weight=1` / `layout_height=44dp` / `textSize=16sp`，间距 6dp，顶栏 `paddingLeft 8dp / paddingRight 16dp`；按钮标签改为 `androidx.appcompat.widget.AppCompatButton`
- **`ui/PdfReaderActivity.java`**：`styleButton` 改 `PillButton.style(button, palette, false, true, 44, 10, 4, 16)`；insets 监听里顶栏 padding 改 `dp(8), dp(6)+bars.top, dp(16), dp(8)`
- **`ui/PdfViewGeometry.java`**：新增 `MIN_ZOOM = 0.4f`，`setZoomAt` 下限 1 → `MIN_ZOOM`；`ZOOM_EPS` 由 1.02 改为 0.02（语义变为「与 1 的差」），`isZoomed()` → `Math.abs(mZoom - 1f) > ZOOM_EPS`，`setFrame` / `onBitmapChanged` / `settle` 改判 `!isZoomed()`；`settle` 在接近 1 时吸附回 1 并回框中心，画面比视图小时居中
- **`tools/FrameCheck.java`**：几何断言更新（0.5 能缩到且算偏离适配、0.4 下限、缩小松手不回弹、缩小时拖不动、1.01 / 0.99 吸附回 1、0.9 缩小换页保持 zoom 与中心、整页 0.4~4、双击复位），77 → **99** 条，全绿
- **Leaf3 真机（`6D6B80DF`，Android 11，1264×1680）v1.9.5 验证**：
  - 顶栏 4 按钮 bounds：上一页 `[15,91][311,174]`、下一页 `[322,91][618,174]`、跳页 `[629,91][926,174]`、版式 `[937,91][1234,174]`（旧版 32px 高、版式 `[1170,32][1256,64]` 距右边 8px）；「版式」一点即开，上一页 / 下一页 / 跳页都正常
  - 《印度对华战争》切「整页」→ 整页显示（留白回来、字变小、副标题「共 559 页 · 整页」）；双指缩小 → 页面缩到约一半居中（0.4 下限）；双指放大 → 约 1.15 倍；放大后点右翻页保持比例；双击复位；切回「自动去留白」恢复
  - 强杀重开仍记住「整页」；版式对话框当前项打勾
  - 测完删 `/data/local/tmp/pinch2.dex`、`tap.dex`、`pinch.dex`、`/sdcard/_t.png`、`/sdcard/_u.xml`
- **未验证**：HONOR 300 Pro（离线）未装 v1.9.5
- **坑**：`MaterialButton` 在「weight 均分 + 显式 44dp 高 + `setPadding`」组合下整颗被涂成纯黑（背景 tint 失效、文字被盖住）→ 换 `AppCompatButton` 走 `GradientDrawable` 分支即正常；双指注入 12ms×24 步太快 ScaleGestureDetector 收不到过程，改 40ms×40 步才生效
- **版本**：`versionCode 25` / `versionName 1.9.5`，release 包 42,834,712 B，md5 `74b3d87cf9798f61f3daa434f5a46aa5`，sha256 `eb98a02d5c9efa37ed39e674d4ffcd8d53cba35d64c90d275933d6933d6f240d`

### v1.9.4 变更（2027-01-01）

- **起因**：用户「加个选项吧，一种是整页模式，另一种就是改过的自动去掉页边留白」
- **`data/ReaderSettings.java`**：新增 `KEY_PDF_CROP = "pdfCrop"`，`mIsPdfCropOn` 默认 `true`；`isPdfCropOn()` / `setPdfCropOn(boolean)`（写 SharedPreferences，跨会话保留，所有 PDF 共用这一个开关）
- **`res/layout/activity_pdf_reader.xml`**：顶栏「跳页」右侧新增 `pdfModeBtn`（「版式」，`PillButton.styleCompact` 同款小胶囊，bounds `[1170,32][1256,64]`）
- **`res/values/strings.xml`**：`pdf_mode`「版式」、`pdf_mode_title`「PDF 版式」、`pdf_mode_crop`「自动去留白（字更大）」、`pdf_mode_full`「整页（保留四周留白）」、`pdf_mode_no_frame`「这本书没有可裁的页边留白，两种版式看起来一样」、`pdf_info_crop`「共 %1$d 页 · 去留白」、`pdf_info_full`「共 %1$d 页 · 整页」
- **`ui/PdfViewGeometry.java`**：新增 `setFrameAndReset(l, t, r, b)` = `setFrame` + `reset`（换框并复位，回到新框适配大小）
- **`ui/PdfPageView.java`**：新增 `setFrameAndReset(RectF)`（同上，再 `clamp`）
- **`ui/PdfReaderActivity.java`**：
  - 字段 `mActiveFrame`（当前生效的内容框；`null` = 整页适配）、`mFrame` / `mFrameProbed` 改 `volatile`（解码线程写、UI 线程读）
  - `showPage`：解码线程只 `ensureFrame()` + 渲染；UI 线程回帧时 `applyActiveFrame(mSettings.isPdfCropOn() ? mFrame : null, false)`，再 `updateInfoLabel()`、`setBitmap`
  - `applyActiveFrame(frame, force)`：内容框没变且不强制 → 什么都不做（翻页保持放大状态的关键：`setFrame` 在放大时会重新夹紧中心）；变了或 `force` → `setFrameAndReset`
  - `showModeDialog()`：`AlertDialog.setSingleChoiceItems`（当前版式打勾）→ 选中即切换；`setPdfCrop(crop)`：写设置 → `applyActiveFrame(..., true)` → 刷新副标题；没有内容框的书选「自动去留白」时 Toast 提示一句
  - `updateInfoLabel()`：有内容框时按版式显示「共 N 页 · 去留白 / 整页」，没有内容框仍是「共 N 页」
  - 修 `mFrame` 读取竞态：`showPage` 里不再带解码线程算的 `crop` 快照，统一在 UI 线程按当前设置取
- **`ui/UiStyle.java`**：`tintList` 换 `TintAdapter` 前记下 `list.getCheckedItemPosition()`，换完 `setItemChecked(pos, true)` 恢复——否则 `setAdapter` 会把单选对话框的勾清掉（真机上第一版对话框两个选项都没勾）
- **自检**：`tools/FrameCheck.java` 加 15 条（切版式前已放大 → `setFrameAndReset(0,0,1,1)` 后 zoom=1、中心 0.5/0.5、框 0/1、不算放大；整页 `baseScale = min(vw/bw, vh/bh)` 且显示不超视图；内容框适配比整页大；切回内容框后 zoom=1、中心=框中心、`baseScale` 还原）；FrameCheck 62 → **77**，全绿
- **Leaf3 真机（`6D6B80DF`，Android 11，1264×1680）v1.9.4 验证**：
  - 顶栏 4 个按钮「上一页 下一页 跳页 版式」不挤（版式 `[1170,32][1256,64]`）；副标题「共 559 页 · 去留白」
  - 点「版式」→ 对话框「PDF 版式」两项，当前项打勾；选「整页」→ 当前页立刻变成整页适配（上下留白回来、字变小），副标题「共 559 页 · 整页」；再开对话框「整页」打勾；切回「自动去留白」→ 字变大、副标题回「去留白」
  - 强杀 `am force-stop` 重开 → 仍是「整页」版式（设置记住）；再切回去留白
  - 《004东郭先生》（JPEG 整页图，`probe` 返回 null）：两种版式一样，副标题仍是「共 84 页」（不显示去留白/整页）；选「自动去留白」Toast「这本书没有可裁的页边留白，两种版式看起来一样」；放大后翻页仍保持
  - 测完删除东郭先生条目、删掉 push 的 `/sdcard/Documents/004东郭先生.pdf` 与 `/data/local/tmp/pinch.dex`，书架恢复「印度对华战争」置顶
- **未验证**：HONOR 300 Pro（离线）未装 v1.9.4；放大状态下直接切版式的「复位到新框」只在单测覆盖（真机上只测了未放大时切换）
- **版本**：`versionCode 24` / `versionName 1.9.4`，release 包 42,834,712 B，md5 `d41cc2ff0fa5a47ed10b9a2374270741`，sha256 `2d28a82dbbe46d6f5ea2c8f411efc813ad22610a977e6c22d9be1b8355d24ec6`

### v1.9.3 变更（2027-01-01）

- **起因**：用户「pdf 留白多，一般阅读时会放大，让有字的部分屏占比更大，在放大后，换到下一页时仍保持同样的比例和位置。请用《印度对华战争.pdf》来调试」
- **新增 `service/PdfContentFrame.java`**（纯 Java，~330 行）：探测全书统一内容框
  - `boxOfBits(byte[] bits, w, h)`：1bpp 打包位图（每字节 8 像素高位在前，1=墨）→ 行/列墨量投影 `span(ink, thr, gap, minLen)`：行 `thr=max(2,round(w*0.01))`、`gap=max(2,round(h*0.012))`、`minLen=max(3,round(h*0.02))`；列 `thr=max(2,round(h*0.01))`、`gap=max(2,round(w*0.02))`、`minLen=max(3,round(w*0.02))`；块按 gap 合并、块长不足丢弃（去扫描噪点）；四周 `BOX_PAD=0.005`。另有 `boxOfArgb(int[] argb, w, h)`（亮度 `(r*77+g*150+b*29)>>8 < 128` 算墨）
  - `usable(box)`：宽、高都 ≥ `MIN_FILL=0.40`（章首页、标题页、空白页不算样本）
  - `probe(PdfDoc doc, int pageCount, float viewW, float viewH)`：先看页 0 与中间页是否「整页一张 CCITT 图」（`scanImageOfPage` 只认 CCITT/CCF 滤镜），都不是直接返回 `null`（纯文字 / 图文混排 / JPEG 扫描书不做）；等距抽 `min(17, pageCount)` 页，样本不足 `MIN_SAMPLES=3` 返回 `null`；并集后加 `MARGIN=0.02` 安全边；放大收益 `gain(frame, viewW, viewH, pageW, pageH) < MIN_GAIN=1.04` 返回 `null`
  - `isScanPage(doc, index, images)` 从 `PdfReaderActivity` 搬来（单张图、CCITT*/CCF*/DCTDecode/DCT、尺寸 ≥ 页面 50%、`/Rotate` 90/270 宽高互换）
  - **《印度对华战争.pdf》实测**：559 页；位图第 0/1 页 832×1192、其余 736×1142；空白页 [9,63,321,503]；正文页内容框中位 L 0.098 / T 0.106 / R 0.879 / B 0.877。Java 实现 `probe` 结果 **`Box(0.0592, 0.0766, 0.9299, 0.9199)`**，耗时 114 ms，全书 559 页 **0 页内容落在框外**，4 页空白；Leaf3 上相对整页适配增益 **1.186×**，HONOR 上 1.149×
- **新增 `ui/PdfViewGeometry.java`**（纯 Java，可进自检）：视图几何状态只有 `mZoom`（1~`MAX_ZOOM=4`，相对内容框适配）与归一化中心 `(mCenterU, mCenterV)`（0~1 相对位图宽高）
  - `baseScale(viewW, viewH, bmpW, bmpH) = min(viewW/(bmpW*fw), viewH/(bmpH*fh))`；`displaySize` = `bmpW*base*zoom, bmpH*base*zoom`；`displayOrigin = (viewW/2 - centerU*dw, viewH/2 - centerV*dh)`
  - `setZoomAt(zoom, fx, fy, ...)` 焦点补偿：先算焦点下归一化点 `u = centerU + (fx-cx)/dw`，改 zoom 后反算 `centerU = u - (fx-cx)/ndw`；`panBy(dx, dy)`：`centerU -= dx/dw`
  - `clamp()`：`halfU = viewW/(2*dw)`，`centerU = halfU>=0.5 ? 0.5 : max(halfU, min(1-halfU, centerU))`；`settle()`：`zoom < ZOOM_EPS=1.02` 时回 1 并回框中心
  - **`onBitmapChanged()`（翻页保持的关键）**：未放大 → 回框中心；放大 → **原样保留 zoom 与归一化中心**；`setFrame` 无效框（宽或高 < `MIN_FRAME=0.05`）退回 (0,0,1,1)
- **`ui/PdfPageView.java` 重写**：去掉 `mTx/mTy/mBaseScale`，全部委托 `PdfViewGeometry mGeo`；`setFrame(RectF)`（set 后 `clamp`）、`setBitmap(Bitmap)`（null → 清空复位；非 null → `onBitmapChanged()` + 按新位图尺寸 `clamp`）、`isZoomed()` / `resetZoom()` / `zoom()`；`onScale` → `setZoomAt(zoom*factor, focusX, focusY, ...)`，`ACTION_MOVE` 单指放大时 `panBy`，`ACTION_UP/CANCEL` → `settle`；`onSizeChanged` clamp
- **`ui/PdfReaderActivity.java`**：新增字段 `mFrameProbed / mFrame`；`ensureFrame()` 在解码线程首次调用，`PdfContentFrame.probe(...)` 结果转 `RectF`（异常 / OOM → null 退回整页）；`showPage` 里 UI 线程**先** `mPageView.setFrame(newFrame)` 再 `setBitmap(result)`；`renderPage` 改调 `PdfContentFrame.isScanPage`（删私有 `isFullPageScan`）
- **自检**：新增 `tools/FrameCheck.java` 62 条（`boxOfBits` 合成 G4 位图 / 全白 null / 稀疏噪点 null / `usable` 正反例、`boxOfArgb`、`union/pad/gain`、`PdfViewGeometry` 初始态、`baseScale`、焦点补偿、`panBy`、换页后 zoom 与归一化中心保持且整页显示高度不变、夹紧上下限、zoom 1~4、回弹回框中心、非对称框中心、无效框退回整页、1.05 算放大保留、未放大换页回框中心）；`tools/check.sh` 编译清单加 `PdfContentFrame.java`（紧跟 CcittFax）与 `PdfViewGeometry.java`（紧跟 PageFlip），步骤 7 接入 `FrameCheck`；全量 10 套 2816 条 + PdfCheck 24 条 + **FrameCheck 62 条** 全绿
- **Leaf3 真机（`6D6B80DF`，Android 11 / SDK 30，1264×1680）v1.9.3 验证**：
  - 内容框适配生效：第 16 页字明显变大、左右留白消失（截屏墨迹行 59..1580、列 144..1132）；正文行距 57 px（适配后）vs 旧版 48 px
  - 双指放大（`PinchInject out`）→ 放大、中心不动；放大后点右 1/3 翻页（16→17）**保持**；放大后单指拖动再翻页（17→18）**保持**；放大后点左 1/3 翻上一页（20→19）**保持**；连续翻两页（18→19→20）保持
  - 快速双击（`TapInject 632 840 2 120`，间隔 120 ms）→ 复位回内容框适配（行距 56.5）
  - 跨位图尺寸页：第 1 页（832×1192）放大 → 翻到第 2、3 页（736×1142）保持；往返：第 3 页放大拖动 → 翻到 2 → 翻回 3 保持
  - 空白页 64、章首页 65「第一章 对撞的方针」显示正常未被裁
  - 回归：`build/FrameProbe2` 对本地 22 个 PDF 跑 `probe`，**只有 `india.pdf` 返回 Box，其余 21 个（电子保单、社保、合伙企业、05712、东郭先生、1从水手到囚徒、舰船知识等）全部 null** → 非 CCITT 扫描书仍走整页适配，行为不变
  - 非扫描书回归：Leaf3 导入《004东郭先生》（JPEG 整页扫描图，84 页）→ 第 1 页封面、第 2 页书名页整页适配显示正常（`probe` 返回 null，不裁边）；测完删除条目、删掉 push 的 `/sdcard/Documents/004东郭先生.pdf`，书架恢复原样
- **未验证**：HONOR 300 Pro（离线）未装 v1.9.3；真机双指/双击靠 `app_process` 注入（`PinchInject` / `TapInject`，反射 `InputManager.injectInputEvent`）完成，`uiautomator runtest` 在 Leaf3 固件上缺 `android.test.RepetitiveTest` 跑不起来
- **版本**：`versionCode 23` / `versionName 1.9.3`，release 包 42,830,616 B，md5 `e5ccbd73d5b3b1b4194cde5bcc3a6b40`，sha256 `7dece288458385c6eeef053dc361f8744dbbdba748dcf94f12fda0ff533eda13`

### v1.9.2 变更（2027-01-01）

- **双路径渲染**（`ui/PdfReaderActivity.java`）：每页只有一张占满页面的扫描图（滤镜为 CCITT* / CCF* 或 DCTDecode，且图宽高 ≥ 页宽高的 50%，`/Rotate` 90/270 时宽高互换）→ 走自带解码（`decodeScanImage`，原 CCITT G4 / DCT / Flate 逻辑）；其余页面（纯文字、图文混排、Form XObject、滤镜链 `[/FlateDecode/DCTDecode]`、`[/ASCII85Decode/DCTDecode]`、多图 + SMask 等）→ 整页交给系统 `android.graphics.pdf.PdfRenderer`（PDFium）。页数以系统 `PdfRenderer.pageCount()` 为准，`PdfDoc.open` 失败（加密 / 结构特殊）则 `mDoc = null` 只走系统渲染
- **新增 `service/PdfPageRenderer.java`**（~110 行）：`ParcelFileDescriptor.open(file, MODE_READ_ONLY)` → `new PdfRenderer(pfd)`；`pageCount()`；`renderPage(index, longSide)`：`openPage` → 按 `longSide = min(2200, max(1400, max(屏幕宽, 屏幕高)))` 等比缩放 → `Bitmap.createBitmap(bw, bh, ARGB_8888)` → `eraseColor(WHITE)` → `page.render(bmp, null, null, RENDER_MODE_FOR_DISPLAY)` → `finally page.close()`；位图超 32 MB 减半重算；`openIfNeeded` 捕 `SecurityException`（加密 PDF）转 `IOException("加密的 PDF 打不开")`；`close()` 幂等；全部 `synchronized`
- **`PdfDoc` 两个真 bug**：
  - `readXrefStream(pos)`：startxref 指向的是 `N G obj` 开头（不是对象体），原代码直接 `parseObjectAt((int) pos)` 解析出数字 `N` 不是 Stream → 抛「xref 流解析失败」。修法：先用 `Parser` 读 3 个 token，第 3 个是 `"obj"` 就从 `head.mPos` 解析对象体；同时补 `/DecodeParms<</Columns N/Predictor 12>>` 的 PNG 预测器还原 `undoPngPredictor(data, cols, 1)`（行首 `ft` 0~4：None / Sub / Up / Average / Paeth）
  - `readFromObjectStream` 头部循环：`readInt` 先跳空白再 `while (data[p] != ' ') p++` 把偏移数字也吞掉，导致偏移读成 0。修法：新增 `parseInt(byte[] data, int from, int to)`，按「跳空白 → 读数字区间 → 跳空白 → 读数字区间」成对解析 `objNum offset`
- **`ShelfActivity.importPdf`**：页数先问 `new PdfPageRenderer(temp).pageCount()`（finally close），失败或 ≤ 0 再退回 `PdfDoc.open(temp).pageCount()`；都拿不到才抛「这本 PDF 里没找到页面，可能不是标准文件」
- **自检**：`bash tools/check.sh` 全绿（10 套 2816 条 + PdfCheck 24 条，失败 0，未加新断言）
- **离线普查（18 本手机上的 PDF，PyMuPDF 2.3 + 自带 `PdfDoc` 逐本对照）**：纯文字（合伙协议 10 页 / 登记申请书 10 页 / 常州社保 1 页 / 成都社保 1 页横版 1978 个文字算子）、文字 + 多 logo 发票（2511 等 6 份 + ceea4a 2 份，xref 流 + PNG 预测器 + Indexed + SMask）、图文混排电子保单 4 份（滤镜链 Flate+DCT、ICCBased、Indexed + PNG predictor 15、SMask）、Form XObject 封装 05712（15 页）、ASCII85 + DCT 整页图 1从水手到囚徒（137 页）、对象流页树 舰船知识（36 页）、DCT 整页图 004东郭先生（84 页）、CCITT G4 整页图 印度对华战争（559 页）
- **HONOR 300 Pro 真机（`AB8DUT4B20000347`，Android 17 / SDK 37）v1.9.2 逐本导入验证**：
  - 纯文字：《合伙协议（有限合伙）》第 1 / 6 页文字清晰；《合伙企业登记（备案）申请书》第 1 页表格 + 标题正常（10 页）；《常州市社会保险个人社保参保证明》1/1 标题 + 二维码 + 表格 + 水印正常；《成都市社会保险个人社保参保证明》1/1 横版表格正常
  - 图文混排：《电子保单_PDAA202551010001031390》3 页全看（logo / 二维码 / 表格 / 红色印章）；《电子保单_PDZA202551010001173865》3 页全看；《电子保单_PDAA202451010001021797》3 页（含绿色底纹 + 水印 + 印章）；《25117000001244877521》发票 1/1；《ceea4a2aacc44a4e82cf031c9bf5e09d》发票 1/1（v1.9.1 打不开）；《ceea4a2aacc44a4e82cf031c9bf5e09d-1》1/1；《d93c3e07c51a4e44bbb3cbb005eed275》1/1；《26117000000362774610》发票 1/1
  - 其它：`05712b17c98dc3c90bb1b1cabb1800f0`（Form XObject）15 页；《1从水手到囚徒》137 页，第 1 / 3 页正常；《[舰船知识][198203][30]》36 页（书架显示 36 页，跳页到 36/36 显示正常，v1.9.1 只解析出 15 页）；回归《印度对华战争》559 页、《004东郭先生》84 页走自带解码路径显示不变
  - 测试完删掉全部临时导入条目，书架恢复原有 3 本 PDF
- **未验证**：Leaf3（Android 11 / SDK 30）未装 v1.9.2（`PdfRenderer` 是 API 21 就有，理论兼容，但未实测）；加密 PDF 走 `PdfPageRenderer` 的异常路径未构造样本实测
- **版本**：`versionCode 22` / `versionName 1.9.2`，release 包 42,830,616 B，md5 `0614a0a9abe55b1d14462c303e2cc035`，sha256 `ad4b4bd1d394b4021ae54b428e16c8a3fbf5bcf8ba7417145142d231fe035b53`

### v1.9.1 变更（2027-01-01）

- **PDF 容器解析**（`service/PdfDoc.java`，新增 ~1100 行）：`%PDF-` 识别、xref 沿 `/Prev` 链加载（表格式 + 流式）、页树遍历（`/Pages` 递归 `/Kids`）、`/MediaBox`、`/Rotate`、按内容流 `/Name Do` 顺序取图（退化用 `/Resources/XObject` 顺序）、流解码（Flate / CCITT / DCT / RunLength、PNG predictor 10~15）
- **CCITT G4 传真解码**（`service/CcittFax.java`，新增 ~430 行）：ITU-T T.6 二维模式码表（V0/VR1-3/VL1-3/H/P）、PASS 模式取 b1 之后下一个变色点、参考行变色点先合并相邻/重叠黑段再取端点、输出 1bpp 打包位图（高位在前，1=墨）；G3 一维兜底
  - 与 PyMuPDF 原始位图（`pymupdf.Pixmap(doc, xref)`）逐像素比对：第 0/2/100/300/558 页全部 **0 差异**；每页解码 3~9ms
- **PDF 阅读页**（`ui/PdfReaderActivity.java` + `ui/PdfPageView.java` + `res/layout/activity_pdf_reader.xml`，新增）：整页位图按屏幕等比缩放居中；顶栏「书名 + 共 N 页 + 上一页 / 下一页 / 跳页」（3 秒自动收起，点中间呼出）；底栏 `页码/总页数 · 百分比` + 时间 + 电量；点左/右 1/3 翻页；双指缩放最大 4 倍、放大后单指拖动、双击复位；单线程解码、快速翻页丢弃过期页
- **导入与书架**：`ShelfActivity.importPdf` 探页数后把原文件流式拷进 `files/<id>.pdf`（不整本进内存）；同名同体积的旧乱码条目原地覆盖并删旧 `<id>.txt` 与 `chapters_<id>.json`；`Book.mPageCount` 新字段；`BookService.isPdfBook` / `pdfFileOf` / `savePdf` / `hasPdf` / `removeBook` 清理；`shelfMeta` 对 PDF 显示 `N 页 · 进度 · PDF`；文件选择器 MIME 加 `application/pdf`；`openBook` 按 `isPdfBook` 分派到 `PdfReaderActivity`
- **进度**：复用 `BookService.Progress`（`mChapterIndex` 存页号、`mPercent` 存百分比），翻页即存，`onPause` 再 `flushBooks`；重开回到上次那页
- **自检**：`tools/make-pdf.js` 生成 `build/samples/sample-scan.pdf`（3 页 200×280 CCITT G4）；`tools/PdfCheck.java` 24 条断言（页数 / 页对象 / 图像参数 K=-1 / Columns 200 / Rows 280 / ImageMask / 解码字节数 / 黑白边与横杠 / 黑块逐页变化 / 三页互不相同 / MediaBox / G3 不崩 / isPdf 正反例）；`tools/check.sh` 接入，10 套 2816 条 + PdfCheck 24 条全绿
- **HONOR 300 Pro 真机（`AB8DUT4B20000347`，Android 17 / SDK 37）**：v1.9.1 `adb install -r` Success（`versionCode=21 versionName=1.9.1`）；重导 `/sdcard/Documents/印度对华战争.pdf` → 书架 `印度对华战争 · 559 页 · 0.7% · PDF`；第 1 页「目录」、第 4 页（内文 2）、第 16 页（内文 14）、第 300 页（内文 298）逐页核对清晰正确；点右 1/3 翻页、跳页输入 300 → `300/559 · 53.7%`、返回重开恢复到第 300 页、快速连翻 12 页无错页无崩溃
- **未在真机自动验证**：双指捏合缩放（`adb shell` 无权限写 `/dev/input/event6`，`sendevent` 报 Permission denied，只能手测）；Leaf3 未装
- **版本**：`versionCode 21` / `versionName 1.9.1`，release 包 41 MB 左右

### v1.9.0 变更（2027-01-01）

- **分类**：`BookService.Book.mCategory`（`books.json` 的 `category` 字段，缺省 `""`）；`normalizeCategory`（全角空格转半角、trim、`MAX_CATEGORY_LEN=20` 截断）；`setCategory(bookId, category)`（空串=清空）；`getCategories()` / `categoriesOf(books)`（去重、按名字排序）；`filterBooks(books, category, keyword)`（`null`=全部、`""`=未分类、其余按名字精确匹配，再叠加书名关键词小写包含）
  - 书架顶栏下新增**分类筛选条**（`categoryScroll` / `categoryRow`，横向滚动）：`全部` / `未分类` / 每个分类一枚胶囊，选中实心、其余描边；分类不存在了（书删了/改了）自动回到「全部」
  - 长按卡片菜单：置顶 / **分类…** / 删除。新增 `dialog_book_category.xml`：输入框 +「已有分类，点一下直接填入」的胶囊行 + 保存 / 清除分类
  - `strings.xml` 新增：`shelf_search_hint` `shelf_search_clear` `category_all` `category_none` `category_hint` `category_input_hint` `category_existing` `category_menu` `category_save` `category_clear` `shelf_filter_empty` `shelf_search_empty`
- **搜索**：`activity_shelf.xml` 新增 `searchBar`（`searchInput` EditText + `searchClear` 清空按钮，有字才显示）；`TextWatcher` 里 trim + 小写后存 `mKeyword`，只调 `applyFilter()` 在内存 `mAllBooks` 上线性过滤，不读盘；筛选时列表 `scrollToPosition(0)`；空结果文案分「分类下还没有书」与「没找到这本书」两种
- **缓存 + 节流**（书多时翻页慢）：
  - `BookService.readBooks()` 加内存缓存 `mCachedBooks`，用 `books.json` 的 `mtime + size` 判失效；`writeBooks` 同步更新缓存与时间戳
  - `saveProgress` 不再每页整表重写 `books.json`：内存里更新 `lastReadAt` / `progressText` 并置 `mBooksDirty`，`PROGRESS_WRITE_INTERVAL_MS=1000L` 内最多落盘一次；新增 `flushBooks()`，`ReaderActivity.onPause()` 末尾 `saveProgress + flushBooks` 兜底落盘
  - `getBooks / sortByRecent / getBook / addBook / updateBook / removeBook / saveProgress / flushBooks / setCategory / getCategories` 全部 `synchronized`
- **「导入书籍」按钮挪到顶栏**（`activity_shelf.xml`）：原底部整行大按钮删除，改到顶栏「关于」前面（`importBtn` 在 `aboutBtn` 左侧）；`PillButton.styleCompact(...)`（`COMPACT_PAD_H_DP=10` / `COMPACT_PAD_V_DP=2`，导入按钮 `IMPORT_BTN_PAD_V_DP=3`）压扁；Leaf3 实测按钮高 **36px**，标题「嘟嘟阅读」字高 **37px**
- **自检**：`ServiceCheck.checkCategory`（分类归一化 / 截断 / 排序 / 筛选组合）+ `checkCacheAndThrottle`（缓存命中、mtime 失效、1 秒节流、flushBooks 落盘、并发安全）；书架与解析 200 → **231**，全量 2785 → **2816**（10 套全绿）
- **Leaf3 真机（`6D6B80DF`，Android 11）**：v1.9.0 `adb install -r` Success（`versionCode=20 versionName=1.9.0`）；分类、搜索、缓存节流逐项点验通过；「导入书籍」在顶栏「关于」左边，按钮高 36px ≤ 标题 37px
- **Leaf3 上 Documents / Download 逐本导入实测**（系统文件选择器 D-pad 选中 → 导入 → `loadBook` 日志 → 翻一页页脚 → 回书架核对卡片）：**47 项 = 44 PASS + 3 EXPECTED-OOM**
  - `Documents`（文档视图 Documents 文件夹，15 项 = 7 txt + 8 pdf）：**13 PASS + 2 OOM**。txt 7 本全过（三体全集 51 章、回到明朝当王爷 3 章 4.0s、北平无战事 95 章、知否 171 章、终宋 1366 章、赫尔曼·沃克-战争风云 67 章、战争与回忆 479 章）；pdf 6 本过（相对论 13.9s / 130662 页、第一次较量 3.4s、算法心得 13.5s / 130000 页、Grokking 6.7s / 60927 页、和小浩学算法 5.0s、算法的乐趣 3.3s）
  - `Documents/Lib` 9 本 txt 全 PASS（宰执天下 9109 章、满唐华彩 1901、晚明 578、金军围城 1098、赘婿 1196、大明小学生 944、国民法医 1122、爸，这好像是北宋 530、大奉打更人 958）
  - `Download/WeChatDrop`：二鬼子汉奸李富贵 401 章 PASS；`Download/Books`：覆汉 1539 章 PASS
  - 搜索命中（文档视图只显示 txt/epub/pdf，mobi/azw3 要在 Leaf3 根视图搜索才看得到，显示为 BIN 文件）：mobi 18 本 PASS（《赤色黎明》205 章、大江大河 103、大明王朝1566 41、动手学深度学习 313、金庸作品全集 682、进击的智人 25、毛泽东选集全五卷 164、上帝掷骰子吗 14、绍宋 437、王小波全集 356、写给所有人的编程思维 39、雪中悍刀行 255、赘婿-赘婿 804、Fast8 红色 42、Fast8 坏小孩 22、OpenCV3编程入门 434、OpenCV图像处理 86、OpenCV计算机视觉编程攻略 300）；azw3 2 本 PASS（《国家意志》828 章、程序员必读之软件架构 469 章）
  - **3 本 EXPECTED-OOM**（`catch (OutOfMemoryError)` 兜住 → Toast，进程未崩，回书架）：`深度学习与计算机视觉` 160MB PDF（321MB allocation）、`看漫画学Python` 85MB PDF（56.6MB allocation）、`古龙文集` 175MB mobi（67.3MB allocation，与 v1.8.8 结论一致）
  - 过程中记下的 DocumentsUI 行为：文档视图下 `Documents` 文件夹只列 txt/epub/pdf，mobi/azw3 被过滤；搜索只搜当前目录不递归；`input tap` 点卡片无效，只能 D-pad（19/20/22/23）导航；滚过一屏后焦点会丢（`focused_item` 为 None）但 D-pad 计数仍有效
- **版本**：`versionCode 20` / `versionName 1.9.0`，release 包 42,805,984 B，md5 `422d7eaf6c307b782a2e83c9fe165287`，sha256 `be610e9180a082aec3cd2f2655941e09accd33abb47fdc43c722542412aa59dd`

### v1.8.9 变更（2027-01-01）

- **现象**：5 本 txt 章节数只有个位数——三国演义毛评本 1 章、警世通言 5 章（还是目录伪章）、橘生淮南·暗恋 2 章、聊斋志异卷1至4 5 章、亭长小武【上】8 章（这本本来就 8 章，不是 bug）
- **根因**：A. `isTitleHead()` 首字符白名单太窄（只有 第/卷/部/篇/集/册/序/自/楔/引/后/尾/终/番/外/题/C/c/P/p/一~十/0-9），「考城隍」「岁月静好」「警世通言第一卷…」这类首字全被拒；B. 没有「无编号纯文字小标题」规则；C. 没有「BOM + 分隔线回界」规则（毛评本 0 行「第X回」，120 回靠 120 个 U+FEFF + 120 条 80 个 `-` 的分隔线划界）
- **修法（`TextParser.java`，只在常规命中 < `SPARSE_MAX_HITS`(12) 时才跑，避免把正常书切碎）**：
  - **纯文字小标题** `fallbackPlainTitle`：不缩进、前后都是空行、2~14 字、整行只有汉字（可带最多一个中文逗号且不在首尾）；≥ `MIN_PLAIN_HITS`(8) 条才采信
  - **书名前缀卷** `fallbackBookPrefix`：`^([\u4E00-\u9FA5]{2,8})第\s*NUM\s*UNIT(sep)(rest)$`，同一书名前缀重复 ≥5 次才采信；rest 里再出现「第X卷」的目录双卷行拒掉（`RE_INNER_DI` 要求「第」前是空白，不误伤「第62回 申辰之乱 【第二卷完】」）
  - **BOM 回界** `fallbackBomBoundary`：≥8 条纯分隔线（连续 `- — ─ ═ =`，≥20 字符）时，行首 BOM / 行中 BOM（前是 `。！？` 或后随空白/全角缩进）当回界；BOM 不足 8 条才退回「分隔线之后第一段正文」；标题自动编号「第 N 回」；文件头 BOM 被解码器剥掉时补 offset 0 起点
  - **`RE_SPECIAL` 加 `前言|引言|导言`**，`isTitleHead` 加 `前`/`导`（聊斋「前言」）
  - **fallback 与常规命中合并**（不再整体替换）：保住「楔子 心魔」「番外1 游园惊梦」「自序」「卷一~四」
  - **`ChapterResolver.rebuildIfSparse`**：旧章节表章数 ≤12 且重解析多出 ≥4 章时按新规则重建（Leaf3 上已导入的 5 本打开即自动修好，不用重新导入）
- **实测（5 本样本）**：三国演义毛评本 1→**120** 回、警世通言 5→**40** 卷、橘生淮南·暗恋 2→**51** 章（首章楔子 心魔、末章番外1 游园惊梦）、聊斋志异卷1至4 5→**172** 章（首章前言）、亭长小武【上】8 章不变
- **回归**：`BookSmoke "D:/workbuddy/小程序/测试书"` 53/53 PASS，53 本逐本章数与改前**完全一致**（三体 51、知否 171、覆汉 1539、国家意志 821、绍宋 437/436、赘婿 804…）
- **新增自检**（`ServiceCheck.checkSparseFallback` 12 条 + `checkSparseRebuild` 5 条）：纯文字小标题 11 章含楔子/番外、一个中文逗号、不足 8 条不采信；书名前缀卷 6 章、目录双卷行被拒；BOM 回界 10 章自动编号；前言独立成章；常规命中 ≥12 不启用；稀疏旧表重建 + 章数回写 + 二次打开不再重建。书架与解析 183 → **200**，全量 2768 → **2785**
- **Leaf3 真机复验（`6D6B80DF`，Android 11）**：`adb install -r` Success（`versionCode=19 versionName=1.8.9`）；5 本逐本点开看 `tts.log` 的 `loadBook`：三国演义毛评本 `chapters=120`、警世通言 `chapters=40`、橘生淮南·暗恋 `chapters=51`、聊斋志异卷1至4 `chapters=172`、亭长小武【上】`chapters=8`；警世通言首屏「警世通言第一卷　俞伯牙摔琴谢知音」正常显示
- **版本**：`versionCode 19` / `versionName 1.8.9`，release 包 42,801,832 B，md5 `345dda47b088b86d551e0322be669644`，sha256 `8b90ccd0195fb1b327edab87cc4cf7cc57fd1a0b5a0e7c83c01b3ad777e53b63`

### v1.8.8 变更（2026-12-31）

- **`java.nio.file.*` → `java.io.File`（清 minSdk 24 边界）**：`Paths.get` / `Files.*` / `StandardCopyOption` 是 API 26，v1.8.7 之前一直靠 R8 的 `$$ExternalSyntheticApiModelOutline` + 运行时判断兜着（Leaf3 实测不崩，但属于踩线）。改造：
  - 新增 `app/src/main/java/com/dudu/reader/util/FileIo.java`：`readAllBytes(File)`（64KB 缓冲 `FileInputStream` + `ByteArrayOutputStream`）、`readText(File)`（UTF-8）、`writeBytes` / `writeText`（先 `ensureDir` 父目录）、`ensureDir(File)`（`mkdirs()` 失败抛 `IOException`）
  - `BookService`：字段 `Path mRoot` → `File mRoot` / `File mBooksFile`；`Files.exists` → `exists()/isFile()`；`Files.getLastModifiedTime().toMillis()` → `lastModified()`；`Files.deleteIfExists` → `deleteQuietly(File)`；`Files.move` → `renameTo`；`saveBookText` 用 `OutputStreamWriter(FileOutputStream, UTF_8)`；`filesDir()` / `rootDir()` 返回 `File`
  - `BookmarkService` / `VocabService` / `ChapterResolver` / `VoiceStore` / `DataLoader`（`Local`）同步换 `File` + `FileIo`
  - `tools/check.sh` 编译清单加 `FileIo.java`；`grep java.nio.file app/src/main/java` 只剩 FileIo 注释；新 dex `dexdump` 里 `Files`/`Paths` 调用 0 处（残留 12 处 `java/nio/file/` 是 Material `AppBarLayout$$ExternalSyntheticApiModelOutline0 -> B0.a` 的 `FileTime.from` / `LinkOption` 数组类型，不在 app 代码路径）
- **「导入书籍」按钮加高**：`PillButton.style` 加 5 参重载带 `minHeightDp`（在 `setMinHeight(0)/setMinimumHeight(0)` 之后按 dp 设回），`ShelfActivity.IMPORT_BTN_MIN_HEIGHT_DP = 64`；`activity_shelf.xml` 的 `importBtn` 加 `android:minHeight="64dp"` 兜底。Leaf3 上 bounds `[30,1608][1234,1654]`（46px）→ `[30,1534][1234,1654]`（120px），手机端不受影响（仍按原高度）
- **新增 `tools/BookSmoke.java`**（离线导入冒烟）：`java -Xmx4g -Dfile.encoding=UTF-8 -cp build/classes BookSmoke <dir> [关键字]`，逐文件走 `ShelfActivity.parseFile` 同一条路（`BookParser.parse` + `ChapterBuilder.buildForReader`，txt 走 `TextDecoder.decode`），打印 `PASS name 字数 章数 耗时`
- **Leaf3 离线冒烟（48 个文件，2 个 pdf 跳过）**：**46/46 PASS**。最大《古龙文集》.mobi 16,554,828 字 / 2240 章 / 4750ms；《终宋》azw3 4,507,324 / 1366；《满唐华彩》epub 4,181,117 / 634 / 735ms；《赤色黎明》mobi 4,682,123 / 205；《国家意志》azw3 3,182,783 / 828；《明朝那些事儿》epub 1,740,527 / 189；《晚明》azw3 2,318,616 / 586；《金瓶梅》崇祯本 epub 791,112 / 103
- **Leaf3 真机逐本导入 + 阅读（v1.8.8，`6D6B80DF`）**：系统文件选择器（Android 11 DocumentsUI）上 `input tap` 点文件**不生效**（点了没反应），改用 **D-pad**：`input keyevent 19`×45 回顶 → `input keyevent 20`×idx → `input keyevent 23`（DPAD_CENTER）打开。46 个支持格式里 **45 PASS / 1 FAIL**；每本校验 `ReaderActivity` 的 `loadBook chars=… chapters=… read=… parse=… layout=… total=…`、翻一页页脚 `N/M · x%`、回书架卡片在；典型 `total` 130~450ms
  - 唯一 FAIL：**《古龙文集（全集）-古龙文集（全集）.mobi》175MB** → `Throwing OutOfMemoryError "Failed to allocate a 67304197 byte allocation with 22182312 free bytes and 21MB until OOM, target footprint 268435456, growth limit 268435456"`；进程没死（`catch (OutOfMemoryError)` 接住 → Toast「文件太大，手机内存不够，没能导入」），未进阅读页。Leaf3 largeHeap 上限 256MB，此文件解压峰值顶穿，属已知边界，不是回归
  - 其余 45 本含《终宋》1366 章、《满唐华彩》634 章、《明朝那些事儿》189 章、《绍宋》437 章、《大国航空》875 章、《晚明》586 章、《国家意志》828 章、《金瓶梅》崇祯本 103 章，全部正常进阅读页、翻页、回书架卡片正确
- **为什么同一本《满唐华彩》手机能打开、Leaf3 闪退**：HONOR 300 Pro 是 Android 17（SDK 37 ≥ 34），框架里有 `Matcher.appendTail(StringBuilder)` / `appendReplacement(StringBuilder, String)` 这两个 API 34 新增重载；Leaf3 是 Android 11（SDK 30），`Matcher` 只有 `StringBuffer` 版本 → `NoSuchMethodError`。同一个 APK，运行时 API level 不同
- **版本**：`versionCode 18` / `versionName 1.8.8`，release 包 42,801,832 B，md5 `06d7229a69f23ac47a58548c2048bd72`，sha256 `0591e3120a845ad82d4d79879e5b3262f2fdbfa0b3459a16c44e9783c7977082`

### v1.8.7 变更（2026-12-31）

- **现象**（文石 Leaf3，Android 11 / SDK 30，v1.8.6）：书架导入 `/sdcard/books/满唐华彩 (怪诞的表哥) (z-library.sk, 1lib.sk, z-lib.sk).epub` 时整个进程闪退
- **logcat**：`FATAL EXCEPTION: shelf-import` → `java.lang.NoSuchMethodError: No virtual method appendTail(Ljava/lang/StringBuilder;)Ljava/lang/StringBuilder; in class Ljava/util/regex/Matcher; ... /apex/com.android.art/javalib/core-oj.jar`，栈 `c1.a.d` ← `v0.c.i` ← `v0.c.c` ← `v0.c.b` ← `v0.c.g` ← `ShelfActivity.A` ← `E.n.run`（导入线程）
- **根因**：R8 映射 `com.dudu.reader.service.BookParser -> v0.c`、`replaceNumeric -> i`；`replaceNumeric` 用了 `matcher.appendReplacement(buf, …)` / `matcher.appendTail(buf)` 传 `StringBuilder` 的**两个重载是 Java 21 / Android 14 (API 34) 才新增**（`api-versions.xml` 里 `since="34"`），Android 11 的 `Matcher` 只有 `StringBuffer` 版本。R8 把这两次调用合成 `c1.a.d(Matcher, StringBuilder)` 桥接（`SearchBar$$ExternalSyntheticApiModelOutline0`），运行时找不到方法 → `NoSuchMethodError`（是 `Error` 不是 `RuntimeException`，`ShelfActivity.runImport` 只 catch `RuntimeException` → 线程 FATAL 闪退）
- **为什么只有《满唐华彩》崩**：全书 653 个 zip 条目里只有 1 个数字实体 `&#160;`（`OEBPS/Text/Section0001.xhtml`），走 `decodeEntities → replaceNumeric(RE_ENTITY_NUM, …)` 才触发；另外两本 epub（明朝那些事儿、金瓶梅）0 个实体，不进这条路径
- **修正 `BookParser.replaceNumeric`**：改成手写 `StringBuilder.append(CharSequence, int, int)` 拼接（API 1），不用 `appendReplacement/appendTail`
- **同批清掉 minSdk 24 的同类隐雷**（`String.join` 是 API 26）：
  - `BookParser.normalizeHref`：`String.join("/", out)` → 手写循环
  - `MobiText`（回收哨兵处）：`String.join("", parts)` → 手写循环
  - `VocabActivity` 复习卡释义词：`String.join(" · ", entry.mWords)` → 手写循环
  - 已扫过 app 源码：`String.repeat/isBlank/strip/lines/formatted`、`List.of/Set.of/Map.of`、`java.time` 均无；`java.nio.file.*`（API 26）仍有多处（BookService / BookmarkService / VocabService / VoiceStore / DataLoader），R8 走 `$$ExternalSyntheticApiModelOutline` + 运行时判断，Leaf3 实测不崩，暂不动
- **`ShelfActivity.runImport` 加 `catch (LinkageError e)`**：`NoSuchMethodError` / `NoClassDefFoundError` 这类 `Error` 也接住，`Log.e` 后 Toast「这台设备的系统版本跑不动这个文件的解析」，不再整个进程崩掉
- **新增自检**：`make-samples.js` 的 `sample.epub` 第三章加 `&#x4e2d;&#38388;&#160;` 数字实体，`ParseCheck` 加断言「EPUB2 十六进制 / 十进制数字实体解码」→ 解成「中间\u00a0歇一会儿」且无 `&#` 残留；多格式解析 23 → **24**，全量 2767 → **2768**
- **真机复验（2026-12-31，文石 Leaf3 `6D6B80DF`，v1.8.7）**：`adb install -r` → Success，`versionCode=17 / versionName=1.8.7`（装完 `enabled=0` 需 `pm enable --user 0 com.dudu.reader`）；书架点「导入书籍」→ 系统文件选择器选 `/sdcard/books/满唐华彩….epub` → **不闪退**，Toast「已导入」，自动进阅读页 `loadBook chars=4181117 chapters=634 id=bk_1798728040264_151 read=180ms parse=36ms layout=23ms total=383ms`、`tocLinks count=0`，首页截图「制作说明 / 满唐华彩 / 怪诞的表哥·著 … 1/2 · 0.0%」；返回书架见「满唐华彩 (怪诞的表哥) (z-library.sk, 1lib.sk, z-lib.sk) · 634 章 · 0.0% · EPUB」；logcat `FATAL EXCEPTION` 0 条；新 dex `dexdump` 已无 `appendTail/appendReplacement`、`String.join` 调用
- **版本**：`versionCode 17` / `versionName 1.8.7`，release 包 42,801,832 B，md5 `258b1476eccd155cbc1bbd1740d55a57`，sha256 `8711f90c294853bb55dd2039c79d54cc75108939fab1253de18a96bce0201d22`

### v1.8.6 变更（2026-12-28）

- **原因**：GitHub 账号 `jack13201` 被自动反滥用标记 `spammy`，匿名访问用户页 / 仓库 / release / API 全部 404（登录态正常），应用内「检查更新」永久 `W/Update: check failed: HTTP 404`
- **仓库迁移**：新账号 `jxiesc132` 建 public 仓库 `dudu-reader-android`，推送 `main`（含 v1.8.4 / v1.8.5 提交）与 v1.0 ~ v1.8.5 全部 15 个 tag（补上旧远端缺的 v1.8.1 / v1.8.4 / v1.8.5）；新 release v1.8.6 附 `dudu-reader-release.apk`
- **`UpdateChecker.API_URL`**：`https://api.github.com/repos/jack13201/dudu-reader-android/releases/latest` → `https://api.github.com/repos/jxiesc132/dudu-reader-android/releases/latest`
- **版本**：`versionCode 16` / `versionName 1.8.6`，release 包 42,801,832 B，md5 `5f25d88af58021e32dfb8889a04025b8`，sha256 `df79adeb9e5fe420f66bf85483b06206052220d330bebb304680282eae80e814`
- **核验**：`https://api.github.com/repos/jxiesc132/dudu-reader-android` 匿名 200；`/releases/latest` 匿名 200 返回 `tag_name=v1.8.6`（旧地址匿名 404 对照）

### v1.8.5 变更（2026-12-27）

- **现象**（《大国航空》AZW3）：目录对话框里「卷首目录」章点开后**从第七百五十二章开始**（125 条，到第八百七十六章），缺前 751 章；程序生成的章节表本身是完整的 875 章（第一章 一定要飞回去 …）
- **根因**：`MobiText.dropTocPage` 的整页目录剔除有 `TOC_SCAN_LINES = 1500` 行扫描上限。原书 875 条目录在纯文本里是 875 行标题 + 每行间空行 = 1749 行，扫到 1498 行（第七百五十一章）就到顶 → 只切掉 `lines[0..1498]`，剩下 `lines[1499..]` 的 125 条（第七百五十二章 … 第八百七十六章）+ 正文留在正文里。`TocLinks.hasFrontToc` 看到首章之前还有成片目录行 → `ChapterBuilder.withFrontToc` 在最前面插「卷首目录」章 `[0,1782)`，所以卷首目录只有残的 125 条；章节表不受影响（标题表里 875 条都在）
- **同样被截断的还有 5 本**（全测试书实测）：《大奉打更人》915→750 条（残 165）、《极品家丁》2067→750 条（残 1318）、《终宋》1343→750 条（残 593）、《金军围城》1537→750 条（残 787）、《《国家意志》北落精校版》830→750 条（残 560）
- **修正 `dropTocPage`**：`TOC_SCAN_LINES` 1500 → 40000；循环改为
  - 遇 `MARK` 行（带 `\u0001` 的正文标题）且 `run >= TOC_RUN_MIN` → `break`（目录片到此结束）
  - 非标题行 `++miss >= TOC_GAP_BREAK(3)` 才算断片（空行 `continue` 不计，片内个别行对不上也不打断）；`run < 8` 时按原逻辑清零重来
  - `titleSet` 从 `List<String>` + `contains` 改 `HashSet`（800 条标题 × 1800 行不再是 O(n·m)）
- **效果（全测试书改前/改后 `FrontBase` 对比）**：《大国航空》`textLen 1915727 → 1913945`（少 1782 字残目录）、`ch 876 → 875`、`front=false`、`c0 = 第一章 一定要飞回去`；《大奉打更人》919→918 c0=序、《终宋》1367→1366 c0=序、《金军围城》1538→1537 c0=序、《极品家丁》2069→2068 c0=序、《《国家意志》》829→828 c0=序 —— 这 6 本**残目录与「卷首目录」章都消失**。另《回到明朝当王爷》440→441、《晚明》585→586、《绍宋》azw3 435→436、《战争与回忆》100→101：目录片切干净后「序」成为首章（原先首章偏移落在正文中间）
- **「卷首目录」机制保留**：其余 12 本仍走 `TocLinks.hasFrontToc` → `withFrontToc`（侯卫东 1050 条、大江大河、毛选、大明王朝、古龙、坏小孩、红色、顾漫、上帝… 等），卷首目录链接覆盖到第 0 章（`FrontHit` 实测 `hasZero=true`），未被误伤
- **小程序端同口径**：`utils/mobi-parser.js` 整页目录剔除去掉 `i < 1500`、加 `isMark && run >= 8` 收尾与 `miss >= 3` 容忍
- **新增自检**：`make-mobi.js` 加 `sample-longtoc.azw3`（800 条 / 1600 行整页目录，第 500/501 条带页码后缀），`diff-mobi.js` / `MobiCheck` 加 5 条断言（整片切掉正文从第一章开始、章节数仍 800、首章偏移 ≤2、第750章不残留、片内未命中行不打断），MOBI 42 → **56**，全量 2753 → **2767**；小程序 `self-check.js` 加 5 条（超长整页目录、第750章不残留、片内未命中行、个别未命中行不打断、无目录书不误伤），554 → **559 通过 / 0 失败**
- **真机复验（2026-12-27，HONOR 300 Pro `AB8DUT4B20000347`，v1.8.5）**：装 `build/dudu-reader-release.apk`（`adb install -r` → `Success`，`versionCode=15 / versionName=1.8.5`）；删旧条目后重新导入 `/sdcard/Download/书籍/大国航空 - 华东之雄.azw3` → `loadBook chars=1913945 chapters=875 id=bk_1798366064205_7270 read=38ms parse=8ms layout=3ms`，`tocLinks count=0`（残目录已无，不再有可点目录行）；目录对话框「目录 · 共 875 章 / 1/18 页 · 1–50」第 1 页顶部就是「▸ 第一章 一定要飞回去」，无「卷首目录」；末页「18/18 页 · 851–875」到「第八百五十四章 空警2000 …」；书架卡片「875 章 · 0.0% · AZW3」；`tts.log` `E/` 0 条
- **版本**：`versionCode 15` / `versionName 1.8.5`，release 包 42,801,832 B，md5 `b17c4c738b4bc750ae1d91788a5d7d76`

### v1.8.4 变更（2026-12-27）

- **现象**（《大国航空》AZW3 卷首目录页，真机字号 68rpx / 注音档 2/3/4 / 行距 1.6）：原书目录 125 条都在、章节表（目录对话框）正确，但卷首目录页每条被按正文列宽 `cpl = 7` 折成 2~3 行，且每一行都被渲染成带 `›` 箭头 + 下划线的独立链接行（截图：「第七百五十 ›」/「二章 男子汉该喝 ›」/「的东西 ›」），页脚 `1/25 · 0.0%`
- **根因 1：目录条目被按正文列宽折行**。`LayoutEngine.wrapLines` 不知道哪些段落是书内目录条目，照正文贪心折行（`cpl = 7`、注音格 `cellEm = 1.24`）；而 `RubyTextView.drawLinkLine` 是 `drawText` 整串按字体自然 1em 字距画（不占注音格、不缩进），一行能放 `lineCap * cellEm ≈ 9.85` 字 —— 排版列宽与绘制列宽不是同一把尺，7 字一断就断得乱七八糟
  - `wrapLines` 新增第 7 参 `List<int[]> linkStarts`（章内目录链接区间，升序互不重叠），段落起始落在区间内就走 `addLinkLines` 整条折行：不缩进、不注音、末行给箭头留 `LINK_ARROW_EM = 1.5` 字（半角空格 0.5 + `›` 1.0），一行可用宽 `full = (isTitle ? titleCap : lineCap) * cellEm`
  - `addLinkLines` 策略：整条 `lineWidth ≤ full - 1.5` → 一行收尾；否则优先断在标题空格处（`spaceIn`，章号一行 / 章名一行，空格本身不画，要求两段各 ≤ `full` / ≤ `full - 1.5`）；否则整条放得下但放不下箭头就对半分；再否则按 `full` 贪心折
  - 结果（《大国航空》卷首目录）：125 条全部 2 行（`第七百五十二章` / `男子汉该喝的东西`），`multiLineEntries=125`、`lastLineEndMismatch=0`、`pages=25`、`splitInsidePara=0`（与真机页脚 `1/25` 吻合）
- **根因 2：16 字守卫把长条目当句子丢了**。`TocLinks.buildLinks` 原来对 `key.length() > 16` 或带句末标点的一律跳过，18 字条目「第七百七十五章 强大的国防是买不来的」成不了链接（124/125）；改为只有 `hit == null` 的「卷名 / 书名」补齐行才要求短行，目录条目按标题全文匹配不设限
- **根因 3：分页会把一条目录拆到两页**。`LayoutEngine.splitPages` 落点只看行预算 → 改为 while 循环 + `linkBlockStart(lines, i, from)` 块保护：落点在某条目中间时整条推到下一页（条目首行就是本页首行时只能原地断，保证分页有进展），重算页首已用高度后继续
- **渲染端**：`Line.mLinkId`（条目下标，非条目 -1）+ `makeLine` 8 参重载；`RubyLine.mIsLinkTail`（`nextStart < 0 || chapterBase + nextStart >= link.mEnd`，`-1` 哨兵防 `MAX_VALUE` 溢出）；`RubyTextView.drawLinkLine` 非尾行只画文字直接 return，尾行才画 `LINK_ARROW` + 下划线
- **`ReaderActivity` 接线**：`layoutChapter(..., List<TocLinks.Link> links)` 新增参数，`linkRangesOf(links, chapterBase, chapterEnd, textLen)` 把全书链接裁到本章换算章内区间；`repaginate` / `prefetchAround` → `prefetchChapter` / `pagesOfChapter` 全部下传 `mTocLinks`；`applyTocLinks` 命中当前章由 `render()` 改成 `repaginate(currentCharOffset())`（行定义变了必须重排）
- **小程序端同口径**：`utils/toc-links.js` 16 字守卫同样放宽；`utils/text-paginator.js` 新增 `LINK_ARROW_EM = 1.5`、`wrapLines(options.linkRanges)` + `addLinkLines / spaceIn / linkIdAt`、普通行 `linkId: -1`、`splitPages` while + `linkBlockStart`、导出 `linkIdAt`；`pages/reader/reader.js` 新增 `linkRangesOf(ch)` 并在 `repaginate` 传 `linkRanges`、`buildView` 标 `line.linkTail`；`pinyin-text.wxml` 箭头 `wx:if="{{line.linkTail}}"`、`.wxss` 下划线移到 `.line-link-tail`；`tools/self-check.js` 加 6 条断言（548 → **554 通过 / 0 失败**）
- **新增自检**：`ServiceCheck` 加 `checkTocLayout` 7 条（18 字条目成链接、条目不缩进、折成多行且末行收到条目末尾、末行宽 ≤ `lineCap*cellEm - 1.5`、章号处断行、18 字条目拆两行、分页不拆条目），书架与解析 176 → 183，全量 2746 → **2753**；`bash tools/check.sh` 10 套全绿（注音 120 / 排版 711 / 渲染 250 / 书架与解析 183 / 书签 64 / 多格式 23 / MOBI 42 / 朗读 142 / 朗读并发 28 / 翻页几何 1190）
- **真机复验（2026-12-27，HONOR 300 Pro `AB8DUT4B20000347`，v1.8.4）**：装 `build/dudu-reader-release.apk`（`adb install -r` → `Success`）
  - 卷首目录第 1 页（`1/25 · 0.0%`）每条两行：`第七百五十二章` / `男子汉该喝的东西 ›`，只有末行带 `›` 与下划线，条目间留段距
  - 第 5 页（`5/25 · 0.0%`）含 `第七百七十五章 强大` / `的国防是买不来的 ›`（18 字条目已成链接）
  - 点该条目末行（y≈1540）→ Toast「跳到 第七百七十五章 强大的国防是买不来的」→ 落到该章章首（`1/25 · 88.1%`）
  - 说明：条目是「章号行 + 章名行」整体一条链接，点哪一行都命中该章（命中按触摸 y 所在行取 `mLinkChapterIndex`）
- **版本**：`versionCode 14` / `versionName 1.8.4`，release 包 42,801,832 B，md5 `b1c7e5e69fedc4419e781b13e2bd34f6`

### v1.8.3 变更（2026-12-27）

- **省略号 / 破折号不再当半角**：`charWeight` 原按 `c < 0x2E80 ? 0.6 : 1` 判宽，U+2026「…」= 0x2026 被当 0.6em，可 CJK 字体里「…」是 1em 字面（Noto Serif CJK 墨迹 111..889，三点 cx 167/500/833）→ 单元格 0.6em、字形越出字界，跨字界点距 9.5px vs 字内 36.3px，看着就是「前三点最后一点和后三点第一点挨太近」。新增 `FULL_WIDTH_PUNCT = "…—―‘’“”‥‰※"`（`isFullWidthPunct`），这些码位在 0x2E80 以下但字体里是 1em，一律按一个汉字占位 → 六个点等距（`……` 宽 2.0，跨字界不挤）
- **标点挤压（`SQUEEZE_WEIGHT = 0.5`）**：把标点一侧的空白让掉半格，`LayoutEngine` 新增
  - `CLOSE_PUNCT = "，。、；：？！）〕］｝〉》」』】”’"`（墨迹在左、右侧留白）、`OPEN_PUNCT = "（〔［｛〈《「『【“‘"`（墨迹在右、左侧留白）
  - `isSqueezedAt(text, i, from, to)`：可挤标点且（行末 `i == to-1`，或左邻/右邻也是可挤标点）→ 挤压
  - `unitWeight`（挤后 `charWeight - 0.5`）、`unitAnchor`（闭标点 -1 贴左画、开标点 +1 贴右画、未挤 0 居中）、`lineWidth(text, from, to)`
  - 效果：`：“` = 1.0 格（原来 2 格）、`。”` = 1.0 格（原来 2 格）、`……` = 2.0 格、`甲，乙` = 3.0 格（单标点不挤）、`甲乙，` 行末 = 2.5 格
- **行末标点留在上一行**：`wrapLines` 贪心填满从「逐字累加 `charWeight`」改成「`lineWidth(text, lineStart, b+1) <= limit`」，`Capacity` 新增分数行宽 `mLineCapacityEm` / `mTitleCapacityEm`（= `contentWidthPx / charWidthPx`，如 7.95 格）；行末逗号只占半格，原来要「追い出し」到下一行的逗号（连带上一个汉字）现在能留在上一行，行首禁则的 `runW` 也按 `lineWidth` 算，`hang` 是挂上去的标点个数
- **渲染端同步**：`RubyLine.Unit` 新增 `mAnchor`，`RubyLine.applySqueeze` 把整行拼成 char 串调 `LayoutEngine.isSqueezedAt/unitWeight/unitAnchor` 重算宽度与锚点；`RubyTextView.drawChar` 按锚点用 `Paint.Align.LEFT/RIGHT` 贴边画（闭标点贴左、开标点贴右），画完恢复 `CENTER`；`calcGap` / `hitInLine` / `drawLineHighlight` 自动吃新 `mWidthEm`，未改
- **实心符号连排（修省略号跨字界跳距）**：注音单元格 1.24em 比「…」字形 1em 宽 0.24em，两个「…」各自在格内居中时，跨字界那一跳 = 1em + 0.24em（真机实测 64px vs 字内 36.5px，看着就是「前三点最后一点和后三点第一点挨太近」）。`LayoutEngine` 新增 `SOLID_PAIR_CHARS = "…—―"` + `isSolidPairChar`，`RubyLine.mergeSolidPairs` 把行内连续 ≥2 个相同实心符号并成一个 `Unit`（`mText = "……"`、`mWidthEm = cellEm * run`、`mAnchor = 0`），字形按字体自身 1em 步进连排、两端对齐 gap 只加在单元之间 → 六个点等距（36/37px）；`lineWidth` 预算口径不变（2 个 1em = 2em），排版差分无需改；`RubyTextView` 多字单元仍居中画，`calcGap / hitInLine / drawLineHighlight` 按 `mWidthEm` 自动吃新宽度
- **小程序端同口径**：`utils/text-paginator.js` 增 `SQUEEZE_WEIGHT / CLOSE_PUNCT / OPEN_PUNCT / FULL_WIDTH_PUNCT_CODES / SOLID_PAIR_CHARS`、`isClosePunct / isOpenPunct / isSqueezable / isSqueezedAt / unitWeight / unitAnchor / lineWidth / isSolidPairChar`，`calcCapacity` 返回 `lineCapacityEm / titleCapacityEm`，`wrapLines` 用 `lineWidth`；`pages/reader/reader.js` 的 `flattenSegments` 改用 `paginator.charWeight(codePointAt(0))`、新增 `squeezeLine(units, cellEm)` 与 `mergeSolidPairs(units, cellEm)` 在 `buildView` 里对每行调用；`tools/self-check.js` 5 处行宽断言改成 `lineWidth + lineCapacityEm`，新增 8 条挤压断言 + 3 条连排断言（544 → 548 通过 / 0 失败）
- **自检**：`RenderCheck` 每个用例加 `checkSqueeze`（渲染单元 `mWidthEm` 之和 == `LayoutEngine.lineWidth * cellEm`，每个单元 `mAnchor` == `LayoutEngine.unitAnchor`；多字单元按 `mText.length()` 推进、校验同符号连排 `mAnchor == 0` 且 `mWidthEm == cellEm * 长度`）；`LayoutCheck` 711 条差分（700 layout + 11 title）仍 0 失败，`bash tools/check.sh` 10 套 2746 条全绿（注音 120 / 排版 711 / 渲染 250 / 书架与解析 176 / 书签与生字本 64 / 多格式 23 / MOBI 42 / 朗读 142 / 朗读并发 28 / 翻页几何 1190）
- **实测**：814 个（字号 × 注音档 × 文本）行 `Σ mWidthEm == lineWidth * cellEm` mismatch 0；满唐 epub 30 章 17088 行 `over=0`，整本 634 章 587097 行 `wrapMs=220`，非段末行 13141 行平均余量 0.991 em（集中在 0.5~1.0 em，无异常大 gap）；几何验证行末逗号压到 0.5 格后单元 `x=[325,335]`（avail=335）贴左画、墨迹落在页边内
- **真机状态（2026-12-27，HONOR 300 Pro `AB8DUT4B20000347`）**：新包 `edce4abdedc8ae11c2d74475fbd6b9bb` 于 13:27 装包成功（`pm install -r -i com.huawei.appmarket /data/local/tmp/dudu-v183b.apk` → `Success`，`lastUpdateTime=2026-12-27 13:27:00`，`versionCode 13 / 1.8.3`）。造测试 TXT（`我……不知道……了。` / `他走了——再也没回来。` / `她说：“你去哪儿了？”他说：“我……没去哪儿。”` / `然后。又说：“好。”`）导入阅读页逐行量墨迹：
  - **省略号六点等距**：三处 `……` 六点 cx 分别 567.5 / 604.0 / 640.5 / 677.5 / 714.0 / 750.5、248.5 / 285.0 / 321.5 / 358.5 / 395.0 / 431.5、438.5 / 475.0 / 511.5 / 548.5 / 585.0 / 621.5 → 相邻间距 **36.5 / 36.5 / 37.0 / 36.5 / 36.5 px**，跨字界跳距（旧 64px）已消失
  - **破折号连排**：`他走了——` 行两段横线 919..1013 与 1029..1123（各 95px、间隙 15px、中心距 110px = 1em 步进）
  - **挤压**：`她说：“你去` 行按单元格位核 `：` cell 667.7..736.5 贴左（墨迹 716..730）、`“` cell 762.7..831.5 贴右（786..821），两单元合计 137.6px = **1 格**；`？”`（594..643 + 671..705）、`。”`（356..378 + 419..453）同；行末 `：` 落在 1138..1152 顶到页边
  - **整行 10 行对照**：用 `BabelStoneHan.ttf`（设备 `/sdcard/Download/` 里导入的字体，汉字位图 IoU 0.96~0.98 vs NotoSerifCJK 0.15~0.54；`RubyLine` 单元宽 × `cellEm` + `calcGap` 两端对齐 gap 重算）逐行仿真，字形包围盒与实测最大偏差 1~3 px
  - 说明：早前离线仿真用的 `NotoSerifCJK-Regular.ttc` 并不是设备实际字体（`：` 墨迹偏移 JP 48 / SC 19 vs 实际 49），所以那 54px 差值来自字体选错，与 gap / cellEm 无关
- **版本**：`versionCode 13` / `versionName 1.8.3`

### v1.8.2 变更（2026-12-27）

- **章节表合并管线（`ChapterRefiner`，整条幂等）**：阅读页章节表在 `ChapterBuilder.buildForReader` 与 `ChapterResolver.forReader` 收尾统一过一遍管线，顺序为
  1. `dropBogusNumbered`：删「一、他说道。」这类被行首规则误当章节的中文编号行，区间并入上一章（《满唐华彩》行首规则 634 → 633）
  2. `mergeSubtitle`：两行式标题合并为「第X章 回目」——独占一行的章号 + 下一行短回目（≤24 字、无句末标点、非空壳、后随空行），《满唐华彩》「第五十章 / 勿论真假」→「第五十章 勿论真假」633/633 全中
  3. `dropTinyTail`：删书尾连续 ≥5 条「像章节标题且正文不足 80 字」的碎章，区间从上一章截掉
  4. `dropTailToc`：删书尾最后 2 章内标题为「目录 / Table of Contents」且正文里 ≥5 行像章节标题的镜像目录章，区间从上一章截掉（书首目录章不误删）
  5. `dropFrontEmpty`：删书首首个像章节标题的章之前、正文为空的章（封面 / 书名页 / 制作说明 / 内容介绍 / 正文），区间并入上一章
  6. `splitExtras`：章长 ≥12000 字且达中位数 3 倍的大章，用行首规则找出章内「番外 / 外传 / 篇外」补切成章，父章尾段标题加「（续）」，尾段 <400 字并回最后一个番外
- **老书自动重建**：`ChapterResolver.forReader` 读到落盘章节表（v1.8.1 及更早）也先过一遍 `ChapterRefiner.refine`（幂等），表变即 `swap` 落盘并按全文字符偏移迁移进度、书签、手动注音与错别字修订，`chapterCount` 回写 `books.json`；空表老书走 `buildForReader(text, null)` 已含管线
- **`build()` 不动**：仍与小程序 `book-parser.js` 严格等价（`diff-books.js` / `BookDiff` 差分口径不变）；管线只挂在阅读页入口
- **实测（书库 53 本，`build()` → `buildForReader` 对比）**：变更 17 本、幂等 0 失败。满唐 epub 636→634（删「内容介绍」「正文」空章，含「第五十章 勿论真假」）；终宋 azw3 1343→1366（末章内补切 23 个「番外篇·XXX」）；大奉打更人 azw3 915→918（+番外一/二/三）；绍宋 mobi 436→437（删「-Table of Contents」，+番外1/番外2）；绍宋 azw3 433→435；金庸 mobi 682→679（删尾部 3 个「目录」章）；毛选 165→163；铁血残明 542→539（删封面/书名页/制作说明）；三体全集 txt 57→52；覆汉 txt 1548→1539；其余 36 本无变化
- **性能**：`ChapterRefiner.refine` 2–30 ms/本；老书空表重建 `buildForReader(text, null)` 118–146 ms（满唐 146ms/633 章、绍宋 128ms/521 章、终宋 118ms/1370 章）
- **新增自检**：`ServiceCheck` 加 `checkChapterRefine` 19 条（两行式标题合并与区间连续、删误识别编号章、真编号章不误删、碎章尾删且截断、尾目录章删且截断、书首目录章不误删、书首空章删并并入、大章番外补切与区间相接、尾段过短并回、幂等、标题表只有章号也合副标题、`build()` 不套管线、旧表打开自动套管线并回写章数/落盘/进度不丢/二次打开不再迁移），书架与解析 157 → 176，全量 2677 → 2696
- **版本**：`versionCode 12` / `versionName 1.8.2`
- 真机复验（2026-12-27，HONOR 300 Pro `AB8DUT4B20000347`，Android 17，`pm install -r -i com.huawei.appmarket` 后 `versionCode=12 / versionName=1.8.2`）：
  - 《满唐华彩》老书自动重建：`loadBook chars=4181117 chapters=634 id=bk_1797614402651_119`（原 636）；目录「共 634 章 / 13 页 · 1–50」第 1 页顶部「制作说明、第一章 长安雪 … 第十二章 引见」（无「内容介绍」「正文」空章），第 2 页「第五十章 勿论真假 … 第六十二章 上元夜」；打开落原进度 5.1%，退出后书架「634 章 · 3.9% · EPUB」，进度不丢
  - 《终宋》azw3 导入：`loadBook chars=4514169 chapters=1367`（`buildForReader` 1366 + 首部「卷首目录」），`tocLinks count=593`；目录「共 1367 章 / 28 页」，第 27 页滚到底「第1343章 天下白 → 番外篇·福将、番外篇·扬帆 …」，第 28 页「番外篇·燕然勒石 … 番外篇·次子」，23 个「番外篇·XXX」全部成章
  - 《绍宋》mobi 导入：`loadBook chars=2664855 chapters=437`，`tocLinks count=435`；目录「共 437 章 / 9 页」，第 9 页滚到底「第三十五章 明证（全书完）→ 番外1、番外2」，无「-Table of Contents」章
  - 复验后两本测试书已从书架删除，书架恢复为仅《满唐华彩》634 章 · 3.9%；`tts.log` 在 v1.8.2 安装后（12-27 起）`E/` 0 条、`W/` 1 条（`W/Update: check failed: HTTP 404`，仓库暂无 Release）
  - 存量现象（非 v1.8.2 改动）：目录跳转输入 50 → `turnChapter from=50 to=49`，`ChapterPager.TITLE_NO` 只认阿拉伯数字章号，中文标题「第五十章」走 `chapterNo-1` 兜底落到 index 49；v1.8.2 未 push（`git push origin main v1.8.2`）

### v1.8.1 变更（2026-12-26）

- **查字义补全**：新增 `assets/dict/supplement.dat`（6010 字，来自 mapull/chinese-dictionary，MIT）与 `assets/dict/glyph.dat`（20928 字，只存部首笔画）
  - 补的是拼音表里有读音、但 `xinhua.dat` 没收录的字：一级字 4 个全补（铝 屎 囱 啰）、二级 77、三级 5573、表外 356；其中 2944 字有实义释义、3054 字只写「同“X”」回链、12 字只有例词；「胕」这类「能注音、查无释义」的字现在有释义了
  - 释义来源分三档：`xinhua.dat`（新华字典，14809 字）→ `supplement.dat`（补充字典，6010 字）→ `char_defs.txt`（内置简表，759 字）；`DictData.sourceOf(ch)` 返回来源，`lookup` 按此顺序回落
  - 补充包主读音沿用拼音表 `dict.txt` 的读音（mapull 首读音与我们不一致的 304 字不再打架），其余读音写成「另读 xx：…」；释义里的 `～` 仍按原字替换
  - 过滤脏数据：74 条纯编号释义（「⑦。」「①～⑤。」）丢弃，只有繁体回链的写成「同“X”」，既无释义又无回链的 74 字跳过；`xinhua.dat` 里部首为空的 7746 行用 `glyph.dat` 补齐（如 丂 部首一 2 画）
- **查字弹窗兜底**：`ReaderActivity.showCharDef` 在没释义时不再只显示「新华字典里没有收录」，副标题给「拼音表读音 · 部首笔画 · 字表等级（一级字/二级字/三级字/表外字）」，正文提示可收进生字本再补释义；有释义时副标题的来源标签随 `sourceOf` 显示「新华字典 / 补充字典 / 内置简表」；单字菜单文案「查字义（新华字典）」改为「查字义」
- **生成脚本**：`tools/import-dict-supplement.js`（读 `build/dict-cache/char_detail.json` 与 `char_base.json`，输出两份资产，可复现）
- 新增自检：`LibraryCheck` 加 15 条（补充包字数、字形表字数、胕释义/多音/主读音/波浪号、一级 4 字、回链写法、来源枚举、例词兜底、空部首补齐、字形表查不到与可查），书签与生字本 49 → 64，全量 2662 → 2677
- 版本：`versionCode 11` / `versionName 1.8.1`
- 真机复验（2026-12-26，HONOR 300 Pro `AB8DUT4B20000347`，Android 17，装 `build/dudu-reader-release.apk` 后 `versionCode=11 / versionName=1.8.1`）：自建 1 章 TXT（「查字弹窗测试」含 10 个测试字）导入阅读页，逐个长按 → 「查字义」核对弹窗：
  - `胕`：副标题「fū · 部首 月 · 9 画 · 补充字典」，正文「⒈皮肤：“尾湛胕渍。” ⒉足。 另读fú：浮肿：“寒热胕肿。”」（波浪号已换原字）
  - `製`：「zhì · 部首 衣 · 14 画 · 补充字典」+「同“制”」；`圞`：「luán · 部首 囗 · 26 画 · 补充字典」+「例词：团圞」；`猋`：「biāo · 部首 犬 · 12 画 · 补充字典」+「例词：猋腾」
  - `铝`：「lǚ · 部首 钅 · 11 画 · 补充字典」+ 元素释义；`屎`：「shǐ · 部首 尸 · 9 画 · 补充字典」+ 三条编号释义
  - `丂`（原 xinhua 空部首）：「yú · 部首 一 · 2 画 · 新华字典」+ 释义，部首笔画由字形表补齐；`一` 仍「yī · 部首 一 · 1 画 · 新华字典」
  - 兜底：`炘`（拼音表有读音、三档字典都无）→「xīn · 部首 火 · 8 画 · 二级字」+「字典暂未收录「炘」的释义。可先收进生字本，再补释义。」；点「收进生字本」后再查 →「可在生字本里点它补充释义。」，单字菜单该行变「已在生字本」；`㐀`（无读音、无字形）→ 副标题仅「表外字」+ 同款正文
  - 生字本：从弹窗「收进生字本」后卡片自动带上补充字典释义（`胕` / `fū` / 胕释义，来自 v181-dict-test），长按编辑框「释义」已预填；测完已删除测试字与测试书、清理 `/sdcard/Download/v181-dict-test.txt` 与 `/data/local/tmp/dudu-v181.apk`，`tts.log` 0 条 `E/`（仅原有 `Update: check failed: HTTP 404` 一条 W）

### v1.8 变更（2026-12-22）

- **应用内提示更新**：书架启动后静默检查 GitHub 最新 release（`https://api.github.com/repos/jxiesc132/dudu-reader-android/releases/latest`，24 小时一次；v1.8.6 起由 `jack13201` 迁到 `jxiesc132`），发现新版本弹窗显示当前版本、最新版本、安装包大小与更新说明；按钮「立即更新 / 以后再说 / 跳过此版本」（跳过按版本名记到 `ReaderSettings`）
- **关于页加「检查更新」**：手动检查不受 24 小时间隔与跳过记录限制，已是最新或失败都会 Toast 结果
- **下载安装包**：`UpdateDownloader` 走 `HttpURLConnection`（`User-Agent: DuduReader`、跟随重定向、非 200 抛错），先落 `cache/update/dudu-reader-release.apk.part`，体积与 `digest` 里的 `sha256` 都对上才改名；进度对话框可取消，失败弹窗可重试
- **交给系统安装器**：`FileProvider`（`${applicationId}.fileprovider` + `res/xml/file_paths.xml` 的 `cache-path update/`）出 URI，`ACTION_VIEW` + `application/vnd.android.package-archive` + `FLAG_GRANT_READ_URI_PERMISSION`；Android 8+ 未授权时先弹窗引导到 `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES`，授权返回 `onResume` 自动继续安装；清单加 `REQUEST_INSTALL_PACKAGES`
- **纯 JDK 核心**：`UpdateChecker`（`parse` 解析 `tag_name / body / assets[].name,size,browser_download_url,digest`，`isNewer` 按点分数字段比较、带 `v` 前缀与 `-beta` 后缀都能比，`pickAsset` 优先 `dudu-reader-release.apk` 否则第一个 `.apk`）、`UpdateDownloader`、`Digest.sha256`（`TtsDownloader.sha256` 保留未动）
- 新增自检：`ServiceCheck` 加 `checkUpdate` 19 条（解析版本名、说明换行、选资产、摘要转小写、无资产不可下载、无固定名取第一个 apk、缺 tag / 空响应返回 null、8 条版本比较、前缀剥离、SHA-256 摘要），书架与解析 138 → 157，全量 2643 → 2662
- 说明：`/releases/latest` 匿名拉取在 2026-12-22 实测返回 404（仓库 `private=false`、登录态接口正常，疑似账号被 GitHub 标记 spammy，搜索接口报 `User flagged as spammy`），客户端按失败静默处理（仅手动检查时提示），仓库恢复公开可读后无需改代码即可生效
- 版本：`versionCode 10` / `versionName 1.8`

### v1.7 变更（2026-12-22）

- **朗读语速 / 停顿可调**：设置面板「朗读」加语速（0.85× / 1.0× / 1.2×）与停顿（短 / 标准 / 长）两档；`SpeechPace` 算句间静音（逗号 130ms / 句号 260ms / 段末 520ms × 倍率），`silence_scale` 随档位缩放模型内部停顿
- **按标点分档停顿**：`SpeechPace.gapMs` 按句尾标点与 `mIsParagraphEnd` 分档，`TtsPlayer` 每句后补静音；分号只算停顿不断句
- **断句上限放宽到 80 字**：`TextSplitter.MAX_CHARS` 60 → 80，超长句按逗号类标点再切，切完不留短于 8 字的碎句
- **参考音引导语带叙事语气**：`VoiceGuide.TEXT` 换成「那天下午，阳光很好，他慢慢翻开了那本旧书。」
- **朗读时屏幕常亮**：`ReaderActivity` 朗读期间 `FLAG_KEEP_SCREEN_ON`，停止 / 暂停 / 退出阅读页即清除
- **朗读高亮跟读**：新增 `SpeechHighlight`（按句区间 + 音频时长 + 已读时长换算当前位置，60ms 刷新），`RubyTextView` 画高亮底色；跨页跨章后高亮跟到新页，停止朗读 / 手动翻页 / 退后台即清除；`Theme.highlightColorOf` 按主题强调色混背景派生，6 套主题含夜间都可读
- **短句跨段合并**（ZipVoice 对 2–7 token 的超短句返回空音频，`TtsPlayer` 打 `sentence N produced no audio` 后跳过，听感是漏念）：`TextSplitter.mergeShort` 原来只合并紧邻句，段间是 `\n\n  ` 时并不了，而书里短句大多在段首 / 段尾
  - 改为「短句（`< MIN_CHARS` 8 字）与后一句，中间区间全是空白（`isBlank`，可跨段）且合并后 ≤ `MERGE_MAX_CHARS`（80 + 8 = 88 字）就并成一句」，合并文本保留原空白、`mStart` 取前句、`mIsParagraphEnd` 取后句；合并后可继续链式再并
  - `SpeechAnnotator.toTokens` 跳过空白字符，合并句里的 `\n` / 空格不再产生空 token
  - 离线统计 12 本真实书（755,797 句）：<8 字残留 4 句（《满唐华彩》改前单本 145,968 句里 15,227 句 <8 字），最长 88 字，>80 字 949 句，偏移错 0
- 新增自检：`TtsCheck` 断句 4 条（跨段短句合并、连续短行并成一句、88 字能并 / 89 字不并）、注音 1 条（空白不产生空 token）；朗读管线 137 → 142，全量 2638 → 2643
- 真机复验（HONOR 300 Pro `AB8DUT4B20000347`）：30s 熄屏超时下朗读全程 `mWakefulness=Awake`；高亮逐字推进、`auto turn page=41/42/45/46/48`、`auto turn chapter=12 offset=0`；6 套主题高亮均清晰；1.2× 64 tokens → 7s（1.0× 同句 8s）、0.85× 136 tokens → 20s、停顿「长」同句 18s
- 短句合并真机复验（2026-12-22，v1.7，`versionCode 9`）：《满唐华彩》第13章从偏移 1155 读起、跨到第14章，日志 128 句合成 `produced no audio` 0 条、`0s audio` 0 条；最小 token 13（1s 音频）也没再出空音频；逐句 token 序列与离线切句完全一致（第13章 94 句 + 第14章前 31 句）；含「哦？」「……」「~~」「静街！」等合并句的段落全部出声
- 版本：`versionCode 9` / `versionName 1.7`

### v1.6.1 变更（2026-12-21）

- **修订错别字保存后正文不变**（v1.6 真机 bug）：`ReaderActivity.applyTypoFix` 清掉 `mTypoCache` 后没刷新 `mChapterText`，`repaginate` 仍拿旧文本重排 → 补 `mChapterText = chapterTextOf(mChapterIndex);` 再重排；保存后立即变字，恢复原字同样即时生效
- **书内目录页链接在真机不可见**（v1.6 真机 bug）：书首目录页被 `TextParser` 当正文前言，落在首章 `[0, first)` 之外，`applyTocLinks` 的可见性判定永不成立（真机 `tts.log` 无 `tocLinks count=` 行）
  - 新增 **卷首目录前置章**：`ChapterBuilder.withFrontToc(text, chapters)` 在首章前有目录页（`TocLinks.hasFrontToc`）时最前面补一章「卷首目录」（`FRONT_TOC_TITLE`），链接落在可渲染的章里；该章不做标题放大（`ReaderActivity.layoutChapter` 的 `isTitleFirst`）
  - 新增 **章节表落盘**：`BookService.saveChapters / readChapters` 写 `chapters_<id>.json`（`{"t","s","e"}` 数组），`removeBook` 同步删；`ChapterResolver.forReader` 老书无文件时 `TextParser.parse` + `ChapterBuilder.buildForReader(text, null)` 再 `withFrontToc`，章节表变化时落盘并回写 `chapterCount`
  - 新增 **章节表迁移**：`ChapterRemap.of(old, new)` 按全文字符偏移二分定位（`map(chapterIndex, charOffset)` → `{newIndex, newOffset}`，`mapKey("章:偏移")` → `"新章:新偏移"`）；`BookService.remapPositions` 迁移进度与 `manual_<id>.json` / `typo_<id>.json` 键，`BookmarkService.remap` 迁移书签并去重，旧数据不丢
  - 目录按章号直达跳过卷首目录（`ChapterPager.mFirstNo`，范围文案仍显示实际章数）
  - `TocLinks.build` 用 `validChapters` + `Index`，`hasFrontToc` / `collectHits(src, index, limit)` 支持只扫首章前区间；`applyTocLinks` 的 `tocLinks count=` 日志移到空判断之前，空表也打
- 新增自检：`ServiceCheck` 加 18 条（`checkChapterTable`：章节表写入/读回/删书清理、合成书首章前有目录行、补卷首目录章、卷首目录链接全可见且不指回自身、已有不重复前置、无目录书不加前置章、`ChapterRemap` 5 条换算、迁移后进度/手动注音/错别字/书签位置）；书架与解析套 118 → 136，全量 2581 → 2599
- 真机复验（HONOR 300 Pro `AB8DUT4B20000347`）：《终宋》`loadBook chapters=1371`、`tocLinks count=593`（v1.6 无此行），卷首目录页（109/110）渲染「第1343章 ›」「天下白 ›」可点并跳到第1343章 天下白（1/95 · 96.6%）；长按「第」→ 修订错别字 → 保存 → 正文首字立即变 `a`、Toast「已修订：第 → a」，再选恢复原字变回「第」、Toast「已恢复原字：a」；关于页显示「版本 1.6.1」；书架《终宋》章数回写 1371
- 版本：`versionCode 8` / `versionName 1.6.1`

### v1.6 变更（2026-12-21）

- **生字本复习抽卡**（`VocabReview` 状态机 + `VocabActivity` 复习面板）：生字本页底部「开始复习（N 字）」，队列取未学会的字快照；卡片正面大字 + 提示，点卡片或「显示答案」翻面看拼音 / 释义 / 例词；「认识了」标记学会并累计次数，「再练一次」只累计次数留在待复习队列；进度「第 n / N 张 · 本轮已认识 M 字」，走完 Toast「本轮复习完成，认识了 N 字」并回列表
- **修订错别字**（长按单字菜单新增「修订错别字（改这个字）」）：一字换一字等长替换，`BookService.setTypoFix` 存 `typo_<bookId>.json`（键 `章节:章内偏移` → 单字），`applyTypoFixes` 逐字 `setCharAt`，目录与进度偏移不变；弹窗可「保存」/「恢复原字」，`removeBook` 同步清 `typo_<id>.json`；阅读、预排、缓存三处统一套用
- **书内目录页跳转链接**（`TocLinks.java` 移植小程序 `toc-links.js`）：扫描正文目录页条目（完整标题 / 4·6·8 字前缀键，单行与两行式目录，连续 ≥3 行成片，排除章标题行），二分匹配最近同名章并合并同章区间；`RubyLine` 带 `mLinkChapterIndex`，`RubyTextView` 画链接行（主题强调色 + `›` 箭头 + 下划线，不参与两端对齐），`hitTestLink` 命中即 `jumpToTocLink` 跳章（停朗读、Toast 章名、`loadChapter(idx, 0)`）；`startLoadBook` 后台构建后 `applyTocLinks`，当前章命中即重画
- 新增自检：`ServiceCheck` 加 18 条（`checkTocLinks` 含真书《进击的智人》《金庸作品全集》目录链接条数下限与区间合法、`checkTypoFix` 写入/隔离/套用/撤销/多字被拒/删书清理）、`LibraryCheck` 加 7 条复习抽卡断言
- 版本：`versionCode 7` / `versionName 1.6`

### v1.5 变更（2026-12-20）

- **翻页方式三档**（设置面板「翻页方式」）：`点击+滑动`（默认）/ `仅滑动` / `仅点击`
  - `仅滑动`：点左右两侧不翻页，点中间仍呼出顶栏与设置；`仅点击`：左右滑动不翻页，点左 1/3 前翻、右 1/3 后翻
  - `PageFlip.normalizeTurnMode / isTapTurn / isSwipeTurn` 做归一与判定，未知值回落 `tap`；`ReaderActivity` 的 `onFling`、`tryBeginDrag`、`onScreenTap` 按模式闸门
- **滑动方向可反**（设置「滑动：右→左下一页 / 左→右下一页」）：默认右→左下一页，反向则左→右下一页；拖拽动画方向由 `PageFlip.visualDir(dir, isReverse)` 取反，反向时手指往哪边划纸页就往哪边走
- **点字不翻页**（`precise` 开关，默认关）：开启后点击落在正文单元格上就拦下，汉字弹单字菜单、标点等非汉字不动作；点空白仍走原有点击翻页 / 呼顶栏
- **注音自动记生字本**（`autoVocab` 开关，默认开）：手动注音成功且是汉字时自动 `VocabService.add` 并 Toast「已记入生字本：X / 生字本里已有：X」；`PinyinEngine.isCjk` 由私有改公开供判定
- **目录检索**：目录对话框顶部新增检索框，按标题文字过滤（不区分大小写），标题没命中再按章号 / 两位序号匹配（`3` 与 `03` 都行）；`ChapterFilter.filter` 纯 Java 可测；页码信息追加「· 找到 N 章」，点「清空」恢复全部
- 版本：`versionCode 6` / `versionName 1.5`

### v1.4 变更（2026-12-20）

- **阅读页底部留白修复**：分页预算原来在每个段末行后扣 0.32 行段距（`PARA_GAP_LINES`），但安卓渲染端从没画这段间距，页尾白扣 → 每页底部空出 0.3–1.6 行
  - `RubyLine` 带 `mIsParaEnd`；`RubyTextView.drawPage` 在段末行后（页末行除外）画 `cap.mParaGapPx`，`hitTestCell` / `measureContentHeight` 同步
  - `LayoutEngine.splitPages` 改为「段间距只算同一页相邻两行之间」：页首行前不扣、页末行后不扣，与渲染口径一致；同页两段之间的 0.32 行照画
  - 小程序同步：`text-paginator.js` 的 `splitPages` 同口径、`reader.js` 页末行 `gap` 置 0、`self-check.js` 预算断言同步（536 通过 0 失败）
  - 实测（60rpx《满唐华彩》第 1 章）：原 46 页 → 45 页，平均剩余 0.79 行 → 0.64 行，剩余 >1 行的页 0；12 本书 × 9 档字号 × 2 注音档 32 万页审计 0 溢出；真机同页文字底 2209 → 2411，连翻多页留白 53–248px（0.3–1.5 行）
- **字号快捷档补齐**：`Theme.FONT_PRESETS` 3 档 → 5 档（标准 40 / 舒适 60 / 大字 120 / 特大 180 / 超大 240），设置面板字号滑杆下按行排 chip，点一下直接切档并重排
- **顶栏显示书名**：顶栏左侧改「书名 + 章节」两行（书名 11sp 更淡、章节 13sp），默认仍隐藏，点屏幕中部呼出才显示；点标题块照旧打开目录
- `tools/RenderCheck` 新增 `checkFill`：每页校验渲染高度 ≤ 可用高度、预算口径放不下下一行（防留白回退），200 条全过
- 版本：`versionCode 5` / `versionName 1.4`

### v1.3 变更（2026-12-20）

- **大文件导入 OOM 修复**：186MB MOBI 导入时进程被 `OutOfMemoryError` 顶穿崩溃
  - `ShelfActivity`：不再 `ByteArrayOutputStream` 整本读进内存 → 流式 `copyToTemp()` 拷到 cache 目录临时文件，`parseFile()` 按 `file.length()` 一次分配后读盘；正文改用 `BookService.saveBookText()` 流式写盘，不再 `getBytes(UTF_8)` 复制一份
  - `MobiParser`：`readText()` 去掉 `ByteArrayOutputStream` 翻倍扩容，改为单次 `new byte[total]` 按段 `arraycopy`；`readAll(File)` 按 `file.length()` 单次分配读盘
  - `BookService.saveBookText()`：`Files.newBufferedWriter` 按 UTF-8 流式写，返回路径
  - `AndroidManifest.xml`：`<application android:largeHeap="true">`，堆上限 384m → 512m
  - `runImport()` 增加 `catch (OutOfMemoryError)` 兜底：导入超限时提示「文件太大，手机内存不够，没能导入」而不是整个进程崩掉
  - 实测（JVM 384m 堆）：186MB 高梁红了解析峰值 359MB → 184MB；真机 186MB / 175MB MOBI 均导入成功，无新崩溃
- 版本：`versionCode 4` / `versionName 1.3`

### v1.2 变更（2026-12-20）

- **书架删除入口**：长按卡片弹菜单「置顶/取消置顶 · 删除本书」，删除二次确认，`BookService.removeBook()` 连正文、进度、书签、手动注音一起清掉
- **导入移到后台线程**：读文件、解析、落盘都在 `shelf-import` 线程，导入中导入按钮禁用并显示「正在导入…」；书架读写用 `mBookLock` 互斥
- **旋转屏幕不重建**：三个 Activity 加 `android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden"`，`ReaderActivity` 在 `onConfigurationChanged` 收掉进行中的翻页动画，尺寸变化由既有布局监听触发重排
- **APK 瘦身**：`abiFilters` 只留 `arm64-v8a`（去掉 39.8MB 的 x86_64 .so）；release 开 R8（`minifyEnabled true`），`proguard-rules.pro` 整包 keep `com.k2fsa.sherpa.onnx.**`（JNI 按字段名反射）、native 方法、自定义 View 与 Activity。APK 87.7MB → 42.6MB（`classes.dex` 10.9MB → 2.2MB）
- **roundIcon 自适应**：补 `mipmap-anydpi-v26/ic_launcher_round.xml`
- **关于页**：书架顶栏「关于」按钮，显示版本号与第三方组件（sherpa-onnx / ONNX Runtime / commons-compress / AndroidX）
- **LICENSE**：仓库根补 MIT `LICENSE`；`.gitignore` 加 `output/`
- 版本：`versionCode 3` / `versionName 1.2`

**阅读**
- 注音引擎：四档注音（不注/低频/高频/全注）、多音字定音、同字去重、手动改读音、run-length
- 排版分页：按字号/行距/缩进/拼音档实时重排；点左侧前翻、右侧后翻、中部呼顶栏；翻页方式三档（点击+滑动 / 仅滑动 / 仅点击）、滑动方向可反、点字不翻页可选；支持平推、翻卷、无动画三档翻页动画（跨章翻页同样生效）
- 标题判定：`第N章 标题？` 带句末标点也识别（`TextParser` 与小程序 `toc-parser.js` 规则一致）
- 目录分页：每页 50 章，可翻页、跳页、输入章号直达，顶部检索框按标题文字或章号过滤
- 书内目录页链接：正文里的目录页条目高亮成可点链接行（`›` 箭头 + 下划线），点一下直接跳章；每条按整条折行（不缩进、不注音，优先在标题空格处断行），一条不拆到两页，只有末行画 `›` 与下划线
- 修订错别字：长按单字菜单「修订错别字」，一字换一字等长替换，可随时恢复原字，目录与进度偏移不变
- 页脚：`n/m · 百分比` + 时间 + 电池图标（图标内写电量数字，可关）
- 顶栏自动隐藏：点中部呼出，3 秒无操作自动收起；设置里可关掉改为常驻
- 主题：羊皮纸 / 护眼绿 / 复古棕 / 夜间 + 自定义前景/背景/强调色，全界面统一
- 字库：系统默认 / 导入 TTF / 删除字体
- 书签：长按书签按钮加/删当前页；点书签按钮打开书签列表
- 生字本：长按正文单字查释义、改读音、加入生字本（设置里「注音记生字本」默认开，手动注音成功会自动收录并提示）；菜单里「查字义」弹窗显示拼音、部首、笔画与释义（新华字典 → 补充字典 → 内置简表依次回落；字典都没收录时显示拼音表的读音、字形表的部首笔画与字表等级），弹窗内可直接收进生字本；生字本页可筛选、清除已学会，底部「开始复习（N 字）」进入抽卡复习（翻面看答案 → 认识了 / 再练一次）
**书架与更新**
- 应用内提示更新：启动后 24 小时一次静默检查 GitHub 最新 release，发现新版本弹窗（当前版本、最新版本、安装包大小、更新说明），可「立即更新 / 以后再说 / 跳过此版本」；关于页「检查更新」可手动查；下载走 `cache/update/`（`.part` 落盘，体积与 sha256 校验通过才改名），完成后经 FileProvider 交给系统安装器，未授权时引导到「安装未知应用」设置页，返回自动继续
- 书架：导入（TXT/EPUB/DOCX/MOBI/AZW3，读文件与解析在后台线程，导入中按钮显示「正在导入…」）、查重、进度、最近活动排序（最近读过的置顶，刚导入未读的也置顶）、长按卡片菜单（置顶/取消置顶、删除本书，删除二次确认并清掉正文/进度/书签/手动注音）、导入后自动打开阅读；卡片副标题为 `N 章 · 百分比 · 格式`
- 编码探测：UTF-8 / GB18030 / GBK / Big5 / UTF-16LE / UTF-16BE 按可疑字符（替换符、私用区、控制符）评分；已被错按 UTF-16LE 解出的乱码正文在读取时自动还原并回写
- 打开速度：进入阅读页先上「正在打开…」，读正文与目录解析放后台线程（主线程只排版渲染）；目录逐行快速预判，首字不是标题开头或超长的行直接跳过 8 个正则；朗读模型预装载延后 1.2 秒，不抢首屏（真机百万字书 5s → 0.2s 级）
- 翻章速度：阅读时后台线程预排相邻两章（`wrapLines` + `splitPages` + 手动注音），翻章起手直接命中缓存（`layout` 0ms），落页复用缓存不再重排；真机 12 本最大章 `block`（起手+预渲+落页）39–72ms，`total` 含 620ms 翻卷动画 666–705ms
- 存储与限制（详见 `使用说明.md`「六、存储与限制」）：导入把书解析成纯文字存 App 私有目录（`files/files/<书id>.txt`），原书文件不动；书架无数量上限、只受手机剩余空间限制（每本约 3–12 MB 纯文字）；导入峰值临时多占一份原文件大小；单文件 ≤2 GB、MOBI 解压正文 ≤256 MB、堆上限 512 MB（`largeHeap`）；重复导入按「文件名 + 文件大小」查重不占两份

**朗读（特色功能）**
- sherpa-onnx + ZipVoice-Distill INT8 端侧克隆朗读（模型首次使用时下载，不进 APK）
- 内置男女声各一个（`default_female.wav` / `default_male.wav`），不可删除
- 录 12 秒参考音克隆自己的音色，可删除；`no_backup/tts/voices/` 存 wav
- 跨页/跨章连续朗读：一句读完提前合成下一句，自动翻页不断句
- 语速（0.85× / 1.0× / 1.2×）与停顿（短 / 标准 / 长）在设置面板「朗读」里调；句间停顿按句尾标点分档（逗号 130ms / 句号 260ms / 段末 520ms，再乘停顿倍率），模型内部停顿随档位缩放 `silence_scale`
- 断句：`TextSplitter` 单句上限 80 字，超长按逗号类标点再切；短句（<8 字）与后一句中间只有空白（含跨段）时并成一句，合并后上限 88 字；按标点 + 注音音素走 `SpeechCursor`，多音字由 App 注音引擎接管
- 参考音：引导语「那天下午，阳光很好，他慢慢翻开了那本旧书。」带叙事语气，零样本克隆可迁移相近的韵律
- 朗读时屏幕保持常亮（`FLAG_KEEP_SCREEN_ON`，停止/暂停/退出阅读页即清除），自动翻页不间断
- 朗读高亮：正文按句高亮，按句子时长与已读时间逐字推进（`SpeechHighlight`，60ms 刷新一次）；跨页跨章后高亮跟到新页，停止朗读/手动翻页/退后台即清除；高亮底色按主题强调色混背景派生（`Theme.highlightColorOf`），6 套主题含夜间都可读

## 环境（2026-12-02 搭建，免管理员权限）

| 组件 | 位置 | 版本 |
|---|---|---|
| Android Studio | `D:/AndroidStudio/bin/studio64.exe` | 2026.2.2.11 Rabbit 2 |
| Android SDK | `D:/AndroidSdk` | Platform 34 + Build Tools 34 + Platform-Tools |
| Gradle | `D:/AndroidDev/gradle-8.7` | 8.7（wrapper 已生成） |
| JDK | 系统已有 | 17.0.10 |

关键点：
- 项目路径含中文，`gradle.properties` 加了 `android.overridePathCheck=true`。
- AGP 8.x 要求 `app/build.gradle` 显式写 `namespace 'com.dudu.reader'`。
- `~/.gradle/init.gradle` 把仓库指向国内镜像。
- wrapper 的 distributionUrl 指向本地 `file:///D:/workbuddy/_installers/gradle-8.7-bin.zip`。

## 构建 APK

```bash
bash tools/build-apk.sh      # 调试包
bash tools/build-release.sh  # 正式签名包（v1.8.5）
```

调试包产物：`app/build/outputs/apk/debug/app-debug.apk`（约 89 MB，包名 `com.dudu.reader`，名称「嘟嘟阅读」）。
正式包产物：`build/dudu-reader-release.apk`（42,801,832 B，`versionCode 15` / `versionName 1.8.5`，md5 `b17c4c738b4bc750ae1d91788a5d7d76`；只含 arm64-v8a，release 走 R8）。
正式签名：`D:/workbuddy/dudu-release/dudu-release.jks`（RSA 4096，有效期 30 年，不入库），
密码在仓库根 `keystore.properties`（已被 `.gitignore` 忽略）；`dudu-lineage.bin` 记录「调试签名 → 发布签名」轮换，
Android 13+ 用发布签名、Android 7~12 沿用调试签名，所以已装的调试版可直接覆盖升级（保留数据）。
装到手机：`adb install -r build/dudu-reader-release.apk`（荣耀机型需在手机上点「继续安装」+ 指纹确认）。
也可双击 `D:/AndroidStudio/bin/studio64.exe` 打开 IDE。

## 自检（不需要 Android SDK）

```bash
bash tools/check.sh
```

| 套件 | 条数 |
|---|---|
| 注音差分（Java vs 小程序 JS） | 120 |
| 排版差分 | 711 |
| 渲染合成 | 250 |
| 书架与解析 | 183 |
| 书签与生字本 | 64 |
| 多格式解析 | 24 |
| MOBI 解析差分 | 56 |
| 朗读管线 | 142 |
| 朗读并发 | 28 |
| 翻页几何 | 1190 |
| PDF 解析（PdfCheck） | 24 |
| PDF 内容框与缩放几何（FrameCheck） | 77 |

真实书籍差分不在默认流程里，手动跑：`node tools/diff-books.js "D:/workbuddy/小程序/测试书"`。

使用说明 docx 由 HTML 排版基准重新导出（字体/字号/颜色/行距/边距/列表/表格全部取自 HTML 内联 CSS）：`python tools/make-manual-docx.py`（输入 `output/brief-compose/嘟嘟阅读使用说明.html`，输出仓库根 `嘟嘟阅读使用说明.docx`）。

## 目录结构

```
app/src/main/assets/pinyin/   拼音数据（由 tools/export-dict.js 从小程序导出）
app/src/main/assets/dict/     内置释义表 char_defs.txt（由 tools/export-defs.js 导出）+ 新华字典完整包 xinhua.dat（14809 字，由小程序 tools/dict-pack/xinhua.dat 拷入）+ 补充字典 supplement.dat（6010 字）与字形表 glyph.dat（20928 字，均由 tools/import-dict-supplement.js 从 mapull/chinese-dictionary 生成）
app/src/main/assets/voice/    内置男女声参考音频
app/src/main/java/com/dudu/reader/
    data/      拼音数据、注音引擎、设置、主题（纯 Java）
    service/   书架、解析（TXT/EPUB/DOCX/MOBI/AZW3）、分页、书签、生字本（纯 Java）
    tts/       sherpa-onnx 朗读、克隆音色、连续朗读
    ui/        Activity 与自定义 View
app/libs/      sherpa-onnx-2.0.4.aar（本地引入，Maven Central 无此坐标）
tools/         数据导出、差分测试、自检脚本
```
