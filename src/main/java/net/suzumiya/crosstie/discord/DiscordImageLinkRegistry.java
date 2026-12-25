package net.suzumiya.crosstie.discord;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Discord 添付画像の長い CDN URL を短いトークン ID へマッピングするサーバー側レジストリ。
 * <p>
 * Minecraft 1.7.10 のチャットコマンド 100 文字制限による URL 切り詰めを防ぐために使用する。
 */
public final class DiscordImageLinkRegistry {

    private static final int MAX_ENTRIES = 256;
    private static final AtomicLong NEXT_ID = new AtomicLong(1);

    private static final Map<String, ImageLinkEntry> ENTRIES = Collections.synchronizedMap(
            new LinkedHashMap<String, ImageLinkEntry>(MAX_ENTRIES + 1, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, ImageLinkEntry> eldest) {
                    return size() > MAX_ENTRIES;
                }
            });

    private DiscordImageLinkRegistry() {
    }

    public static String register(String url, String filename) {
        String id = "img" + Long.toString(NEXT_ID.getAndIncrement(), 36);
        String safeName = (filename != null && !filename.isEmpty()) ? filename : "image.png";
        ENTRIES.put(id, new ImageLinkEntry(url, safeName));
        return id;
    }

    public static ImageLinkEntry resolve(String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        String key = id.startsWith("#") ? id.substring(1) : id;
        return ENTRIES.get(key);
    }

    public static void clear() {
        ENTRIES.clear();
    }

    public static final class ImageLinkEntry {
        public final String url;
        public final String filename;

        public ImageLinkEntry(String url, String filename) {
            this.url = url;
            this.filename = filename;
        }
    }
}
