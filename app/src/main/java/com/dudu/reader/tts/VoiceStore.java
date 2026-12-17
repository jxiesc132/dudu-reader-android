package com.dudu.reader.tts;

import android.content.Context;
import android.content.res.AssetManager;

import com.dudu.reader.util.Json;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 音色库：每个音色存一个 wav 加一份元数据（参考文本、音素、录制时间）。
 * 元数据存 voices.json，wav 存 voice_&lt;id&gt;.wav，都在 App 私有目录。
 * 另有女声、男声两个内置音色（见 {@link BuiltinVoices}），参考音频从 assets 拷来，
 * 不写进 voices.json，也不允许删除。
 *
 * @author AI-Generated
 */
public class VoiceStore {

    /** 一个音色 */
    public static class Voice {
        public String mId;
        public String mName;
        public String mText;
        public String[] mTokens = new String[0];
        public long mCreatedAt;
        public float mSeconds;
        /** 内置音色：没有 voices.json 记录，不可删除 */
        public boolean mIsBuiltin;

        public Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("id", mId);
            map.put("name", mName);
            map.put("text", mText);
            map.put("tokens", join(mTokens));
            map.put("createdAt", mCreatedAt);
            map.put("seconds", mSeconds);
            return map;
        }

        public static Voice fromMap(Map<String, Object> map) {
            Voice voice = new Voice();
            voice.mId = Json.str(map.get("id"));
            voice.mName = Json.str(map.get("name"));
            voice.mText = Json.str(map.get("text"));
            String tokens = Json.str(map.get("tokens"));
            voice.mTokens = tokens.isEmpty() ? new String[0] : tokens.split(" ");
            voice.mCreatedAt = Json.num(map.get("createdAt"));
            voice.mSeconds = (float) Json.dbl(map.get("seconds"));
            return voice;
        }

        private static String join(String[] tokens) {
            if (tokens == null || tokens.length == 0) {
                return "";
            }
            StringBuilder buf = new StringBuilder();
            for (String token : tokens) {
                if (buf.length() > 0) {
                    buf.append(' ');
                }
                buf.append(token);
            }
            return buf.toString();
        }
    }

    private final Path mRoot;

    public VoiceStore(File rootDir) {
        mRoot = rootDir.toPath();
    }

    /** wav 文件路径 */
    public File wavOf(String id) {
        return mRoot.resolve("voice_" + id + ".wav").toFile();
    }

    /** 全部音色：内置的女声、男声在前，用户录的按时间新的在前 */
    public List<Voice> list() {
        List<Voice> out = new ArrayList<>();
        for (String id : BuiltinVoices.ids()) {
            Voice voice = builtinVoice(id);
            if (voice != null) {
                out.add(voice);
            }
        }
        out.addAll(recorded());
        return out;
    }

    /** 取最近一次录的音色；还没录过时给内置默认音色 */
    public Voice latest() {
        List<Voice> recorded = recorded();
        if (!recorded.isEmpty()) {
            return recorded.get(0);
        }
        Voice fallback = builtinVoice(BuiltinVoices.ID_DEFAULT);
        if (fallback != null) {
            return fallback;
        }
        for (String id : BuiltinVoices.ids()) {
            Voice voice = builtinVoice(id);
            if (voice != null) {
                return voice;
            }
        }
        return null;
    }

    /**
     * 保存一个新音色。同名旧音色会被覆盖。
     *
     * @param wavSource 录好的 wav，会被移动到音色目录
     */
    public Voice save(String name, String text, String[] tokens, float seconds, File wavSource)
            throws IOException {
        Files.createDirectories(mRoot);
        String id = "v" + System.currentTimeMillis();
        File target = wavOf(id);
        Files.move(wavSource.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);

        Voice voice = new Voice();
        voice.mId = id;
        voice.mName = name == null || name.isEmpty() ? "我的声音" : name;
        voice.mText = text;
        voice.mTokens = tokens == null ? new String[0] : tokens;
        voice.mCreatedAt = System.currentTimeMillis();
        voice.mSeconds = seconds;

        List<Map<String, Object>> all = new ArrayList<>();
        for (Voice exist : recorded()) {
            all.add(exist.toMap());
        }
        all.add(0, voice.toMap());
        Files.write(mRoot.resolve("voices.json"),
                Json.stringify(all).getBytes(StandardCharsets.UTF_8));
        return voice;
    }

    /** 删除音色与它的 wav；内置音色不允许删除，直接忽略 */
    public void remove(String id) {
        if (id == null || BuiltinVoices.isBuiltin(id)) {
            return;
        }
        List<Map<String, Object>> keep = new ArrayList<>();
        for (Voice voice : recorded()) {
            if (!voice.mId.equals(id)) {
                keep.add(voice.toMap());
            }
        }
        try {
            Files.write(mRoot.resolve("voices.json"),
                    Json.stringify(keep).getBytes(StandardCharsets.UTF_8));
            Files.deleteIfExists(wavOf(id).toPath());
        } catch (IOException ignored) {
            // 删除失败不影响已有音色
        }
    }

    /**
     * 把 assets 里的内置音色拷到音色目录，已经拷过且大小一致就跳过。
     * 内置音色不进 voices.json，靠 {@link #list()} 按 {@link BuiltinVoices} 拼出来。
     */
    public void installBuiltins(AssetManager assets) {
        if (assets == null) {
            return;
        }
        try {
            Files.createDirectories(mRoot);
        } catch (IOException e) {
            return;
        }
        for (String id : BuiltinVoices.ids()) {
            byte[] data = readAsset(assets, BuiltinVoices.assetOf(id));
            if (data == null || data.length == 0) {
                continue;
            }
            File target = wavOf(id);
            if (target.exists() && target.length() == data.length) {
                continue;
            }
            try {
                Files.write(target.toPath(), data);
            } catch (IOException ignored) {
                // 拷贝失败时这个音色不出现在列表里，不影响录音色
            }
        }
    }

    /** 内置音色，wav 还没拷过来时返回 null */
    private Voice builtinVoice(String id) {
        File wav = wavOf(id);
        if (!wav.exists() || wav.length() == 0) {
            return null;
        }
        Voice voice = new Voice();
        voice.mId = id;
        voice.mName = BuiltinVoices.nameOf(id);
        voice.mText = BuiltinVoices.textOf(id);
        voice.mTokens = BuiltinVoices.tokensOf(id);
        voice.mSeconds = secondsOf(wav);
        voice.mIsBuiltin = true;
        return voice;
    }

    /** 用户录的音色，新的在前（voices.json 里的记录） */
    private List<Voice> recorded() {
        List<Voice> out = new ArrayList<>();
        Path path = mRoot.resolve("voices.json");
        try {
            if (!Files.exists(path)) {
                return out;
            }
            for (Object item : Json.asList(Json.parse(
                    new String(Files.readAllBytes(path), StandardCharsets.UTF_8)))) {
                out.add(Voice.fromMap(Json.asMap(item)));
            }
        } catch (IOException ignored) {
            // 元数据损坏按空音色库处理，wav 仍在
        }
        out.sort((a, b) -> Long.compare(b.mCreatedAt, a.mCreatedAt));
        return out;
    }

    /** 按 24kHz 16bit 单声道 wav 估时长，优先取 data 块的真实长度 */
    private static float secondsOf(File wav) {
        long dataBytes = dataBytesOf(wav);
        return dataBytes / 2f / LocalTts.SAMPLE_RATE;
    }

    /** 读 wav 头里的 data 块长度；读不出来时按整个文件扣 44 字节估算 */
    private static long dataBytesOf(File wav) {
        long fallback = Math.max(0, wav.length() - 44);
        try {
            byte[] head = new byte[4096];
            int n;
            try (InputStream in = new FileInputStream(wav)) {
                n = in.read(head);
            }
            if (n < 12) {
                return fallback;
            }
            int pos = 12;
            while (pos + 8 <= n) {
                String id = new String(head, pos, 4, StandardCharsets.US_ASCII);
                long size = (head[pos + 4] & 0xFFL) | ((head[pos + 5] & 0xFFL) << 8)
                        | ((head[pos + 6] & 0xFFL) << 16) | ((head[pos + 7] & 0xFFL) << 24);
                if ("data".equals(id)) {
                    return Math.max(0, Math.min(size, wav.length() - pos - 8));
                }
                pos += 8 + (int) size + (int) (size & 1);
            }
        } catch (IOException ignored) {
            // 头读不出来就退回按文件长度估算
        }
        return fallback;
    }

    private static byte[] readAsset(AssetManager assets, String path) {
        try (InputStream in = assets.open(path)) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int n;
            while ((n = in.read(chunk)) > 0) {
                buf.write(chunk, 0, n);
            }
            return buf.toByteArray();
        } catch (IOException e) {
            return null;
        }
    }

    /** 音色目录 */
    public static File dirOf(Context context) {
        return new File(context.getNoBackupFilesDir(), "tts/voices");
    }

    /** 临时录音文件路径 */
    public static File tempOf(Context context) {
        return new File(context.getCacheDir(), "voice_record.wav");
    }
}
