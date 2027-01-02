package net.suzumiya.crosstie.packmanager;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.suzumiya.crosstie.CrossTie;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.Tags;
import net.suzumiya.crosstie.diagnostics.PackDiagnosticsScanner;
import net.suzumiya.crosstie.discord.DiscordPackUpdateWebhook;
import net.suzumiya.crosstie.version.PackVersionComparator;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * D-9: モデルパック走査・非同期 HTTPS 更新チェック・ETag キャッシュ・依存検証・ サーバー定期チェック＆Discord Webhook
 * 発火を担う共通エンジン（専用サーバー安全）。
 */
public final class PackUpdateService {

    public static final PackUpdateService INSTANCE = new PackUpdateService();

    public static final String MANIFEST_FILE_NAME = "CrossTiePackManager.json";
    public static final String DEFAULT_ICON_NAME = "icon.png";
    private static final int MAX_SCAN_DEPTH = 4;
    private static final int CONNECT_TIMEOUT_MS = 4000;
    private static final int READ_TIMEOUT_MS = 5000;
    private static final int MAX_RESPONSE_BYTES = 512 * 1024;
    private static final long MEMORY_CACHE_TTL_MS = 30L * 60L * 1000L;

    private static final Pattern GDRIVE_FILE_PATTERN = Pattern
            .compile("^https://drive\\.google\\.com/file/d/([a-zA-Z0-9_-]+)");
    private static final Pattern GITHUB_BLOB_PATTERN = Pattern
            .compile("^https://github\\.com/([^/]+)/([^/]+)/blob/(.+)$");

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final ExecutorService scanExecutor = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "CrossTie-PackManager-Scan");
            t.setDaemon(true);
            return t;
        }
    });

    private final ExecutorService httpExecutor = Executors.newFixedThreadPool(4, new ThreadFactory() {
        private int seq = 1;

        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "CrossTie-PackManager-HTTP-" + (seq++));
            t.setDaemon(true);
            return t;
        }
    });

    private final AtomicBoolean checking = new AtomicBoolean(false);
    private volatile List<PackManifestEntry> entries = Collections.emptyList();
    private volatile long lastCheckCompletedMs = 0L;
    private volatile boolean initialCheckDone = false;

    // ETag 永続キャッシュ (normalizedUrl -> CacheRecord)
    private final Map<String, HttpCacheRecord> httpCache = new ConcurrentHashMap<String, HttpCacheRecord>();
    private volatile boolean httpCacheLoaded = false;

    // クライアント側ミュート (packId -> mutedVersion)
    private final Map<String, String> mutedUpdates = new ConcurrentHashMap<String, String>();
    private volatile boolean mutedLoaded = false;

    // サーバー側定期チェック用 Tick カウンタ
    private int serverTickCounter = 0;

    private PackUpdateService() {
    }

    public List<PackManifestEntry> getEntries() {
        return this.entries;
    }

    public boolean isChecking() {
        return this.checking.get();
    }

    public boolean isInitialCheckDone() {
        return this.initialCheckDone;
    }

    /**
     * 更新あり（かつミュート対象外）のパック件数を返す。
     */
    public int getUnmutedUpdateCount() {
        ensureMutedLoaded();
        int count = 0;
        List<PackManifestEntry> list = this.entries;
        for (int i = 0; i < list.size(); i++) {
            PackManifestEntry e = list.get(i);
            if (!e.disabled && e.status == PackManifestEntry.UpdateStatus.UPDATE_AVAILABLE && !isUpdateMuted(e)) {
                count++;
            }
        }
        return count;
    }

    public boolean isUpdateMuted(PackManifestEntry entry) {
        if (entry == null || entry.latestVersion == null || entry.latestVersion.isEmpty()) {
            return false;
        }
        ensureMutedLoaded();
        String mutedVer = mutedUpdates.get(entry.packId);
        return mutedVer != null && PackVersionComparator.compare(mutedVer, entry.latestVersion) >= 0;
    }

    public void muteUpdate(PackManifestEntry entry) {
        if (entry == null || entry.latestVersion == null || entry.latestVersion.isEmpty()) {
            return;
        }
        ensureMutedLoaded();
        mutedUpdates.put(entry.packId, entry.latestVersion);
        saveMutedAsync();
    }

    public void unmuteUpdate(PackManifestEntry entry) {
        if (entry == null) {
            return;
        }
        ensureMutedLoaded();
        if (mutedUpdates.remove(entry.packId) != null) {
            saveMutedAsync();
        }
    }

    /**
     * 非同期スキャン＆更新チェックを実行する。
     *
     * @param forceRefresh  TTL キャッシュを無視して強制再取得するか
     * @param notifyDiscord 完了時にサーバー側 Discord Webhook 通知を試みるか
     * @param onFinished    完了後コールバック（null 可）
     */
    public void refreshAsync(final boolean forceRefresh, final boolean notifyDiscord, final Runnable onFinished) {
        if (!CrossTieConfig.enablePackUpdateChecker && !forceRefresh) {
            this.initialCheckDone = true;
            return;
        }
        long now = System.currentTimeMillis();
        if (!forceRefresh && this.initialCheckDone && (now - this.lastCheckCompletedMs) < MEMORY_CACHE_TTL_MS) {
            if (onFinished != null) {
                onFinished.run();
            }
            return;
        }
        if (!this.checking.compareAndSet(false, true)) {
            return;
        }
        this.scanExecutor.submit(new Runnable() {
            @Override
            public void run() {
                try {
                    ensureHttpCacheLoaded();
                    ensureMutedLoaded();
                    Map<String, String> serverLinks = loadServerPackLinks();
                    List<PackManifestEntry> scanned = scanAllModelPacks(serverLinks);
                    evaluateDependencies(scanned);
                    entries = Collections.unmodifiableList(scanned);

                    if (CrossTieConfig.enablePackUpdateChecker) {
                        fetchRemoteUpdates(scanned, forceRefresh);
                        saveHttpCacheQuietly();
                    }

                    lastCheckCompletedMs = System.currentTimeMillis();
                    initialCheckDone = true;

                    if (notifyDiscord) {
                        DiscordPackUpdateWebhook.notifyIfUpdatesFound(scanned);
                    }
                } catch (Throwable t) {
                    CrossTie.LOGGER.warn("[CrossTie-PackManager] Background pack scan failed", t);
                } finally {
                    checking.set(false);
                    if (onFinished != null) {
                        try {
                            onFinished.run();
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
        });
    }

    /**
     * サーバー側定期更新チェック（既定 6 時間ごと、0 で無効）。
     */
    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        int intervalMin = CrossTieConfig.packUpdateServerCheckIntervalMinutes;
        if (intervalMin <= 0 || !CrossTieConfig.enablePackUpdateChecker) {
            return;
        }
        int intervalTicks = Math.max(20 * 60, intervalMin * 60 * 20);
        this.serverTickCounter++;
        if (this.serverTickCounter >= intervalTicks) {
            this.serverTickCounter = 0;
            refreshAsync(true, true, null);
        }
    }

    /**
     * D-1 / D-5 の FileNotFoundException レポート連携用：
     * 不足・バージョン不一致の依存パック一覧を日/英テキストで返す（無ければ空文字）。
     */
    public String buildMissingDependencyHintForCrash(boolean ja) {
        List<PackManifestEntry> list = this.entries;
        if (list == null || list.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (int i = 0; i < list.size(); i++) {
            PackManifestEntry e = list.get(i);
            List<PackManifestEntry.MissingDependency> missing = e.missingDependencies;
            if (missing == null || missing.isEmpty()) {
                continue;
            }
            for (int j = 0; j < missing.size(); j++) {
                PackManifestEntry.MissingDependency m = missing.get(j);
                if (count == 0) {
                    sb.append(ja ? "\n[CrossTiePackManager 検出済みの不足・不一致な依存パック]\n"
                            : "\n[CrossTiePackManager Detected Missing/Outdated Dependencies]\n");
                }
                sb.append(" - ").append(e.displayName).append(" -> ").append(m.packId);
                if (!m.requiredMinVersion.isEmpty()) {
                    sb.append(" (>= ").append(m.requiredMinVersion).append(")");
                }
                if (!m.installedVersion.isEmpty()) {
                    sb.append(ja ? " [導入済: " : " [Installed: ").append(m.installedVersion).append("]");
                } else {
                    sb.append(ja ? " [未導入]" : " [Missing]");
                }
                if (!m.downloadUrl.isEmpty()) {
                    sb.append(" : ").append(m.downloadUrl);
                }
                sb.append("\n");
                count++;
                if (count >= 8) {
                    return sb.toString();
                }
            }
        }
        return sb.toString();
    }

    // ---- パック走査 ----

    private List<PackManifestEntry> scanAllModelPacks(Map<String, String> serverLinks) {
        List<PackManifestEntry> result = new ArrayList<PackManifestEntry>();
        File root = PackDiagnosticsScanner.resolveGameRootDirectory();
        File modsDir = new File(root, "mods");
        if (modsDir.isDirectory()) {
            scanDirRecursive(modsDir, modsDir, 0, false, result, serverLinks);
        }
        // 無効化された展開ディレクトリ型パック（CrossTie/disabled_packs/ 配下）もスキャン
        File disabledDir = new File(new File(root, "CrossTie"), "disabled_packs");
        if (disabledDir.isDirectory()) {
            scanDirRecursive(disabledDir, disabledDir, 0, true, result, serverLinks);
        }

        Collections.sort(result, new Comparator<PackManifestEntry>() {
            @Override
            public int compare(PackManifestEntry a, PackManifestEntry b) {
                return a.displayName.compareToIgnoreCase(b.displayName);
            }
        });
        return result;
    }

    private void scanDirRecursive(File scanRoot, File dir, int depth, boolean forceDisabled,
            List<PackManifestEntry> out, Map<String, String> serverLinks) {
        if (depth > MAX_SCAN_DEPTH || dir == null || !dir.isDirectory()) {
            return;
        }
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (int i = 0; i < children.length; i++) {
            File f = children[i];
            if (f == null) {
                continue;
            }
            String rel = toRelativePath(scanRoot, f);
            if (f.isDirectory()) {
                // ルートに CrossTiePackManager.json または assets/ を持つ展開パックならパックとして登録
                File manifestFile = new File(f, MANIFEST_FILE_NAME);
                File assetsDir = new File(f, "assets");
                if (manifestFile.isFile() || assetsDir.isDirectory()) {
                    PackManifestEntry entry = inspectDirectoryPack(f, rel, forceDisabled, serverLinks);
                    if (entry != null) {
                        out.add(entry);
                    }
                } else {
                    // modelpacks/ や 1.7.10/ 等の整理用サブフォルダは再帰走査
                    scanDirRecursive(scanRoot, f, depth + 1, forceDisabled, out, serverLinks);
                }
            } else if (f.isFile()) {
                String lower = f.getName().toLowerCase(Locale.ROOT);
                boolean isDisabledArchive = lower.endsWith(".zip.disabled") || lower.endsWith(".jar.disabled");
                if (lower.endsWith(".zip") || lower.endsWith(".jar") || isDisabledArchive) {
                    PackManifestEntry entry = inspectArchivePack(f, rel, forceDisabled || isDisabledArchive, serverLinks);
                    if (entry != null) {
                        out.add(entry);
                    }
                }
            }
        }
    }

    private PackManifestEntry inspectArchivePack(File file, String relPath, boolean disabled,
            Map<String, String> serverLinks) {
        ZipFile zip = null;
        try {
            zip = new ZipFile(file);
            ZipEntry manifestEntry = null;
            boolean hasMcmodInfo = false;
            boolean hasClassFile = false;
            boolean hasDefaultIcon = false;
            boolean hasRtmResourceAsset = false;
            int modelCount = 0;

            Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
                ZipEntry ze = en.nextElement();
                if (ze.isDirectory()) {
                    continue;
                }
                String name = ze.getName();
                if (MANIFEST_FILE_NAME.equalsIgnoreCase(name)) {
                    manifestEntry = ze;
                } else if ("mcmod.info".equalsIgnoreCase(name)) {
                    hasMcmodInfo = true;
                } else if (DEFAULT_ICON_NAME.equalsIgnoreCase(name)) {
                    hasDefaultIcon = true;
                } else {
                    String lowerName = name.toLowerCase(Locale.ROOT);
                    if (lowerName.endsWith(".class")) {
                        hasClassFile = true;
                    }
                    String fn = extractFileName(name);
                    if (isRtmModelOrTextureJson(fn)) {
                        modelCount++;
                    } else if (!hasRtmResourceAsset && isRtmResourceAssetPath(name)) {
                        hasRtmResourceAsset = true;
                    }
                }
            }

            // 通常の Forge Mod JAR（mcmod.info あり & RTM モデル無し & マニフェスト無し）は除外
            if (manifestEntry == null && (hasMcmodInfo || hasClassFile) && modelCount == 0) {
                return null;
            }
            // RTM モデル・RTM 音声/スクリプト/アセット・マニフェストのいずれも無い汎用 JAR/ZIP は除外
            if (manifestEntry == null && modelCount == 0 && !hasRtmResourceAsset) {
                return null;
            }

            JsonObject manifestObj = null;
            if (manifestEntry != null) {
                InputStream is = zip.getInputStream(manifestEntry);
                try {
                    JsonElement parsed = new JsonParser().parse(new InputStreamReader(is, StandardCharsets.UTF_8));
                    if (parsed != null && parsed.isJsonObject()) {
                        manifestObj = parsed.getAsJsonObject();
                    }
                } catch (Throwable ignored) {
                } finally {
                    closeQuietly(is);
                }
            }

            String customIconPath = manifestObj != null ? getJsonStr(manifestObj, "icon") : "";
            String iconPath = !customIconPath.isEmpty() ? customIconPath : DEFAULT_ICON_NAME;
            boolean hasIcon = !customIconPath.isEmpty() ? (zip.getEntry(customIconPath) != null) : hasDefaultIcon;

            return buildEntry(file, relPath, false, disabled, file.length(), file.lastModified(), modelCount,
                    manifestObj, iconPath, hasIcon, serverLinks);
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (zip != null) {
                try {
                    zip.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private PackManifestEntry inspectDirectoryPack(File dir, String relPath, boolean disabled,
            Map<String, String> serverLinks) {
        File manifestFile = new File(dir, MANIFEST_FILE_NAME);
        JsonObject manifestObj = null;
        if (manifestFile.isFile()) {
            InputStream is = null;
            try {
                is = new FileInputStream(manifestFile);
                JsonElement parsed = new JsonParser().parse(new InputStreamReader(is, StandardCharsets.UTF_8));
                if (parsed != null && parsed.isJsonObject()) {
                    manifestObj = parsed.getAsJsonObject();
                }
            } catch (Throwable ignored) {
            } finally {
                closeQuietly(is);
            }
        }
        int[] stats = new int[2]; // [0]=modelCount, [1]=hasRtmResourceAsset (1 or 0)
        long size = countDirStats(dir, dir, stats, 0);
        if (manifestObj == null && stats[0] == 0 && stats[1] == 0) {
            return null;
        }
        String customIconPath = manifestObj != null ? getJsonStr(manifestObj, "icon") : "";
        String iconPath = !customIconPath.isEmpty() ? customIconPath : DEFAULT_ICON_NAME;
        boolean hasIcon = new File(dir, iconPath).isFile();

        return buildEntry(dir, relPath, true, disabled, size, dir.lastModified(), stats[0], manifestObj, iconPath,
                hasIcon, serverLinks);
    }

    @SuppressWarnings("null")
    private PackManifestEntry buildEntry(File file, String relPath, boolean isDir, boolean disabled, long size,
            long lastMod, int modelCount, JsonObject manifestObj, String iconPath, boolean hasIcon,
            Map<String, String> serverLinks) {
        boolean hasManifest = manifestObj != null;
        String packId = hasManifest ? getJsonStr(manifestObj, "packId") : "";
        String name = hasManifest ? getJsonStr(manifestObj, "name") : "";
        String author = hasManifest ? getJsonStr(manifestObj, "author") : "";
        String version = hasManifest ? getJsonStr(manifestObj, "version") : "";
        String updateUrl = hasManifest ? sanitizeHttpsUrl(getJsonStr(manifestObj, "updateUrl")) : "";
        String homepageUrl = hasManifest ? sanitizeHttpsUrl(getJsonStr(manifestObj, "homepageUrl")) : "";
        String downloadUrl = hasManifest ? sanitizeHttpsUrl(getJsonStr(manifestObj, "downloadUrl")) : "";
        String description = hasManifest ? getJsonStr(manifestObj, "description") : "";

        // F-B: server_pack_links.json による未対応パック等の配布 URL 補完
        if (downloadUrl.isEmpty() && serverLinks != null) {
            String mapped = serverLinks.get(file.getName().toLowerCase(Locale.ROOT));
            if (mapped == null && !packId.isEmpty()) {
                mapped = serverLinks.get(packId.toLowerCase(Locale.ROOT));
            }
            if (mapped != null) {
                downloadUrl = sanitizeHttpsUrl(mapped);
            }
        }

        List<PackManifestEntry.DependencySpec> deps = new ArrayList<PackManifestEntry.DependencySpec>();
        if (hasManifest && manifestObj.has("dependencies") && manifestObj.get("dependencies").isJsonArray()) {
            JsonArray arr = manifestObj.getAsJsonArray("dependencies");
            for (int i = 0; i < arr.size(); i++) {
                JsonElement el = arr.get(i);
                if (el != null && el.isJsonObject()) {
                    JsonObject d = el.getAsJsonObject();
                    String dId = getJsonStr(d, "packId");
                    if (!dId.isEmpty()) {
                        deps.add(new PackManifestEntry.DependencySpec(dId, getJsonStr(d, "minVersion"),
                                sanitizeHttpsUrl(getJsonStr(d, "downloadUrl"))));
                    }
                }
            }
        }

        return new PackManifestEntry(file, file.getName(), relPath, isDir, disabled, size, lastMod, modelCount,
                hasManifest, packId, name, author, version, updateUrl, homepageUrl, downloadUrl, description, iconPath,
                hasIcon, deps);
    }

    // ---- 依存チェック (F-A) ----

    private void evaluateDependencies(List<PackManifestEntry> list) {
        Map<String, PackManifestEntry> byId = new HashMap<String, PackManifestEntry>();
        Map<String, PackManifestEntry> byBase = new HashMap<String, PackManifestEntry>();
        for (int i = 0; i < list.size(); i++) {
            PackManifestEntry e = list.get(i);
            if (e.disabled) {
                continue;
            }
            byId.put(e.packId.toLowerCase(Locale.ROOT), e);
            byBase.put(e.baseName.toLowerCase(Locale.ROOT), e);
        }
        for (int i = 0; i < list.size(); i++) {
            PackManifestEntry e = list.get(i);
            if (e.dependencies.isEmpty()) {
                continue;
            }
            List<PackManifestEntry.MissingDependency> missing = new ArrayList<PackManifestEntry.MissingDependency>();
            for (int j = 0; j < e.dependencies.size(); j++) {
                PackManifestEntry.DependencySpec dep = e.dependencies.get(j);
                String key = dep.packId.toLowerCase(Locale.ROOT);
                PackManifestEntry found = byId.get(key);
                if (found == null) {
                    found = byBase.get(key);
                }
                if (found == null) {
                    missing.add(
                            new PackManifestEntry.MissingDependency(dep.packId, dep.minVersion, "", dep.downloadUrl));
                } else if (!dep.minVersion.isEmpty() && !found.localVersion.isEmpty()
                        && PackVersionComparator.compare(found.localVersion, dep.minVersion) < 0) {
                    missing.add(new PackManifestEntry.MissingDependency(dep.packId, dep.minVersion, found.localVersion,
                            dep.downloadUrl));
                }
            }
            e.missingDependencies = missing;
        }
    }

    // ---- 非同期 HTTPS チェック & URL 集約 & ETag キャッシュ ----

    private void fetchRemoteUpdates(List<PackManifestEntry> list, boolean forceRefresh) {
        // 同一 updateUrl を 1 回の HTTP リクエストに集約
        Map<String, List<PackManifestEntry>> byUrl = new HashMap<String, List<PackManifestEntry>>();
        for (int i = 0; i < list.size(); i++) {
            PackManifestEntry e = list.get(i);
            if (!e.hasManifest || e.updateUrl.isEmpty()) {
                continue;
            }
            String normUrl = normalizeHostingUrl(e.updateUrl);
            if (normUrl.isEmpty()) {
                e.status = PackManifestEntry.UpdateStatus.ERROR;
                e.errorMessage = "Invalid or non-HTTPS URL";
                continue;
            }
            List<PackManifestEntry> group = byUrl.get(normUrl);
            if (group == null) {
                group = new ArrayList<PackManifestEntry>();
                byUrl.put(normUrl, group);
            }
            group.add(e);
        }

        if (byUrl.isEmpty()) {
            return;
        }

        List<Future<?>> futures = new ArrayList<Future<?>>(byUrl.size());
        for (final Map.Entry<String, List<PackManifestEntry>> kv : byUrl.entrySet()) {
            futures.add(this.httpExecutor.submit(new Runnable() {
                @Override
                public void run() {
                    processUrlGroup(kv.getKey(), kv.getValue(), forceRefresh);
                }
            }));
        }
        for (int i = 0; i < futures.size(); i++) {
            try {
                futures.get(i).get();
            } catch (Throwable ignored) {
            }
        }
    }

    private void processUrlGroup(String urlStr, List<PackManifestEntry> group, boolean forceRefresh) {
        try {
            if (!isSafeRemoteHttpsUrl(urlStr)) {
                markGroupError(group, "Blocked unsafe URL");
                return;
            }
            HttpCacheRecord cached = httpCache.get(urlStr);
            String body = fetchWithEtag(urlStr, cached, forceRefresh);
            if (body == null || body.isEmpty()) {
                markGroupError(group, "Empty response");
                return;
            }
            JsonElement parsed = new JsonParser().parse(body);
            if (parsed == null) {
                markGroupError(group, "Invalid JSON");
                return;
            }
            for (int i = 0; i < group.size(); i++) {
                applyRemoteJsonToEntry(group.get(i), parsed);
            }
        } catch (Throwable t) {
            markGroupError(group, t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    private String fetchWithEtag(String urlStr, HttpCacheRecord cached, boolean forceRefresh) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "CrossTie-PackManager/" + Tags.VERSION);
        conn.setRequestProperty("Accept", "application/json, application/vnd.github+json");
        if (!forceRefresh && cached != null && cached.etag != null && !cached.etag.isEmpty()) {
            conn.setRequestProperty("If-None-Match", cached.etag);
        }

        int code = conn.getResponseCode();
        if (code == 304 && cached != null && cached.body != null) {
            conn.disconnect();
            return cached.body;
        }
        if (code != 200) {
            conn.disconnect();
            throw new IllegalStateException("HTTP " + code);
        }

        String etag = conn.getHeaderField("ETag");
        String body = readLimitedUtf8(conn.getInputStream());
        conn.disconnect();

        if (body != null && !body.isEmpty()) {
            httpCache.put(urlStr, new HttpCacheRecord(etag != null ? etag : "", body, System.currentTimeMillis()));
        }
        return body;
    }

    private void applyRemoteJsonToEntry(PackManifestEntry entry, JsonElement root) {
        JsonObject targetObj = null;

        if (root.isJsonArray()) {
            // GitHub /releases?per_page=N の配列応答
            JsonArray arr = root.getAsJsonArray();
            String bestTag = "";
            for (int i = 0; i < arr.size(); i++) {
                JsonElement el = arr.get(i);
                if (el == null || !el.isJsonObject()) {
                    continue;
                }
                JsonObject o = el.getAsJsonObject();
                if (o.has("draft") && o.get("draft").isJsonPrimitive() && o.get("draft").getAsBoolean()) {
                    continue;
                }
                String tag = getJsonStr(o, "tag_name");
                if (!tag.isEmpty() && (bestTag.isEmpty() || PackVersionComparator.isNewer(tag, bestTag))) {
                    bestTag = tag;
                    targetObj = o;
                }
            }
        } else if (root.isJsonObject()) {
            JsonObject obj = root.getAsJsonObject();
            // パターン C: マルチパックまとめ JSON ("packs": { "<packId>": { ... } })
            if (obj.has("packs") && obj.get("packs").isJsonObject()) {
                JsonObject packsObj = obj.getAsJsonObject("packs");
                JsonElement found = packsObj.get(entry.packId);
                if (found == null) {
                    // 大文字小文字違い探索
                    for (Map.Entry<String, JsonElement> kv : packsObj.entrySet()) {
                        if (kv.getKey().equalsIgnoreCase(entry.packId)) {
                            found = kv.getValue();
                            break;
                        }
                    }
                }
                if (found != null && found.isJsonObject()) {
                    targetObj = found.getAsJsonObject();
                }
            } else {
                targetObj = obj;
            }
        }

        if (targetObj == null) {
            entry.status = PackManifestEntry.UpdateStatus.ERROR;
            entry.errorMessage = "Pack ID not found in manifest";
            return;
        }

        // パターン A (latestVersion) or パターン B (GitHub Releases: tag_name)
        String remoteVer = getJsonStr(targetObj, "latestVersion");
        if (remoteVer.isEmpty()) {
            remoteVer = getJsonStr(targetObj, "tag_name");
        }
        if (remoteVer.isEmpty()) {
            remoteVer = getJsonStr(targetObj, "version");
        }
        if (remoteVer.isEmpty()) {
            entry.status = PackManifestEntry.UpdateStatus.ERROR;
            entry.errorMessage = "Missing latestVersion";
            return;
        }

        String dlUrl = sanitizeHttpsUrl(getJsonStr(targetObj, "downloadUrl"));
        if (dlUrl.isEmpty()) {
            dlUrl = sanitizeHttpsUrl(getJsonStr(targetObj, "html_url"));
        }
        String changelog = getJsonStr(targetObj, "changelog");
        if (changelog.isEmpty()) {
            changelog = getJsonStr(targetObj, "body");
        }
        String releasedAt = getJsonStr(targetObj, "releasedAt");
        if (releasedAt.isEmpty()) {
            releasedAt = getJsonStr(targetObj, "published_at");
        }
        if (releasedAt.length() >= 10) {
            releasedAt = releasedAt.substring(0, 10);
        }

        entry.latestVersion = remoteVer;
        entry.remoteDownloadUrl = dlUrl;
        entry.changelog = changelog;
        entry.releasedAt = releasedAt;
        entry.errorMessage = "";
        entry.status = PackVersionComparator.isNewer(remoteVer, entry.localVersion)
                ? PackManifestEntry.UpdateStatus.UPDATE_AVAILABLE
                : PackManifestEntry.UpdateStatus.UP_TO_DATE;
    }

    private static void markGroupError(List<PackManifestEntry> group, String msg) {
        for (int i = 0; i < group.size(); i++) {
            PackManifestEntry e = group.get(i);
            e.status = PackManifestEntry.UpdateStatus.ERROR;
            e.errorMessage = msg;
        }
    }

    // ---- URL 正規化 & SSRF 防止 ----

    public static String normalizeHostingUrl(String rawUrl) {
        String url = sanitizeHttpsUrl(rawUrl);
        if (url.isEmpty()) {
            return "";
        }
        // Google Drive 共有リンク -> 直接ダウンロード URL
        Matcher gm = GDRIVE_FILE_PATTERN.matcher(url);
        if (gm.find()) {
            return "https://drive.google.com/uc?export=download&id=" + gm.group(1);
        }
        // GitHub blob URL -> raw.githubusercontent.com
        Matcher ghm = GITHUB_BLOB_PATTERN.matcher(url);
        if (ghm.matches()) {
            return "https://raw.githubusercontent.com/" + ghm.group(1) + "/" + ghm.group(2) + "/" + ghm.group(3);
        }
        // Dropbox 共有リンクの dl=0 -> dl=1
        if (url.startsWith("https://www.dropbox.com/") || url.startsWith("https://dropbox.com/")) {
            if (url.contains("dl=0")) {
                return url.replace("dl=0", "dl=1");
            }
            if (!url.contains("dl=1")) {
                return url + (url.contains("?") ? "&dl=1" : "?dl=1");
            }
        }
        return url;
    }

    public static String sanitizeHttpsUrl(String url) {
        if (url == null) {
            return "";
        }
        String trimmed = url.trim();
        if (!trimmed.toLowerCase(Locale.ROOT).startsWith("https://")) {
            return "";
        }
        return trimmed;
    }

    public static boolean isSafeRemoteHttpsUrl(String urlStr) {
        if (urlStr == null || !urlStr.toLowerCase(Locale.ROOT).startsWith("https://")) {
            return false;
        }
        try {
            URI uri = new URI(urlStr);
            String host = uri.getHost();
            if (host == null || host.isEmpty()) {
                return false;
            }
            String lowerHost = host.toLowerCase(Locale.ROOT);
            if ("localhost".equals(lowerHost) || lowerHost.endsWith(".local")) {
                return false;
            }
            InetAddress addr = InetAddress.getByName(host);
            if (addr.isAnyLocalAddress() || addr.isLoopbackAddress() || addr.isLinkLocalAddress()
                    || addr.isSiteLocalAddress()) {
                return false;
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // ---- 永続キャッシュ & 設定ファイル ----

    private File getConfigCrossTieDir() {
        File dir = new File(new File(PackDiagnosticsScanner.resolveGameRootDirectory(), "config"), "CrossTie");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    private void ensureHttpCacheLoaded() {
        if (this.httpCacheLoaded) {
            return;
        }
        this.httpCacheLoaded = true;
        File f = new File(getConfigCrossTieDir(), "packmanager_cache.json");
        if (!f.isFile()) {
            return;
        }
        InputStream is = null;
        try {
            is = new FileInputStream(f);
            JsonElement el = new JsonParser().parse(new InputStreamReader(is, StandardCharsets.UTF_8));
            if (el != null && el.isJsonObject()) {
                for (Map.Entry<String, JsonElement> kv : el.getAsJsonObject().entrySet()) {
                    if (kv.getValue() != null && kv.getValue().isJsonObject()) {
                        JsonObject o = kv.getValue().getAsJsonObject();
                        httpCache.put(kv.getKey(), new HttpCacheRecord(getJsonStr(o, "etag"), getJsonStr(o, "body"),
                                o.has("ts") ? o.get("ts").getAsLong() : 0L));
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            closeQuietly(is);
        }
    }

    private void saveHttpCacheQuietly() {
        File f = new File(getConfigCrossTieDir(), "packmanager_cache.json");
        OutputStreamWriter w = null;
        try {
            JsonObject root = new JsonObject();
            for (Map.Entry<String, HttpCacheRecord> kv : httpCache.entrySet()) {
                JsonObject o = new JsonObject();
                o.addProperty("etag", kv.getValue().etag);
                o.addProperty("body", kv.getValue().body);
                o.addProperty("ts", kv.getValue().timestamp);
                root.add(kv.getKey(), o);
            }
            w = new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8);
            GSON.toJson(root, w);
        } catch (Throwable ignored) {
        } finally {
            if (w != null) {
                try {
                    w.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private void ensureMutedLoaded() {
        if (this.mutedLoaded) {
            return;
        }
        this.mutedLoaded = true;
        File f = new File(getConfigCrossTieDir(), "packmanager_muted.json");
        if (!f.isFile()) {
            return;
        }
        InputStream is = null;
        try {
            is = new FileInputStream(f);
            JsonElement el = new JsonParser().parse(new InputStreamReader(is, StandardCharsets.UTF_8));
            if (el != null && el.isJsonObject()) {
                for (Map.Entry<String, JsonElement> kv : el.getAsJsonObject().entrySet()) {
                    if (kv.getValue() != null && kv.getValue().isJsonPrimitive()) {
                        mutedUpdates.put(kv.getKey(), kv.getValue().getAsString());
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            closeQuietly(is);
        }
    }

    private void saveMutedAsync() {
        this.scanExecutor.submit(new Runnable() {
            @Override
            public void run() {
                File f = new File(getConfigCrossTieDir(), "packmanager_muted.json");
                OutputStreamWriter w = null;
                try {
                    JsonObject root = new JsonObject();
                    for (Map.Entry<String, String> kv : mutedUpdates.entrySet()) {
                        root.addProperty(kv.getKey(), kv.getValue());
                    }
                    w = new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8);
                    GSON.toJson(root, w);
                } catch (Throwable ignored) {
                } finally {
                    if (w != null) {
                        try {
                            w.close();
                        } catch (Exception ignored) {
                        }
                    }
                }
            }
        });
    }

    private Map<String, String> loadServerPackLinks() {
        Map<String, String> map = new HashMap<String, String>();
        File f = new File(getConfigCrossTieDir(), "server_pack_links.json");
        if (!f.isFile()) {
            return map;
        }
        InputStream is = null;
        try {
            is = new FileInputStream(f);
            JsonElement el = new JsonParser().parse(new InputStreamReader(is, StandardCharsets.UTF_8));
            if (el != null && el.isJsonObject()) {
                for (Map.Entry<String, JsonElement> kv : el.getAsJsonObject().entrySet()) {
                    if (kv.getValue() != null && kv.getValue().isJsonPrimitive()) {
                        map.put(kv.getKey().toLowerCase(Locale.ROOT), kv.getValue().getAsString());
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            closeQuietly(is);
        }
        return map;
    }

    // ---- ユーティリティ ----

    private static boolean isRtmModelOrTextureJson(String fileName) {
        if (fileName == null || !fileName.toLowerCase(Locale.ROOT).endsWith(".json")) {
            return false;
        }
        return fileName.startsWith("Model") || fileName.startsWith("SignBoard_") || fileName.startsWith("Flag_")
                || fileName.startsWith("RRS_");
    }

    private static boolean isRtmResourceAssetPath(String entryPath) {
        if (entryPath == null || entryPath.isEmpty()) {
            return false;
        }
        String norm = entryPath.replace('\\', '/').toLowerCase(Locale.ROOT);
        if (!norm.startsWith("assets/")) {
            return false;
        }
        // RTM サウンドライブラリ (assets/sound_*/sounds/*.ogg 等)
        if (norm.startsWith("assets/sound_") && (norm.endsWith(".ogg") || norm.endsWith(".wav"))) {
            return true;
        }
        // RTM 共通スクリプト (assets/minecraft/scripts/*.js や assets/*/scripts/*.js)
        if (norm.contains("/scripts/") && norm.endsWith(".js")) {
            return true;
        }
        // RTM モデル・テクスチャのみのリソースパック
        if (norm.startsWith("assets/minecraft/models/")) {
            return true;
        }
        if (norm.startsWith("assets/minecraft/textures/") && norm.endsWith(".png")) {
            return true;
        }
        return false;
    }

    private static long countDirStats(File rootDir, File dir, int[] statsOut, int depth) {
        if (depth > 8) {
            return 0L;
        }
        long total = 0L;
        File[] files = dir.listFiles();
        if (files == null) {
            return 0L;
        }
        for (int i = 0; i < files.length; i++) {
            File f = files[i];
            if (f.isDirectory()) {
                total += countDirStats(rootDir, f, statsOut, depth + 1);
            } else if (f.isFile()) {
                total += f.length();
                if (isRtmModelOrTextureJson(f.getName())) {
                    statsOut[0]++;
                } else if (statsOut.length > 1 && statsOut[1] == 0
                        && isRtmResourceAssetPath(toRelativePath(rootDir, f))) {
                    statsOut[1] = 1;
                }
            }
        }
        return total;
    }

    private static String toRelativePath(File root, File target) {
        String r = root.getAbsolutePath();
        String t = target.getAbsolutePath();
        if (t.startsWith(r)) {
            String sub = t.substring(r.length());
            if (sub.startsWith(File.separator)) {
                sub = sub.substring(1);
            }
            return sub.replace('\\', '/');
        }
        return target.getName();
    }

    private static String extractFileName(String path) {
        int idx = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        return idx >= 0 ? path.substring(idx + 1) : path;
    }

    private static String getJsonStr(JsonObject o, String key) {
        if (o == null || !o.has(key)) {
            return "";
        }
        JsonElement e = o.get(key);
        if (e != null && e.isJsonPrimitive()) {
            try {
                return e.getAsString().trim();
            } catch (Throwable ignored) {
            }
        }
        return "";
    }

    private static String readLimitedUtf8(InputStream is) throws Exception {
        if (is == null) {
            return "";
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(4096);
        byte[] buf = new byte[4096];
        int total = 0;
        try {
            int n;
            while ((n = is.read(buf)) >= 0) {
                total += n;
                if (total > MAX_RESPONSE_BYTES) {
                    break;
                }
                out.write(buf, 0, n);
            }
        } finally {
            closeQuietly(is);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static void closeQuietly(InputStream is) {
        if (is != null) {
            try {
                is.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static final class HttpCacheRecord {
        final String etag;
        final String body;
        final long timestamp;

        HttpCacheRecord(String etag, String body, long timestamp) {
            this.etag = etag;
            this.body = body;
            this.timestamp = timestamp;
        }
    }
}
