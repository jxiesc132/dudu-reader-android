"""端到端验证：Java 侧音素 + 真实 ZipVoice 模型，确认修复后的语速正常。

用法：
    python tools/tts_e2e.py <音素文件> <参考文本> <参考音素> <输出 wav>

音素文件由 tools/TtsTokens.java 生成，格式为每句两行：#TEXT 原文 / 空格分隔的音素。
"""
import sys
import wave

import numpy as np
import sherpa_onnx

BASE = r"C:\Users\15388\AppData\Local\Temp\zv"
MODEL = BASE + r"\sherpa-onnx-zipvoice-distill-int8-zh-en-emilia"
VOCOS = BASE + r"\vocos_24khz.onnx"
REF_WAV = MODEL + r"\test_wavs\leijun-1.wav"
NUM_STEPS = 4
NUM_THREADS = 4


def read_items(path):
    """读取音素文件，返回 [(原文, 音素列表), ...]"""
    items = []
    text = None
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.rstrip("\n")
            if line.startswith("#TEXT "):
                text = line[6:]
                continue
            if line.startswith("#") or not line.strip():
                continue
            items.append((text, line.split()))
    return items


def build_tts():
    """构造 ZipVoice 引擎。data_dir 与 lexicon 留空，读音全部由音素给出。"""
    z = sherpa_onnx.OfflineTtsZipvoiceModelConfig()
    z.tokens = MODEL + r"\tokens.txt"
    z.encoder = MODEL + r"\encoder.int8.onnx"
    z.decoder = MODEL + r"\decoder.int8.onnx"
    z.vocoder = VOCOS
    z.data_dir = ""
    z.lexicon = ""
    z.feat_scale = 0.1
    z.t_shift = 0.5
    z.target_rms = 0.1
    m = sherpa_onnx.OfflineTtsModelConfig()
    m.zipvoice = z
    m.num_threads = NUM_THREADS
    m.debug = False
    m.provider = "cpu"
    c = sherpa_onnx.OfflineTtsConfig()
    c.model = m
    c.rule_fsts = ""
    c.max_num_sentences = 1
    c.silence_scale = 0.2
    return sherpa_onnx.OfflineTts(c)


def read_wav(path):
    """读 16bit wav，多声道取首声道"""
    with wave.open(path, "rb") as f:
        rate = f.getframerate()
        ch = f.getnchannels()
        raw = f.readframes(f.getnframes())
    d = np.frombuffer(raw, dtype=np.int16).astype(np.float32) / 32768.0
    if ch > 1:
        d = d.reshape(-1, ch)[:, 0]
    return d, rate


def half_width(tokens):
    """全角标点转半角，与 LocalTts.toHalfWidthPunct 保持一致"""
    table = {"，": ",", "、": ",", "：": ",", "。": ".", "！": "!", "？": "?", "；": ";"}
    return [table.get(t, t) for t in tokens]


def main():
    if len(sys.argv) < 5:
        print(__doc__)
        return
    item_file, ref_text, ref_tokens_arg, out_wav = sys.argv[1:5]
    ref_tokens = ref_tokens_arg.split()

    items = read_items(item_file)
    print(f"待合成 {len(items)} 句，参考音素 {len(ref_tokens)} 个")

    tts = build_tts()
    ref, ref_rate = read_wav(REF_WAV)
    print(f"参考音频 {ref.shape[0] / ref_rate:.2f}s @ {ref_rate}Hz")

    pieces = []
    for i, (text, tokens) in enumerate(items):
        g = sherpa_onnx.GenerationConfig()
        g.silence_scale = 0.2
        g.speed = 1.0
        g.sid = 0
        g.reference_audio = ref
        g.reference_sample_rate = ref_rate
        g.reference_text = ref_text
        g.num_steps = NUM_STEPS
        g.extra = {"min_words_in_sentence": "5"}
        g.tokens = [ref_tokens, half_width(tokens)]
        audio = tts.generate(ref_text, g)
        s = np.array(audio.samples, dtype=np.float32)
        dur = s.shape[0] / tts.sample_rate
        chars = sum(1 for c in (text or "") if "\u4e00" <= c <= "\u9fff")
        print(f"句 {i}: {chars} 字 {len(tokens):2d} 音素 -> {dur:5.2f}s "
              f"({dur / max(1, chars):.3f}s/字) {text}")
        pieces.append(s)

    allpcm = np.concatenate(pieces) if pieces else np.zeros(0, dtype=np.float32)
    total_chars = sum(1 for t, _ in items for c in (t or "") if "\u4e00" <= c <= "\u9fff")
    print(f"总时长 {allpcm.shape[0] / tts.sample_rate:.2f}s，{total_chars} 字，"
          f"平均 {allpcm.shape[0] / tts.sample_rate / max(1, total_chars):.3f}s/字")
    pcm = np.clip(allpcm, -1.0, 1.0)
    with wave.open(out_wav, "wb") as f:
        f.setnchannels(1)
        f.setsampwidth(2)
        f.setframerate(tts.sample_rate)
        f.writeframes((pcm * 32767).astype(np.int16).tobytes())
    print("已写", out_wav)


main()
