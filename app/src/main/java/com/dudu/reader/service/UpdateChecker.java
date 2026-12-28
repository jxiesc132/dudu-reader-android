package com.dudu.reader.service;

import com.dudu.reader.util.Json;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 应用内更新：解析 GitHub 最新 release、比较版本号、挑出 APK 资产。
 * 纯 JDK，可在桌面自检里直接跑。
 *
 * @author AI-Generated
 */
public final class UpdateChecker {

    /** 最新 release 接口 */
    public static final String API_URL =
            "https://api.github.com/repos/jxiesc132/dudu-reader-android/releases/latest";
    /** 发布包里 APK 资产的文件名 */
    public static final String ASSET_NAME = "dudu-reader-release.apk";
    /** 摘要字段前缀 */
    private static final String DIGEST_PREFIX = "sha256:";

    private UpdateChecker() {
    }

    /** 一条可下载的更新 */
    public static final class Release {
        /** 版本名，去掉 v 前缀 */
        public final String mVersion;
        /** 更新说明，已统一换行 */
        public final String mNotes;
        /** APK 下载地址，没有资产时为空串 */
        public final String mUrl;
        /** APK 字节数，没有资产时为 0 */
        public final long mSize;
        /** APK 的 SHA-256，没有摘要时为空串 */
        public final String mSha256;

        Release(String version, String notes, String url, long size, String sha256) {
            mVersion = version;
            mNotes = notes;
            mUrl = url;
            mSize = size;
            mSha256 = sha256;
        }

        /** 是否带可下载的安装包 */
        public boolean isDownloadable() {
            return !mUrl.isEmpty();
        }
    }

    /**
     * 解析 GitHub releases/latest 的响应。
     *
     * @param json 响应正文
     * @return 解析结果；缺少版本号或不是 JSON 对象时返回 null
     */
    public static Release parse(String json) {
        if (json == null || json.isEmpty()) {
            return null;
        }
        Map<String, Object> root = Json.asMap(Json.parse(json));
        String version = stripV(Json.str(root.get("tag_name")));
        if (version.isEmpty()) {
            return null;
        }
        String notes = Json.str(root.get("body")).replace("\r\n", "\n").trim();
        Map<String, Object> asset = pickAsset(root);
        if (asset == null) {
            return new Release(version, notes, "", 0, "");
        }
        String url = Json.str(asset.get("browser_download_url"));
        long size = Json.num(asset.get("size"));
        String sha256 = digestOf(Json.str(asset.get("digest")));
        return new Release(version, notes, url, size, sha256);
    }

    /**
     * 最新版本是否比当前版本新。
     *
     * @param current 当前版本名，可带 v 前缀
     * @param latest  最新版本名，可带 v 前缀
     * @return latest 比 current 新时返回 true
     */
    public static boolean isNewer(String current, String latest) {
        int[] cur = parts(current);
        int[] last = parts(latest);
        int count = Math.max(cur.length, last.length);
        for (int i = 0; i < count; i++) {
            int a = i < cur.length ? cur[i] : 0;
            int b = i < last.length ? last[i] : 0;
            if (a != b) {
                return b > a;
            }
        }
        return false;
    }

    /** 去掉版本名前后的空白与 v 前缀 */
    public static String stripV(String tag) {
        String text = tag == null ? "" : tag.trim();
        if (!text.isEmpty() && (text.charAt(0) == 'v' || text.charAt(0) == 'V')) {
            text = text.substring(1);
        }
        return text;
    }

    /** 按点分数字段拆版本号，非数字字符跳过 */
    private static int[] parts(String version) {
        String text = stripV(version);
        List<Integer> list = new ArrayList<>();
        int i = 0;
        while (i < text.length()) {
            if (!Character.isDigit(text.charAt(i))) {
                i++;
                continue;
            }
            int start = i;
            while (i < text.length() && Character.isDigit(text.charAt(i))) {
                i++;
            }
            int value;
            try {
                value = Integer.parseInt(text.substring(start, i));
            } catch (NumberFormatException e) {
                value = Integer.MAX_VALUE;
            }
            list.add(value);
        }
        int[] out = new int[list.size()];
        for (int k = 0; k < out.length; k++) {
            out[k] = list.get(k);
        }
        return out;
    }

    /** 优先取固定文件名的 APK，没有就取第一个 .apk 资产 */
    private static Map<String, Object> pickAsset(Map<String, Object> root) {
        Map<String, Object> apk = null;
        for (Object item : Json.asList(root.get("assets"))) {
            Map<String, Object> asset = Json.asMap(item);
            String name = Json.str(asset.get("name"));
            if (ASSET_NAME.equals(name)) {
                return asset;
            }
            if (apk == null && name.endsWith(".apk")) {
                apk = asset;
            }
        }
        return apk;
    }

    /** 把 sha256:xxxx 形式的摘要转成小写十六进制串 */
    private static String digestOf(String digest) {
        if (digest == null || !digest.startsWith(DIGEST_PREFIX)) {
            return "";
        }
        return digest.substring(DIGEST_PREFIX.length()).trim().toLowerCase(Locale.ROOT);
    }
}
