package net.suzumiya.crosstie.utils;

import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Centralized mod detection utility that scans mods directories for JAR/ZIP
 * files.
 *
 * <p>
 * At the coremod stage (IFMLLoadingPlugin), mod classes are NOT on the
 * classpath yet, so we cannot use Class.forName(). This detector scans the mods
 * folder(s) for known mod JAR files by name pattern matching.
 *
 * <p>
 * Patterns are lower-cased for case-insensitive matching.
 */
public class ModDetector {

    private static final Map<String, String[]> MOD_PATTERNS = new HashMap<>();

    static {
        // ATSAssistMod
        MOD_PATTERNS.put("ATSAssistMod", new String[] { "atsassist" });

        // Performance mods (Angelica ecosystem)
        MOD_PATTERNS.put("Angelica", new String[] { "angelica" });
        MOD_PATTERNS.put("AngelicaGlsm", new String[] { "angelica" });
        MOD_PATTERNS.put("ArchaicFix", new String[] { "archaicfix" });
        MOD_PATTERNS.put("CoreTweaks", new String[] { "coretweaks" });
        MOD_PATTERNS.put("GTNHLib", new String[] { "gtnhlib" });
        MOD_PATTERNS.put("Hodgepodge", new String[] { "hodgepodge" });
        MOD_PATTERNS.put("UniMixins", new String[] { "unimixins" });

        // RTM ecosystem
        // KaizPatchX bundles RTM, NGTLib, MCTE, and RailMapCustom in a single JAR.
        // Standalone KaizPatch vs KaizPatchX is also verified via class entry inspection.
        MOD_PATTERNS.put("RTM", new String[] { "rtm", "realtrainmod", "kaizpatchx" });
        MOD_PATTERNS.put("NGTLib", new String[] { "ngtlib", "kaizpatchx" });
        MOD_PATTERNS.put("MCTE", new String[] { "mcte", "mcterraineditor", "kaizpatchx" });
        MOD_PATTERNS.put("NGTScriptUtil", new String[] { "ngtscriptutil", "ngtlib", "kaizpatchx" });
        MOD_PATTERNS.put("KaizPatch", new String[] { "kaizpatch" });
        MOD_PATTERNS.put("RailMapCustom", new String[] { "rtm", "realtrainmod", "railmapcustom", "kaizpatchx" });

        // ProjectRed
        MOD_PATTERNS.put("ProjectRed", new String[] { "projectred" });

        // Incompatible mods
        MOD_PATTERNS.put("MinFo", new String[] { "minfo" });
        MOD_PATTERNS.put("PanoramaMaker", new String[] { "panoramamaker", "aglpm" });

        // OptiFine / FastCraft (brightness fix targets)
        MOD_PATTERNS.put("OptiFine", new String[] { "optifine" });
        MOD_PATTERNS.put("FastCraft", new String[] { "fastcraft" });

        // LiteLoader ecosystem (Macro / Keybind Mod ships as .litemod)
        MOD_PATTERNS.put("LiteLoader", new String[] { "liteloader", "macro", "keybind" });
        MOD_PATTERNS.put("MacroMod", new String[] { "macro", "keybind" });

        // CustomNPC+
        MOD_PATTERNS.put("CustomNpc", new String[] { "customnpc" });

        // JourneyMap
        MOD_PATTERNS.put("journeymap", new String[] { "journeymap" });

        // WebCTC
        MOD_PATTERNS.put("WebCTC", new String[] { "webctc" });

        // RecipePlusMod
        MOD_PATTERNS.put("RecipePlusMod", new String[] { "recipeplus" });

        // BambooMod (竹Mod)
        MOD_PATTERNS.put("BambooMod", new String[] { "bamboo" });

        // Ha10gen's BuildingMaterialMod (H10BM / H10Lib)
        MOD_PATTERNS.put("h10bm", new String[] { "h10bm", "buildingmaterial" });

        // lwjgl3ify (LWJGL 2 to LWJGL 3 / SDL compatibility layer)
        MOD_PATTERNS.put("lwjgl3ify", new String[] { "lwjgl3ify" });

        // Distant Horizons
        MOD_PATTERNS.put("DistantHorizons", new String[] { "distanthorizons", "distant-horizons" });

        // VariableColorLight (BBCL)
        MOD_PATTERNS.put("variablecolorlight", new String[] { "variablecolorlight", "bbcl" });
    }

    private static final String WEBCTC_LEGACY_CLASS = "org/webctc/cache/rail/RailCacheData.class";
    private static final String WEBCTC_MODERN_CLASS = "org/webctc/bootstrap/ServerLifecycle.class";
    private static final java.util.regex.Pattern SEMVER_PREFIX_PATTERN =
            java.util.regex.Pattern.compile("^v?(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?");
    private static final java.util.regex.Pattern MCMOD_VERSION_PATTERN =
            java.util.regex.Pattern.compile("\"version\"\\s*:\\s*\"([^\"]+)\"");

    private final File mcDataDir;
    private final Map<String, Boolean> cache = new HashMap<>();
    private Boolean legacyWebCtcFileScanCache;
    private Boolean legacyWebCtcFmlCache;

    public ModDetector(File mcDataDir) {
        this.mcDataDir = mcDataDir;
    }

    /**
     * Check if a named mod is detected by scanning mods directories.
     */
    public boolean isModPresent(String modName) {
        // Check Forge on every call so a filename-based negative cached during
        // coremod startup does not hide a mod discovered later by FML.
        try {
            if (cpw.mods.fml.common.Loader.isModLoaded(modName)) {
                return true;
            }
        } catch (Throwable ignored) {
            // Coremod detection can run before Forge has finished discovering mods.
        }
        return cache.computeIfAbsent(modName, this::detectMod);
    }

    private boolean detectMod(String modName) {
        String[] patterns = MOD_PATTERNS.get(modName);
        if (patterns == null) {
            return false;
        }
        return scanPatterns(patterns);
    }

    private boolean scanPatterns(String[] patterns) {
        // The original implementation returned false immediately when mcDataDir was
        // null,
        // which prevented detection when the FML data map does not provide the
        // directory.
        // We now continue to collect possible mod directories, relying on the jar
        // location
        // fallback (jarModsDir) that works for coremods loaded from the mods folder.

        // Collect all mod directory candidates (may include null entries which are
        // ignored later)
        File[] modDirs = collectModDirectories();

        for (File dir : modDirs) {
            if (dir == null || !dir.isDirectory())
                continue;

            if (scanDirectory(dir.toPath(), patterns)) {
                return true;
            }

            // Check subdirectories (e.g. mods/1.7.10/), but skip modelpacks directory
            // because modelpack archives (such as [RTM]modelpacks.zip) are asset packs, not mods.
            try (DirectoryStream<Path> subDirs = Files.newDirectoryStream(dir.toPath())) {
                for (Path sub : subDirs) {
                    if (Files.isDirectory(sub)) {
                        String subName = sub.getFileName() != null ? sub.getFileName().toString() : "";
                        if ("modelpacks".equalsIgnoreCase(subName)) {
                            continue;
                        }
                        if (scanDirectory(sub, patterns)) {
                            return true;
                        }
                    }
                }
            } catch (IOException ignored) {
            }
        }

        return false;
    }

    /**
     * Scan a single directory for JAR/ZIP files matching any of the given patterns.
     */
    private boolean scanDirectory(Path dirPath, String[] patterns) {
        // Scan direct JAR/ZIP files
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dirPath, "*.{jar,zip}")) {
            for (Path entry : stream) {
                String fileName = entry.getFileName().toString().toLowerCase();
                // Ignore pure RTM modelpack zip files placed directly in mods/ (e.g. [RTM]*.zip)
                if (fileName.endsWith(".zip") && isModelPackZipOnly(entry)) {
                    continue;
                }
                for (String pattern : patterns) {
                    if (fileName.contains(pattern.toLowerCase())) {
                        return true;
                    }
                }
            }
        } catch (IOException ignored) {
        }

        // Also check for .litemod files (LiteLoader mods)
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dirPath, "*.litemod")) {
            for (Path entry : stream) {
                String fileName = entry.getFileName().toString().toLowerCase();
                for (String pattern : patterns) {
                    if (fileName.contains(pattern.toLowerCase())) {
                        return true;
                    }
                }
            }
        } catch (IOException ignored) {
        }

        return false;
    }

    /**
     * Checks whether a {@code .zip} file is a pure modelpack/asset pack (contains {@code assets/}
     * or {@code pack.json}, and does NOT contain any root/package mod {@code .class} files
     * outside {@code jp/ngt/rtm/modelpack/model/}).
     */
    private static boolean isModelPackZipOnly(Path zipPath) {
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(zipPath.toFile())) {
            boolean hasModClass = false;
            boolean hasAssetsOrPackJson = false;
            java.util.Enumeration<? extends java.util.zip.ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                java.util.zip.ZipEntry ze = entries.nextElement();
                String name = ze.getName();
                if (name.startsWith("assets/") || "pack.json".equals(name)) {
                    hasAssetsOrPackJson = true;
                }
                if (name.endsWith(".class") && !name.startsWith("jp/ngt/rtm/modelpack/model/")) {
                    hasModClass = true;
                    break;
                }
            }
            return hasAssetsOrPackJson && !hasModClass;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Check if currently running in a server environment.
     */
    private static boolean isServerEnvironment() {
        try {
            return cpw.mods.fml.relauncher.FMLLaunchHandler.side() == cpw.mods.fml.relauncher.Side.SERVER;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Collect possible mod and plugin directories from various launcher layouts.
     */
    private File[] collectModDirectories() {
        // The original implementation assumed mcDataDir was always non‑null, which
        // caused
        // a NullPointerException when it was null. We now guard each directory
        // creation.
        File modsDir = null;
        File modsVersionDir = null;
        File parentModsDir = null;

        File pluginsDir = null;
        File parentPluginsDir = null;

        boolean isServer = isServerEnvironment();

        if (mcDataDir != null) {
            modsDir = new File(mcDataDir, "mods");
            modsVersionDir = new File(mcDataDir, "mods/1.7.10");

            // For Modrinth/Prism: mcDataDir is the profile directory
            // For vanilla/forge: mcDataDir is the .minecraft/ run directory
            // Try parent variations too
            parentModsDir = mcDataDir.getParentFile() != null
                    ? new File(mcDataDir.getParentFile(), mcDataDir.getName() + "/mods")
                    : null;

            if (isServer) {
                pluginsDir = new File(mcDataDir, "plugins");
                parentPluginsDir = mcDataDir.getParentFile() != null
                        ? new File(mcDataDir.getParentFile(), mcDataDir.getName() + "/plugins")
                        : null;
            }
        }

        File jarModsDir = null;
        File jarPluginsDir = null;
        try {
            java.net.URL location = ModDetector.class.getProtectionDomain().getCodeSource().getLocation();
            if (location != null) {
                File file = resolveLocationToFile(location);
                if (file != null) {
                    if (file.isFile() && (file.getName().endsWith(".jar") || file.getName().endsWith(".zip"))) {
                        jarModsDir = file.getParentFile();
                        if (isServer && jarModsDir != null && jarModsDir.getParentFile() != null) {
                            File candidatePlugins = new File(jarModsDir.getParentFile(), "plugins");
                            if (candidatePlugins.isDirectory()) {
                                jarPluginsDir = candidatePlugins;
                            }
                        }
                    } else if (file.isDirectory()) {
                        // Dev environment fallback, e.g. build/classes/java/main/
                        File projectDir = file.getParentFile().getParentFile().getParentFile().getParentFile();
                        if (projectDir != null && projectDir.isDirectory()) {
                            File runMods = new File(projectDir, "run/mods");
                            if (runMods.isDirectory()) {
                                jarModsDir = runMods;
                            }
                            if (isServer) {
                                File runPlugins = new File(projectDir, "run/plugins");
                                if (runPlugins.isDirectory()) {
                                    jarPluginsDir = runPlugins;
                                }
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            // jar location resolution failed; rely on mcDataDir fallback
        }

        return new File[] { modsDir, modsVersionDir, parentModsDir, jarModsDir, pluginsDir, parentPluginsDir, jarPluginsDir };
    }

    /**
     * Resolves a {@link java.net.URL} (which may be a {@code file:} or
     * {@code jar:file:} URL) to a {@link File} representing the JAR or directory on
     * disk.
     *
     * <p>
     * {@code jar:file:/path/to/mod.jar!/com/example/Foo.class} cannot be passed
     * directly to {@code new File(url.toURI())} because the URI scheme is
     * {@code jar:}, not {@code file:}. This method handles both cases.
     *
     * @param location the URL to resolve
     * @return the resolved {@link File}, or {@code null} if resolution fails
     */
    private static File resolveLocationToFile(java.net.URL location) {
        if (location == null) {
            return null;
        }
        try {
            String protocol = location.getProtocol();
            if ("file".equals(protocol)) {
                // Simple file: URL — direct conversion is safe.
                return new File(location.toURI());
            } else if ("jar".equals(protocol)) {
                // jar:file:/path/to/mod.jar!/inner/path
                // Open as JarURLConnection and grab the JAR file URL.
                java.net.JarURLConnection juc = (java.net.JarURLConnection) location.openConnection();
                java.net.URL jarFileUrl = juc.getJarFileURL();
                return new File(jarFileUrl.toURI());
            } else {
                // Unknown protocol — attempt toURI() and hope for the best.
                return new File(location.toURI());
            }
        } catch (Exception e) {
            System.out.println("[CrossTie] resolveLocationToFile failed for " + location + ": " + e.getMessage());
            return null;
        }
    }

    /**
     * WebCTC 1.2.0 以前（旧アーキテクチャ）が導入されているかを判定する。
     *
     * <p>
     * WebCTC 1.2.1 以降はパッケージ構造および内部実装が全面刷新されており、
     * 1.2.0 以前向けの CrossTie Mixin 群と競合するため、バージョン番号（{@code <= 1.2.0}）と
     * 旧クラス構造（{@code org.webctc.cache.rail.RailCacheData} の存在および
     * 1.2.1+ の {@code org.webctc.bootstrap.ServerLifecycle} の非存在）の両面で判定する。
     * </p>
     *
     * @return WebCTC 1.2.0 以前と判定された場合のみ {@code true}
     */
    public boolean isLegacyWebCtcPresent() {
        // 1. Late Mixin 等で FML の ModContainer が参照できる場合はそちらを優先（JAR リネームにも対応）
        if (legacyWebCtcFmlCache != null) {
            return legacyWebCtcFmlCache;
        }
        try {
            cpw.mods.fml.common.Loader loader = cpw.mods.fml.common.Loader.instance();
            if (loader != null) {
                Map<String, cpw.mods.fml.common.ModContainer> indexed = loader.getIndexedModList();
                if (indexed != null && !indexed.isEmpty()) {
                    cpw.mods.fml.common.ModContainer container = indexed.get("webctc");
                    if (container == null) {
                        container = indexed.get("WebCTC");
                    }
                    if (container == null) {
                        legacyWebCtcFmlCache = Boolean.FALSE;
                        return false;
                    }
                    boolean result = evaluateWebCtcModContainer(container);
                    legacyWebCtcFmlCache = result;
                    return result;
                }
            }
        } catch (Throwable ignored) {
            // Coremod / Early Mixin 段階では FML Loader 未初期化のためファイルスキャンへフォールバック
        }

        // 2. Early / 通常 Mixin 段階: mods フォルダ内の WebCTC JAR とクラスパスを検査
        if (legacyWebCtcFileScanCache != null) {
            return legacyWebCtcFileScanCache;
        }
        boolean result = detectLegacyWebCtcFromFilesAndClasspath();
        legacyWebCtcFileScanCache = result;
        return result;
    }

    /**
     * バージョン文字列が WebCTC 1.2.0 以下かどうかを判定する。
     *
     * @return {@code Boolean.TRUE} = 1.2.0 以下、{@code Boolean.FALSE} = 1.2.1 以上、
     *         {@code null} = 数値バージョンを解釈できない（例: {@code dev}, {@code ${modVersion}}）
     */
    public static Boolean parseLegacyWebCtcVersion(String version) {
        if (version == null) {
            return null;
        }
        String trimmed = version.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        java.util.regex.Matcher m = SEMVER_PREFIX_PATTERN.matcher(trimmed);
        if (!m.find()) {
            return null;
        }
        try {
            int major = Integer.parseInt(m.group(1));
            int minor = m.group(2) != null ? Integer.parseInt(m.group(2)) : 0;
            int patch = m.group(3) != null ? Integer.parseInt(m.group(3)) : 0;
            if (major != 1) {
                return major < 1;
            }
            if (minor != 2) {
                return minor < 2;
            }
            return patch <= 0;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private boolean evaluateWebCtcModContainer(cpw.mods.fml.common.ModContainer container) {
        String version = container.getVersion();
        Boolean verLegacy = parseLegacyWebCtcVersion(version);
        if (Boolean.FALSE.equals(verLegacy)) {
            System.out.println("[CrossTie] WebCTC detected via FML (version=" + version
                    + "): >= 1.2.1 -> skipping legacy WebCTC mixins.");
            return false;
        }

        // クラスローダーまたは JAR 実体で旧構造クラスを検証（dev ビルドやバージョン未設定への安全網）
        Boolean classLoaderLegacy = inspectWebCtcFromClassLoader();
        if (classLoaderLegacy != null) {
            System.out.println("[CrossTie] WebCTC detected via FML (version=" + version
                    + ", legacyStructure=" + classLoaderLegacy + ") -> "
                    + (classLoaderLegacy ? "APPLY" : "SKIP") + " legacy WebCTC mixins.");
            return classLoaderLegacy;
        }

        File source = container.getSource();
        if (source != null && source.isFile()) {
            Boolean archiveLegacy = inspectWebCtcArchive(source);
            if (archiveLegacy != null) {
                System.out.println("[CrossTie] WebCTC detected via FML source JAR (" + source.getName()
                        + ", version=" + version + ", legacy=" + archiveLegacy + ").");
                return archiveLegacy;
            }
        }

        // 構造確認できなかった場合はバージョン判定に従う
        boolean fallback = Boolean.TRUE.equals(verLegacy);
        System.out.println("[CrossTie] WebCTC detected via FML (version=" + version
                + ", structure=unknown) -> fallback=" + fallback);
        return fallback;
    }

    private boolean detectLegacyWebCtcFromFilesAndClasspath() {
        File[] modDirs = collectModDirectories();
        boolean foundWebCtcJar = false;

        for (File dir : modDirs) {
            if (dir == null || !dir.isDirectory()) {
                continue;
            }
            Boolean dirResult = scanDirectoryForLegacyWebCtc(dir.toPath());
            if (dirResult != null) {
                foundWebCtcJar = true;
                if (Boolean.FALSE.equals(dirResult)) {
                    return false;
                }
                if (Boolean.TRUE.equals(dirResult)) {
                    return true;
                }
            }

            try (DirectoryStream<Path> subDirs = Files.newDirectoryStream(dir.toPath())) {
                for (Path sub : subDirs) {
                    if (Files.isDirectory(sub)) {
                        String subName = sub.getFileName() != null ? sub.getFileName().toString() : "";
                        if ("modelpacks".equalsIgnoreCase(subName)) {
                            continue;
                        }
                        Boolean subResult = scanDirectoryForLegacyWebCtc(sub);
                        if (subResult != null) {
                            foundWebCtcJar = true;
                            if (Boolean.FALSE.equals(subResult)) {
                                return false;
                            }
                            if (Boolean.TRUE.equals(subResult)) {
                                return true;
                            }
                        }
                    }
                }
            } catch (IOException ignored) {
            }
        }

        if (!foundWebCtcJar) {
            // 開発環境等でクラスパス上に WebCTC が直接配置されている場合のフォールバック
            Boolean clResult = inspectWebCtcFromClassLoader();
            if (clResult != null) {
                return clResult;
            }
        }
        return false;
    }

    /**
     * @return {@code Boolean.TRUE} = 1.2.0 以前の WebCTC JAR を検出、
     *         {@code Boolean.FALSE} = 1.2.1 以降の WebCTC JAR を検出、
     *         {@code null} = このディレクトリに WebCTC JAR なし
     */
    private Boolean scanDirectoryForLegacyWebCtc(Path dirPath) {
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dirPath, "*.{jar,zip}")) {
            for (Path entry : stream) {
                String fileName = entry.getFileName().toString().toLowerCase();
                if (!fileName.contains("webctc")) {
                    continue;
                }
                if (fileName.endsWith(".zip") && isModelPackZipOnly(entry)) {
                    continue;
                }
                Boolean archiveResult = inspectWebCtcArchive(entry.toFile());
                if (archiveResult != null) {
                    System.out.println("[CrossTie] WebCTC JAR inspected (" + entry.getFileName()
                            + "): legacy(<=1.2.0)=" + archiveResult);
                    return archiveResult;
                }
            }
        } catch (IOException ignored) {
        }
        return null;
    }

    private static Boolean inspectWebCtcFromClassLoader() {
        try {
            net.minecraft.launchwrapper.LaunchClassLoader loader = net.minecraft.launchwrapper.Launch.classLoader;
            if (loader == null) {
                return null;
            }
            if (loader.getResource(WEBCTC_MODERN_CLASS) != null) {
                return Boolean.FALSE;
            }
            if (loader.getResource(WEBCTC_LEGACY_CLASS) != null) {
                return Boolean.TRUE;
            }
            return null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Boolean inspectWebCtcArchive(File archiveFile) {
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(archiveFile)) {
            boolean hasModern = zip.getEntry(WEBCTC_MODERN_CLASS) != null;
            if (hasModern) {
                return Boolean.FALSE;
            }

            String mcmodVersion = readMcmodVersion(zip);
            Boolean verLegacy = parseLegacyWebCtcVersion(mcmodVersion);
            if (Boolean.FALSE.equals(verLegacy)) {
                return Boolean.FALSE;
            }

            boolean hasLegacy = zip.getEntry(WEBCTC_LEGACY_CLASS) != null;
            if (hasLegacy) {
                return Boolean.TRUE;
            }

            // WebCTC JAR だが旧構造クラスが存在しない場合は安全のためスキップ
            if (zip.getEntry("org/webctc/WebCTCCore.class") != null) {
                return Boolean.FALSE;
            }
            return null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String readMcmodVersion(java.util.zip.ZipFile zip) {
        java.util.zip.ZipEntry entry = zip.getEntry("mcmod.info");
        if (entry == null) {
            return null;
        }
        try (java.io.InputStream is = zip.getInputStream(entry)) {
            byte[] buf = new byte[4096];
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            int len;
            while ((len = is.read(buf)) != -1 && out.size() < 65536) {
                out.write(buf, 0, len);
            }
            String text = out.toString("UTF-8");
            java.util.regex.Matcher m = MCMOD_VERSION_PATTERN.matcher(text);
            if (m.find()) {
                return m.group(1);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * Returns all detected mod names for diagnostics.
     */
    public Map<String, Boolean> detectAll() {
        Map<String, Boolean> results = new HashMap<>();
        for (String modName : MOD_PATTERNS.keySet()) {
            results.put(modName, isModPresent(modName));
        }
        return results;
    }
}
