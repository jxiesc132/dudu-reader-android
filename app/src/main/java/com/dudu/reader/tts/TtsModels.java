package com.dudu.reader.tts;

/**
 * ZipVoice 朗读模型的清单与下载源。
 * 四个文件缺一不可：tokens 是音素表，encoder/decoder 是声学模型，vocos 是声码器。
 * 体积合计 184,216,290 B，全部走 SHA-256 校验，防止下载被截断后仍被当成可用模型。
 *
 * @author AI-Generated
 */
public final class TtsModels {

    /** 模型在私有目录下的子路径 */
    public static final String DIR = "tts/zipvoice-distill-int8";
    /** 模型包内的公共前缀，解压时用来定位文件 */
    public static final String ARCHIVE_PREFIX = "sherpa-onnx-zipvoice-distill-int8-zh-en-emilia/";
    /** 声学模型包，含 tokens / encoder / decoder 三个文件 */
    public static final String ARCHIVE_URL =
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/"
                    + "sherpa-onnx-zipvoice-distill-int8-zh-en-emilia.tar.bz2";
    /** 声学模型包体积 */
    public static final long ARCHIVE_BYTES = 109162785L;
    /** 声码器下载地址 */
    public static final String VOCODER_URL =
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/vocoder-models/vocos_24khz.onnx";
    /** 声码器体积 */
    public static final long VOCODER_BYTES = 54157409L;

    /** 一个模型文件：相对路径、字节数、SHA-256、来源 */
    public static final class Entry {
        public final String mName;
        public final long mBytes;
        public final String mSha256;
        public final String mUrl;
        /** true 表示从声学模型包里解压，false 表示单独下载 */
        public final boolean mIsInArchive;

        Entry(String name, long bytes, String sha256, String url, boolean isInArchive) {
            mName = name;
            mBytes = bytes;
            mSha256 = sha256;
            mUrl = url;
            mIsInArchive = isInArchive;
        }
    }

    public static final Entry TOKENS = new Entry("tokens.txt", 2570,
            "ce98c1afc5f7a20c2484dffdd68a1fff0a4a2cc707328833750c4476c37cdbda",
            ARCHIVE_URL, true);
    public static final Entry ENCODER = new Entry("encoder.int8.onnx", 5570211,
            "f2de9a761a85e5ddd125dee6e05bad1c7ee92c11b83b4d775dab216a6aa41379",
            ARCHIVE_URL, true);
    public static final Entry DECODER = new Entry("decoder.int8.onnx", 124657100,
            "3cc2e08a96610d7ea1b227398e97cdbbe0414499741d3aec0b8113db2a2ab251",
            ARCHIVE_URL, true);
    public static final Entry VOCODER = new Entry("vocos_24khz.onnx", 54157409,
            "bcb3b970e384161c4d634f0bb9e999ff1c471b34c9bc0b1049a5014065ed3cc0",
            VOCODER_URL, false);

    /** 全部必需文件 */
    public static final Entry[] ALL = {TOKENS, ENCODER, DECODER, VOCODER};

    private TtsModels() {
    }

    /** 四个文件的总体积 */
    public static long totalBytes() {
        long sum = 0;
        for (Entry entry : ALL) {
            sum += entry.mBytes;
        }
        return sum;
    }
}
