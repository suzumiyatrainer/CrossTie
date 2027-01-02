package net.suzumiya.crosstie.client.reload;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.rtm.modelpack.ModelPackManager;
import net.suzumiya.crosstie.CrossTie;
import net.suzumiya.crosstie.client.dh.DhFarEntityManager;
import net.suzumiya.crosstie.client.dh.DhFarLightGlowRenderer;
import net.suzumiya.crosstie.client.dh.DhRtmEntityProxyRenderer;
import net.suzumiya.crosstie.client.weather.VehicleModelHeightMap;
import net.suzumiya.crosstie.modelpack.ModelPackLoadContext;
import net.suzumiya.crosstie.utils.texture.CrossTieTextureOverrideManager;

import java.lang.reflect.Field;
import java.util.Collection;
import java.util.Iterator;
import java.util.Map;

/**
 * D-3 / D-6 共通基盤: CrossTie・RTM・KaizPatchX・DH の各種キャッシュを一元無効化するバス。
 *
 * <p>現行の {@code RTMReloadPacksLogic} で漏れていた CrossTie 独自キャッシュ・DH リソース・
 * スクリプトキャッシュを確実に破棄し、旧モデル残存や VRAM リークを防ぐ。</p>
 */
@SideOnly(Side.CLIENT)
public final class ReloadCacheInvalidator {

    private ReloadCacheInvalidator() {
    }

    /**
     * フルリロード（Tier 3）向け: 全 CrossTie / DH / KaizPatchX キャッシュを一括無効化する。
     */
    public static void invalidateAllForFullReload() {
        safeRun(CrossTieTextureOverrideManager::clearAll);
        safeRun(VehicleModelHeightMap::clearCache);
        safeRun(ModelPackLoadContext::clear);
        safeRun(() -> DhFarEntityManager.INSTANCE.clearAll());
        safeRun(() -> DhRtmEntityProxyRenderer.INSTANCE.clearGlResources());
        safeRun(DhFarLightGlowRenderer::dispose);
        safeRun(net.suzumiya.crosstie.client.script.ScriptInitSafetyAnalyzer::clearCache);
        clearKaizPatchPolygonCache();
    }

    /**
     * 部分リロード（Tier 1 / Tier 2）向け: 指定された JS パスのみ {@code ModelPackManager.scriptCache} から破棄する。
     */
    @SuppressWarnings("unchecked")
    public static int invalidateScripts(Collection<String> scriptPaths) {
        if (scriptPaths == null || scriptPaths.isEmpty()) {
            return 0;
        }
        int removed = 0;
        try {
            Field f = ModelPackManager.class.getDeclaredField("scriptCache");
            f.setAccessible(true);
            Object obj = f.get(ModelPackManager.INSTANCE);
            if (obj instanceof Map) {
                Map<String, String> cache = (Map<String, String>) obj;
                for (String path : scriptPaths) {
                    if (path == null || path.isEmpty()) {
                        continue;
                    }
                    if (cache.remove(path) != null) {
                        removed++;
                    }
                    // ドメイン有無や先頭スラッシュ違いも合わせて掃除
                    String norm = normalizePath(path);
                    for (Iterator<String> it = cache.keySet().iterator(); it.hasNext();) {
                        String key = it.next();
                        if (key != null && normalizePath(key).endsWith(norm)) {
                            it.remove();
                            removed++;
                        }
                    }
                }
            }
        } catch (Throwable t) {
            CrossTie.LOGGER.warn("[ReloadCache] Failed to invalidate scriptCache entries", t);
        }
        safeRun(net.suzumiya.crosstie.client.script.ScriptInitSafetyAnalyzer::clearCache);
        return removed;
    }

    /**
     * 部分リロード（Tier 2）向け: 指定された 3D モデルパス（.mqo / .obj 等）のみ {@code modelFileMap} から破棄する。
     */
    @SuppressWarnings("unchecked")
    public static int invalidateModelFiles(Collection<String> modelPaths) {
        if (modelPaths == null || modelPaths.isEmpty()) {
            return 0;
        }
        int removed = 0;
        try {
            Field f = ModelPackManager.class.getDeclaredField("modelFileMap");
            f.setAccessible(true);
            Object obj = f.get(ModelPackManager.INSTANCE);
            if (obj instanceof Map) {
                Map<String, ?> cache = (Map<String, ?>) obj;
                for (String path : modelPaths) {
                    if (path == null || path.isEmpty()) {
                        continue;
                    }
                    String norm = normalizePath(path);
                    for (Iterator<String> it = cache.keySet().iterator(); it.hasNext();) {
                        String key = it.next();
                        if (key != null && normalizePath(key).endsWith(norm)) {
                            it.remove();
                            removed++;
                        }
                    }
                }
            }
        } catch (Throwable t) {
            CrossTie.LOGGER.warn("[ReloadCache] Failed to invalidate modelFileMap entries", t);
        }
        return removed;
    }

    public static void clearKaizPatchPolygonCache() {
        try {
            Class<?> cachedPolyClass = Class.forName("jp.kaiz.kaizpatch.fixrtm.model.CachedPolygonModel");
            Object instance = cachedPolyClass.getField("INSTANCE").get(null);
            clearMapField(instance, "trackedModels");

            Class<?> lruClass = Class.forName("jp.kaiz.kaizpatch.fixrtm.model.CachedPolygonModel$LoadedModelLru");
            Field lruInstanceField = lruClass.getDeclaredField("INSTANCE");
            lruInstanceField.setAccessible(true);
            Object lruInstance = lruInstanceField.get(null);
            clearMapField(lruInstance, "lru");

            Field totalWeightField = lruClass.getDeclaredField("totalWeight");
            totalWeightField.setAccessible(true);
            totalWeightField.set(lruInstance, 0L);
        } catch (Throwable ignored) {
        }
    }

    private static void clearMapField(Object instance, String fieldName) {
        try {
            Field field = instance.getClass().getDeclaredField(fieldName);
            field.setAccessible(true);
            Object value = field.get(instance);
            if (value instanceof Map) {
                ((Map<?, ?>) value).clear();
            } else if (value instanceof Collection) {
                ((Collection<?>) value).clear();
            }
        } catch (Throwable ignored) {
        }
    }

    private static String normalizePath(String p) {
        String s = p.replace('\\', '/').toLowerCase(java.util.Locale.ROOT);
        while (s.startsWith("/")) {
            s = s.substring(1);
        }
        return s;
    }

    private static void safeRun(Runnable r) {
        try {
            r.run();
        } catch (Throwable ignored) {
        }
    }
}
