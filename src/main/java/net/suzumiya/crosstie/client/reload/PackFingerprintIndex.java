package net.suzumiya.crosstie.client.reload;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.Minecraft;
import net.suzumiya.crosstie.CrossTie;

import java.io.File;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * D-3 / D-6 共通基盤: モデルパック（.zip / .jar / 展開フォルダ）の軽量指紋スナップショットと差分検出。
 *
 * <p>ZIP は中身を開かず {@code (path, lastModified, length)} のみ比較するため数 ms で完了する。</p>
 */
@SideOnly(Side.CLIENT)
public final class PackFingerprintIndex {

    private static final int MAX_DIFF_PACKS_BEFORE_FULL = 8;

    public static final class PackEntry {
        public final File file;
        public final String key;
        public final long signature;

        public PackEntry(File file, String key, long signature) {
            this.file = file;
            this.key = key;
            this.signature = signature;
        }
    }

    public static final class DiffResult {
        public final boolean hasBaseline;
        public final List<File> added;
        public final List<File> modified;
        public final List<String> removed;
        public final Map<String, PackEntry> latestSnapshot;

        public DiffResult(boolean hasBaseline, List<File> added, List<File> modified,
                List<String> removed, Map<String, PackEntry> latestSnapshot) {
            this.hasBaseline = hasBaseline;
            this.added = Collections.unmodifiableList(added);
            this.modified = Collections.unmodifiableList(modified);
            this.removed = Collections.unmodifiableList(removed);
            this.latestSnapshot = latestSnapshot;
        }

        public int changedCount() {
            return this.added.size() + this.modified.size();
        }

        public boolean hasAnyChanges() {
            return !this.added.isEmpty() || !this.modified.isEmpty() || !this.removed.isEmpty();
        }

        public List<File> getChangedFiles() {
            List<File> list = new ArrayList<>(this.added.size() + this.modified.size());
            list.addAll(this.added);
            list.addAll(this.modified);
            return list;
        }

        /**
         * ベースライン未記録・削除あり・変更パック数過多の場合は安全のためフルリロードを推奨する。
         */
        public boolean requiresFullReload() {
            if (!this.hasBaseline) {
                return true;
            }
            if (!this.removed.isEmpty()) {
                return true;
            }
            return this.changedCount() > MAX_DIFF_PACKS_BEFORE_FULL;
        }
    }

    private static volatile Map<String, PackEntry> baseline = null;

    private PackFingerprintIndex() {
    }

    public static synchronized void captureBaseline() {
        baseline = scanCurrent();
    }

    public static synchronized void applySnapshot(Map<String, PackEntry> snapshot) {
        if (snapshot != null) {
            baseline = new LinkedHashMap<>(snapshot);
        }
    }

    public static synchronized DiffResult computeDiff() {
        Map<String, PackEntry> current = scanCurrent();
        if (baseline == null) {
            return new DiffResult(false, Collections.emptyList(), Collections.emptyList(),
                    Collections.emptyList(), current);
        }

        List<File> added = new ArrayList<>();
        List<File> modified = new ArrayList<>();
        List<String> removed = new ArrayList<>();

        for (Map.Entry<String, PackEntry> e : current.entrySet()) {
            PackEntry old = baseline.get(e.getKey());
            if (old == null) {
                added.add(e.getValue().file);
            } else if (old.signature != e.getValue().signature) {
                modified.add(e.getValue().file);
            }
        }
        for (String oldKey : baseline.keySet()) {
            if (!current.containsKey(oldKey)) {
                removed.add(oldKey);
            }
        }

        return new DiffResult(true, added, modified, removed, current);
    }

    public static Map<String, PackEntry> scanCurrent() {
        List<File> files = discoverPackFiles();
        Map<String, PackEntry> result = new LinkedHashMap<>();
        for (int i = 0; i < files.size(); i++) {
            File f = files.get(i);
            if (f == null || !f.exists()) {
                continue;
            }
            String key = canonicalKey(f);
            long sig = computeFileSignature(f);
            result.put(key, new PackEntry(f, key, sig));
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    public static List<File> discoverPackFiles() {
        // 1. KaizPatchX FIXFileLoader#getFiles() を最優先
        try {
            Class<?> cls = Class.forName("jp.kaiz.kaizpatch.fixrtm.modelpack.FIXFileLoader");
            Object inst = cls.getField("INSTANCE").get(null);
            Method m = cls.getMethod("getFiles");
            Object res = m.invoke(inst);
            if (res instanceof List) {
                return new ArrayList<>((List<File>) res);
            }
        } catch (Throwable ignored) {
        }

        // 2. フォールバック: mods ディレクトリ直下を走査
        List<File> fallback = new ArrayList<>();
        try {
            Minecraft mc = Minecraft.getMinecraft();
            File baseDir = (mc != null && mc.mcDataDir != null) ? mc.mcDataDir : new File(".");
            File modsDir = new File(baseDir, "mods");
            File[] list = modsDir.listFiles();
            if (list != null) {
                for (File f : list) {
                    if (f.isDirectory()) {
                        fallback.add(f);
                    } else {
                        String low = f.getName().toLowerCase(Locale.ROOT);
                        if (low.endsWith(".zip") || low.endsWith(".jar")) {
                            fallback.add(f);
                        }
                    }
                }
            }
        } catch (Throwable t) {
            CrossTie.LOGGER.warn("[PackFingerprint] Failed to list mods directory", t);
        }
        return fallback;
    }

    private static String canonicalKey(File f) {
        try {
            return f.getCanonicalPath().toLowerCase(Locale.ROOT);
        } catch (Throwable ignored) {
            return f.getAbsolutePath().toLowerCase(Locale.ROOT);
        }
    }

    private static long computeFileSignature(File f) {
        long h = 1469598103934665603L;
        if (f.isFile()) {
            h = mix(h, f.lastModified());
            h = mix(h, f.length());
            return h;
        }
        // 展開フォルダは配下の対象拡張子のメタデータのみ合成ハッシュ化
        return hashDirectory(f, f.getAbsolutePath().length(), h, 0);
    }

    private static long hashDirectory(File dir, int rootLen, long h, int depth) {
        if (depth > 10) {
            return h;
        }
        File[] children = dir.listFiles();
        if (children == null || children.length == 0) {
            return h;
        }
        Arrays.sort(children, Comparator.comparing(File::getName));
        for (int i = 0; i < children.length; i++) {
            File c = children[i];
            if (c.isDirectory()) {
                h = hashDirectory(c, rootLen, h, depth + 1);
            } else if (isTrackedAsset(c.getName())) {
                String rel = c.getAbsolutePath();
                if (rel.length() > rootLen) {
                    rel = rel.substring(rootLen);
                }
                h = mix(h, rel.hashCode());
                h = mix(h, c.lastModified());
                h = mix(h, c.length());
            }
        }
        return h;
    }

    private static boolean isTrackedAsset(String name) {
        if (name == null) {
            return false;
        }
        String low = name.toLowerCase(Locale.ROOT);
        return low.endsWith(".json") || low.endsWith(".mqo") || low.endsWith(".obj")
                || low.endsWith(".png") || low.endsWith(".js")
                || low.endsWith(".ngto") || low.endsWith(".ngtz");
    }

    private static long mix(long hash, long value) {
        return (hash ^ value) * 1099511628211L;
    }
}
