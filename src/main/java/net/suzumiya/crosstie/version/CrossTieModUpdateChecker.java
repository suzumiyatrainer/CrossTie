package net.suzumiya.crosstie.version;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.relauncher.Side;
import net.suzumiya.crosstie.CrossTie;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.Tags;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 番外編: CrossTie 本体の GitHub Releases 監視・更新チェックエンジン（専用サーバー／クライアント共通）。
 *
 * <p>{@code /releases/latest} はプレリリースを除外するため、
 * {@code /repos/suzumiyatrainer/CrossTie/releases?per_page=10} を非同期で取得し、
 * {@link PackVersionComparator} によって {@link Tags#VERSION} より新しいリリースを検出する。</p>
 */
public final class CrossTieModUpdateChecker {

    public static final String RELEASES_PAGE_URL = "https://github.com/suzumiyatrainer/CrossTie/releases";
    private static final String RELEASES_API_URL = "https://api.github.com/repos/suzumiyatrainer/CrossTie/releases?per_page=10";
    private static final int CONNECT_TIMEOUT_MS = 4000;
    private static final int READ_TIMEOUT_MS = 5000;
    private static final int MAX_BODY_BYTES = 512 * 1024;

    private static final AtomicBoolean STARTED = new AtomicBoolean(false);
    private static volatile ReleaseInfo latestNewerRelease = null;
    private static volatile boolean checkCompleted = false;

    public static final class ReleaseInfo {
        public final String currentVersion;
        public final String latestTag;
        public final String releaseName;
        public final String htmlUrl;
        public final String publishedAt;
        public final boolean prerelease;

        public ReleaseInfo(String currentVersion, String latestTag, String releaseName,
                String htmlUrl, String publishedAt, boolean prerelease) {
            this.currentVersion = currentVersion;
            this.latestTag = latestTag;
            this.releaseName = releaseName;
            this.htmlUrl = htmlUrl;
            this.publishedAt = publishedAt;
            this.prerelease = prerelease;
        }
    }

    private CrossTieModUpdateChecker() {
    }

    public static ReleaseInfo getLatestNewerRelease() {
        return latestNewerRelease;
    }

    public static boolean isCheckCompleted() {
        return checkCompleted;
    }

    /**
     * デーモンスレッドで非同期に GitHub Releases をチェックする（1 セッション 1 回）。
     */
    public static void checkAsync() {
        if (!CrossTieConfig.enableModUpdateChecker) {
            checkCompleted = true;
            return;
        }
        if (!STARTED.compareAndSet(false, true)) {
            return;
        }
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    ReleaseInfo found = fetchNewerRelease();
                    latestNewerRelease = found;
                    if (found != null && FMLCommonHandler.instance().getSide() == Side.SERVER) {
                        CrossTie.LOGGER.info(
                                "[CrossTie] A new CrossTie release is available: {} -> {} ({})",
                                found.currentVersion, found.latestTag, found.htmlUrl);
                    }
                } catch (Throwable ignored) {
                    // オフライン・レート制限・タイムアウト時は静かにスキップ
                } finally {
                    checkCompleted = true;
                }
            }
        }, "CrossTie-ModUpdateChecker");
        t.setDaemon(true);
        t.start();
    }

    private static ReleaseInfo fetchNewerRelease() throws Exception {
        String current = Tags.VERSION != null ? Tags.VERSION.trim() : "";
        if (current.isEmpty() || current.contains("@VERSION@")) {
            return null;
        }
        boolean includePre = CrossTieConfig.modUpdateIncludePrereleases
                || PackVersionComparator.isPrerelease(current);

        HttpURLConnection conn = (HttpURLConnection) new URL(RELEASES_API_URL).openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("Accept", "application/vnd.github+json");
        conn.setRequestProperty("User-Agent", "CrossTie/" + current);

        int code = conn.getResponseCode();
        if (code != 200) {
            return null;
        }

        String json = readLimitedUtf8(conn.getInputStream());
        conn.disconnect();
        if (json == null || json.isEmpty()) {
            return null;
        }

        JsonElement root = new JsonParser().parse(json);
        if (root == null || !root.isJsonArray()) {
            return null;
        }
        JsonArray arr = root.getAsJsonArray();

        ReleaseInfo best = null;
        for (int i = 0; i < arr.size(); i++) {
            JsonElement elem = arr.get(i);
            if (elem == null || !elem.isJsonObject()) {
                continue;
            }
            JsonObject obj = elem.getAsJsonObject();
            if (getBool(obj, "draft")) {
                continue;
            }
            boolean isPre = getBool(obj, "prerelease");
            if (isPre && !includePre) {
                continue;
            }
            String tag = getStr(obj, "tag_name");
            if (tag.isEmpty()) {
                continue;
            }
            if (!PackVersionComparator.isNewer(tag, current)) {
                continue;
            }
            if (best == null || PackVersionComparator.isNewer(tag, best.latestTag)) {
                String url = getStr(obj, "html_url");
                if (!url.startsWith("https://")) {
                    url = RELEASES_PAGE_URL;
                }
                String name = getStr(obj, "name");
                if (name.isEmpty()) {
                    name = tag;
                }
                String published = getStr(obj, "published_at");
                if (published.length() >= 10) {
                    published = published.substring(0, 10);
                }
                best = new ReleaseInfo(current, tag, name, url, published, isPre);
            }
        }
        return best;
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
                if (total > MAX_BODY_BYTES) {
                    break;
                }
                out.write(buf, 0, n);
            }
        } finally {
            try {
                is.close();
            } catch (Exception ignored) {
            }
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static boolean getBool(JsonObject obj, String key) {
        JsonElement e = obj.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsBoolean();
    }

    private static String getStr(JsonObject obj, String key) {
        JsonElement e = obj.get(key);
        if (e != null && e.isJsonPrimitive()) {
            try {
                return e.getAsString().trim();
            } catch (Throwable ignored) {
            }
        }
        return "";
    }
}
