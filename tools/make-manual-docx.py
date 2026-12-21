"""把使用说明 HTML 导出为 docx：字体、字号、颜色、行距、边距、列表、表格全部取自 HTML 的 CSS。

用法：
    python tools/make-manual-docx.py

输入：output/brief-compose/嘟嘟阅读使用说明.html
输出：嘟嘟阅读使用说明.docx（仓库根目录）
"""
import re
from pathlib import Path
from xml.sax.saxutils import escape

import lxml.html
from docx import Document
from docx.oxml import parse_xml
from docx.oxml.ns import qn
from docx.shared import Twips

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "output" / "brief-compose" / "嘟嘟阅读使用说明.html"
DST = ROOT / "嘟嘟阅读使用说明.docx"

SIMSUN = "SimSun"
SIMHEI = "SimHei"
CONSOLAS = "Consolas"

TEXT = "3A3228"
ACCENT = "A0522D"
MUTED = "8B7E6B"
TIP_TEXT = "6B5B45"
BORDER = "E3D8C2"
FILL_HEAD = "F6F0E2"
FILL_KEY = "FBF7EE"

AUTO = "auto"
EXACT = "exact"
SINGLE = 240
BODY_LINE = 420       # 12pt × 1.75 = 21pt
CELL_LINE = 384       # 12pt × 1.6 = 19.2pt
TIP_LINE = 374        # 11pt × 1.7 = 18.7pt
SMALL_LINE = 368      # 10.5pt × 1.75 = 18.375pt

# HTML 里各块元素的上下外边距（twips，1pt = 20 twips）
MARGIN_H1 = (0, 120)
MARGIN_H2 = (360, 160)
MARGIN_H3 = (240, 120)
MARGIN_SUB = (0, 320)
MARGIN_Q = (200, 60)
MARGIN_TIP = (80, 240)
MARGIN_FOOT = (400, 0)
MARGIN_P = (0, 160)
MARGIN_LIST = (0, 160)
MARGIN_TABLE = (120, 200)
LIST_ITEM_GAP = 100   # li 5pt
LIST_BLOCK_GAP = 160  # ul 8pt

NUM_ORDERED = 101
NUM_BULLET = 102
NUM_BULLET_INDENT = 103
NUM_BULLET_NESTED = 104

CONTENT_WIDTH = 8306
FIRST_COL_RATIO = 0.22
W_NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"


def parse_fragment(xml):
    """把没有 xmlns 声明的 w: 片段包一层根节点后解析，返回子元素列表。"""
    root = parse_xml(f'<w:root xmlns:w="{W_NS}">{xml}</w:root>')
    return list(root)


def rpr(font, size, color, bold=False, spacing=None, code=False):
    """生成 w:rPr。"""
    if code:
        fonts = (f'<w:rFonts w:hint="eastAsia" w:ascii="{CONSOLAS}" w:hAnsi="{CONSOLAS}" '
                 f'w:eastAsia="{SIMSUN}" w:cs="{CONSOLAS}"/>')
    else:
        fonts = (f'<w:rFonts w:hint="eastAsia" w:ascii="{font}" w:hAnsi="{font}" '
                 f'w:eastAsia="{font}" w:cs="{font}"/>')
    parts = [fonts]
    if bold:
        parts.append("<w:b/><w:bCs/>")
    parts.append(f'<w:color w:val="{color}"/>')
    if spacing:
        parts.append(f'<w:spacing w:val="{spacing}"/>')
    half = int(round(size * 2))
    parts.append(f'<w:sz w:val="{half}"/><w:szCs w:val="{half}"/>')
    return "<w:rPr>" + "".join(parts) + "</w:rPr>"


def run(text, font, size, color, bold=False, spacing=None, code=False):
    """生成一个 w:r；文本里的换行与连续空白按 HTML 规则折叠成一个空格。"""
    text = re.sub(r"\s+", " ", text)
    return (f"<w:r>{rpr(font, size, color, bold, spacing, code)}"
            f'<w:t xml:space="preserve">{escape(text)}</w:t></w:r>')


def rstrip_para(xml):
    """去掉段落末尾文本里的空白（HTML 里块尾空白会被折叠掉）。"""
    return re.sub(r"(\s+)</w:t></w:r></w:p>$", "</w:t></w:r></w:p>", xml)


def inline(node, font, size, color, bold=False, spacing=None, code=False):
    """递归展开行内节点：b -> 黑体加粗，code -> Consolas 11pt 棕色，嵌套列表留给块级处理。"""
    out = []
    if node.text:
        out.append(run(node.text, font, size, color, bold, spacing, code))
    for child in node:
        if not isinstance(child.tag, str):
            continue
        tag = child.tag.lower()
        if tag in ("ul", "ol"):
            continue
        if tag in ("b", "strong"):
            out.append(inline(child, SIMHEI, size, TEXT, True, spacing))
        elif tag == "code":
            out.append(inline(child, CONSOLAS, 11, ACCENT, False, None, True))
        elif tag == "br":
            out.append("<w:br/>")
        else:
            out.append(inline(child, font, size, color, bold, spacing, code))
        if child.tail:
            out.append(run(child.tail, font, size, color, bold, spacing, code))
    return "".join(out)


def para(inner, style=None, before=0, after=0, line=BODY_LINE, rule=EXACT, num_id=None,
         jc=None, border=None, fill=None, keep=False):
    """生成一个 w:p（pPr 子元素按 OOXML 规定顺序排列）。"""
    ppr = []
    if style:
        ppr.append(f'<w:pStyle w:val="{style}"/>')
    if keep:
        ppr.append("<w:keepNext/><w:keepLines/>")
    if num_id:
        ppr.append(f'<w:numPr><w:ilvl w:val="0"/><w:numId w:val="{num_id}"/></w:numPr>')
    if border:
        ppr.append(border)
    if fill:
        ppr.append(f'<w:shd w:val="clear" w:color="auto" w:fill="{fill}"/>')
    ppr.append(f'<w:spacing w:before="{before}" w:after="{after}" w:line="{line}" w:lineRule="{rule}"/>')
    if jc:
        ppr.append(f'<w:jc w:val="{jc}"/>')
    return rstrip_para(f'<w:p><w:pPr>{"".join(ppr)}</w:pPr>{inner}</w:p>')


def table(el):
    """把 HTML 表格转成 w:tbl：首列 22% 宽，表头/首列带底色，单元格 1pt 边框 + 7pt/10pt 内边距。"""
    first = int(round(CONTENT_WIDTH * FIRST_COL_RATIO))
    widths = [first, CONTENT_WIDTH - first]
    sides = ("top", "left", "bottom", "right", "insideH", "insideV")
    borders = "".join(f'<w:{s} w:val="single" w:sz="8" w:space="0" w:color="{BORDER}"/>' for s in sides)
    out = ["<w:tbl>",
           f'<w:tblPr><w:tblW w:w="{CONTENT_WIDTH}" w:type="dxa"/>'
           '<w:tblInd w:w="200" w:type="dxa"/>'
           f'<w:tblBorders>{borders}</w:tblBorders>'
           '<w:tblLayout w:type="fixed"/>'
           '<w:tblCellMar><w:top w:w="140" w:type="dxa"/><w:left w:w="200" w:type="dxa"/>'
           '<w:bottom w:w="140" w:type="dxa"/><w:right w:w="200" w:type="dxa"/></w:tblCellMar></w:tblPr>',
           "<w:tblGrid>" + "".join(f'<w:gridCol w:w="{w}"/>' for w in widths) + "</w:tblGrid>"]
    for tr in el.xpath("./tr"):
        out.append("<w:tr><w:trPr><w:cantSplit/></w:trPr>")
        for idx, td in enumerate(tr.xpath("./td")):
            cls = (td.get("class") or "").strip()
            if cls == "th":
                font, color, fill = SIMHEI, TEXT, FILL_HEAD
            elif cls == "k":
                font, color, fill = SIMHEI, ACCENT, FILL_KEY
            else:
                font, color, fill = SIMSUN, TEXT, None
            tcpr = f'<w:tcW w:w="{widths[idx]}" w:type="dxa"/>'
            if fill:
                tcpr += f'<w:shd w:val="clear" w:color="auto" w:fill="{fill}"/>'
            tcpr += '<w:vAlign w:val="top"/>'
            out.append(f'<w:tc><w:tcPr>{tcpr}</w:tcPr>'
                       f'{para(inline(td, font, 12, color), line=CELL_LINE)}</w:tc>')
        out.append("</w:tr>")
    out.append("</w:tbl>")
    return "".join(out)


def numbering_xml():
    """4 组列表编号：有序 22pt、项目符号 20pt、缩进 14pt 的项目符号、二级圆点 40pt。"""
    def abstract(aid, fmt, text, left, hang, font=None, size=24):
        rpr_xml = ""
        if font:
            rpr_xml = (f'<w:rPr><w:rFonts w:ascii="{font}" w:hAnsi="{font}" w:eastAsia="{font}" '
                       f'w:hint="default"/><w:sz w:val="{size}"/></w:rPr>')
        return (f'<w:abstractNum w:abstractNumId="{aid}"><w:multiLevelType w:val="singleLevel"/>'
                f'<w:lvl w:ilvl="0"><w:start w:val="1"/><w:numFmt w:val="{fmt}"/>'
                f'<w:lvlText w:val="{text}"/><w:lvlJc w:val="left"/>'
                f'<w:pPr><w:ind w:left="{left}" w:hanging="{hang}"/></w:pPr>{rpr_xml}</w:lvl></w:abstractNum>')

    items = [
        abstract(NUM_ORDERED, "decimal", "%1.", 440, 360),
        abstract(NUM_BULLET, "bullet", "\u2022", 400, 240, SIMSUN),
        abstract(NUM_BULLET_INDENT, "bullet", "\u2022", 680, 240, SIMSUN),
        abstract(NUM_BULLET_NESTED, "bullet", "\u25e6", 800, 240, SIMSUN),
    ]
    nums = [f'<w:num w:numId="{n}"><w:abstractNumId w:val="{n}"/></w:num>'
            for n in (NUM_ORDERED, NUM_BULLET, NUM_BULLET_INDENT, NUM_BULLET_NESTED)]
    return items, nums


def setup_styles(doc):
    """重写 docDefaults、Normal、Heading 1~3 的样式定义。"""
    ns = 'xmlns:w="' + W_NS + '"'
    styles = doc.styles.element
    defaults = styles.find(qn("w:docDefaults"))
    new_defaults = parse_xml(
        f'<w:docDefaults {ns}><w:rPrDefault><w:rPr>'
        f'<w:rFonts w:ascii="{SIMSUN}" w:hAnsi="{SIMSUN}" w:eastAsia="{SIMSUN}" w:cs="{SIMSUN}"/>'
        f'<w:color w:val="{TEXT}"/><w:sz w:val="24"/><w:szCs w:val="24"/>'
        f'<w:lang w:val="en-US" w:eastAsia="zh-CN" w:bidi="ar-SA"/></w:rPr></w:rPrDefault>'
        f'<w:pPrDefault><w:pPr><w:spacing w:before="0" w:after="0" w:line="{BODY_LINE}" '
        f'w:lineRule="{EXACT}"/></w:pPr></w:pPrDefault></w:docDefaults>')
    styles.replace(defaults, new_defaults)

    def replace(style_id, xml):
        old = styles.xpath(f'./w:style[@w:styleId="{style_id}"]')
        if not old:
            styles.append(parse_xml(xml))
            return
        styles.replace(old[0], parse_xml(xml))

    replace("Normal", f'''<w:style {ns} w:type="paragraph" w:default="1" w:styleId="Normal">
<w:name w:val="Normal"/><w:qFormat/>
<w:pPr><w:spacing w:before="0" w:after="0" w:line="{BODY_LINE}" w:lineRule="{EXACT}"/></w:pPr>
<w:rPr><w:rFonts w:ascii="{SIMSUN}" w:hAnsi="{SIMSUN}" w:eastAsia="{SIMSUN}" w:cs="{SIMSUN}"/>
<w:color w:val="{TEXT}"/><w:sz w:val="24"/><w:szCs w:val="24"/></w:rPr></w:style>''')

    replace("Heading1", f'''<w:style {ns} w:type="paragraph" w:styleId="Heading1">
<w:name w:val="heading 1"/><w:basedOn w:val="Normal"/><w:next w:val="Normal"/><w:uiPriority w:val="9"/><w:qFormat/>
<w:pPr><w:keepNext/><w:keepLines/><w:spacing w:before="0" w:after="120" w:line="{SINGLE}" w:lineRule="{AUTO}"/>
<w:outlineLvl w:val="0"/></w:pPr>
<w:rPr><w:rFonts w:ascii="{SIMHEI}" w:hAnsi="{SIMHEI}" w:eastAsia="{SIMHEI}" w:cs="{SIMHEI}"/>
<w:b/><w:bCs/><w:color w:val="{TEXT}"/><w:spacing w:val="20"/><w:sz w:val="44"/><w:szCs w:val="44"/></w:rPr></w:style>''')

    replace("Heading2", f'''<w:style {ns} w:type="paragraph" w:styleId="Heading2">
<w:name w:val="heading 2"/><w:basedOn w:val="Normal"/><w:next w:val="Normal"/><w:uiPriority w:val="9"/><w:qFormat/>
<w:pPr><w:keepNext/><w:keepLines/><w:pBdr><w:bottom w:val="single" w:sz="8" w:space="4" w:color="{BORDER}"/></w:pBdr>
<w:spacing w:before="360" w:after="160" w:line="{SINGLE}" w:lineRule="{AUTO}"/><w:outlineLvl w:val="1"/></w:pPr>
<w:rPr><w:rFonts w:ascii="{SIMHEI}" w:hAnsi="{SIMHEI}" w:eastAsia="{SIMHEI}" w:cs="{SIMHEI}"/>
<w:b/><w:bCs/><w:color w:val="{ACCENT}"/><w:sz w:val="30"/><w:szCs w:val="30"/></w:rPr></w:style>''')

    replace("Heading3", f'''<w:style {ns} w:type="paragraph" w:styleId="Heading3">
<w:name w:val="heading 3"/><w:basedOn w:val="Normal"/><w:next w:val="Normal"/><w:uiPriority w:val="9"/><w:qFormat/>
<w:pPr><w:keepNext/><w:keepLines/><w:spacing w:before="240" w:after="120" w:line="{SINGLE}" w:lineRule="{AUTO}"/>
<w:outlineLvl w:val="2"/></w:pPr>
<w:rPr><w:rFonts w:ascii="{SIMHEI}" w:hAnsi="{SIMHEI}" w:eastAsia="{SIMHEI}" w:cs="{SIMHEI}"/>
<w:b/><w:bCs/><w:color w:val="{TEXT}"/><w:sz w:val="25"/><w:szCs w:val="25"/></w:rPr></w:style>''')


def setup_numbering(doc):
    """把自定义编号定义插入 numbering.xml：abstractNum 在 num 之前。"""
    el = doc.part.numbering_part.element
    items, nums = numbering_xml()
    ns = 'xmlns:w="' + W_NS + '"'
    first_num = el.find(qn("w:num"))
    for xml in items:
        first_num.addprevious(parse_xml(xml.replace("<w:abstractNum ", f"<w:abstractNum {ns} ", 1)))
    for xml in nums:
        el.append(parse_xml(xml.replace("<w:num ", f"<w:num {ns} ", 1)))


def setup_page(doc):
    """A4，左右 1.25 英寸、上下 1 英寸（与之前 docx 的页面设置一致）。"""
    sec = doc.sections[0]
    sec.page_width = Twips(11906)
    sec.page_height = Twips(16838)
    sec.left_margin = Twips(1800)
    sec.right_margin = Twips(1800)
    sec.top_margin = Twips(1440)
    sec.bottom_margin = Twips(1440)
    sec.header_distance = Twips(720)
    sec.footer_distance = Twips(720)


def list_num_id(el):
    """判断列表用哪组编号：有序、普通项目符号、14pt 缩进、li 内嵌二级圆点。"""
    if el.tag == "ol":
        return NUM_ORDERED
    if "14pt" in (el.get("style") or ""):
        return NUM_BULLET_INDENT
    return NUM_BULLET


def text_block(el):
    """生成普通段落/标题：返回 (xml, before, after)。"""
    tag = el.tag
    if tag == "h1":
        xml = para(inline(el, SIMHEI, 22, TEXT, True, spacing=20), style="Heading1",
                   line=SINGLE, rule=AUTO, keep=True)
        return xml, MARGIN_H1[0], MARGIN_H1[1]
    if tag == "h2":
        xml = para(inline(el, SIMHEI, 15, ACCENT, True), style="Heading2",
                   line=SINGLE, rule=AUTO, keep=True)
        return xml, MARGIN_H2[0], MARGIN_H2[1]
    if tag == "h3":
        xml = para(inline(el, SIMHEI, 12.5, TEXT, True), style="Heading3",
                   line=SINGLE, rule=AUTO, keep=True)
        return xml, MARGIN_H3[0], MARGIN_H3[1]
    cls = (el.get("class") or "").strip()
    if cls == "sub":
        return para(inline(el, SIMSUN, 10.5, MUTED), line=SMALL_LINE), MARGIN_SUB[0], MARGIN_SUB[1]
    if cls == "foot":
        xml = para(inline(el, SIMSUN, 10.5, MUTED), line=SMALL_LINE, jc="center")
        return xml, MARGIN_FOOT[0], MARGIN_FOOT[1]
    if cls == "q":
        return para(inline(el, SIMHEI, 12, TEXT)), MARGIN_Q[0], MARGIN_Q[1]
    if cls == "tip":
        border = ("<w:pBdr>"
                  f'<w:top w:val="single" w:sz="8" w:space="9" w:color="{BORDER}"/>'
                  f'<w:left w:val="single" w:sz="8" w:space="12" w:color="{BORDER}"/>'
                  f'<w:bottom w:val="single" w:sz="8" w:space="9" w:color="{BORDER}"/>'
                  f'<w:right w:val="single" w:sz="8" w:space="12" w:color="{BORDER}"/>'
                  "</w:pBdr>")
        xml = para(inline(el, SIMSUN, 11, TIP_TEXT), line=TIP_LINE, border=border, fill=FILL_HEAD)
        return xml, MARGIN_TIP[0], MARGIN_TIP[1]
    return para(inline(el, SIMSUN, 12, TEXT)), MARGIN_P[0], MARGIN_P[1]


def list_block(el):
    """生成列表：li 之间 5pt，块后 8pt；li 内嵌 ul 用二级圆点，父项段后 0。返回 (xmls, before, after)。"""
    num_id = list_num_id(el)
    items = [c for c in el if isinstance(c.tag, str) and c.tag == "li"]
    xmls = []
    for idx, li in enumerate(items):
        nested = [c for c in li if isinstance(c.tag, str) and c.tag in ("ul", "ol")]
        last = idx == len(items) - 1
        item_after = 0 if (nested or last) else LIST_ITEM_GAP
        xmls.append(para(inline(li, SIMSUN, 12, TEXT), num_id=num_id, after=item_after,
                         keep=bool(nested)))
        for sub in nested:
            sub_num = NUM_BULLET_NESTED if num_id == NUM_BULLET else list_num_id(sub)
            subs = [c for c in sub if isinstance(c.tag, str) and c.tag == "li"]
            for sidx, sli in enumerate(subs):
                if sidx == len(subs) - 1:
                    s_after = LIST_BLOCK_GAP if not last else 0
                else:
                    s_after = LIST_ITEM_GAP
                xmls.append(para(inline(sli, SIMSUN, 12, TEXT), num_id=sub_num, after=s_after))
    return xmls, MARGIN_LIST[0], MARGIN_LIST[1]


def collect(blocks):
    """把 HTML 块转成 [(kind, [xml...], before, after)]，kind 为 p 或 tbl。"""
    out = []
    for el in blocks:
        if el.tag == "table":
            out.append(("tbl", [table(el)], MARGIN_TABLE[0], MARGIN_TABLE[1]))
        elif el.tag in ("ul", "ol"):
            xmls, before, after = list_block(el)
            out.append(("p", xmls, before, after))
        else:
            xml, before, after = text_block(el)
            out.append(("p", [xml], before, after))
    return out


def set_spacing(xml, before=None, after=None):
    """改写段落 XML 里的 w:spacing 的 before / after。"""
    def repl(m):
        tag = m.group(0)
        if before is not None:
            tag = re.sub(r'w:before="\d+"', f'w:before="{before}"', tag)
        if after is not None:
            tag = re.sub(r'w:after="\d+"', f'w:after="{after}"', tag)
        return tag
    return re.sub(r"<w:spacing [^/]*/>", repl, xml, count=1)


def build():
    tree = lxml.html.parse(str(SRC))
    body = tree.getroot().body
    blocks = [el for el in body if isinstance(el.tag, str)]
    doc = Document()
    setup_styles(doc)
    setup_numbering(doc)
    setup_page(doc)
    doc.core_properties.title = "嘟嘟阅读 · 使用说明"
    doc.core_properties.author = ""
    doc.core_properties.comments = ""
    doc.core_properties.last_modified_by = ""

    items = collect(blocks)
    total = len(items)
    for i, (kind, xmls, before, after) in enumerate(items):
        prev = items[i - 1] if i > 0 else None
        nxt = items[i + 1] if i + 1 < total else None
        if kind != "p":
            continue
        # HTML 相邻块的外边距会折叠：间距 = max(上一块 after, 本块 before)，只落在其中一处
        if prev is None:
            xmls[0] = set_spacing(xmls[0], before=before)
        elif prev[0] == "tbl":
            xmls[0] = set_spacing(xmls[0], before=max(prev[3], before))
        else:
            xmls[0] = set_spacing(xmls[0], before=0)
        if nxt is None:
            xmls[-1] = set_spacing(xmls[-1], after=after)
        else:
            xmls[-1] = set_spacing(xmls[-1], after=max(after, nxt[2]))

    sect = doc.element.body.find(qn("w:sectPr"))
    for kind, xmls, _, _ in items:
        for xml in xmls:
            for node in parse_fragment(xml):
                sect.addprevious(node)
    doc.save(str(DST))
    print(f"写出 {DST}（{DST.stat().st_size} B，段落 {len(doc.paragraphs)}，表格 {len(doc.tables)}）")


if __name__ == "__main__":
    build()
