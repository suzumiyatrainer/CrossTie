package net.suzumiya.crosstie.client;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Angelica (Iris) の影の描画距離 ({@code IrisVideoSettings.shadowDistance} /
 * {@code getOverriddenShadowDistance}) を安全に取得してキャッシュするヘルパー。
 *
 * <p>
 * 毎 TileEntity 呼び出し時のオーバーヘッドを避けるため、結果は一定間隔 (約 250ms) キャッシュする。
 * Angelica 非導入環境や取得失敗時は呼び出し元のフォールバック距離を返す。
 * </p>
 */
@SideOnly(Side.CLIENT)
public final class AngelicaShadowCompat {

    private static final long CACHE_TTL_NS = 250_000_000L;

    private static boolean initialized = false;
    private static boolean available = false;
    private static Field shadowDistanceField;
    private static Method getOverriddenMethod;

    private static long lastRefreshNs = 0L;
    private static double cachedShadowDistSq = -1.0D;

    private AngelicaShadowCompat() {
    }

    private static void ensureInitialized() {
        if (initialized) {
            return;
        }
        initialized = true;
        try {
            Class<?> settingsClass = Class.forName("net.coderbot.iris.gui.option.IrisVideoSettings");
            shadowDistanceField = settingsClass.getField("shadowDistance");
            getOverriddenMethod = settingsClass.getMethod("getOverriddenShadowDistance", int.class);
            available = true;
        } catch (Throwable ignored) {
            available = false;
        }
    }

    /**
     * Angelica の影の描画距離（ブロック単位の二乗）を返す。
     * 取得できない場合や未設定 ({@code < 0}) の場合は {@code fallbackDistSq} を返す。
     */
    public static double getShadowMaxDistSq(double fallbackDistSq) {
        ensureInitialized();
        if (!available) {
            return fallbackDistSq;
        }

        long now = System.nanoTime();
        if (now - lastRefreshNs >= CACHE_TTL_NS) {
            lastRefreshNs = now;
            cachedShadowDistSq = queryShadowDistSq();
        }

        return (cachedShadowDistSq >= 0.0D) ? cachedShadowDistSq : fallbackDistSq;
    }

    private static double queryShadowDistSq() {
        try {
            int baseChunks = shadowDistanceField.getInt(null);
            int effectiveChunks = ((Integer) getOverriddenMethod.invoke(null, baseChunks)).intValue();
            if (effectiveChunks == 0) {
                return 0.0D;
            }
            if (effectiveChunks > 0) {
                double distBlocks = (double) effectiveChunks * 16.0D;
                return distBlocks * distBlocks;
            }
            // -1 等のパック指定特殊値はフォールバックへ委譲
            return -1.0D;
        } catch (Throwable ignored) {
            return -1.0D;
        }
    }
}
