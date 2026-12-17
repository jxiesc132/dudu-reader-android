#!/usr/bin/env bash
# 朗读端到端验证：Java 侧音素 -> 真实 ZipVoice 模型 -> wav
# 需要本地已有模型与 Python sherpa-onnx，不在默认自检里跑。
# 用法：bash tools/tts-e2e.sh
set -e
cd "$(dirname "$0")/.."

MODEL_DIR="${MODEL_DIR:-/c/Users/15388/AppData/Local/Temp/zv}"
ASSETS="app/src/main/assets/pinyin"
OUT="build/tts-e2e"
mkdir -p "$OUT"

if [ ! -d "$MODEL_DIR/sherpa-onnx-zipvoice-distill-int8-zh-en-emilia" ]; then
  echo "模型目录不存在：$MODEL_DIR"
  echo "用 MODEL_DIR=/path/to/zv bash tools/tts-e2e.sh 指定"
  exit 1
fi

echo "== 1. 编译纯 Java 层 =="
bash tools/check.sh >/dev/null 2>&1 || true

echo "== 2. 编译导出工具 =="
javac -encoding UTF-8 -cp build/classes -d build/classes \
  tools/TtsTokens.java tools/TtsBook.java

echo "== 3. 合成固定文本 =="
printf '今天天气很好，我读一段书给你听。\n他走了很久很久，终于看见了那座山。\n山上的雪还没化，风吹过来带着凉意。\n' > "$OUT/gen.txt"
java -Dfile.encoding=UTF-8 -cp build/classes TtsTokens "$ASSETS" "$OUT/gen.txt" > "$OUT/gen-tokens.txt"
python tools/tts_e2e.py "$OUT/gen-tokens.txt" \
  "那还是36年前，1987年。我呢考上了武汉大学的计算机系。" \
  "n0 a4 h0 ai2 sh0 i4 3 6 n0 ian2 q0 ian2 ， 1 9 8 7 n0 ian2 。 w0 o3 n0 e5 k0 ao3 sh0 ang4 l0 iao3 w0 u3 h0 an4 d0 a4 x0 ue2 d0 e5 j0 i4 s0 uan4 j0 i1 x0 i4 。" \
  "$OUT/fixed.wav"

echo "== 4. 合成真实书籍一章 =="
BOOK="D:/workbuddy/小程序/测试书/《白鹿原》全集.azw3"
if [ -f "$BOOK" ]; then
  java -Xmx2g -Dfile.encoding=UTF-8 -cp build/classes TtsBook "$ASSETS" "$BOOK" "$OUT/book-tokens.txt"
  python tools/tts_e2e.py "$OUT/book-tokens.txt" \
    "那还是36年前，1987年。我呢考上了武汉大学的计算机系。" \
    "n0 a4 h0 ai2 sh0 i4 3 6 n0 ian2 q0 ian2 ， 1 9 8 7 n0 ian2 。 w0 o3 n0 e5 k0 ao3 sh0 ang4 l0 iao3 w0 u3 h0 an4 d0 a4 x0 ue2 d0 e5 j0 i4 s0 uan4 j0 i1 x0 i4 。" \
    "$OUT/book.wav"
else
  echo "跳过：测试书不存在 $BOOK"
fi

echo "== 完成，产物在 $OUT =="
