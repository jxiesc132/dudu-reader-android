package com.dudu.reader.data;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 数据读取抽象：Android 从 assets 读（AssetsDataLoader），纯 Java 自测从本地目录读。
 * 本文件不引用任何 android.* 类，能在 JDK 下直接编译。
 */
public interface DataLoader {
    /** 读取一个 UTF-8 文本资源，不存在返回 null */
    String read(String name);

    /** 工具：把流读成 UTF-8 字符串 */
    static String readAll(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        char[] buf = new char[4096];
        InputStreamReader r = new InputStreamReader(in, StandardCharsets.UTF_8);
        int n;
        while ((n = r.read(buf)) >= 0) sb.append(buf, 0, n);
        return sb.toString();
    }

    /** 纯 Java 实现：自测用，从指定目录下读取；带斜杠的路径按 assets 结构直读 */
    class Local implements DataLoader {
        private final Path base;
        public Local(String dir) { this.base = Paths.get(dir); }
        @Override public String read(String name) {
            try {
                Path p = name.indexOf('/') >= 0
                        ? base.resolve(name)
                        : base.resolve("pinyin").resolve(name);
                return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
            } catch (IOException e) {
                return null;
            }
        }
    }
}
