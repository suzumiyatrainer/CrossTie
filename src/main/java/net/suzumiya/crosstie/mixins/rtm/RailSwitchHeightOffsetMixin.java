package net.suzumiya.crosstie.mixins.rtm;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.rtm.modelpack.modelset.ModelSetRailClient;
import jp.ngt.rtm.rail.TileEntityLargeRailCore;
import jp.ngt.rtm.rail.TileEntityLargeRailSwitchCore;
import jp.ngt.rtm.rail.util.RailPosition;
import jp.ngt.rtm.render.RailPartsRenderer;
import jp.ngt.rtm.render.TileEntityPartsRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 分岐レール（{@link TileEntityLargeRailSwitchCore}）の動的描画で、
 * デフォルト高さ（0.0625）以外に設定されたレールの高さオフセットが欠落する RTM 本体の不具合を修正する。
 *
 * <p>{@code renderStaticParts} / {@code renderStaticPartsGeometry} を使用するレンダラ（RTM 標準
 * {@code DynamicRailPartsRenderer} およびそれを踏襲した外部 JS パック群）に限り、
 * {@code renderRailDynamic} へ渡す {@code y} に静的描画と同じ原点 Y オフセット
 * （{@code rp.posY - rp.blockY - 0.0625D}）を加算する。
 * 自前で絶対高さを計算する自己完結型スクリプト（hi03 等）は静的ジオメトリを使用しないため対象外となる。</p>
 *
 * <p>無効化するには JVM 引数 {@code -Dcrosstie.disableSwitchRailHeightFix=true} を指定する。</p>
 */
@SideOnly(Side.CLIENT)
@Mixin(value = RailPartsRenderer.class, remap = false)
public abstract class RailSwitchHeightOffsetMixin extends TileEntityPartsRenderer<ModelSetRailClient> {

    @Unique
    private static final boolean CROSSTIE$ENABLED =
            !Boolean.getBoolean("crosstie.disableSwitchRailHeightFix");

    @Unique
    private boolean crosstie$usesStaticOrigin;

    @Shadow
    protected abstract void renderRailDynamic(
            TileEntityLargeRailCore tileEntity, double x, double y, double z, float par8);

    @Inject(method = "renderStaticParts", at = @At("HEAD"), require = 0, remap = false)
    private void crosstie$markStaticOriginFromParts(
            TileEntityLargeRailCore tileEntity, double par2, double par4, double par6, CallbackInfo ci) {
        this.crosstie$usesStaticOrigin = true;
    }

    @Inject(method = "renderStaticPartsGeometry", at = @At("HEAD"), require = 0, remap = false)
    private void crosstie$markStaticOriginFromGeometry(
            TileEntityLargeRailCore tileEntity, CallbackInfoReturnable<Boolean> cir) {
        this.crosstie$usesStaticOrigin = true;
    }

    @Redirect(
            method = "renderRail",
            at = @At(
                    value = "INVOKE",
                    target = "Ljp/ngt/rtm/render/RailPartsRenderer;renderRailDynamic(Ljp/ngt/rtm/rail/TileEntityLargeRailCore;DDDF)V"
            ),
            require = 0,
            remap = false
    )
    private void crosstie$offsetSwitchRailDynamicY(
            RailPartsRenderer instance,
            TileEntityLargeRailCore tileEntity,
            double x,
            double y,
            double z,
            float par8) {
        double adjustedY = y;
        if (CROSSTIE$ENABLED
                && this.crosstie$usesStaticOrigin
                && tileEntity instanceof TileEntityLargeRailSwitchCore) {
            RailPosition[] rps = tileEntity.getRailPositions();
            if (rps != null && rps.length > 0 && rps[0] != null) {
                RailPosition rp = rps[0];
                adjustedY += rp.posY - (double) rp.blockY - 0.0625D;
            }
        }
        this.renderRailDynamic(tileEntity, x, adjustedY, z, par8);
    }
}
