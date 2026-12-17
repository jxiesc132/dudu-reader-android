package com.dudu.reader.data;

import android.content.Context;
import android.graphics.Typeface;

import com.dudu.reader.util.Json;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 字库管理：系统默认字体 + 用户导入的 .ttf/.otf。
 *
 * 小程序只能走 wx.loadFontFace 的 Data URL，几十 MB 的字库要转 base64 再截成子集才能用；
 * Android 直接 Typeface.createFromFile 吃文件路径，原文件多大都行，不需要裁剪。
 *
 * @author AI-Generated
 */
public class FontService {

    private static final String META_FILE = "fonts.json";
    private static final String FONT_DIR = "fonts";
    private static final String KEY_ID = "id";
    private static final String KEY_NAME = "name";
    private static final String KEY_FILE = "file";
    private static final String KEY_EXT = "ext";
    private static final String KEY_SIZE = "size";
    private static final String KEY_ADDED = "addedAt";

    /** 一个用户字体 */
    public static class Font {
        public String mId;
        public String mName;
        public String mFile;
        public String mExt;
        public long mSize;
        public long mAddedAt;

        Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put(KEY_ID, mId);
            map.put(KEY_NAME, mName);
            map.put(KEY_FILE, mFile);
            map.put(KEY_EXT, mExt);
            map.put(KEY_SIZE, mSize);
            map.put(KEY_ADDED, mAddedAt);
            return map;
        }

        static Font fromMap(Map<String, Object> map) {
            Font font = new Font();
            font.mId = Json.str(map.get(KEY_ID));
            font.mName = Json.str(map.get(KEY_NAME));
            font.mFile = Json.str(map.get(KEY_FILE));
            font.mExt = Json.str(map.get(KEY_EXT));
            font.mSize = Json.num(map.get(KEY_SIZE));
            font.mAddedAt = Json.num(map.get(KEY_ADDED));
            return font;
        }
    }

    private final File mRoot;
    private final File mMeta;
    private final List<Font> mFonts = new ArrayList<>();
    private final Map<String, Typeface> mTypefaces = new LinkedHashMap<>();

    public FontService(Context context) {
        mRoot = new File(context.getApplicationContext().getFilesDir(), FONT_DIR);
        mRoot.mkdirs();
        mMeta = new File(mRoot, META_FILE);
        load();
    }

    private void load() {
        mFonts.clear();
        if (!mMeta.isFile()) {
            return;
        }
        try {
            byte[] bytes = readAll(mMeta);
            Object parsed = Json.parse(new String(bytes, StandardCharsets.UTF_8));
            for (Object item : Json.asList(parsed)) {
                Font font = Font.fromMap(Json.asMap(item));
                if (!font.mId.isEmpty() && new File(font.mFile).isFile()) {
                    mFonts.add(font);
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // 元数据坏了就当没有用户字体，不阻塞阅读
            mFonts.clear();
        }
    }

    private void save() {
        List<Object> list = new ArrayList<>();
        for (Font font : mFonts) {
            list.add(font.toMap());
        }
        try (FileOutputStream out = new FileOutputStream(mMeta)) {
            out.write(Json.stringify(list).getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
            // 写失败只影响下次启动的列表，本次会话仍可用
        }
    }

    /** 已导入的用户字体；系统默认不在列表里（key 固定为 system） */
    public List<Font> list() {
        return mFonts;
    }

    /**
     * 导入一个字体文件。
     * 顺序：先看魔数认格式 → 看体积 → 落盘 → 立刻建一次 Typeface 验证。
     * 建不出来就删掉，不留坏记录。
     *
     * @param in       字体文件输入流
     * @param fileName 原始文件名（用来起显示名）
     * @param size     文件字节数，0 表示未知
     * @return 成功返回 Font，失败返回 null（原因写进 reason[0]）
     */
    public Font importFont(InputStream in, String fileName, long size, String[] reason) {
        if (size > FontFiles.MAX_BYTES) {
            reason[0] = "字体文件 " + FontFiles.sizeText(size) + "，超过 "
                    + FontFiles.sizeText(FontFiles.MAX_BYTES) + " 的上限";
            return null;
        }
        try {
            byte[] head = new byte[4];
            BufferedInputStream buffered = new BufferedInputStream(in);
            buffered.mark(4);
            int read = buffered.read(head);
            buffered.reset();
            String kind = FontFiles.sniff(read == 4 ? head : null);
            if (kind.isEmpty()) {
                reason[0] = "这不是有效的字体文件（支持 TTF / OTF）";
                return null;
            }
            if ("ttc".equals(kind)) {
                reason[0] = "TTC 字体合集暂不支持，请用字体工具导出其中的单个 TTF 后再导入";
                return null;
            }
            if ("woff".equals(kind) || "woff2".equals(kind)) {
                reason[0] = "Android 不支持直接加载 WOFF / WOFF2，请改用 TTF 或 OTF";
                return null;
            }
            String id = "ft_" + System.currentTimeMillis();
            File dest = new File(mRoot, id + "." + kind);
            copy(buffered, dest);
            if (dest.length() > FontFiles.MAX_BYTES) {
                dest.delete();
                reason[0] = "字体文件超过 " + FontFiles.sizeText(FontFiles.MAX_BYTES) + " 上限";
                return null;
            }
            if (dest.length() > FontFiles.MAX_BYTES) {
                dest.delete();
                reason[0] = "字体文件超过 " + FontFiles.sizeText(FontFiles.MAX_BYTES) + " 上限";
                return null;
            }
            Typeface typeface = Typeface.createFromFile(dest);
            if (typeface == null) {
                dest.delete();
                reason[0] = "这个字体文件系统读不了，换一个字重更轻的试试";
                return null;
            }
            Font font = new Font();
            font.mId = id;
            font.mName = FontFiles.prettyName(fileName);
            font.mFile = dest.getAbsolutePath();
            font.mExt = kind;
            font.mSize = dest.length();
            font.mAddedAt = System.currentTimeMillis();
            mFonts.add(font);
            mTypefaces.put(font.mId, typeface);
            save();
            reason[0] = "";
            return font;
        } catch (IOException | RuntimeException e) {
            reason[0] = "导入失败：" + e.getMessage();
            return null;
        }
    }

    /** 删掉一个用户字体，连带删文件 */
    public void remove(String id) {
        for (int i = 0; i < mFonts.size(); i++) {
            if (!mFonts.get(i).mId.equals(id)) {
                continue;
            }
            Font font = mFonts.remove(i);
            mTypefaces.remove(id);
            new File(font.mFile).delete();
            save();
            return;
        }
    }

    /**
     * 取字体对应的 Typeface。
     * 没装过、文件被删、解析失败都返回 null，调用方回退系统默认字体。
     */
    public Typeface typefaceOf(String key) {
        if (key == null || key.isEmpty() || "system".equals(key)) {
            return null;
        }
        Typeface cached = mTypefaces.get(key);
        if (cached != null) {
            return cached;
        }
        for (Font font : mFonts) {
            if (!font.mId.equals(key)) {
                continue;
            }
            File file = new File(font.mFile);
            if (!file.isFile()) {
                return null;
            }
            try {
                Typeface typeface = Typeface.createFromFile(file);
                mTypefaces.put(key, typeface);
                return typeface;
            } catch (RuntimeException e) {
                return null;
            }
        }
        return null;
    }

    /** 当前选中字体的显示名，供设置面板展示 */
    public String nameOf(String key) {
        if (key == null || key.isEmpty() || "system".equals(key)) {
            return "系统默认";
        }
        for (Font font : mFonts) {
            if (font.mId.equals(key)) {
                return font.mName;
            }
        }
        return "系统默认";
    }

    private static byte[] readAll(File file) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        }
        return out.toByteArray();
    }

    private static void copy(InputStream in, File dest) throws IOException {
        try (FileOutputStream out = new FileOutputStream(dest)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        }
    }
}
