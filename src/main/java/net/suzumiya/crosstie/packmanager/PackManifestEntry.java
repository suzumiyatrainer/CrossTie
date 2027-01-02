package net.suzumiya.crosstie.packmanager;

import com.google.gson.JsonObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * D-9: モデルパック 1 件のローカル情報・リモート更新情報・依存関係・マルチ整合状態を保持する DTO。
 * 専用サーバー・クライアント共通（クライアント専用クラス参照ゼロ）。
 */
public final class PackManifestEntry {

    public enum UpdateStatus {
        UNMANAGED,
        CHECKING,
        UP_TO_DATE,
        UPDATE_AVAILABLE,
        ERROR
    }

    public enum ParityStatus {
        NONE,
        MATCH,
        VERSION_MISMATCH,
        SERVER_ONLY,
        CLIENT_ONLY
    }

    public static final class DependencySpec {
        public final String packId;
        public final String minVersion;
        public final String downloadUrl;

        public DependencySpec(String packId, String minVersion, String downloadUrl) {
            this.packId = packId != null ? packId.trim() : "";
            this.minVersion = minVersion != null ? minVersion.trim() : "";
            this.downloadUrl = downloadUrl != null ? downloadUrl.trim() : "";
        }
    }

    public static final class MissingDependency {
        public final String packId;
        public final String requiredMinVersion;
        public final String installedVersion; // 空なら未導入
        public final String downloadUrl;

        public MissingDependency(String packId, String requiredMinVersion, String installedVersion, String downloadUrl) {
            this.packId = packId;
            this.requiredMinVersion = requiredMinVersion;
            this.installedVersion = installedVersion != null ? installedVersion : "";
            this.downloadUrl = downloadUrl != null ? downloadUrl : "";
        }
    }

    private static final Pattern VERSION_SUFFIX_PATTERN = Pattern.compile(
            "(?i)(?:[\\s._\\-]+(?:mc1\\.7\\.10|1\\.7\\.10|ver\\.?|version|v)?\\d+(?:[._\\-]\\d+)*(?:[._\\-]?(?:alpha|beta|rc|pre|fix|hotfix|patch|rev|r)[._\\-]?\\d*|[a-z])?)+$");

    // ローカルファイル情報
    public final File sourceFile; // サーバー側同期エントリの場合は null
    public final String fileName;
    public final String relativePath;
    public final boolean isDirectory;
    public final boolean disabled;
    public final long fileSizeBytes;
    public final long lastModified;
    public final int modelCount;

    // マニフェスト情報
    public final boolean hasManifest;
    public final String packId;
    public final String baseName;
    public final String displayName;
    public final String author;
    public final String localVersion;
    public final String updateUrl;
    public final String homepageUrl;
    public final String downloadUrl;
    public final String description;
    public final String iconEntryPath;
    public final boolean hasIcon;
    public final List<DependencySpec> dependencies;

    // リモート更新チェック状態（非同期更新）
    public volatile UpdateStatus status;
    public volatile String latestVersion = "";
    public volatile String remoteDownloadUrl = "";
    public volatile String changelog = "";
    public volatile String releasedAt = "";
    public volatile String errorMessage = "";

    // 依存チェック結果
    public volatile List<MissingDependency> missingDependencies = new ArrayList<MissingDependency>();

    // マルチ整合状態（クライアント側照合結果）
    public volatile ParityStatus parityStatus = ParityStatus.NONE;
    public volatile String peerVersion = "";
    public volatile String peerFileName = "";
    public volatile String peerDownloadUrl = "";

    public PackManifestEntry(File sourceFile, String fileName, String relativePath, boolean isDirectory,
            long fileSizeBytes, long lastModified, int modelCount,
            boolean hasManifest, String packId, String displayName, String author, String localVersion,
            String updateUrl, String homepageUrl, String downloadUrl, String description,
            String iconEntryPath, boolean hasIcon, List<DependencySpec> dependencies) {
        this(sourceFile, fileName, relativePath, isDirectory, false, fileSizeBytes, lastModified, modelCount,
                hasManifest, packId, displayName, author, localVersion, updateUrl, homepageUrl, downloadUrl,
                description, iconEntryPath, hasIcon, dependencies);
    }

    public PackManifestEntry(File sourceFile, String fileName, String relativePath, boolean isDirectory,
            boolean disabled, long fileSizeBytes, long lastModified, int modelCount,
            boolean hasManifest, String packId, String displayName, String author, String localVersion,
            String updateUrl, String homepageUrl, String downloadUrl, String description,
            String iconEntryPath, boolean hasIcon, List<DependencySpec> dependencies) {
        this.sourceFile = sourceFile;
        this.fileName = fileName != null ? fileName : "";
        this.relativePath = relativePath != null ? relativePath : this.fileName;
        this.isDirectory = isDirectory;
        this.disabled = disabled;
        this.fileSizeBytes = Math.max(0L, fileSizeBytes);
        this.lastModified = lastModified;
        this.modelCount = Math.max(0, modelCount);
        this.hasManifest = hasManifest;

        String stripped = stripExtension(this.fileName);
        this.baseName = normalizeBaseName(stripped);
        this.packId = (packId != null && !packId.trim().isEmpty())
                ? packId.trim().toLowerCase(Locale.ROOT)
                : this.baseName;
        this.displayName = (displayName != null && !displayName.trim().isEmpty())
                ? displayName.trim()
                : stripped;
        this.author = author != null ? author.trim() : "";
        this.localVersion = localVersion != null ? localVersion.trim() : "";
        this.updateUrl = updateUrl != null ? updateUrl.trim() : "";
        this.homepageUrl = homepageUrl != null ? homepageUrl.trim() : "";
        this.downloadUrl = downloadUrl != null ? downloadUrl.trim() : "";
        this.description = description != null ? description.trim() : "";
        this.iconEntryPath = iconEntryPath != null ? iconEntryPath.trim() : "icon.png";
        this.hasIcon = hasIcon;
        this.dependencies = dependencies != null ? dependencies : new ArrayList<DependencySpec>();
        this.status = (hasManifest && !this.updateUrl.isEmpty()) ? UpdateStatus.CHECKING : UpdateStatus.UNMANAGED;
    }

    public String getEffectiveDownloadUrl() {
        if (this.remoteDownloadUrl != null && !this.remoteDownloadUrl.isEmpty()) {
            return this.remoteDownloadUrl;
        }
        if (this.downloadUrl != null && !this.downloadUrl.isEmpty()) {
            return this.downloadUrl;
        }
        if (this.peerDownloadUrl != null && !this.peerDownloadUrl.isEmpty()) {
            return this.peerDownloadUrl;
        }
        if (this.homepageUrl != null && !this.homepageUrl.isEmpty()) {
            return this.homepageUrl;
        }
        return "";
    }

    public String getMatchKey() {
        return this.hasManifest ? ("id:" + this.packId) : ("base:" + this.baseName);
    }

    public static String stripExtension(String name) {
        if (name == null) {
            return "";
        }
        String s = name;
        String lower = s.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".disabled")) {
            s = s.substring(0, s.length() - 9);
            lower = s.toLowerCase(Locale.ROOT);
        }
        if (lower.endsWith(".zip") || lower.endsWith(".jar")) {
            return s.substring(0, s.length() - 4);
        }
        return s;
    }

    public static String normalizeBaseName(String stripped) {
        if (stripped == null) {
            return "";
        }
        String s = stripped.trim();
        String reduced = VERSION_SUFFIX_PATTERN.matcher(s).replaceFirst("").trim();
        if (reduced.isEmpty()) {
            reduced = s;
        }
        return reduced.toLowerCase(Locale.ROOT);
    }

    /**
     * サーバー→クライアント整合同期用のコンパクト JSON（OS フルパスは一切含めない）。
     */
    public JsonObject toSyncJson() {
        JsonObject o = new JsonObject();
        o.addProperty("fn", this.fileName);
        o.addProperty("sz", this.fileSizeBytes);
        o.addProperty("mc", this.modelCount);
        o.addProperty("hm", this.hasManifest);
        o.addProperty("id", this.packId);
        o.addProperty("dn", this.displayName);
        if (!this.author.isEmpty()) o.addProperty("au", this.author);
        if (!this.localVersion.isEmpty()) o.addProperty("lv", this.localVersion);
        if (!this.latestVersion.isEmpty()) o.addProperty("rv", this.latestVersion);
        o.addProperty("st", this.status.ordinal());
        String dl = getEffectiveDownloadUrl();
        if (!dl.isEmpty()) o.addProperty("dl", dl);
        if (!this.homepageUrl.isEmpty()) o.addProperty("hp", this.homepageUrl);
        if (!this.description.isEmpty()) o.addProperty("ds", truncate(this.description, 160));
        if (!this.changelog.isEmpty()) o.addProperty("cl", truncate(this.changelog, 240));
        return o;
    }

    public static PackManifestEntry fromSyncJson(JsonObject o) {
        String fn = getStr(o, "fn");
        long sz = o.has("sz") ? o.get("sz").getAsLong() : 0L;
        int mc = o.has("mc") ? o.get("mc").getAsInt() : 0;
        boolean hm = o.has("hm") && o.get("hm").getAsBoolean();
        String id = getStr(o, "id");
        String dn = getStr(o, "dn");
        String au = getStr(o, "au");
        String lv = getStr(o, "lv");
        String dl = getStr(o, "dl");
        String hp = getStr(o, "hp");
        String ds = getStr(o, "ds");

        PackManifestEntry e = new PackManifestEntry(
                null, fn, fn, false, sz, 0L, mc,
                hm, id, dn, au, lv, "", hp, dl, ds, "", false, null);
        e.latestVersion = getStr(o, "rv");
        e.changelog = getStr(o, "cl");
        int stOrd = o.has("st") ? o.get("st").getAsInt() : UpdateStatus.UNMANAGED.ordinal();
        UpdateStatus[] vals = UpdateStatus.values();
        e.status = (stOrd >= 0 && stOrd < vals.length) ? vals[stOrd] : UpdateStatus.UNMANAGED;
        return e;
    }

    private static String getStr(JsonObject o, String key) {
        return (o.has(key) && o.get(key).isJsonPrimitive()) ? o.get(key).getAsString() : "";
    }

    private static String truncate(String s, int max) {
        if (s == null || s.length() <= max) {
            return s != null ? s : "";
        }
        return s.substring(0, max - 3) + "...";
    }
}
