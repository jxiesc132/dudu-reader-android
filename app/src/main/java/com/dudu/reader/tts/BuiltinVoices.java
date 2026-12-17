package com.dudu.reader.tts;

/**
 * 内置默认音色：女声、男声各一个，参考音频随 APK 放在 assets/voice/ 下，
 * 首次启动时由 {@link VoiceStore#installBuiltins} 拷进音色目录。
 * 参考文本必须与音频逐字对应；音素按模型 tokens.txt 的写法给出（标点用半角）。
 * 内置音色不写进 voices.json，也不允许删除。
 *
 * @author AI-Generated
 */
public final class BuiltinVoices {

    /** 女声 id */
    public static final String ID_FEMALE = "builtin_female";
    /** 男声 id */
    public static final String ID_MALE = "builtin_male";
    /** 没选过音色时的默认音色 */
    public static final String ID_DEFAULT = ID_FEMALE;
    /** 参考音频在 assets 下的目录 */
    private static final String ASSET_DIR = "voice/";

    /** 女声参考文本，与 default_female.wav 音频逐字对应 */
    public static final String TEXT_FEMALE = "各位村民，大家新年好！近期，湖北省武汉市等多个地区";
    /** 女声音素，来自 TEXT_FEMALE，标点用模型词表里的半角写法 */
    public static final String TOKENS_FEMALE = "g0 e4 w0 ei4 c0 un1 m0 in2 , d0 a4 j0 ia1 x0 in1 n0 ian2"
            + " h0 ao3 ! j0 in4 q0 i1 , h0 u2 b0 ei3 sh0 eng3 w0 u3 h0 an4 sh0 i4 d0 eng3 d0 uo1"
            + " g0 e4 d0 i4 q0 u1";

    /** 男声参考文本，与 default_male.wav 音频逐字对应 */
    public static final String TEXT_MALE = "清晨的阳光照进窗户，远处的山峦格外安静。微风从田野吹来，带来淡淡的花香。";
    /** 男声音素，来自 TEXT_MALE，标点用模型词表里的半角写法 */
    public static final String TOKENS_MALE = "q0 ing1 ch0 en2 d0 e5 y0 ang2 g0 uang1 zh0 ao4 j0 in4 ch0 uang1"
            + " h0 u4 , y0 uan3 ch0 u4 d0 e5 sh0 an1 l0 uan2 g0 e2 w0 ai4 an1 j0 ing4 ."
            + " w0 ei1 f0 eng1 c0 ong2 t0 ian2 y0 e3 ch0 ui1 l0 ai2 , d0 ai4 l0 ai2 d0 an4 d0 an4"
            + " d0 e5 h0 ua1 x0 iang1 .";

    private BuiltinVoices() {
    }

    /** 全部内置音色 id，顺序即音色面板里的展示顺序 */
    public static String[] ids() {
        return new String[]{ID_FEMALE, ID_MALE};
    }

    /** 是否内置音色（内置音色不可删除） */
    public static boolean isBuiltin(String id) {
        return ID_FEMALE.equals(id) || ID_MALE.equals(id);
    }

    /** 显示名 */
    public static String nameOf(String id) {
        return ID_MALE.equals(id) ? "男声" : "女声";
    }

    /** 参考文本 */
    public static String textOf(String id) {
        return ID_MALE.equals(id) ? TEXT_MALE : TEXT_FEMALE;
    }

    /** 参考文本的音素，空格分隔 */
    public static String[] tokensOf(String id) {
        return (ID_MALE.equals(id) ? TOKENS_MALE : TOKENS_FEMALE).split(" ");
    }

    /** 参考音频在 assets 下的相对路径 */
    public static String assetOf(String id) {
        return ASSET_DIR + (ID_MALE.equals(id) ? "default_male.wav" : "default_female.wav");
    }
}
