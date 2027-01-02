package net.suzumiya.crosstie.diagnostics;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.Minecraft;
import net.minecraft.command.ICommandSender;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.EnumChatFormatting;
import net.suzumiya.crosstie.CrossTie;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * D-2: モデルパック静的診断エンジン。
 *
 * <p>{@code mods/} 配下の全 {@code .zip} / {@code .jar} / 展開フォルダを単一デーモンスレッドで非同期走査し、
 * 重複モデル ID・重複看板/旗テクスチャパス・JSON 構文エラー・巨大テクスチャ（PNG IHDR 先頭 24B 直読み）・
 * パック別推定 VRAM / ディスク使用量を高速に集計する。</p>
 *
 * <p>専用サーバー・クライアント両対応（クライアント参照は {@code @SideOnly(Side.CLIENT)} に完全隔離）。</p>
 */
public final class PackDiagnosticsScanner {

    public enum ScanMode {
        ALL,
        DUPLICATES,
        MEMORY
    }

    public static final int LARGE_TEXTURE_WARN_PX = 2048;
    public static final int LARGE_TEXTURE_SEVERE_PX = 4096;

    private static final byte[] PNG_SIGNATURE = new byte[] {
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    };

    private static final String[] MODEL_JSON_PREFIXES = new String[] {
            "ModelTrain_",
            "ModelRail_",
            "ModelMachine_",
            "ModelSignal_",
            "ModelVehicle_",
            "ModelConnector_",
            "ModelContainer_",
            "ModelFirearm_",
            "ModelNPC_",
            "ModelOrnament_",
            "ModelWire_",
            "ModelMechanism_",
            "ModelBogie_",
            "ModelSound_"
    };

    private static final String[] MODEL_NAME_KEYS = new String[] {
            "trainName",
            "railName",
            "name",
            "signalName",
            "containerName",
            "firearmName",
            "ornamentName",
            "wireName",
            "connectorName",
            "mechanismName",
            "vehicleName"
    };

    private static final AtomicBoolean SCANNING = new AtomicBoolean(false);

    private static final ExecutorService SCAN_EXECUTOR = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "CrossTie-PackDiagnosticsScanner");
            t.setDaemon(true);
            return t;
        }
    });

    private PackDiagnosticsScanner() {
    }

    public static boolean startAsyncScan(final ICommandSender sender, final ScanMode mode) {
        if (!SCANNING.compareAndSet(false, true)) {
            sendLang(sender, "crosstie.command.packcheck.already_running", EnumChatFormatting.YELLOW);
            return false;
        }
        sendLang(sender, "crosstie.command.packcheck.started", EnumChatFormatting.AQUA);
        SCAN_EXECUTOR.submit(new Runnable() {
            @Override
            public void run() {
                try {
                    long startNs = System.nanoTime();
                    ScanResult result = scanModsDirectory();
                    result.elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
                    PackDiagnosticsReportWriter.deliverPackCheckResult(sender, result, mode);
                } catch (Throwable t) {
                    CrossTie.LOGGER.error("[CrossTie] Pack diagnostics scan failed", t);
                    sendText(sender, "Pack diagnostics failed: " + t.getMessage(), EnumChatFormatting.RED);
                } finally {
                    SCANNING.set(false);
                }
            }
        });
        return true;
    }

    public static ScanResult scanModsDirectory() {
        ScanResult result = new ScanResult();
        File rootDir = resolveGameRootDirectory();
        File modsDir = new File(rootDir, "mods");
        result.modsDirPath = modsDir.getAbsolutePath();

        if (!modsDir.isDirectory()) {
            return result;
        }

        File[] children = modsDir.listFiles();
        if (children == null || children.length == 0) {
            return result;
        }

        // key = modelType + "|" + modelName -> list of pack names
        Map<String, Set<String>> modelOwners = new HashMap<String, Set<String>>();
        Map<String, String> modelTypeMap = new HashMap<String, String>();
        Map<String, String> modelNameMap = new HashMap<String, String>();

        // key = texture path (lowercase) -> list of pack names
        Map<String, Set<String>> textureOwners = new HashMap<String, Set<String>>();
        Map<String, String> textureRawPathMap = new HashMap<String, String>();

        for (File child : children) {
            if (child == null) {
                continue;
            }
            if (child.isDirectory()) {
                // 1.7.10 等バージョンフォルダ内の ZIP も走査対象にするか、パック展開フォルダとして走査
                PackStats stats = new PackStats(child.getName() + "/", computeDirectoryDiskSize(child));
                scanDirectoryRecursive(child, "", stats, result, modelOwners, modelTypeMap, modelNameMap,
                        textureOwners, textureRawPathMap);
                if (stats.hasModelPackContent()) {
                    result.packStats.add(stats);
                    result.totalPacks++;
                    result.totalModels += stats.modelCount;
                    result.totalPngs += stats.pngCount;
                    result.totalEstimatedVramBytes += stats.estimatedVramBytes;
                }
            } else if (child.isFile()) {
                String lower = child.getName().toLowerCase(Locale.ROOT);
                if (lower.endsWith(".zip") || lower.endsWith(".jar")) {
                    PackStats stats = new PackStats(child.getName(), child.length());
                    scanArchive(child, stats, result, modelOwners, modelTypeMap, modelNameMap,
                            textureOwners, textureRawPathMap);
                    if (stats.hasModelPackContent()) {
                        result.packStats.add(stats);
                        result.totalPacks++;
                        result.totalModels += stats.modelCount;
                        result.totalPngs += stats.pngCount;
                        result.totalEstimatedVramBytes += stats.estimatedVramBytes;
                    }
                }
            }
        }

        // 重複モデル ID 抽出
        for (Map.Entry<String, Set<String>> entry : modelOwners.entrySet()) {
            if (entry.getValue().size() > 1) {
                String key = entry.getKey();
                result.duplicateModels.add(new DuplicateModelEntry(
                        modelTypeMap.get(key),
                        modelNameMap.get(key),
                        new ArrayList<String>(entry.getValue())));
            }
        }
        Collections.sort(result.duplicateModels, new Comparator<DuplicateModelEntry>() {
            @Override
            public int compare(DuplicateModelEntry a, DuplicateModelEntry b) {
                int c = a.modelType.compareTo(b.modelType);
                return c != 0 ? c : a.modelName.compareTo(b.modelName);
            }
        });

        // 重複看板・旗テクスチャパス抽出
        for (Map.Entry<String, Set<String>> entry : textureOwners.entrySet()) {
            if (entry.getValue().size() > 1) {
                String key = entry.getKey();
                result.duplicateTextures.add(new DuplicateTextureEntry(
                        textureRawPathMap.get(key),
                        new ArrayList<String>(entry.getValue())));
            }
        }
        Collections.sort(result.duplicateTextures, new Comparator<DuplicateTextureEntry>() {
            @Override
            public int compare(DuplicateTextureEntry a, DuplicateTextureEntry b) {
                return a.texturePath.compareTo(b.texturePath);
            }
        });

        // 巨大テクスチャはピクセル総数降順
        Collections.sort(result.largeTextures, new Comparator<LargeTextureEntry>() {
            @Override
            public int compare(LargeTextureEntry a, LargeTextureEntry b) {
                long pa = (long) a.width * a.height;
                long pb = (long) b.width * b.height;
                return Long.compare(pb, pa);
            }
        });

        // パック別推定 VRAM 降順
        Collections.sort(result.packStats, new Comparator<PackStats>() {
            @Override
            public int compare(PackStats a, PackStats b) {
                int c = Long.compare(b.estimatedVramBytes, a.estimatedVramBytes);
                return c != 0 ? c : Long.compare(b.diskSizeBytes, a.diskSizeBytes);
            }
        });

        return result;
    }

    private static void scanArchive(File archiveFile, PackStats stats, ScanResult result,
            Map<String, Set<String>> modelOwners, Map<String, String> modelTypeMap, Map<String, String> modelNameMap,
            Map<String, Set<String>> textureOwners, Map<String, String> textureRawPathMap) {
        ZipFile zip = null;
        try {
            zip = new ZipFile(archiveFile);
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }
                String entryPath = entry.getName();
                String fileName = extractFileName(entryPath);
                String lowerName = fileName.toLowerCase(Locale.ROOT);

                if (lowerName.endsWith(".json")) {
                    String modelType = detectModelJsonType(fileName);
                    boolean isSignOrFlag = isSignBoardOrFlagJson(fileName);
                    if (modelType != null || isSignOrFlag) {
                        InputStream is = null;
                        try {
                            is = zip.getInputStream(entry);
                            inspectJsonStream(is, stats, entryPath, modelType, isSignOrFlag, result,
                                    modelOwners, modelTypeMap, modelNameMap, textureOwners, textureRawPathMap);
                        } finally {
                            closeQuietly(is);
                        }
                    }
                } else if (lowerName.endsWith(".png")) {
                    InputStream is = null;
                    try {
                        is = zip.getInputStream(entry);
                        inspectPngStream(is, stats, entryPath, result);
                    } finally {
                        closeQuietly(is);
                    }
                }
            }
        } catch (Throwable t) {
            result.jsonErrors.add(new JsonErrorEntry(stats.packName, "<archive>", "Failed to read archive: " + t.getMessage()));
        } finally {
            if (zip != null) {
                try {
                    zip.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static void scanDirectoryRecursive(File dir, String relPrefix, PackStats stats, ScanResult result,
            Map<String, Set<String>> modelOwners, Map<String, String> modelTypeMap, Map<String, String> modelNameMap,
            Map<String, Set<String>> textureOwners, Map<String, String> textureRawPathMap) {
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File f : files) {
            if (f == null) {
                continue;
            }
            String relPath = relPrefix.isEmpty() ? f.getName() : (relPrefix + "/" + f.getName());
            if (f.isDirectory()) {
                scanDirectoryRecursive(f, relPath, stats, result, modelOwners, modelTypeMap, modelNameMap,
                        textureOwners, textureRawPathMap);
            } else if (f.isFile()) {
                String fileName = f.getName();
                String lowerName = fileName.toLowerCase(Locale.ROOT);
                if (lowerName.endsWith(".json")) {
                    String modelType = detectModelJsonType(fileName);
                    boolean isSignOrFlag = isSignBoardOrFlagJson(fileName);
                    if (modelType != null || isSignOrFlag) {
                        InputStream is = null;
                        try {
                            is = new BufferedInputStream(new FileInputStream(f));
                            inspectJsonStream(is, stats, relPath, modelType, isSignOrFlag, result,
                                    modelOwners, modelTypeMap, modelNameMap, textureOwners, textureRawPathMap);
                        } catch (Throwable t) {
                            result.jsonErrors.add(new JsonErrorEntry(stats.packName, relPath, t.getMessage()));
                        } finally {
                            closeQuietly(is);
                        }
                    }
                } else if (lowerName.endsWith(".png")) {
                    InputStream is = null;
                    try {
                        is = new BufferedInputStream(new FileInputStream(f), 64);
                        inspectPngStream(is, stats, relPath, result);
                    } catch (Throwable ignored) {
                    } finally {
                        closeQuietly(is);
                    }
                }
            }
        }
    }

    private static void inspectJsonStream(InputStream is, PackStats stats, String entryPath, String modelType,
            boolean isSignOrFlag, ScanResult result,
            Map<String, Set<String>> modelOwners, Map<String, String> modelTypeMap, Map<String, String> modelNameMap,
            Map<String, Set<String>> textureOwners, Map<String, String> textureRawPathMap) {
        try {
            JsonElement elem = new JsonParser().parse(new InputStreamReader(is, StandardCharsets.UTF_8));
            if (elem == null || !elem.isJsonObject()) {
                return;
            }
            JsonObject obj = elem.getAsJsonObject();

            if (modelType != null) {
                stats.modelCount++;
                String modelName = extractModelName(obj);
                if (modelName != null && !modelName.isEmpty()) {
                    String key = modelType + "|" + modelName;
                    Set<String> owners = modelOwners.get(key);
                    if (owners == null) {
                        owners = new LinkedHashSet<String>();
                        modelOwners.put(key, owners);
                        modelTypeMap.put(key, modelType);
                        modelNameMap.put(key, modelName);
                    }
                    owners.add(stats.packName);
                }
            }

            if (isSignOrFlag) {
                stats.modelCount++;
                String tex = extractStringField(obj, "texture");
                if (tex != null && !tex.isEmpty()) {
                    String norm = tex.trim().toLowerCase(Locale.ROOT);
                    Set<String> owners = textureOwners.get(norm);
                    if (owners == null) {
                        owners = new LinkedHashSet<String>();
                        textureOwners.put(norm, owners);
                        textureRawPathMap.put(norm, tex.trim());
                    }
                    owners.add(stats.packName);
                }
            }
        } catch (Throwable t) {
            stats.hasJsonError = true;
            String msg = t.getMessage();
            if (msg == null || msg.isEmpty()) {
                msg = t.getClass().getSimpleName();
            }
            result.jsonErrors.add(new JsonErrorEntry(stats.packName, entryPath, msg));
        }
    }

    private static void inspectPngStream(InputStream is, PackStats stats, String entryPath, ScanResult result) {
        try {
            byte[] header = new byte[24];
            int totalRead = 0;
            while (totalRead < 24) {
                int r = is.read(header, totalRead, 24 - totalRead);
                if (r < 0) {
                    return;
                }
                totalRead += r;
            }
            for (int i = 0; i < 8; i++) {
                if (header[i] != PNG_SIGNATURE[i]) {
                    return;
                }
            }
            // IHDR chunk tag at bytes 12..15
            if (header[12] != 'I' || header[13] != 'H' || header[14] != 'D' || header[15] != 'R') {
                return;
            }
            int width = ((header[16] & 0xFF) << 24)
                    | ((header[17] & 0xFF) << 16)
                    | ((header[18] & 0xFF) << 8)
                    | (header[19] & 0xFF);
            int height = ((header[20] & 0xFF) << 24)
                    | ((header[21] & 0xFF) << 16)
                    | ((header[22] & 0xFF) << 8)
                    | (header[23] & 0xFF);
            if (width <= 0 || height <= 0 || width > 65536 || height > 65536) {
                return;
            }
            stats.pngCount++;
            long vramBytes = (long) Math.ceil((double) width * (double) height * 4.0D * 1.33D);
            stats.estimatedVramBytes += vramBytes;

            if (width >= LARGE_TEXTURE_WARN_PX || height >= LARGE_TEXTURE_WARN_PX) {
                boolean severe = (width >= LARGE_TEXTURE_SEVERE_PX || height >= LARGE_TEXTURE_SEVERE_PX);
                result.largeTextures.add(new LargeTextureEntry(stats.packName, entryPath, width, height, vramBytes, severe));
            }
        } catch (Throwable ignored) {
        }
    }

    private static String detectModelJsonType(String fileName) {
        for (String prefix : MODEL_JSON_PREFIXES) {
            if (fileName.startsWith(prefix)) {
                return prefix.substring(0, prefix.length() - 1);
            }
        }
        return null;
    }

    private static boolean isSignBoardOrFlagJson(String fileName) {
        return fileName.startsWith("SignBoard_") || fileName.startsWith("Flag_")
                || fileName.startsWith("RRS_") || fileName.startsWith("ModelSignBoard_");
    }

    private static String extractModelName(JsonObject obj) {
        for (String key : MODEL_NAME_KEYS) {
            String val = extractStringField(obj, key);
            if (val != null && !val.isEmpty()) {
                return val;
            }
        }
        return null;
    }

    private static String extractStringField(JsonObject obj, String key) {
        JsonElement e = obj.get(key);
        if (e != null && e.isJsonPrimitive()) {
            try {
                return e.getAsString();
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static String extractFileName(String path) {
        int idx = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        return idx >= 0 ? path.substring(idx + 1) : path;
    }

    private static long computeDirectoryDiskSize(File dir) {
        long total = 0L;
        File[] files = dir.listFiles();
        if (files == null) {
            return 0L;
        }
        for (File f : files) {
            if (f.isDirectory()) {
                total += computeDirectoryDiskSize(f);
            } else if (f.isFile()) {
                total += f.length();
            }
        }
        return total;
    }

    public static File resolveGameRootDirectory() {
        try {
            if (FMLCommonHandler.instance().getSide() == Side.CLIENT) {
                File clientDir = getClientMcDataDir();
                if (clientDir != null) {
                    return clientDir;
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            MinecraftServer server = MinecraftServer.getServer();
            if (server != null) {
                File f = server.getFile(".");
                if (f != null) {
                    return f;
                }
            }
        } catch (Throwable ignored) {
        }
        return new File(".");
    }

    @SideOnly(Side.CLIENT)
    private static File getClientMcDataDir() {
        Minecraft mc = Minecraft.getMinecraft();
        return mc != null ? mc.mcDataDir : null;
    }

    private static void closeQuietly(InputStream is) {
        if (is != null) {
            try {
                is.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static void sendLang(ICommandSender sender, String key, EnumChatFormatting color) {
        if (sender == null) {
            return;
        }
        ChatComponentText root = new ChatComponentText("[CrossTie] ");
        root.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.DARK_AQUA));
        ChatComponentTranslation body = new ChatComponentTranslation(key);
        body.setChatStyle(new ChatStyle().setColor(color));
        root.appendSibling(body);
        sender.addChatMessage(root);
    }

    private static void sendText(ICommandSender sender, String text, EnumChatFormatting color) {
        if (sender == null) {
            return;
        }
        ChatComponentText root = new ChatComponentText("[CrossTie] ");
        root.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.DARK_AQUA));
        ChatComponentText body = new ChatComponentText(text);
        body.setChatStyle(new ChatStyle().setColor(color));
        root.appendSibling(body);
        sender.addChatMessage(root);
    }

    // ---- Result DTOs ----

    public static final class ScanResult {
        public String modsDirPath = "";
        public long elapsedMs = 0L;
        public int totalPacks = 0;
        public int totalModels = 0;
        public int totalPngs = 0;
        public long totalEstimatedVramBytes = 0L;
        public final List<DuplicateModelEntry> duplicateModels = new ArrayList<DuplicateModelEntry>();
        public final List<DuplicateTextureEntry> duplicateTextures = new ArrayList<DuplicateTextureEntry>();
        public final List<JsonErrorEntry> jsonErrors = new ArrayList<JsonErrorEntry>();
        public final List<LargeTextureEntry> largeTextures = new ArrayList<LargeTextureEntry>();
        public final List<PackStats> packStats = new ArrayList<PackStats>();
    }

    public static final class DuplicateModelEntry {
        public final String modelType;
        public final String modelName;
        public final List<String> packs;

        public DuplicateModelEntry(String modelType, String modelName, List<String> packs) {
            this.modelType = modelType;
            this.modelName = modelName;
            this.packs = packs;
        }
    }

    public static final class DuplicateTextureEntry {
        public final String texturePath;
        public final List<String> packs;

        public DuplicateTextureEntry(String texturePath, List<String> packs) {
            this.texturePath = texturePath;
            this.packs = packs;
        }
    }

    public static final class JsonErrorEntry {
        public final String packName;
        public final String entryPath;
        public final String errorMessage;

        public JsonErrorEntry(String packName, String entryPath, String errorMessage) {
            this.packName = packName;
            this.entryPath = entryPath;
            this.errorMessage = errorMessage;
        }
    }

    public static final class LargeTextureEntry {
        public final String packName;
        public final String entryPath;
        public final int width;
        public final int height;
        public final long estimatedVramBytes;
        public final boolean severe;

        public LargeTextureEntry(String packName, String entryPath, int width, int height,
                long estimatedVramBytes, boolean severe) {
            this.packName = packName;
            this.entryPath = entryPath;
            this.width = width;
            this.height = height;
            this.estimatedVramBytes = estimatedVramBytes;
            this.severe = severe;
        }
    }

    public static final class PackStats {
        public final String packName;
        public final long diskSizeBytes;
        public int modelCount = 0;
        public int pngCount = 0;
        public long estimatedVramBytes = 0L;
        public boolean hasJsonError = false;

        public PackStats(String packName, long diskSizeBytes) {
            this.packName = packName;
            this.diskSizeBytes = diskSizeBytes;
        }

        public boolean hasModelPackContent() {
            return modelCount > 0 || hasJsonError;
        }
    }
}
