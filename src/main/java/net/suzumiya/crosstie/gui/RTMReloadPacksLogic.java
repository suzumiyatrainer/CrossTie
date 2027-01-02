package net.suzumiya.crosstie.gui;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.io.NGTJson;
import jp.ngt.rtm.modelpack.ModelPackLoadThread;
import jp.ngt.rtm.modelpack.ModelPackManager;
import jp.ngt.rtm.modelpack.texture.RRSProperty;
import jp.ngt.rtm.modelpack.texture.TextureManager;
import jp.ngt.rtm.modelpack.texture.TextureManager.TexturePropertyType;
import jp.ngt.rtm.modelpack.texture.TextureProperty;
import net.minecraft.client.Minecraft;
import net.suzumiya.crosstie.CrossTie;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.client.reload.ModelPackReloadTransaction;
import net.suzumiya.crosstie.client.reload.PackFingerprintIndex;
import net.suzumiya.crosstie.client.reload.ReloadCacheInvalidator;
import net.suzumiya.crosstie.client.reload.SmartTextureReloader;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * D-3 / D-6 統合リロードオーケストレータ（Tier 2 差分リロード ＋ Tier 3 トランザクション付き安全フルリロード）。
 */
@SideOnly(Side.CLIENT)
public class RTMReloadPacksLogic {

    public enum ReloadMode {
        NO_CHANGES,
        DIFFERENTIAL,
        FULL
    }

    public static volatile String currentCacheMessage = null;
    public static volatile ReloadMode lastReloadMode = ReloadMode.FULL;
    public static volatile int lastChangedPackCount = 0;
    public static volatile int lastReloadedModelCount = 0;
    public static volatile long lastElapsedMs = 0L;
    public static volatile boolean lastReloadFailed = false;

    private static volatile ModelPackReloadTransaction activeTransaction = null;
    private static volatile Set<String> pendingDiffTexturePaths = null;
    private static volatile boolean pendingFullTextureReload = false;

    public static Thread reloadPacks() {
        return reloadPacks(false);
    }

    public static Thread reloadPacks(final boolean forceFull) {
        currentCacheMessage = null;
        lastReloadFailed = false;
        lastReloadedModelCount = 0;
        lastElapsedMs = 0L;
        pendingDiffTexturePaths = null;
        pendingFullTextureReload = false;

        Thread wrapperThread = new Thread(() -> {
            long startNs = System.nanoTime();
            ModelPackReloadTransaction tx = new ModelPackReloadTransaction();
            activeTransaction = tx;

            try {
                PackFingerprintIndex.DiffResult diff = PackFingerprintIndex.computeDiff();

                // 変更 0 件かつ強制フルでなければ即完了（0.1 秒未満）
                if (!forceFull && CrossTieConfig.preferDifferentialPackReload
                        && diff.hasBaseline && !diff.hasAnyChanges()) {
                    lastReloadMode = ReloadMode.NO_CHANGES;
                    lastChangedPackCount = 0;
                    lastElapsedMs = Math.max(1L, (System.nanoTime() - startNs) / 1_000_000L);
                    CrossTie.LOGGER.info("[UnifiedReload] No changed model packs detected ({} ms).", lastElapsedMs);
                    return;
                }

                // Tier 2: 差分パックリロード（変更・追加のみ＆少数パック）
                if (!forceFull && CrossTieConfig.preferDifferentialPackReload && !diff.requiresFullReload()) {
                    List<File> changedFiles = diff.getChangedFiles();
                    lastReloadMode = ReloadMode.DIFFERENTIAL;
                    lastChangedPackCount = changedFiles.size();
                    CrossTie.LOGGER.info("[UnifiedReload] Starting Tier 2 differential reload for {} pack(s).",
                            changedFiles.size());

                    tx.begin();
                    if (runDifferentialReload(changedFiles)) {
                        PackFingerprintIndex.applySnapshot(diff.latestSnapshot);
                        lastElapsedMs = Math.max(1L, (System.nanoTime() - startNs) / 1_000_000L);
                        CrossTie.LOGGER.info("[UnifiedReload] Tier 2 differential reload finished ({} models, {} ms).",
                                lastReloadedModelCount, lastElapsedMs);
                        return;
                    }
                    // 差分リロードでフォールバックが必要な場合はトランザクションを戻して Tier 3 へ
                    CrossTie.LOGGER.warn("[UnifiedReload] Falling back from Tier 2 to Tier 3 full reload.");
                }

                // Tier 3: トランザクション保護付き安全フルリロード
                lastReloadMode = ReloadMode.FULL;
                lastChangedPackCount = diff.hasBaseline ? diff.changedCount() : -1;
                pendingFullTextureReload = true;

                currentCacheMessage = "crosstie.gui.reloadPacks.clearing_caches";
                if (!tx.isActive()) {
                    tx.begin();
                }

                // CrossTie / DH / KaizPatchX キャッシュを一元無効化
                ReloadCacheInvalidator.invalidateAllForFullReload();

                ModelPackReloadTransaction.clearNestedMapField(ModelPackManager.INSTANCE, "allModelSetMap");
                ModelPackReloadTransaction.clearNestedMapField(ModelPackManager.INSTANCE, "smpModelSetMap");
                ModelPackReloadTransaction.clearMapField(ModelPackManager.INSTANCE, "modelFileMap");
                ModelPackReloadTransaction.clearMapField(ModelPackManager.INSTANCE, "modelFileLocks");
                ModelPackReloadTransaction.clearMapField(ModelPackManager.INSTANCE, "resourceMap");
                ModelPackReloadTransaction.clearMapField(ModelPackManager.INSTANCE, "scriptCache");
                ModelPackReloadTransaction.clearNestedMapField(TextureManager.INSTANCE, "allTextureMap");

                currentCacheMessage = "crosstie.gui.reloadPacks.reloading_fileloader";
                reloadFIXFileLoader();

                currentCacheMessage = "crosstie.gui.reloadPacks.recreating_cachedpolygonmodel";
                reloadCachedPolygonModelCaches();

                currentCacheMessage = null;

                int oldLoadSpeed = jp.ngt.rtm.RTMConfig.loadSpeed;
                jp.ngt.rtm.RTMConfig.loadSpeed = 3;
                try {
                    ModelPackLoadThread thread = new ModelPackLoadThread(Side.CLIENT);
                    try {
                        Field displayWindowField = ModelPackLoadThread.class.getDeclaredField("displayWindow");
                        displayWindowField.setAccessible(true);
                        displayWindowField.setBoolean(thread, false);
                    } catch (Throwable ignored) {
                    }
                    thread.start();
                    thread.join();
                } finally {
                    jp.ngt.rtm.RTMConfig.loadSpeed = oldLoadSpeed;
                }

                PackFingerprintIndex.captureBaseline();
                lastElapsedMs = Math.max(1L, (System.nanoTime() - startNs) / 1_000_000L);
                CrossTie.LOGGER.info("[UnifiedReload] Tier 3 full reload completed in {} ms.", lastElapsedMs);
            } catch (Throwable t) {
                lastReloadFailed = true;
                lastElapsedMs = Math.max(1L, (System.nanoTime() - startNs) / 1_000_000L);
                CrossTie.LOGGER.error("[UnifiedReload] Reload failed; will rollback on main thread.", t);
            }
        });
        wrapperThread.setName("CrossTie-UnifiedReload");
        wrapperThread.start();
        return wrapperThread;
    }

    /**
     * メインスレッド確定処理: 成功時はコミット＋差分テクスチャ再アップロード、失敗時は自動ロールバック。
     */
    public static void finishReloadOnMainThread() {
        ModelPackReloadTransaction tx = activeTransaction;
        activeTransaction = null;

        try {
            if (lastReloadFailed) {
                if (tx != null) {
                    tx.rollbackOnMainThread();
                }
                return;
            }

            if (tx != null) {
                tx.commitOnMainThread();
            }

            if (lastReloadMode == ReloadMode.DIFFERENTIAL) {
                Set<String> texPaths = pendingDiffTexturePaths;
                pendingDiffTexturePaths = null;
                if (texPaths != null && !texPaths.isEmpty()) {
                    SmartTextureReloader.reloadMatchingPaths(texPaths);
                }
            } else if (lastReloadMode == ReloadMode.FULL && pendingFullTextureReload) {
                pendingFullTextureReload = false;
                SmartTextureReloader.reloadAllRtmTextures();
            }

            forceUpdateAllEntities();
            CrossTie.LOGGER.info("[UnifiedReload] Main-thread finalize completed (mode={}).", lastReloadMode);
        } catch (Throwable t) {
            CrossTie.LOGGER.error("[UnifiedReload] Failed during main-thread finalize", t);
        }
    }

    private static boolean runDifferentialReload(List<File> changedFiles) {
        try {
            currentCacheMessage = "crosstie.gui.reloadPacks.reloading_fileloader";
            reloadFIXFileLoader();

            List<String> changedScripts = new ArrayList<>();
            List<String> changedModels = new ArrayList<>();
            Set<String> changedTexturePaths = new HashSet<>();
            List<JsonEntry> jsonEntries = new ArrayList<>();
            List<String> rrsPngNames = new ArrayList<>();

            for (int i = 0; i < changedFiles.size(); i++) {
                File pack = changedFiles.get(i);
                if (pack == null || !pack.exists()) {
                    continue;
                }
                if (pack.isFile()) {
                    scanZipPack(pack, changedScripts, changedModels, changedTexturePaths, jsonEntries, rrsPngNames);
                } else if (pack.isDirectory()) {
                    scanDirPack(pack, pack.getAbsolutePath().length(),
                            changedScripts, changedModels, changedTexturePaths, jsonEntries, rrsPngNames, 0);
                }
            }

            ReloadCacheInvalidator.invalidateScripts(changedScripts);
            ReloadCacheInvalidator.invalidateModelFiles(changedModels);

            currentCacheMessage = null;
            int reloadedModels = 0;
            for (int i = 0; i < jsonEntries.size(); i++) {
                JsonEntry je = jsonEntries.get(i);
                String name = je.fileName;
                if (name.startsWith("Model") && name.endsWith(".json")) {
                    String modelType = extractModelType(name);
                    if (modelType != null) {
                        ModelPackManager.INSTANCE.registerModelset(modelType, je.content);
                        reloadedModels++;
                    }
                } else if (name.startsWith("SignBoard") && name.endsWith(".json")) {
                    registerTextureProperty(TexturePropertyType.SignBoard, je.content);
                    reloadedModels++;
                } else if (name.startsWith("Flag_") && name.endsWith(".json")) {
                    registerTextureProperty(TexturePropertyType.Flag, je.content);
                    reloadedModels++;
                }
            }

            for (int i = 0; i < rrsPngNames.size(); i++) {
                registerRrsProperty(rrsPngNames.get(i));
                reloadedModels++;
            }

            lastReloadedModelCount = reloadedModels;
            pendingDiffTexturePaths = changedTexturePaths;
            return true;
        } catch (Throwable t) {
            CrossTie.LOGGER.warn("[UnifiedReload] Tier 2 differential reload encountered error: {}", t.getMessage());
            return false;
        }
    }

    private static String extractModelType(String fileName) {
        int idx = fileName.indexOf('_');
        if (idx <= 5) {
            return null;
        }
        return fileName.substring(0, idx);
    }

    @SuppressWarnings("unchecked")
    private static void registerTextureProperty(TexturePropertyType type, String json) {
        TextureProperty prop = NGTJson.getObjectFromJson(json, type.type);
        if (prop == null) {
            return;
        }
        try {
            Method initMethod = TextureProperty.class.getDeclaredMethod("init");
            initMethod.setAccessible(true);
            initMethod.invoke(prop);
        } catch (Throwable ignored) {
        }
        try {
            Field mapField = TextureManager.class.getDeclaredField("allTextureMap");
            mapField.setAccessible(true);
            Map<TexturePropertyType, Map<String, TextureProperty>> allMap =
                    (Map<TexturePropertyType, Map<String, TextureProperty>>) mapField.get(TextureManager.INSTANCE);
            Map<String, TextureProperty> inner = allMap.get(type);
            if (inner != null && prop.texture != null) {
                inner.put(prop.texture, prop);
            }
        } catch (Throwable ignored) {
        }
    }

    @SuppressWarnings("unchecked")
    private static void registerRrsProperty(String fileName) {
        RRSProperty prop = new RRSProperty(fileName);
        prop.init();
        try {
            Field mapField = TextureManager.class.getDeclaredField("allTextureMap");
            mapField.setAccessible(true);
            Map<TexturePropertyType, Map<String, TextureProperty>> allMap =
                    (Map<TexturePropertyType, Map<String, TextureProperty>>) mapField.get(TextureManager.INSTANCE);
            Map<String, TextureProperty> inner = allMap.get(TexturePropertyType.RRS);
            if (inner != null && prop.texture != null) {
                inner.put(prop.texture, prop);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void scanZipPack(File zipFile, List<String> scripts, List<String> models,
            Set<String> textures, List<JsonEntry> jsons, List<String> rrsNames) throws Exception {
        try (ZipFile zf = new ZipFile(zipFile, StandardCharsets.UTF_8)) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry entry = en.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }
                String path = entry.getName().replace('\\', '/');
                String baseName = baseName(path);
                String low = baseName.toLowerCase(Locale.ROOT);
                if (low.endsWith(".js")) {
                    scripts.add(stripAssetsPrefix(path));
                } else if (low.endsWith(".mqo") || low.endsWith(".obj") || low.endsWith(".ngto") || low.endsWith(".ngtz")) {
                    models.add(stripAssetsPrefix(path));
                } else if (low.endsWith(".png")) {
                    textures.add(SmartTextureReloader.normalize(stripAssetsPrefix(path)));
                    if (baseName.startsWith("rrs_")) {
                        rrsNames.add(baseName);
                    }
                } else if (low.endsWith(".json")
                        && (baseName.startsWith("Model") || baseName.startsWith("SignBoard") || baseName.startsWith("Flag_"))) {
                    try (InputStream is = zf.getInputStream(entry)) {
                        jsons.add(new JsonEntry(baseName, readUtf8(is)));
                    }
                }
            }
        }
    }

    private static void scanDirPack(File dir, int rootLen, List<String> scripts, List<String> models,
            Set<String> textures, List<JsonEntry> jsons, List<String> rrsNames, int depth) throws Exception {
        if (depth > 12) {
            return;
        }
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File c : children) {
            if (c.isDirectory()) {
                scanDirPack(c, rootLen, scripts, models, textures, jsons, rrsNames, depth + 1);
                continue;
            }
            String rel = c.getAbsolutePath();
            if (rel.length() > rootLen) {
                rel = rel.substring(rootLen);
            }
            rel = rel.replace('\\', '/');
            while (rel.startsWith("/")) {
                rel = rel.substring(1);
            }
            String baseName = c.getName();
            String low = baseName.toLowerCase(Locale.ROOT);
            if (low.endsWith(".js")) {
                scripts.add(stripAssetsPrefix(rel));
            } else if (low.endsWith(".mqo") || low.endsWith(".obj") || low.endsWith(".ngto") || low.endsWith(".ngtz")) {
                models.add(stripAssetsPrefix(rel));
            } else if (low.endsWith(".png")) {
                textures.add(SmartTextureReloader.normalize(stripAssetsPrefix(rel)));
                if (baseName.startsWith("rrs_")) {
                    rrsNames.add(baseName);
                }
            } else if (low.endsWith(".json")
                    && (baseName.startsWith("Model") || baseName.startsWith("SignBoard") || baseName.startsWith("Flag_"))) {
                try (InputStream is = new FileInputStream(c)) {
                    jsons.add(new JsonEntry(baseName, readUtf8(is)));
                }
            }
        }
    }

    private static String stripAssetsPrefix(String path) {
        String p = path.replace('\\', '/');
        while (p.startsWith("/")) {
            p = p.substring(1);
        }
        if (p.startsWith("assets/")) {
            int nextSlash = p.indexOf('/', 7);
            if (nextSlash >= 0) {
                return p.substring(nextSlash + 1);
            }
        }
        return p;
    }

    private static String baseName(String path) {
        int slash = path.lastIndexOf('/');
        return slash >= 0 ? path.substring(slash + 1) : path;
    }

    private static String readUtf8(InputStream is) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
            }
        }
        return sb.toString();
    }

    private static void forceUpdateAllEntities() {
        if (Minecraft.getMinecraft().theWorld != null) {
            for (Object obj : Minecraft.getMinecraft().theWorld.loadedEntityList) {
                if (obj instanceof jp.ngt.rtm.entity.train.EntityTrainBase) {
                    try {
                        Method m = jp.ngt.rtm.entity.train.EntityTrainBase.class.getDeclaredMethod("onModelChanged");
                        m.setAccessible(true);
                        m.invoke(obj);
                    } catch (Exception ignored) {
                    }
                } else if (obj instanceof jp.ngt.rtm.entity.vehicle.EntityVehicleBase) {
                    try {
                        Method m = jp.ngt.rtm.entity.vehicle.EntityVehicleBase.class.getDeclaredMethod("onModelChanged");
                        m.setAccessible(true);
                        m.invoke(obj);
                    } catch (Exception ignored) {
                    }
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static void reloadFIXFileLoader() {
        try {
            Class<?> fixFileLoaderClass = Class.forName("jp.kaiz.kaizpatch.fixrtm.modelpack.FIXFileLoader");
            Object instance = fixFileLoaderClass.getField("INSTANCE").get(null);

            try {
                Method getAllModelPacksMethod = fixFileLoaderClass.getMethod("getAllModelPacks");
                Set<?> oldPacks = (Set<?>) getAllModelPacksMethod.invoke(instance);
                for (Object pack : oldPacks) {
                    if (pack.getClass().getSimpleName().equals("ZipModelPack")) {
                        try {
                            Field zipFileField = pack.getClass().getDeclaredField("zipFile");
                            zipFileField.setAccessible(true);
                            Object zipFile = zipFileField.get(pack);
                            if (zipFile instanceof ZipFile) {
                                ((ZipFile) zipFile).close();
                            }
                        } catch (Exception ignored) {
                        }
                    }
                }
            } catch (Exception e) {
                CrossTie.LOGGER.warn("Could not close old FIXFileLoader zip files", e);
            }

            Method getFilesMethod = fixFileLoaderClass.getMethod("getFiles");
            List<File> files = (List<File>) getFilesMethod.invoke(instance);

            Method loadModelPackMethod = fixFileLoaderClass.getDeclaredMethod("loadModelPack", File.class);
            loadModelPackMethod.setAccessible(true);

            Map<String, Set<Object>> newPacks = new HashMap<>();
            Set<Object> newAllModelPacks = new HashSet<>();

            for (File file : files) {
                try {
                    Object pack = loadModelPackMethod.invoke(instance, file);
                    if (pack != null) {
                        Method getDomainsMethod = pack.getClass().getMethod("getDomains");
                        getDomainsMethod.setAccessible(true);
                        Set<String> domains = (Set<String>) getDomainsMethod.invoke(pack);
                        for (String domain : domains) {
                            newPacks.computeIfAbsent(domain, k -> new HashSet<>()).add(pack);
                        }
                        newAllModelPacks.add(pack);
                    }
                } catch (Exception e) {
                    CrossTie.LOGGER.warn("Failed to process FIXModelPack for file: " + file, e);
                }
            }

            for (Field field : fixFileLoaderClass.getDeclaredFields()) {
                if (field.getName().equals("packs") && Map.class.isAssignableFrom(field.getType())) {
                    field.setAccessible(true);
                    Map<Object, Object> existingPacks = (Map<Object, Object>) field.get(null);
                    existingPacks.clear();
                    existingPacks.putAll(newPacks);
                } else if (field.getName().equals("allModelPacks") && Set.class.isAssignableFrom(field.getType())) {
                    field.setAccessible(true);
                    Set<Object> existingAllPacks = (Set<Object>) field.get(null);
                    existingAllPacks.clear();
                    existingAllPacks.addAll(newAllModelPacks);
                } else if (field.getName().equals("ignoreCaseMap") && Map.class.isAssignableFrom(field.getType())) {
                    field.setAccessible(true);
                    Map<String, String> existingIgnoreCaseMap = (Map<String, String>) field.get(null);
                    existingIgnoreCaseMap.clear();
                    for (Object pack : newAllModelPacks) {
                        if (pack.getClass().getSimpleName().equals("ZipModelPack")) {
                            try {
                                Field zipFileField = pack.getClass().getDeclaredField("zipFile");
                                zipFileField.setAccessible(true);
                                Object zipFileObj = zipFileField.get(pack);
                                if (zipFileObj instanceof ZipFile) {
                                    Enumeration<? extends ZipEntry> entries = ((ZipFile) zipFileObj).entries();
                                    while (entries.hasMoreElements()) {
                                        ZipEntry entry = entries.nextElement();
                                        existingIgnoreCaseMap.put(entry.getName().toLowerCase(), entry.getName());
                                    }
                                }
                            } catch (Exception ignored) {
                            }
                        }
                    }
                }
            }
        } catch (ClassNotFoundException ignored) {
        } catch (Exception e) {
            CrossTie.LOGGER.warn("Failed to reload FIXFileLoader.", e);
        }
    }

    @SuppressWarnings("unchecked")
    private static void reloadCachedPolygonModelCaches() {
        try {
            Class<?> cacheClass = Class.forName("jp.kaiz.kaizpatch.fixrtm.caching.ModelPackBasedCache");
            File cacheDir = new File(Minecraft.getMinecraft().mcDataDir, "fixrtm-cache/PolygonModel");
            File scriptedCacheDir = new File(Minecraft.getMinecraft().mcDataDir, "fixrtm-cache/ScriptedPolygonModel");
            Class<?> pairClass = Class.forName("kotlin.Pair");
            java.lang.reflect.Constructor<?> cacheConstructor = cacheClass.getConstructors()[0];
            Object pairArray = java.lang.reflect.Array.newInstance(pairClass, 1);
            Class<?> serializerObjClass = Class.forName("jp.kaiz.kaizpatch.fixrtm.model.CachedPolygonModel$Serializer");
            Field serializerInstanceField = serializerObjClass.getDeclaredField("INSTANCE");
            serializerInstanceField.setAccessible(true);
            Object serializerInstance = serializerInstanceField.get(null);

            java.lang.reflect.Constructor<?> pairConstructor = pairClass.getConstructor(Object.class, Object.class);
            Object pairInstance = pairConstructor.newInstance(0, serializerInstance);
            java.lang.reflect.Array.set(pairArray, 0, pairInstance);

            Object newCache = cacheConstructor.newInstance(cacheDir, pairArray);
            Object newScriptedCache = cacheConstructor.newInstance(scriptedCacheDir, pairArray);

            Class<?> cachedPolyClass = Class.forName("jp.kaiz.kaizpatch.fixrtm.model.CachedPolygonModel");
            Field cachesMapField = cacheClass.getDeclaredField("caches");
            cachesMapField.setAccessible(true);

            for (Field field : cachedPolyClass.getDeclaredFields()) {
                if (field.getName().equals("cache")) {
                    field.setAccessible(true);
                    Object oldCache = field.get(null);
                    Map<Object, Object> oldCachesMap = (Map<Object, Object>) cachesMapField.get(oldCache);
                    Map<Object, Object> newMap = (Map<Object, Object>) cachesMapField.get(newCache);
                    oldCachesMap.clear();
                    oldCachesMap.putAll(newMap);
                } else if (field.getName().equals("scriptedCache")) {
                    field.setAccessible(true);
                    Object oldScriptedCache = field.get(null);
                    Map<Object, Object> oldScriptedCachesMap = (Map<Object, Object>) cachesMapField.get(oldScriptedCache);
                    Map<Object, Object> newScriptedMap = (Map<Object, Object>) cachesMapField.get(newScriptedCache);
                    oldScriptedCachesMap.clear();
                    oldScriptedCachesMap.putAll(newScriptedMap);
                }
            }
            ReloadCacheInvalidator.clearKaizPatchPolygonCache();
        } catch (Throwable e) {
            CrossTie.LOGGER.warn("Failed to recreate CachedPolygonModel caches.", e);
        }
    }

    private static final class JsonEntry {
        final String fileName;
        final String content;

        JsonEntry(String fileName, String content) {
            this.fileName = fileName;
            this.content = content;
        }
    }
}
