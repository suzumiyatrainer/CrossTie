package net.suzumiya.crosstie.client;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.suzumiya.crosstie.CrossTieConfig;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * P3-2: Angelica の GLSM 内部状態キャッシュを GL コールゼロ・{@code rejectExitCapture()} ゼロで
 * 安全に照会するヘルパ。Angelica 2.2.30〜2.2.50 および 2.2.51〜2.3.1 の双方に対応する。
 *
 * <p>※ {@code GLSMTexEnvGen.glGetTexEnvi()} は内部で {@code rejectExitCapture()} を呼ぶため絶対に使用しない。</p>
 */
@SideOnly(Side.CLIENT)
public final class CrossTieAngelicaStateHelper {

    private static volatile boolean initialized = false;
    private static volatile boolean available = false;

    private static Method isCachingEnabledMethod;
    private static Method getActiveTextureUnitMethod;
    private static Method getTexturesMethod;
    private static Method getTextureUnitStatesMethod;
    private static Method getTextureUnitBindingsMethod;
    private static Method isEnabledMethod;
    private static Method getBindingMethod;
    private static Method getTexEnvStateMethod;
    private static Field texEnvModeField;

    private CrossTieAngelicaStateHelper() {
    }

    private static void ensureInit() {
        if (initialized) {
            return;
        }
        synchronized (CrossTieAngelicaStateHelper.class) {
            if (initialized) {
                return;
            }
            try {
                Class<?> glsmClass = Class.forName("com.gtnewhorizons.angelica.glsm.GLStateManager");
                isCachingEnabledMethod = glsmClass.getMethod("isCachingEnabled");

                // 2.2.51+ / 2.3.1 は GLSMTextures、2.2.30〜2.2.50 は GLStateManager
                Method activeUnit = null;
                Method textures = null;
                try {
                    Class<?> glsmTexturesClass = Class.forName("com.gtnewhorizons.angelica.glsm.GLSMTextures");
                    activeUnit = glsmTexturesClass.getMethod("getActiveTextureUnit");
                    textures = glsmTexturesClass.getMethod("getTextures");
                } catch (Throwable ignored) {
                }
                if (activeUnit == null || textures == null) {
                    activeUnit = glsmClass.getMethod("getActiveTextureUnit");
                    textures = glsmClass.getMethod("getTextures");
                }
                getActiveTextureUnitMethod = activeUnit;
                getTexturesMethod = textures;

                Class<?> texArrayClass = textures.getReturnType();
                getTextureUnitStatesMethod = texArrayClass.getMethod("getTextureUnitStates", int.class);
                getTextureUnitBindingsMethod = texArrayClass.getMethod("getTextureUnitBindings", int.class);
                isEnabledMethod = getTextureUnitStatesMethod.getReturnType().getMethod("isEnabled");
                getBindingMethod = getTextureUnitBindingsMethod.getReturnType().getMethod("getBinding");

                try {
                    getTexEnvStateMethod = texArrayClass.getMethod("getTexEnvState", int.class);
                    texEnvModeField = getTexEnvStateMethod.getReturnType().getField("mode");
                } catch (Throwable ignored) {
                    getTexEnvStateMethod = null;
                    texEnvModeField = null;
                }

                available = true;
            } catch (Throwable ignored) {
                available = false;
            } finally {
                initialized = true;
            }
        }
    }

    /**
     * 現在ユニット 0 がアクティブかつユニット 1（ライトマップ）がすでに有効＆バインド済みかを返す。
     * {@code true} の場合、{@code EntityRenderer#enableLightmap} をスキップしても完全に安全。
     */
    public static boolean isLightmapAlreadyEnabled() {
        if (!CrossTieConfig.enableAngelicaBatchGuardFix) {
            return false;
        }
        ensureInit();
        if (!available) {
            return false;
        }
        try {
            if (!Boolean.TRUE.equals(isCachingEnabledMethod.invoke(null))) {
                return false;
            }
            int activeUnit = ((Integer) getActiveTextureUnitMethod.invoke(null)).intValue();
            if (activeUnit != 0) {
                return false;
            }
            Object textures = getTexturesMethod.invoke(null);
            if (textures == null) {
                return false;
            }
            Object unit1State = getTextureUnitStatesMethod.invoke(textures, Integer.valueOf(1));
            if (unit1State == null || !Boolean.TRUE.equals(isEnabledMethod.invoke(unit1State))) {
                return false;
            }
            Object unit1Binding = getTextureUnitBindingsMethod.invoke(textures, Integer.valueOf(1));
            if (unit1Binding == null) {
                return false;
            }
            return ((Integer) getBindingMethod.invoke(unit1Binding)).intValue() != 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * 現在のアクティブユニットの {@code GL_TEXTURE_ENV_MODE} がすでに期待値と一致しているかを返す。
     */
    public static boolean isTexEnvModeAlready(int expectedMode) {
        if (!CrossTieConfig.enableAngelicaBatchGuardFix) {
            return false;
        }
        ensureInit();
        if (!available || getTexEnvStateMethod == null || texEnvModeField == null) {
            return false;
        }
        try {
            if (!Boolean.TRUE.equals(isCachingEnabledMethod.invoke(null))) {
                return false;
            }
            int activeUnit = ((Integer) getActiveTextureUnitMethod.invoke(null)).intValue();
            Object textures = getTexturesMethod.invoke(null);
            if (textures == null) {
                return false;
            }
            Object texEnvState = getTexEnvStateMethod.invoke(textures, Integer.valueOf(activeUnit));
            if (texEnvState == null) {
                return false;
            }
            return texEnvModeField.getInt(texEnvState) == expectedMode;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
