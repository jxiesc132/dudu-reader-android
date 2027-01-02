#!/usr/bin/env bash
# 安卓工程纯 Java 层自检（不需要 Android SDK）
# 用法：bash tools/check.sh
set -e
cd "$(dirname "$0")/.."

echo "== 1. 导出拼音数据（从小程序源数据） =="
node tools/export-dict.js >/dev/null

echo "== 2. 导出内置释义表 =="
node tools/export-defs.js >/dev/null

echo "== 3. 生成 JS 注音期望 =="
node tools/diff-pinyin.js

echo "== 4. 生成 JS 排版期望 =="
node tools/diff-layout.js

echo "== 5. 生成 EPUB / DOCX / MOBI 测试样本 =="
node tools/make-samples.js >/dev/null
node tools/make-mobi.js >/dev/null

echo "== 5b. 生成 JS MOBI 期望 =="
node tools/diff-mobi.js

echo "== 5c. 生成 JS 翻页几何期望 =="
node tools/diff-flip.js

echo "== 5d. 生成 PDF 扫描样本 =="
node tools/make-pdf.js >/dev/null

echo "== 5e. 生成 DjVu 测试样本 =="
node tools/make-djvu.js >/dev/null

echo "== 6. 编译纯 Java 核心层 =="
rm -rf build/classes && mkdir -p build/classes
# ComicDoc 用 junrar + slf4j 读 CBR，这两个 jar 在 app/libs 里。
# 注意：javac/java 是 Windows 原生程序，classpath 分隔符要用分号（Git Bash 的冒号它不认）
LIB_CP="app/libs/junrar-android-8.1.2.jar;app/libs/slf4j-api-1.7.30.jar"
javac -encoding UTF-8 -cp "$LIB_CP" -d build/classes \
  app/src/main/java/com/dudu/reader/util/Json.java \
  app/src/main/java/com/dudu/reader/util/FileIo.java \
  app/src/main/java/com/dudu/reader/util/Digest.java \
  app/src/main/java/com/dudu/reader/data/DataLoader.java \
  app/src/main/java/com/dudu/reader/data/DictData.java \
  app/src/main/java/com/dudu/reader/data/FontFiles.java \
  app/src/main/java/com/dudu/reader/data/PinyinData.java \
  app/src/main/java/com/dudu/reader/data/PinyinEngine.java \
  app/src/main/java/com/dudu/reader/data/Theme.java \
  app/src/main/java/com/dudu/reader/data/Theme.java \
  app/src/main/java/com/dudu/reader/service/BookmarkService.java \
  app/src/main/java/com/dudu/reader/service/BookParser.java \
  app/src/main/java/com/dudu/reader/service/BookService.java \
  app/src/main/java/com/dudu/reader/service/Chapter.java \
  app/src/main/java/com/dudu/reader/service/ChapterBuilder.java \
  app/src/main/java/com/dudu/reader/service/ChapterRefiner.java \
  app/src/main/java/com/dudu/reader/service/ChapterFilter.java \
  app/src/main/java/com/dudu/reader/service/ChapterRemap.java \
  app/src/main/java/com/dudu/reader/service/ChapterResolver.java \
  app/src/main/java/com/dudu/reader/service/PdfDoc.java \
  app/src/main/java/com/dudu/reader/service/ComicDoc.java \
  app/src/main/java/com/dudu/reader/service/DjvuDoc.java \
  app/src/main/java/com/dudu/reader/service/CcittFax.java \
  app/src/main/java/com/dudu/reader/service/PdfContentFrame.java \
  app/src/main/java/com/dudu/reader/service/LayoutEngine.java \
  app/src/main/java/com/dudu/reader/service/MobiBytes.java \
  app/src/main/java/com/dudu/reader/service/MobiDecompress.java \
  app/src/main/java/com/dudu/reader/service/MobiHeader.java \
  app/src/main/java/com/dudu/reader/service/MobiParser.java \
  app/src/main/java/com/dudu/reader/service/MobiPdb.java \
  app/src/main/java/com/dudu/reader/service/MobiText.java \
  app/src/main/java/com/dudu/reader/service/RtfParser.java \
  app/src/main/java/com/dudu/reader/service/RubyLine.java \
  app/src/main/java/com/dudu/reader/service/TextDecoder.java \
  app/src/main/java/com/dudu/reader/service/TextParser.java \
  app/src/main/java/com/dudu/reader/service/TocLinks.java \
  app/src/main/java/com/dudu/reader/service/UpdateChecker.java \
  app/src/main/java/com/dudu/reader/service/UpdateDownloader.java \
  app/src/main/java/com/dudu/reader/service/VocabReview.java \
  app/src/main/java/com/dudu/reader/service/VocabService.java \
  app/src/main/java/com/dudu/reader/service/Paginator.java \
  app/src/main/java/com/dudu/reader/tts/IdleReleaseTimer.java \
  app/src/main/java/com/dudu/reader/tts/BuiltinVoices.java \
  app/src/main/java/com/dudu/reader/tts/PageTurnPlan.java \
  app/src/main/java/com/dudu/reader/tts/PinyinPhones.java \
  app/src/main/java/com/dudu/reader/tts/PrepareGate.java \
  app/src/main/java/com/dudu/reader/tts/SpeechAnnotator.java \
  app/src/main/java/com/dudu/reader/tts/SpeechCursor.java \
  app/src/main/java/com/dudu/reader/tts/SpeechHighlight.java \
  app/src/main/java/com/dudu/reader/tts/SpeechNormalizer.java \
  app/src/main/java/com/dudu/reader/tts/SpeechPace.java \
  app/src/main/java/com/dudu/reader/tts/TextSplitter.java \
  app/src/main/java/com/dudu/reader/tts/VoiceGuide.java \
  app/src/main/java/com/dudu/reader/tts/VoiceTrim.java \
  app/src/main/java/com/dudu/reader/ui/PageFlip.java \
  app/src/main/java/com/dudu/reader/ui/PdfViewGeometry.java \
  app/src/main/java/com/dudu/reader/ui/FlowBarMath.java \
  app/src/main/java/com/dudu/reader/ui/BookNaming.java

echo "== 7. 编译并运行校验 =="
javac -encoding UTF-8 -cp "build/classes;$LIB_CP" -d build/classes \
  tools/DiffCheck.java tools/LayoutCheck.java tools/RenderCheck.java \
  tools/ServiceCheck.java tools/LibraryCheck.java tools/ParseCheck.java \
  tools/MobiCheck.java tools/TtsCheck.java tools/TtsControllerCheck.java \
  tools/FlipCheck.java tools/PdfCheck.java tools/FrameCheck.java tools/ComicCheck.java \
  tools/DjvuCheck.java tools/NamingCheck.java
java -Dfile.encoding=UTF-8 -cp build/classes DiffCheck app/src/main/assets build/js-expect.tsv
java -Dfile.encoding=UTF-8 -cp build/classes LayoutCheck build/js-layout.tsv build/js-title.tsv
java -Dfile.encoding=UTF-8 -cp build/classes RenderCheck app/src/main/assets
java -Dfile.encoding=UTF-8 -cp build/classes ServiceCheck
java -Dfile.encoding=UTF-8 -cp build/classes LibraryCheck app/src/main/assets
java -Dfile.encoding=UTF-8 -cp build/classes ParseCheck build/samples
java -Dfile.encoding=UTF-8 -cp build/classes MobiCheck build/samples build/js-mobi.tsv
java -Dfile.encoding=UTF-8 -cp build/classes TtsCheck app/src/main/assets/pinyin
java -Dfile.encoding=UTF-8 -cp build/classes TtsControllerCheck
java -Dfile.encoding=UTF-8 -cp build/classes FlipCheck build/js-flip.tsv
java -Dfile.encoding=UTF-8 -cp build/classes PdfCheck build/samples
java -Dfile.encoding=UTF-8 -cp build/classes FrameCheck
java -Dfile.encoding=UTF-8 -cp "build/classes;$LIB_CP" ComicCheck build/samples
java -Dfile.encoding=UTF-8 -cp "build/classes;$LIB_CP" DjvuCheck build/samples
java -Dfile.encoding=UTF-8 -cp build/classes NamingCheck

# 真实书籍差分：需要外部测试书目录，不在仓库里，所以不放进默认流程。
# 手动跑：
#   node tools/diff-books.js "D:/workbuddy/小程序/测试书"
#   javac -encoding UTF-8 -cp build/classes -d build/classes tools/BookDiff.java
#   java -Xmx4g -Dfile.encoding=UTF-8 -cp build/classes BookDiff "D:/workbuddy/小程序/测试书" build/js-books.tsv
#   java -Xmx4g -Dfile.encoding=UTF-8 -cp build/classes BookBatch "D:/workbuddy/小程序/测试书" build/book-batch.tsv
