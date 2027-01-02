package com.dudu.reader.service;

import com.dudu.reader.util.FileIo;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 多格式电子书解析：EPUB（container → opf → spine → xhtml）、DOCX（word/document.xml）、
 * MOBI / AZW3（PDB 容器 + PalmDOC / HUFF-CDIC）、FB2（FictionBook XML）、HTML（htm/html/xhtml）、
 * ODT（zip 里的 content.xml）、RTF（控制字剥离）、Markdown（去标记）。
 * 章节优先取书内自带目录（toc.ncx / nav.xhtml / filepos 锚点），没有目录时退回扫 h1~h3。
 *
 * @author AI-Generated
 */
public class BookParser {

    /** 解析结果：全文 + 书名 + 章节标题锚点 */
    public static class Parsed {
        public final String mText;
        public final String mTitle;
        public final List<Heading> mHeadings;

        Parsed(String text, String title, List<Heading> headings) {
            mText = text;
            mTitle = title;
            mHeadings = headings;
        }

        public boolean isEmpty() {
            return mText == null || mText.isEmpty();
        }
    }

    /** 一个章节标题锚点：标题 + 全文里的字符偏移 */
    public static class Heading {
        public final String mTitle;
        public final int mCharOffset;
        public final int mLevel;

        Heading(String title, int charOffset, int level) {
            mTitle = title;
            mCharOffset = charOffset;
            mLevel = level;
        }
    }

    private static final int MAX_HEADING_LEN = 40;
    private static final int HEAD_CUT_LIMIT = 8000;
    private static final int DEDUPE_GAP = 2;
    private static final int MAX_LEVEL = 3;

    private static final Pattern RE_ITEM = Pattern.compile("<item\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_ITEMREF = Pattern.compile(
            "<itemref\\b[^>]*idref\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_ATTR_ID = Pattern.compile("\\bid\\s*=\\s*[\"']([^\"']+)[\"']",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_ATTR_HREF = Pattern.compile("\\bhref\\s*=\\s*[\"']([^\"']+)[\"']",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_ATTR_TYPE = Pattern.compile("\\bmedia-type\\s*=\\s*[\"']([^\"']+)[\"']",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_ATTR_PROPS = Pattern.compile("\\bproperties\\s*=\\s*[\"']([^\"']+)[\"']",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_OPF_PATH = Pattern.compile("full-path\\s*=\\s*[\"']([^\"']+)[\"']",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_DC_TITLE = Pattern.compile(
            "<dc:title[^>]*>([\\s\\S]*?)</dc:title>", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_SPINE_TOC = Pattern.compile(
            "<spine\\b[^>]*\\btoc\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_NAV_POINT = Pattern.compile(
            "</?navPoint\\b[^>]*>|<text\\b[^>]*>([\\s\\S]*?)</text>"
                    + "|<content\\b[^>]*\\bsrc\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_NAV_A = Pattern.compile(
            "<a\\b[^>]*href\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>([\\s\\S]*?)</a>", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_HEADING = Pattern.compile(
            "<h([1-3])[^>]*>([\\s\\S]*?)</h\\1>", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_DOCX_PARA = Pattern.compile(
            "<w:p\\b[^>]*>([\\s\\S]*?)</w:p>");
    private static final Pattern RE_DOCX_TEXT = Pattern.compile("<w:t[^>]*>([\\s\\S]*?)</w:t>");
    private static final Pattern RE_TAG = Pattern.compile("<[^>]+>");
    private static final Pattern RE_ENTITY_NUM = Pattern.compile("&#(\\d+);");
    private static final Pattern RE_ENTITY_HEX = Pattern.compile("&#x([0-9a-fA-F]+);");
    private static final Pattern RE_XML_ENCODING = Pattern.compile(
            "<\\?xml[^>]*\\bencoding\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_XML_HEAD = Pattern.compile("(?s)^\\s*<\\?xml[^>]*\\?>\\s*");
    private static final Pattern RE_HTML_TITLE = Pattern.compile(
            "<title[^>]*>([\\s\\S]*?)</title>", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_HTML_META_CHARSET = Pattern.compile(
            "<meta[^>]*charset\\s*=\\s*[\"']?([a-zA-Z0-9_\\-]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_FB2_BINARY = Pattern.compile(
            "(?is)<binary\\b[^>]*>[\\s\\S]*?</binary>");
    private static final Pattern RE_FB2_BODY = Pattern.compile(
            "(?is)<body\\b[^>]*>([\\s\\S]*?)</body>");
    private static final Pattern RE_FB2_TITLE = Pattern.compile(
            "(?is)<book-title\\b[^>]*>([\\s\\S]*?)</book-title>");
    /** FB2 body 内的块级记号：section 起止（定层级）/ title（章节标题）/ 段落类元素 / empty-line */
    private static final Pattern RE_FB2_TOKEN = Pattern.compile(
            "(?is)</?section\\b[^>]*>|<title\\b[^>]*>([\\s\\S]*?)</title>"
                    + "|<(cite|epigraph|annotation|subtitle|v|p|text-author)\\b[^>]*>([\\s\\S]*?)</\\2>"
                    + "|<empty-line\\b[^>]*/?>");
    private static final Pattern RE_FB2_PARA = Pattern.compile(
            "(?is)<p\\b[^>]*>([\\s\\S]*?)</p>");
    private static final Pattern RE_ODT_PARA = Pattern.compile(
            "(?is)<text:(h|p)\\b([^>]*)>([\\s\\S]*?)</text:\\1>");
    private static final Pattern RE_ODT_TITLE = Pattern.compile(
            "(?is)<dc:title\\b[^>]*>([\\s\\S]*?)</dc:title>");
    private static final Pattern RE_ODT_OUTLINE = Pattern.compile(
            "text:outline-level\\s*=\\s*[\"'](\\d+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_MD_HEADING = Pattern.compile(
            "(?m)^(#{1,6})[ \\t]+(.+?)[ \\t]*#*[ \\t]*$");
    private static final Pattern RE_MD_QUOTE = Pattern.compile("(?m)^\\s{0,3}>\\s?");
    private static final Pattern RE_MD_LIST = Pattern.compile(
            "(?m)^\\s{0,3}(?:[-*+]|\\d+[.)])\\s+(?:\\[[ xX]\\]\\s+)?");
    private static final Pattern RE_MD_HR = Pattern.compile("(?m)^\\s{0,3}(?:[-*_]\\s*){3,}$");
    private static final Pattern RE_MD_FENCE = Pattern.compile("(?m)^\\s{0,3}(?:```|~~~).*$");
    private static final Pattern RE_MD_IMAGE = Pattern.compile("!\\[([^\\]]*)\\]\\([^)]*\\)");
    private static final Pattern RE_MD_LINK = Pattern.compile("\\[([^\\]]+)\\]\\([^)]*\\)");
    private static final Pattern RE_MD_REF = Pattern.compile("(?m)^\\s{0,3}\\[[^\\]]+\\]:\\s*\\S+.*$");
    private static final Pattern RE_MD_INLINE = Pattern.compile(
            "(\\*{1,3}|_{1,3}|~~)(?=\\S)([\\s\\S]*?\\S)\\1|`([^`\\n]+)`"
                    + "|<(https?://[^>\\s]+)>|\\\\([\\\\`*_{}\\[\\]()#+\\-.!>])");
    private static final Pattern RE_MD_TABLE_SEP = Pattern.compile(
            "(?m)^\\s*\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)*\\|?\\s*$");

    private BookParser() {
    }

    /** 按扩展名分派解析，未知格式返回 null */
    public static Parsed parse(File file, String fileName) {
        String ext = extOf(fileName);
        if ("epub".equals(ext)) {
            return parseEpub(file);
        }
        if ("docx".equals(ext)) {
            return parseDocx(file);
        }
        if (isMobiBook(fileName)) {
            return parseMobi(file, fileName);
        }
        if ("fb2".equals(ext)) {
            return parseFb2(file);
        }
        if ("html".equals(ext) || "htm".equals(ext) || "xhtml".equals(ext)) {
            return parseHtml(file);
        }
        if ("rtf".equals(ext)) {
            return parseRtf(file);
        }
        if ("odt".equals(ext)) {
            return parseOdt(file);
        }
        if ("md".equals(ext) || "markdown".equals(ext)) {
            return parseMarkdown(file);
        }
        return null;
    }

    public static String extOf(String fileName) {
        if (fileName == null) {
            return "";
        }
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase(java.util.Locale.ROOT);
    }

    /** 是否为本解析器支持的压缩包格式 */
    public static boolean isZipBook(String fileName) {
        String ext = extOf(fileName);
        return "epub".equals(ext) || "docx".equals(ext) || "odt".equals(ext);
    }

    /** 是否为 MOBI 系（PDB 容器）格式 */
    public static boolean isMobiBook(String fileName) {
        return MobiParser.isMobi(fileName);
    }

    /**
     * 是否为 BookParser 专属的文本类格式（FB2 / HTML / RTF / Markdown）。
     * 这些不走 TXT 的「整文件当正文」路径，否则标签和控制字会原样进阅读页。
     */
    public static boolean isMarkupBook(String fileName) {
        String ext = extOf(fileName);
        return "fb2".equals(ext) || "html".equals(ext) || "htm".equals(ext)
                || "xhtml".equals(ext) || "rtf".equals(ext)
                || "md".equals(ext) || "markdown".equals(ext);
    }

    /** 是否应交给 BookParser 解析（压缩包 + MOBI + 标记类文本） */
    public static boolean isStructuredBook(String fileName) {
        return isZipBook(fileName) || isMobiBook(fileName) || isMarkupBook(fileName);
    }

    private static Parsed parseMobi(File file, String fileName) {
        MobiParser.Result result = MobiParser.parse(file, fileName);
        if (result.mText.isEmpty()) {
            return new Parsed("", result.mTitle, new ArrayList<>());
        }
        // 用目录标题反查校准章节起点：filepos 换算的固定偏差会把「第」留在上一章末尾
        ChapterBuilder.Normalized fixed = ChapterBuilder.normalizeMobiHeadings(
                result.mText, result.mHeadings);
        // 不走 finish()：MOBI 的裁头由 MobiText 按「头部含目录特征」自行决定，
        // 这里再按「首标题偏移 < 8000」裁一次会连正文一起切掉（实测每本少 100~7000 字）。
        return new Parsed(fixed.mText, result.mTitle, new ArrayList<>(fixed.mHeadings));
    }

    private static Parsed parseEpub(File file) {
        try (ZipFile zip = new ZipFile(file)) {
            Map<String, String> entries = readEntries(zip);
            String container = entries.get("META-INF/container.xml");
            String opfRel = "OEBPS/content.opf";
            if (container != null) {
                Matcher matcher = RE_OPF_PATH.matcher(container);
                if (matcher.find()) {
                    opfRel = matcher.group(1);
                }
            }
            String opf = entries.get(opfRel);
            if (opf == null) {
                return new Parsed("", "", new ArrayList<>());
            }
            String base = opfRel.contains("/")
                    ? opfRel.substring(0, opfRel.lastIndexOf('/') + 1)
                    : "";
            return buildEpub(entries, opf, base);
        } catch (IOException e) {
            throw new IllegalStateException("EPUB 解析失败", e);
        }
    }

    private static Parsed buildEpub(Map<String, String> entries, String opf, String base) {
        Map<String, String[]> manifest = new LinkedHashMap<>();
        Matcher itemMatcher = RE_ITEM.matcher(opf);
        while (itemMatcher.find()) {
            String tag = itemMatcher.group();
            String id = attr(RE_ATTR_ID, tag);
            String href = attr(RE_ATTR_HREF, tag);
            if (!id.isEmpty() && !href.isEmpty()) {
                manifest.put(id, new String[]{href, attr(RE_ATTR_TYPE, tag), attr(RE_ATTR_PROPS, tag)});
            }
        }

        String title = "";
        Matcher titleMatcher = RE_DC_TITLE.matcher(opf);
        if (titleMatcher.find()) {
            title = decodeEntities(RE_TAG.matcher(titleMatcher.group(1)).replaceAll("")).trim();
        }

        List<String> spine = new ArrayList<>();
        Matcher refMatcher = RE_ITEMREF.matcher(opf);
        while (refMatcher.find()) {
            String[] item = manifest.get(refMatcher.group(1));
            if (item != null) {
                spine.add(item[0]);
            }
        }
        if (spine.isEmpty()) {
            for (String[] item : manifest.values()) {
                if (item[1].contains("xhtml") || item[1].contains("html")) {
                    spine.add(item[0]);
                }
            }
        }

        Map<String, Integer> starts = new HashMap<>();
        StringBuilder textBuf = new StringBuilder();
        for (String href : spine) {
            String clean = normalizeHref(decodeUri(href.split("#")[0]));
            String html = entries.get(base + clean);
            if (html == null) {
                continue;
            }
            starts.putIfAbsent(clean, textBuf.length());
            textBuf.append(htmlToText(html)).append("\n\n");
        }
        String text = textBuf.toString();

        List<Heading> headings = readEpubToc(entries, opf, manifest, base, starts);
        if (headings.isEmpty()) {
            headings = scanHeadings(entries, spine, base, starts);
        }
        return finish(text, title, headings);
    }

    /** 书内目录：toc.ncx 优先，其次 nav.xhtml */
    private static List<Heading> readEpubToc(Map<String, String> entries, String opf,
                                             Map<String, String[]> manifest, String base,
                                             Map<String, Integer> starts) {
        String ncxHref = "";
        Matcher tocMatcher = RE_SPINE_TOC.matcher(opf);
        if (tocMatcher.find()) {
            String[] item = manifest.get(tocMatcher.group(1));
            if (item != null) {
                ncxHref = item[0];
            }
        }
        if (ncxHref.isEmpty()) {
            for (String[] item : manifest.values()) {
                if (item[1].contains("dtbncx")) {
                    ncxHref = item[0];
                    break;
                }
            }
        }
        List<String[]> nav = new ArrayList<>();
        if (!ncxHref.isEmpty()) {
            nav = parseNcx(entries.get(base + normalizeHref(decodeUri(ncxHref))));
        }
        if (nav.isEmpty()) {
            for (String[] item : manifest.values()) {
                if (item[2].contains("nav")) {
                    nav = parseNavXhtml(entries.get(base + normalizeHref(decodeUri(item[0]))));
                    break;
                }
            }
        }

        List<Heading> out = new ArrayList<>();
        for (String[] navItem : nav) {
            String raw = navItem[1];
            int cut = raw.indexOf('#');
            String href = normalizeHref(decodeUri(cut >= 0 ? raw.substring(0, cut) : raw));
            String frag = cut >= 0 ? raw.substring(cut + 1) : "";
            Integer startAt = starts.get(href);
            if (startAt == null) {
                continue;
            }
            int offset = startAt;
            if (!frag.isEmpty()) {
                offset += anchorTextOffset(entries.get(base + href), frag);
            }
            out.add(new Heading(navItem[0], offset, Integer.parseInt(navItem[2])));
        }
        return out;
    }

    private static List<Heading> scanHeadings(Map<String, String> entries, List<String> spine,
                                              String base, Map<String, Integer> starts) {
        List<Heading> out = new ArrayList<>();
        for (String hrefRaw : spine) {
            String href = normalizeHref(decodeUri(hrefRaw.split("#")[0]));
            String html = entries.get(base + href);
            Integer startAt = starts.get(href);
            if (html == null || startAt == null) {
                continue;
            }
            Matcher matcher = RE_HEADING.matcher(html);
            while (matcher.find()) {
                String heading = htmlToText(matcher.group(2));
                if (heading.isEmpty() || heading.length() > MAX_HEADING_LEN) {
                    continue;
                }
                int offset = startAt + htmlToText(html.substring(0, matcher.start())).length();
                out.add(new Heading(heading, offset, Integer.parseInt(matcher.group(1))));
            }
        }
        return out;
    }

    private static List<String[]> parseNcx(String xml) {
        List<String[]> out = new ArrayList<>();
        if (xml == null || xml.isEmpty()) {
            return out;
        }
        Matcher matcher = RE_NAV_POINT.matcher(xml);
        int depth = 0;
        String pending = "";
        while (matcher.find()) {
            String token = matcher.group();
            if (token.startsWith("</navPoint")) {
                depth = Math.max(1, depth - 1);
            } else if (token.startsWith("<navPoint")) {
                depth++;
            } else if (matcher.group(1) != null) {
                pending = plainText(matcher.group(1));
            } else if (matcher.group(2) != null) {
                if (!pending.isEmpty()) {
                    out.add(new String[]{pending, matcher.group(2),
                            String.valueOf(Math.min(depth, MAX_LEVEL))});
                }
                pending = "";
            }
        }
        return out;
    }

    private static List<String[]> parseNavXhtml(String html) {
        List<String[]> out = new ArrayList<>();
        if (html == null || html.isEmpty()) {
            return out;
        }
        Matcher matcher = RE_NAV_A.matcher(html);
        while (matcher.find()) {
            String title = plainText(matcher.group(2));
            if (!title.isEmpty()) {
                out.add(new String[]{title, matcher.group(1), "1"});
            }
        }
        return out;
    }

    private static int anchorTextOffset(String html, String frag) {
        if (frag == null || frag.isEmpty() || html == null) {
            return 0;
        }
        String quoted = Pattern.quote(frag);
        Pattern pattern = Pattern.compile(
                "\\bid\\s*=\\s*[\"']" + quoted + "[\"']|\\bname\\s*=\\s*[\"']" + quoted + "[\"']",
                Pattern.CASE_INSENSITIVE);
        Matcher matcher = pattern.matcher(html);
        if (!matcher.find()) {
            return 0;
        }
        int tagStart = html.lastIndexOf('<', matcher.start());
        String head = html.substring(0, tagStart < 0 ? matcher.start() : tagStart);
        return htmlToText(head).length();
    }

    /** 排序、去重、裁掉正文前的封面与版权页 */
    private static Parsed finish(String text, String title, List<Heading> headings) {
        if (text.isEmpty()) {
            return new Parsed("", title, new ArrayList<>());
        }
        headings.sort((a, b) -> Integer.compare(a.mCharOffset, b.mCharOffset));
        List<Heading> uniq = new ArrayList<>();
        for (Heading heading : headings) {
            Heading prev = uniq.isEmpty() ? null : uniq.get(uniq.size() - 1);
            if (prev != null && Math.abs(prev.mCharOffset - heading.mCharOffset) < DEDUPE_GAP) {
                if (heading.mTitle.length() > prev.mTitle.length()) {
                    uniq.set(uniq.size() - 1, new Heading(heading.mTitle, prev.mCharOffset, prev.mLevel));
                }
                continue;
            }
            uniq.add(heading);
        }

        List<Heading> valid = new ArrayList<>();
        for (Heading heading : uniq) {
            if (heading.mCharOffset >= 0 && heading.mCharOffset < text.length()) {
                valid.add(heading);
            }
        }
        if (valid.isEmpty()) {
            return new Parsed(text, title, new ArrayList<>());
        }

        int cut = valid.get(0).mCharOffset;
        if (cut <= 0 || cut >= HEAD_CUT_LIMIT) {
            return new Parsed(text, title, valid);
        }
        String trimmed = text.substring(cut);
        List<Heading> shifted = new ArrayList<>();
        for (Heading heading : valid) {
            shifted.add(new Heading(heading.mTitle, heading.mCharOffset - cut, heading.mLevel));
        }
        return new Parsed(trimmed, title, shifted);
    }

    private static Parsed parseDocx(File file) {        try (ZipFile zip = new ZipFile(file)) {
            Map<String, String> entries = readEntries(zip);
            String xml = entries.get("word/document.xml");
            if (xml == null) {
                return new Parsed("", "", new ArrayList<>());
            }
            StringBuilder buf = new StringBuilder();
            Matcher paraMatcher = RE_DOCX_PARA.matcher(xml);
            while (paraMatcher.find()) {
                String body = paraMatcher.group(1)
                        .replaceAll("<w:tab\\b[^>]*/?>", "\t")
                        .replaceAll("<w:br\\b[^>]*/?>", "\n");
                StringBuilder line = new StringBuilder();
                Matcher textMatcher = RE_DOCX_TEXT.matcher(body);
                while (textMatcher.find()) {
                    line.append(textMatcher.group(1));
                }
                buf.append(decodeEntities(line.toString())).append('\n');
            }
            return new Parsed(buf.toString(), "", new ArrayList<>());
        } catch (IOException e) {
            throw new IllegalStateException("DOCX 解析失败", e);
        }
    }

    /**
     * FB2（FictionBook）：XML，正文在 body/section 里，<title> 是章节标题，
     * <binary> 是 base64 图片直接丢掉；书名取 description 里的 <book-title>。
     */
    private static Parsed parseFb2(File file) {
        try {
            String xml = decodeXml(FileIo.readAllBytes(file));
            xml = RE_XML_HEAD.matcher(xml).replaceFirst("");
            String title = "";
            Matcher titleMatcher = RE_FB2_TITLE.matcher(xml);
            if (titleMatcher.find()) {
                title = plainText(titleMatcher.group(1));
            }
            String bodyXml = RE_FB2_BINARY.matcher(xml).replaceAll("");
            StringBuilder buf = new StringBuilder(bodyXml.length() / 2);
            List<Heading> headings = new ArrayList<>();
            Matcher bodyMatcher = RE_FB2_BODY.matcher(bodyXml);
            while (bodyMatcher.find()) {
                appendFb2Body(bodyMatcher.group(1), buf, headings);
            }
            return finish(buf.toString(), title, headings);
        } catch (IOException e) {
            throw new IllegalStateException("FB2 解析失败", e);
        }
    }

    private static void appendFb2Body(String body, StringBuilder buf, List<Heading> headings) {
        Matcher matcher = RE_FB2_TOKEN.matcher(body);
        int depth = 0;
        while (matcher.find()) {
            String token = matcher.group();
            if (token.startsWith("<section")) {
                depth++;
                continue;
            }
            if (token.startsWith("</section")) {
                depth = Math.max(0, depth - 1);
                continue;
            }
            if (matcher.group(1) != null) {
                String heading = fb2Plain(matcher.group(1));
                if (heading.isEmpty()) {
                    continue;
                }
                int level = Math.min(MAX_LEVEL, Math.max(1, depth));
                if (heading.length() <= MAX_HEADING_LEN) {
                    headings.add(new Heading(heading, buf.length(), level));
                }
                buf.append(heading).append('\n');
                continue;
            }
            if (matcher.group(2) != null) {
                String tag = matcher.group(2).toLowerCase(java.util.Locale.ROOT);
                String inner = matcher.group(3);
                if ("cite".equals(tag) || "epigraph".equals(tag) || "annotation".equals(tag)) {
                    // 这几种里面常套 <p>，逐段拆开，别糊成一行
                    Matcher innerMatcher = RE_FB2_PARA.matcher(inner);
                    boolean any = false;
                    while (innerMatcher.find()) {
                        any = true;
                        appendPara(buf, fb2Plain(innerMatcher.group(1)));
                    }
                    if (!any) {
                        appendPara(buf, fb2Plain(inner));
                    }
                } else {
                    appendPara(buf, fb2Plain(inner));
                }
                continue;
            }
            buf.append('\n');
        }
    }

    private static void appendPara(StringBuilder buf, String line) {
        buf.append(line).append('\n');
    }

    /** FB2 片段转纯文本：去标签、解实体、压空白（<title> 里多个 <p> 合成一行） */
    private static String fb2Plain(String html) {
        if (html == null || html.isEmpty()) {
            return "";
        }
        String out = decodeEntities(RE_TAG.matcher(html).replaceAll(""));
        return out.replaceAll("\\s+", " ").trim();
    }

    /** HTML / XHTML：复用 htmlToText，书名取 <title>，章节取 h1~h3 */
    private static Parsed parseHtml(File file) {
        try {
            String html = decodeHtml(FileIo.readAllBytes(file));
            String title = "";
            Matcher titleMatcher = RE_HTML_TITLE.matcher(html);
            if (titleMatcher.find()) {
                title = plainText(titleMatcher.group(1));
            }
            String text = htmlToText(html);
            List<Heading> headings = new ArrayList<>();
            Matcher headingMatcher = RE_HEADING.matcher(html);
            int from = 0;
            while (headingMatcher.find()) {
                String heading = plainText(headingMatcher.group(2));
                if (heading.isEmpty() || heading.length() > MAX_HEADING_LEN) {
                    continue;
                }
                // htmlToText 会改空白和换行，偏移不能靠累加，直接在成品正文里按顺序找
                int at = text.indexOf(heading, from);
                if (at < 0) {
                    continue;
                }
                headings.add(new Heading(heading, at, Integer.parseInt(headingMatcher.group(1))));
                from = at + heading.length();
            }
            return finish(text, title, headings);
        } catch (IOException e) {
            throw new IllegalStateException("HTML 解析失败", e);
        }
    }

    /** RTF：控制字剥离，交给 RtfParser */
    private static Parsed parseRtf(File file) {
        try {
            String rtf = TextDecoder.decode(FileIo.readAllBytes(file));
            String text = RtfParser.toText(rtf);
            return finish(text, RtfParser.title(rtf), new ArrayList<>());
        } catch (IOException e) {
            throw new IllegalStateException("RTF 解析失败", e);
        }
    }

    /** ODT（OpenDocument）：zip 里的 content.xml，<text:h> 是标题、<text:p> 是段落，书名取 meta.xml 的 dc:title */
    private static Parsed parseOdt(File file) {
        try (ZipFile zip = new ZipFile(file)) {
            Map<String, String> entries = readEntries(zip);
            String content = entries.get("content.xml");
            if (content == null) {
                return new Parsed("", "", new ArrayList<>());
            }
            // 脚注里的 <text:p> 会把外层段落截断，先整块去掉
            content = content.replaceAll("(?is)<text:note\\b[^>]*>[\\s\\S]*?</text:note>", "");
            String title = "";
            String meta = entries.get("meta.xml");
            if (meta != null) {
                Matcher titleMatcher = RE_ODT_TITLE.matcher(meta);
                if (titleMatcher.find()) {
                    title = decodeEntities(RE_TAG.matcher(titleMatcher.group(1)).replaceAll("")).trim();
                }
            }
            StringBuilder buf = new StringBuilder(content.length() / 2);
            List<Heading> headings = new ArrayList<>();
            Matcher paraMatcher = RE_ODT_PARA.matcher(content);
            while (paraMatcher.find()) {
                boolean isHeading = "h".equalsIgnoreCase(paraMatcher.group(1));
                String attrs = paraMatcher.group(2);
                String line = odtText(paraMatcher.group(3));
                if (isHeading) {
                    if (line.isEmpty()) {
                        continue;
                    }
                    int level = Math.min(MAX_LEVEL, Math.max(1, outlineLevel(attrs)));
                    if (line.length() <= MAX_HEADING_LEN) {
                        headings.add(new Heading(line, buf.length(), level));
                    }
                    buf.append(line).append('\n');
                } else {
                    buf.append(line).append('\n');
                }
            }
            return finish(buf.toString(), title, headings);
        } catch (IOException e) {
            throw new IllegalStateException("ODT 解析失败", e);
        }
    }

    private static String odtText(String inner) {
        if (inner == null || inner.isEmpty()) {
            return "";
        }
        String s = inner
                .replaceAll("(?i)<text:line-break\\b[^>]*/?>", "\n")
                .replaceAll("(?i)<text:tab\\b[^>]*/?>", "\t")
                .replaceAll("(?i)<text:s\\b[^>]*/?>", " ")
                .replaceAll("(?i)<text:soft-page-break\\b[^>]*/?>", "")
                .replaceAll("(?is)<draw:frame\\b[^>]*>[\\s\\S]*?</draw:frame>", "");
        s = decodeEntities(RE_TAG.matcher(s).replaceAll(""));
        return s.replaceAll("[ \\t\\u00a0]+", " ")
                .replaceAll(" ?\\n ?", "\n")
                .trim();
    }

    private static int outlineLevel(String attrs) {
        Matcher matcher = RE_ODT_OUTLINE.matcher(attrs == null ? "" : attrs);
        if (!matcher.find()) {
            return 1;
        }
        try {
            return Integer.parseInt(matcher.group(1));
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    /** Markdown：逐行去标记，标题进 headings，其余当段落 */
    private static Parsed parseMarkdown(File file) {
        try {
            String src = TextDecoder.decode(FileIo.readAllBytes(file));
            StringBuilder buf = new StringBuilder(src.length());
            List<Heading> headings = new ArrayList<>();
            String title = "";
            boolean inFence = false;
            String[] lines = src.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
            for (String line : lines) {
                if (RE_MD_FENCE.matcher(line).matches()) {
                    inFence = !inFence;
                    continue;
                }
                if (inFence) {
                    buf.append(line).append('\n');
                    continue;
                }
                if (RE_MD_HR.matcher(line).matches()) {
                    continue;
                }
                Matcher headingMatcher = RE_MD_HEADING.matcher(line);
                if (headingMatcher.matches()) {
                    String heading = mdInline(headingMatcher.group(2));
                    if (heading.isEmpty()) {
                        continue;
                    }
                    int level = Math.min(MAX_LEVEL, headingMatcher.group(1).length());
                    if (title.isEmpty() && headingMatcher.group(1).length() == 1) {
                        title = heading;
                    }
                    if (heading.length() <= MAX_HEADING_LEN) {
                        headings.add(new Heading(heading, buf.length(), level));
                    }
                    buf.append(heading).append('\n');
                    continue;
                }
                if (RE_MD_REF.matcher(line).matches() || RE_MD_TABLE_SEP.matcher(line).matches()) {
                    continue;
                }
                String s = RE_MD_QUOTE.matcher(line).replaceFirst("");
                s = RE_MD_LIST.matcher(s).replaceFirst("");
                s = mdInline(s);
                if (s.isEmpty()) {
                    buf.append('\n');
                    continue;
                }
                buf.append(s).append('\n');
            }
            return finish(buf.toString(), title, headings);
        } catch (IOException e) {
            throw new IllegalStateException("Markdown 解析失败", e);
        }
    }

    /** 行内标记：图片留 alt、链接留文字、去强调与反引号、还原转义 */
    private static String mdInline(String line) {
        if (line == null || line.isEmpty()) {
            return "";
        }
        String s = RE_MD_IMAGE.matcher(line).replaceAll("$1");
        s = RE_MD_LINK.matcher(s).replaceAll("$1");
        Matcher matcher = RE_MD_INLINE.matcher(s);
        StringBuilder out = new StringBuilder(s.length());
        int last = 0;
        while (matcher.find()) {
            out.append(s, last, matcher.start());
            if (matcher.group(2) != null) {
                out.append(matcher.group(2));
            } else if (matcher.group(3) != null) {
                out.append(matcher.group(3));
            } else if (matcher.group(4) != null) {
                out.append(matcher.group(4));
            } else if (matcher.group(5) != null) {
                out.append(matcher.group(5));
            }
            last = matcher.end();
        }
        out.append(s, last, s.length());
        return out.toString().trim();
    }

    /** 按 XML 声明里的 encoding 解码（windows-1251 这类），声明缺失或本机不认识时走通用探测 */
    private static String decodeXml(byte[] bytes) {
        String head = new String(bytes, 0, Math.min(bytes.length, 200), StandardCharsets.ISO_8859_1);
        Matcher matcher = RE_XML_ENCODING.matcher(head);
        if (matcher.find()) {
            String name = matcher.group(1).trim();
            if (!"utf-8".equalsIgnoreCase(name) && !"utf8".equalsIgnoreCase(name)) {
                try {
                    return new String(bytes, Charset.forName(name));
                } catch (RuntimeException ignored) {
                    // 不认识的编码名，退回通用探测
                }
            }
        }
        return TextDecoder.decode(bytes);
    }

    /** HTML 的 <meta charset> 同理，优先按声明的编码解 */
    private static String decodeHtml(byte[] bytes) {
        String head = new String(bytes, 0, Math.min(bytes.length, 1024), StandardCharsets.ISO_8859_1);
        Matcher matcher = RE_HTML_META_CHARSET.matcher(head);
        if (matcher.find()) {
            String name = matcher.group(1).trim();
            if (!"utf-8".equalsIgnoreCase(name) && !"utf8".equalsIgnoreCase(name)) {
                try {
                    return new String(bytes, Charset.forName(name));
                } catch (RuntimeException ignored) {
                    // 不认识的编码名，退回通用探测
                }
            }
        }
        return TextDecoder.decode(bytes);
    }

    private static Map<String, String> readEntries(ZipFile zip) throws IOException {
        Map<String, String> out = new HashMap<>();
        Enumeration<? extends ZipEntry> list = zip.entries();
        while (list.hasMoreElements()) {
            ZipEntry entry = list.nextElement();
            if (entry.isDirectory() || entry.getSize() > Integer.MAX_VALUE) {
                continue;
            }
            try (InputStream in = zip.getInputStream(entry)) {
                out.put(entry.getName(), readUtf8(in));
            }
        }
        return out;
    }

    private static String readUtf8(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int len;
        while ((len = in.read(buf)) > 0) {
            out.write(buf, 0, len);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String attr(Pattern pattern, String tag) {
        Matcher matcher = pattern.matcher(tag);
        return matcher.find() ? matcher.group(1) : "";
    }

    private static String decodeUri(String href) {
        try {
            return java.net.URLDecoder.decode(href, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return href;
        }
    }

    /** 规范化 epub 内部相对路径：去掉 ./、消解 ../ */
    private static String normalizeHref(String href) {
        String[] parts = href.split("/");
        List<String> out = new ArrayList<>();
        for (String part : parts) {
            if (part.isEmpty() || ".".equals(part)) {
                continue;
            }
            if ("..".equals(part)) {
                if (!out.isEmpty()) {
                    out.remove(out.size() - 1);
                }
            } else {
                out.add(part);
            }
        }
        // String.join 是 API 26 才有的，minSdk 24 上会缺方法，这里手写拼接
        StringBuilder joined = new StringBuilder(href.length());
        for (int i = 0; i < out.size(); i++) {
            if (i > 0) {
                joined.append('/');
            }
            joined.append(out.get(i));
        }
        return joined.toString();
    }

    private static String decodeEntities(String text) {
        String out = text
                .replace("&nbsp;", " ")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&apos;", "'")
                .replace("&amp;", "&");
        out = replaceNumeric(RE_ENTITY_HEX, out, 16);
        return replaceNumeric(RE_ENTITY_NUM, out, 10);
    }

    /**
     * 把 &#123; / &#x4e2d; 这类数字实体换成对应字符。
     * 不用 Matcher.appendReplacement/appendTail(StringBuilder) —— 那两个重载是 Android 14 (API 34) 才加的，
     * 在 Android 11 等旧系统上会 NoSuchMethodError（v1.8.6 导入含 &#160; 的 epub 闪退的根因），这里手写拼接。
     */
    private static String replaceNumeric(Pattern pattern, String text, int radix) {
        Matcher matcher = pattern.matcher(text);
        StringBuilder buf = new StringBuilder(text.length());
        int last = 0;
        while (matcher.find()) {
            buf.append(text, last, matcher.start());
            int code = Integer.parseInt(matcher.group(1), radix);
            buf.append((char) code);
            last = matcher.end();
        }
        buf.append(text, last, text.length());
        return buf.toString();
    }

    /** HTML 转纯文本：丢掉 head / 注释 / 脚本 / 样式，块级标签换行 */
    private static String htmlToText(String html) {
        if (html == null || html.isEmpty()) {
            return "";
        }
        String out = html
                .replaceAll("(?is)<head[\\s\\S]*?</head>", "")
                .replaceAll("(?s)<!--[\\s\\S]*?-->", "")
                .replaceAll("(?is)<script[\\s\\S]*?</script>", "")
                .replaceAll("(?is)<style[\\s\\S]*?</style>", "")
                .replaceAll("(?i)<br\\s*/?>", "\n")
                .replaceAll("(?i)</(p|div|h[1-6]|li|tr|blockquote)>", "\n");
        out = RE_TAG.matcher(out).replaceAll("");
        return decodeEntities(out)
                .replaceAll("\\r\\n?", "\n")
                .replaceAll("[ \\t\\u00a0]+\\n", "\n")
                .replaceAll("\\n{3,}", "\n\n")
                .trim();
    }

    private static String plainText(String html) {
        String out = decodeEntities(RE_TAG.matcher(html).replaceAll(""));
        return out.replaceAll("\\s+", " ").trim();
    }
}
