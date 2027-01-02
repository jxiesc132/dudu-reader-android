#!/usr/bin/env bash
# 重新编译 app/libs/junrar-android-8.1.2.jar（junrar 8.1.2 源码，去掉 API 26 引用以兼容 minSdk 24）
# 改动：时间字段改 Long 毫秒、Integer.compareUnsigned 换自写 cmpUnsigned、getTypeName() 换 getName()、
#       删掉 LocalFolderExtractor / Junrar / AnalyzeHeapDump；编译目标 --release 8。
# 用法：bash tools/junrar-android/build.sh
set -euo pipefail
cd "$(dirname "$0")/../.."
OUT=build/junrar-android
rm -rf "$OUT"
mkdir -p "$OUT/classes"
find tools/junrar-android/src -name '*.java' | sed 's#\\#/#g' > "$OUT/sources.txt"
echo "源文件：$(wc -l < "$OUT/sources.txt") 个"
javac --release 8 -encoding UTF-8 -nowarn -cp app/libs/slf4j-api-1.7.30.jar -d "$OUT/classes" @"$OUT/sources.txt"
jar --create --file app/libs/junrar-android-8.1.2.jar -C "$OUT/classes" .
echo "已生成 app/libs/junrar-android-8.1.2.jar"
ls -l app/libs/junrar-android-8.1.2.jar
