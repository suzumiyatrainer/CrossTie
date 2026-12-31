package net.suzumiya.crosstie.compat.angelica;

import com.gtnewhorizons.angelica.glsm.DisplayListManager;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Angelica 2.2.x+ 環境で VariableColorLight (BBCL) のシェーダー uniform アップロードを
 * 動作させるためのクライアント専用互換ブリッジ。
 *
 * <p>VariableColorLight の {@code ShaderBindTransformer} は
 * {@code net.coderbot.iris.gl.program.Program#use()} 内の
 * {@code GLStateManager.glUseProgram(I)V} を探してフックを注入するが、
 * Angelica 2.2.30+ / 2.2.61 では {@code bindManaged(getGlId())} 経由
 * （内部で {@code GLSMPrograms.glUseProgram(int)}）へリファクタリングされているため
 * BBCL 側のフックが失敗する。
 *
 * <p>このブリッジは {@code Program#use()} 内の Mixin から呼び出され、
 * {@code jp.example.variablecolorlight.ShaderLightRegistry.onProgramBound(int)} を
 * {@link MethodHandle} 経由でボクシング・配列確保なしに呼び出す。
 */
@SideOnly(Side.CLIENT)
public final class VariableColorLightAngelicaBridge {

    private static final String REGISTRY_CLASS_NAME = "jp.example.variablecolorlight.ShaderLightRegistry";
    private static final String CALLBACK_METHOD_NAME = "onProgramBound";

    private static volatile boolean initialized;
    private static volatile boolean available;
    private static MethodHandle onProgramBoundHandle;
    private static boolean displayListCheckAvailable = true;

    private VariableColorLightAngelicaBridge() {
    }

    /**
     * {@code Program#use()} からプログラムバインド完了後に呼び出される。
     *
     * @param programId バインドされた OpenGL プログラム ID
     */
    public static void onProgramBound(int programId) {
        if (programId <= 0) {
            return;
        }
        if (isDisplayListCompileMode()) {
            return;
        }
        if (!initialized) {
            init();
        }
        if (!available) {
            return;
        }
        try {
            onProgramBoundHandle.invokeExact(programId);
        } catch (Throwable t) {
            available = false;
            System.err.println("[CrossTie] Failed to invoke " + REGISTRY_CLASS_NAME + "." + CALLBACK_METHOD_NAME
                    + "(int); disabling Angelica VCL uniform bridge: " + t);
        }
    }

    private static boolean isDisplayListCompileMode() {
        if (!displayListCheckAvailable) {
            return false;
        }
        try {
            return DisplayListManager.getRecordMode() == DisplayListManager.RecordMode.COMPILE;
        } catch (Throwable ignored) {
            displayListCheckAvailable = false;
            return false;
        }
    }

    private static synchronized void init() {
        if (initialized) {
            return;
        }
        try {
            Class<?> registryClass = Class.forName(REGISTRY_CLASS_NAME);
            onProgramBoundHandle = MethodHandles.publicLookup().findStatic(
                    registryClass,
                    CALLBACK_METHOD_NAME,
                    MethodType.methodType(void.class, int.class));
            available = true;
            System.out.println("[CrossTie] Installed Angelica -> VariableColorLight (BBCL) uniform upload bridge.");
        } catch (Throwable t) {
            available = false;
            System.err.println("[CrossTie] Could not resolve " + REGISTRY_CLASS_NAME + "." + CALLBACK_METHOD_NAME
                    + "(int): " + t);
        } finally {
            initialized = true;
        }
    }
}
