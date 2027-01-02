package net.suzumiya.crosstie.modelpack;

import java.io.File;

/**
 * モデルパック読み込みスレッドごとに、直近で読み込んだ JSON ファイルパスと生テキストを保持するコンテキスト。
 *
 * <p>
 * {@code NGTJson#readFromJson(File)} の直後に {@code NGTJson#getObjectFromJson(String, Class)} 等で
 * 構文エラーや読み込みエラーが発生した際、元のファイルパスと該当行スニペットを正確に復元するために使用する。
 * </p>
 */
public final class ModelPackLoadContext {

    public static final class Entry {
        public final String filePath;
        public final String fileName;
        public final String rawJson;
        public final long timestampMs;

        public Entry(String filePath, String fileName, String rawJson) {
            this.filePath = filePath != null ? filePath : "";
            this.fileName = fileName != null ? fileName : "";
            this.rawJson = rawJson != null ? rawJson : "";
            this.timestampMs = System.currentTimeMillis();
        }
    }

    private static final ThreadLocal<Entry> LAST_JSON = new ThreadLocal<Entry>();

    private ModelPackLoadContext() {
    }

    public static void recordFileStart(File file) {
        if (file == null) {
            return;
        }
        LAST_JSON.set(new Entry(file.getAbsolutePath(), file.getName(), ""));
    }

    public static void recordJsonContent(File file, String rawJson) {
        if (file == null) {
            return;
        }
        LAST_JSON.set(new Entry(file.getAbsolutePath(), file.getName(), rawJson != null ? rawJson : ""));
    }

    public static Entry peekRecent() {
        Entry entry = LAST_JSON.get();
        if (entry == null) {
            return null;
        }
        // 古い残骸を誤参照しないよう 30 秒以内のもののみ有効とみなす
        if (System.currentTimeMillis() - entry.timestampMs > 30000L) {
            LAST_JSON.remove();
            return null;
        }
        return entry;
    }

    public static void clear() {
        LAST_JSON.remove();
    }
}
