package net.suzumiya.crosstie.client.reload;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.rtm.modelpack.ModelPackManager;
import jp.ngt.rtm.modelpack.texture.TextureManager;
import net.suzumiya.crosstie.CrossTie;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * D-3 / D-6 共通基盤: モデルパック再読み込みのトランザクション保護（スナップショット退避・
 * 原子的切替・失敗時自動ロールバック・旧マップ即時解放によるヒープリーク根治）。
 */
@SideOnly(Side.CLIENT)
public final class ModelPackReloadTransaction {

    private boolean active = false;

    public void begin() {
        if (this.active) {
            return;
        }
        this.active = true;

        // ModelPackManager の全マップ（dummyMap 含む）を退避
        setField(ModelPackManager.INSTANCE, "crosstie$oldAllModelSetMap",
                cloneNestedMap(ModelPackManager.INSTANCE, "allModelSetMap"));
        setField(ModelPackManager.INSTANCE, "crosstie$oldSmpModelSetMap",
                cloneNestedMap(ModelPackManager.INSTANCE, "smpModelSetMap"));
        setField(ModelPackManager.INSTANCE, "crosstie$oldDummyMap",
                cloneMap(ModelPackManager.INSTANCE, "dummyMap"));
        setField(ModelPackManager.INSTANCE, "crosstie$oldModelFileMap",
                cloneMap(ModelPackManager.INSTANCE, "modelFileMap"));
        setField(ModelPackManager.INSTANCE, "crosstie$oldResourceMap",
                cloneNestedMap(ModelPackManager.INSTANCE, "resourceMap"));
        setField(ModelPackManager.INSTANCE, "crosstie$oldScriptCache",
                cloneMap(ModelPackManager.INSTANCE, "scriptCache"));

        setField(ModelPackManager.INSTANCE, "crosstie$isReloading", Boolean.TRUE);

        // TextureManager のマップも退避
        setField(TextureManager.INSTANCE, "crosstie$oldAllTextureMap",
                cloneNestedMap(TextureManager.INSTANCE, "allTextureMap"));
        setField(TextureManager.INSTANCE, "crosstie$isReloading", Boolean.TRUE);
    }

    /**
     * 成功確定（メインスレッド）: 新マップへ原子的切替し、退避していた旧マップを即時解放してメモリリークを根治する。
     */
    public void commitOnMainThread() {
        if (!this.active) {
            return;
        }
        try {
            setField(ModelPackManager.INSTANCE, "crosstie$isReloading", Boolean.FALSE);
            setField(TextureManager.INSTANCE, "crosstie$isReloading", Boolean.FALSE);
        } finally {
            clearBackupMaps();
            this.active = false;
        }
    }

    /**
     * 失敗時ロールバック（メインスレッド）: 退避していた旧マップを本体へ完全復元してモデル全消失を防ぐ。
     */
    public void rollbackOnMainThread() {
        if (!this.active) {
            return;
        }
        CrossTie.LOGGER.warn("[ReloadTx] Rolling back ModelPackManager / TextureManager to previous snapshot.");
        try {
            restoreNestedMap(ModelPackManager.INSTANCE, "allModelSetMap", "crosstie$oldAllModelSetMap");
            restoreNestedMap(ModelPackManager.INSTANCE, "smpModelSetMap", "crosstie$oldSmpModelSetMap");
            restoreFlatMap(ModelPackManager.INSTANCE, "dummyMap", "crosstie$oldDummyMap");
            restoreFlatMap(ModelPackManager.INSTANCE, "modelFileMap", "crosstie$oldModelFileMap");
            restoreNestedMap(ModelPackManager.INSTANCE, "resourceMap", "crosstie$oldResourceMap");
            restoreFlatMap(ModelPackManager.INSTANCE, "scriptCache", "crosstie$oldScriptCache");
            restoreNestedMap(TextureManager.INSTANCE, "allTextureMap", "crosstie$oldAllTextureMap");
        } catch (Throwable t) {
            CrossTie.LOGGER.error("[ReloadTx] Rollback encountered an error", t);
        } finally {
            setField(ModelPackManager.INSTANCE, "crosstie$isReloading", Boolean.FALSE);
            setField(TextureManager.INSTANCE, "crosstie$isReloading", Boolean.FALSE);
            clearBackupMaps();
            this.active = false;
        }
    }

    public boolean isActive() {
        return this.active;
    }

    private static void clearBackupMaps() {
        clearMapField(ModelPackManager.INSTANCE, "crosstie$oldAllModelSetMap");
        clearMapField(ModelPackManager.INSTANCE, "crosstie$oldSmpModelSetMap");
        clearMapField(ModelPackManager.INSTANCE, "crosstie$oldDummyMap");
        clearMapField(ModelPackManager.INSTANCE, "crosstie$oldModelFileMap");
        clearMapField(ModelPackManager.INSTANCE, "crosstie$oldResourceMap");
        clearMapField(ModelPackManager.INSTANCE, "crosstie$oldScriptCache");
        clearMapField(TextureManager.INSTANCE, "crosstie$oldAllTextureMap");
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    private static void restoreFlatMap(Object instance, String targetField, String backupField) {
        Object backupObj = getField(instance, backupField);
        Object targetObj = getField(instance, targetField);
        if (backupObj instanceof Map && targetObj instanceof Map) {
            Map target = (Map) targetObj;
            target.clear();
            target.putAll((Map) backupObj);
        }
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    private static void restoreNestedMap(Object instance, String targetField, String backupField) {
        Object backupObj = getField(instance, backupField);
        Object targetObj = getField(instance, targetField);
        if (backupObj instanceof Map && targetObj instanceof Map) {
            Map target = (Map) targetObj;
            Map backup = (Map) backupObj;
            target.clear();
            for (Object eObj : backup.entrySet()) {
                Map.Entry entry = (Map.Entry) eObj;
                if (entry.getValue() instanceof Map) {
                    target.put(entry.getKey(), new ConcurrentHashMap((Map) entry.getValue()));
                }
            }
        }
    }

    public static Map<Object, Object> cloneMap(Object instance, String fieldName) {
        Object value = getField(instance, fieldName);
        if (value instanceof Map) {
            return new ConcurrentHashMap<>((Map<?, ?>) value);
        }
        return new ConcurrentHashMap<>();
    }

    public static Map<Object, Map<Object, Object>> cloneNestedMap(Object instance, String fieldName) {
        Map<Object, Map<Object, Object>> result = new ConcurrentHashMap<>();
        Object value = getField(instance, fieldName);
        if (value instanceof Map) {
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                if (entry.getValue() instanceof Map) {
                    result.put(entry.getKey(), new ConcurrentHashMap<>((Map<?, ?>) entry.getValue()));
                }
            }
        }
        return result;
    }

    public static void clearMapField(Object instance, String fieldName) {
        Object value = getField(instance, fieldName);
        if (value instanceof Map) {
            ((Map<?, ?>) value).clear();
        }
    }

    public static void clearNestedMapField(Object instance, String fieldName) {
        Object value = getField(instance, fieldName);
        if (value instanceof Map) {
            for (Object inner : ((Map<?, ?>) value).values()) {
                if (inner instanceof Map) {
                    ((Map<?, ?>) inner).clear();
                }
            }
        }
    }

    private static Object getField(Object instance, String fieldName) {
        try {
            Field f = instance.getClass().getDeclaredField(fieldName);
            f.setAccessible(true);
            return f.get(instance);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void setField(Object instance, String fieldName, Object value) {
        try {
            Field f = instance.getClass().getDeclaredField(fieldName);
            f.setAccessible(true);
            f.set(instance, value);
        } catch (Throwable t) {
            CrossTie.LOGGER.warn("[ReloadTx] Could not set field {}", fieldName, t);
        }
    }
}
