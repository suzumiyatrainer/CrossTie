package net.suzumiya.crosstie.mixins.dh;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.suzumiya.crosstie.client.dh.DhRtmEntityProxyRenderer;
import net.suzumiya.crosstie.client.dh.DhRtmProxyRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Distant Horizons (DH) 3.4.x の {@code GlDhMetaRenderer#copyToMcTexture} 直前にフックし、
 * DH 自身のフレームバッファ・深度テクスチャ・射影行列がアクティブな状態で遠景 RTM プロキシを描画する。
 *
 * <p>これにより、クライアント描画距離以遠にある DH の LOD 地形と直接深度テストが行われ、
 * X-Ray（手前 DH ブロック突き抜け）および遠距離 Z ファイティングを根本解消する。</p>
 */
@SideOnly(Side.CLIENT)
@Mixin(targets = "com.seibel.distanthorizons.common.render.openGl.GlDhMetaRenderer", remap = false)
public abstract class GlDhMetaRendererProxyHookMixin {

    @Shadow(remap = false)
    private int activeFramebufferId;

    @Inject(method = "copyToMcTexture", at = @At("HEAD"), require = 0, remap = false)
    private void crosstie$renderFarProxiesInDhFbo(@Coerce Object renderParams, CallbackInfo ci) {
        DhRtmProxyRenderer.INSTANCE.renderInDhPass(renderParams, this.activeFramebufferId);
        DhRtmEntityProxyRenderer.INSTANCE.renderInDhPass(renderParams, this.activeFramebufferId);
    }
}
