package com.dudu.reader.data;

import java.io.IOException;
import java.io.InputStream;

/**
 * Android 专用：从 assets 读数据，带斜杠的路径直读，其余走 pinyin/ 目录。
 *
 * @author AI-Generated
 */
public class AssetsDataLoader implements DataLoader {

    private static final String PINYIN_DIR = "pinyin/";

    private final android.content.res.AssetManager mAssets;

    public AssetsDataLoader(android.content.res.AssetManager assets) {
        mAssets = assets;
    }

    @Override
    public String read(String name) {
        String path = name.indexOf('/') >= 0 ? name : PINYIN_DIR + name;
        try (InputStream in = mAssets.open(path)) {
            return DataLoader.readAll(in);
        } catch (IOException e) {
            return null;
        }
    }
}
