package net.suzumiya.crosstie.mixins.ngtlib;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.renderer.DisplayList;
import jp.ngt.ngtlib.renderer.GLHelper;
import net.suzumiya.crosstie.client.CrossTieRailLodContext;
import net.suzumiya.crosstie.utils.CrossTieDiagnostics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * レール動的出力リプレイキャッシュ（案A）のキャプチャ中に、スクリプトが内部で
 * {@link GLHelper#startCompile(DisplayList)} を入れ子呼び出しした場合の保護 Mixin。
 *
 * <p>{@code GLHelper.LOCKER} は非再入ロックのため、{@code LOCKER.lock()} に到達すると
 * 同一クライアントスレッドで永久デッドロックする。HEAD で即座に直前生成リストを解放して
 * 専用例外 {@link CrossTieRailLodContext#NESTED_COMPILE_ABORT} を送出し、
 * キャプチャ側で安全にライブ実行へフォールバックさせる。</p>
 */
@SideOnly(Side.CLIENT)
@Mixin(value = GLHelper.class, remap = false)
public abstract class GLHelperNestedCompileGuardMixin {

    @Inject(method = "startCompile", at = @At("HEAD"), remap = false)
    private static void crosstie$abortNestedCompileDuringRailLodCapture(DisplayList par1, CallbackInfo ci) {
        if (CrossTieRailLodContext.isDynamicCaptureActive()) {
            if (par1 != null) {
                GLHelper.deleteGLList(par1);
            }
            if (CrossTieDiagnostics.isRailCompileDiagEnabled()) {
                CrossTieDiagnostics.railLodNestedAborts.incrementAndGet();
            }
            throw CrossTieRailLodContext.NESTED_COMPILE_ABORT;
        }
    }
}
