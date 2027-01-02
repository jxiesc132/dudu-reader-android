package com.dudu.reader.ui;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 从外部 App（微信、文件管理器）传来的 URI 里挑出书名用的文件名。纯 Java，不依赖 Android，
 * 方便 check.sh 直接跑单元测试。
 *
 * <p>微信「用其他应用打开 / 用嘟嘟阅读打开 / 更多打开方式」有两种 URI：
 * 路径里带原名的（record/.../原名.STEP）和 c2c/opendata 随机名（32 位 hex + 下划线 + 数字 + _m + 扩展名）。
 * 后者的路径末段与 DISPLAY_NAME 都是随机串，真实文件名放在 query 的 displayName 参数里
 * （?displayName=%E4%BA%94%E4%BB%A3%E9%A3%8E%E5%8D%8E.txt → 五代风华.txt）。</p>
 */
public final class BookNaming {

    /** 微信 c2c/opendata 随机名：32 位 hex + 下划线 + 数字 + _m（可带扩展名） */
    private static final Pattern WECHAT_RANDOM =
            Pattern.compile("^[0-9a-fA-F]{32}_\\d+_m(\\.[A-Za-z0-9]+)?$");

    private BookNaming() {
    }

    /** 是不是微信 c2c/opendata 的随机文件名（如 9e20..._4944031949028817964_m.txt） */
    public static boolean isWechatRandomName(String name) {
        return name != null && WECHAT_RANDOM.matcher(name.trim()).matches();
    }

    /**
     * 取 URI query 里的 displayName 参数（URL 解码、去掉路径前缀与 0@ 前缀后）。
     * 没有该参数 / 值为空 / 解码失败返回 null。
     */
    public static String displayNameFromQuery(String uriString) {
        if (uriString == null) {
            return null;
        }
        int q = uriString.indexOf('?');
        if (q < 0) {
            return null;
        }
        int end = uriString.length();
        int hash = uriString.indexOf('#', q + 1);
        if (hash >= 0) {
            end = hash;
        }
        String query = uriString.substring(q + 1, end);
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = decode(pair.substring(0, eq)).toLowerCase(Locale.ROOT);
            if (!"displayname".equals(key)) {
                continue;
            }
            String value = clean(decode(pair.substring(eq + 1)));
            if (!value.isEmpty()) {
                return value;
            }
        }
        return null;
    }

    /** 从 URI 路径末段猜文件名：末段 → 再往前的段（跳过没有「.」的段），URL 解码 */
    public static String nameFromPath(String uriString) {
        if (uriString == null) {
            return "";
        }
        int scheme = uriString.indexOf("://");
        int start = scheme >= 0 ? uriString.indexOf('/', scheme + 3) : 0;
        if (start < 0) {
            return "";
        }
        int end = uriString.length();
        int q = uriString.indexOf('?', start);
        if (q >= 0 && q < end) {
            end = q;
        }
        int hash = uriString.indexOf('#', start);
        if (hash >= 0 && hash < end) {
            end = hash;
        }
        String[] segments = uriString.substring(start, end).split("/");
        for (int i = segments.length - 1; i >= 0; i--) {
            String seg = segments[i];
            if (seg.isEmpty()) {
                continue;
            }
            String decoded = decode(seg);
            if (decoded.indexOf('.') > 0) {
                return clean(decoded);
            }
        }
        return "";
    }

    /**
     * 综合选文件名（优先顺序）：
     * 1. DISPLAY_NAME（cursor 给的）——不是随机名就用它；
     * 2. query 里的 displayName 参数（微信随机名链接的真实文件名在这里）；
     * 3. URI 路径末段——不是随机名就用它；
     * 4. 只剩随机名（微信没带 displayName 参数）：当无名处理，返回 fallback，
     *    由调用方顺延成「未知书籍 2」这类名字，不把 32 位 hex 摆上书架；
     * 5. fallback（一般是「未知书籍.txt」）。
     */
    public static String pick(String uriString, String cursorName, String fallback) {
        String cursor = clean(cursorName);
        if (!cursor.isEmpty() && !isWechatRandomName(cursor)) {
            return cursor;
        }
        String fromQuery = displayNameFromQuery(uriString);
        if (fromQuery != null && !isWechatRandomName(fromQuery)) {
            return fromQuery;
        }
        String fromPath = nameFromPath(uriString);
        if (!fromPath.isEmpty() && !isWechatRandomName(fromPath)) {
            return fromPath;
        }
        return fallback == null ? "" : fallback;
    }

    /**
     * 规范化外部传进来的文件名：去掉路径前缀（有些 App 给 /storage/.../x.pdf 这种完整路径）、
     * 去掉微信常见的「0@」编号前缀（0@/xxx/书名.pdf 或 0@书名.pdf）、去掉控制字符与换行。
     * 空串表示没有可用名字。
     */
    public static String clean(String name) {
        if (name == null) {
            return "";
        }
        String s = name.replace("\u0000", "").trim();
        int slash = Math.max(s.lastIndexOf('/'), s.lastIndexOf('\\'));
        if (slash >= 0 && slash < s.length() - 1) {
            s = s.substring(slash + 1).trim();
        }
        // 微信「用其他应用打开」的显示名偶尔带 "0@" / "1@" 前缀
        if (s.length() > 2 && s.charAt(1) == '@' && Character.isDigit(s.charAt(0))) {
            s = s.substring(2).trim();
            slash = Math.max(s.lastIndexOf('/'), s.lastIndexOf('\\'));
            if (slash >= 0 && slash < s.length() - 1) {
                s = s.substring(slash + 1).trim();
            }
        }
        return s;
    }

    /** URL 解码：%XX → 字节，UTF-8；不把 + 当空格（文件名里的 + 原样保留） */
    private static String decode(String s) {
        if (s == null) {
            return "";
        }
        try {
            return URLDecoder.decode(s.replace("+", "%2B"), "UTF-8");
        } catch (UnsupportedEncodingException | IllegalArgumentException e) {
            return s;
        }
    }
}
