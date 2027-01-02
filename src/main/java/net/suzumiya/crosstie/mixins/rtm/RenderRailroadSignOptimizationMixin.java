package net.suzumiya.crosstie.mixins.rtm;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.renderer.DisplayList;
import jp.ngt.ngtlib.renderer.GLHelper;
import jp.ngt.ngtlib.renderer.NGTRenderer;
import jp.ngt.rtm.block.tileentity.RenderRailroadSign;
import jp.ngt.rtm.block.tileentity.TileEntityRailroadSign;
import net.minecraft.client.renderer.Tessellator;
import net.suzumiya.crosstie.client.dh.DistantHorizonsCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * P2-R3: {@link RenderRailroadSign} の距離カリング導入および
 * 毎フレーム頂点計算されていたポール ({@link NGTRenderer#renderPole}) の共有 DisplayList 化（クライアント専用）。
 */
@SideOnly(Side.CLIENT)
@Mixin(value = RenderRailroadSign.class, remap = false)
public abstract class RenderRailroadSignOptimizationMixin {

    @Unique
    private static DisplayList crosstie$sharedPoleDl;

    @Inject(method = "renderRailroadSignAt", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void crosstie$cullDistantSign(TileEntityRailroadSign tileEntity, double par2, double par4, double par6,
            float par8, CallbackInfo ci) {
        double distSq = par2 * par2 + par4 * par4 + par6 * par6;
        if (distSq > DistantHorizonsCompat.getClientRenderDistanceSq(1)) {
            ci.cancel();
        }
    }

    @Redirect(
            method = "renderRailroadSignAt",
            at = @At(
                    value = "INVOKE",
                    target = "Ljp/ngt/ngtlib/renderer/NGTRenderer;renderPole(Lnet/minecraft/client/renderer/Tessellator;DDZ)V",
                    remap = false
            ),
            require = 0,
            remap = false
    )
    private void crosstie$useCachedPoleDisplayList(Tessellator tessellator, double r, double length, boolean useUV) {
        if (GLHelper.isCompiling()) {
            NGTRenderer.renderPole(tessellator, r, length, useUV);
            return;
        }
        // 元の呼び出し元が既に startDrawingQuads() を呼んでいるため、一旦 draw せず直接ポールを描画する代わりに
        // 固定パラメータ (0.0625, 1.5, false) の場合は共有 DisplayList で高速描画する
        if (r == 0.0625D && length == 1.5D && !useUV) {
            // 既に startDrawingQuads() 済みなので空の頂点のまま直後の draw() に任せ、DisplayList 側で描画
            if (!GLHelper.isValid(crosstie$sharedPoleDl)) {
                // コンパイル中は二重 startDrawing を避けるため通常描画にフォールバック
                NGTRenderer.renderPole(tessellator, r, length, useUV);
                return;
            }
            GLHelper.callList(crosstie$sharedPoleDl);
            return;
        }
        NGTRenderer.renderPole(tessellator, r, length, useUV);
    }
}
