package net.suzumiya.crosstie.mixins.rtm;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.rtm.modelpack.ModelPackManager;
import jp.ngt.rtm.modelpack.cfg.RailConfig;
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

import java.util.Locale;

/**
 * 分岐レール（{@link TileEntityLargeRailSwitchCore}）の動的描画で、
 * デフォルト高さ（0.0625）以外に設定されたレールの高さオフセットが欠落する RTM 本体の不具合を修正する。
 *
 * <p>{@code renderStaticParts} / {@code renderStaticPartsGeometry} を使用するレンダラのうち、
 * 自前で {@code rp.posY - rp.blockY - 0.0625} を加算しているスクリプト
 * （KaizPatchX 1.10.4 の {@code RenderRailStandard.js} / {@code RenderRailStandardGrass.js} /
 * {@code RenderRailStandardHP.js}、および {@code LibRenderRail.js} を include するカスタム JS 等）は
 * 二重加算による浮き・埋没を防ぐため自動でスキップする。</p>
 *
 * <p>全体を無効化するには JVM 引数 {@code -Dcrosstie.disableSwitchRailHeightFix=true} を指定する。</p>
 */
@SideOnly(Side.CLIENT)
@Mixin(value = RailPartsRenderer.class, remap = false)
public abstract class RailSwitchHeightOffsetMixin extends TileEntityPartsRenderer<ModelSetRailClient> {

    @Unique
    private static final boolean CROSSTIE$ENABLED =
            !Boolean.getBoolean("crosstie.disableSwitchRailHeightFix");

    @Unique
    private boolean crosstie$usesStaticOrigin;

    @Unique
    private int crosstie$lastCheckedModelSetId;

    @Unique
    private boolean crosstie$selfAppliesDynamicYOffset;

    @Shadow
    protected abstract void renderRailDynamic(
            TileEntityLargeRailCore tileEntity, double x, double y, double z, float par8);

    @Inject(method = "renderRail", at = @At("HEAD"), require = 0, remap = false)
    private void crosstie$resetStaticOriginPerRail(
            TileEntityLargeRailCore tileEntity, int index, double par2, double par4, double par6, float par8,
            CallbackInfo ci) {
        this.crosstie$usesStaticOrigin = false;
    }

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

    @Inject(method = "renderStaticDisplayList", at = @At("HEAD"), require = 0, remap = false)
    private void crosstie$markStaticOriginFromDisplayList(
            TileEntityLargeRailCore tileEntity, double par2, double par4, double par6, CallbackInfo ci) {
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
                && tileEntity instanceof TileEntityLargeRailSwitchCore
                && !this.crosstie$hasSelfDynamicYOffset()) {
            RailPosition[] rps = tileEntity.getRailPositions();
            if (rps != null && rps.length > 0 && rps[0] != null) {
                RailPosition rp = rps[0];
                adjustedY += rp.posY - (double) rp.blockY - 0.0625D;
            }
        }
        this.renderRailDynamic(tileEntity, x, adjustedY, z, par8);
    }

    @Unique
    private boolean crosstie$hasSelfDynamicYOffset() {
        int curId = System.identityHashCode(this.modelSet);
        if (this.crosstie$lastCheckedModelSetId == curId) {
            return this.crosstie$selfAppliesDynamicYOffset;
        }
        this.crosstie$lastCheckedModelSetId = curId;
        boolean selfOffset = false;
        try {
            if (this.modelSet != null && this.modelSet.getConfig() instanceof RailConfig) {
                RailConfig cfg = (RailConfig) this.modelSet.getConfig();
                if (cfg.model != null && cfg.model.rendererPath != null) {
                    String path = cfg.model.rendererPath;
                    String lower = path.replace('\\', '/').toLowerCase(Locale.ROOT);
                    // 1. KaizPatchX 1.10.4 の標準分岐レールスクリプト（LibRenderRail.js が自前で Y オフセット加算）
                    //    および hi03ExpressRailwayPack（自前で全描画・Y 座標計算するため補正対象外）
                    if (lower.endsWith("renderrailstandard.js")
                            || lower.endsWith("renderrailstandardgrass.js")
                            || lower.endsWith("renderrailstandardhp.js")
                            || lower.endsWith("librenderrail.js")
                            || lower.contains("hi03expressrailwaypack/")) {
                        selfOffset = true;
                    } else {
                        // 2. 外部カスタムスクリプトは LibRenderRail.js 読み込み、
                        //    または renderRailDynamic2 本体の glTranslatef で par4+y を実際に加算している場合のみスキップ
                        //    （RenderBRERails_01.js 等は renderRailStatic2 のみ posY-blockY-0.0625 を持つため誤判定しない）
                        String src = ModelPackManager.INSTANCE.getScript(path);
                        if (src != null && !src.isEmpty()) {
                            if (src.contains("LibRenderRail.js") || crosstie$dynamicFuncAddsYOffset(src)) {
                                selfOffset = true;
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
            selfOffset = false;
        }
        this.crosstie$selfAppliesDynamicYOffset = selfOffset;
        return selfOffset;
    }

    @Unique
    private static boolean crosstie$dynamicFuncAddsYOffset(String src) {
        int fnIdx = src.indexOf("function renderRailDynamic2");
        if (fnIdx < 0) {
            return false;
        }
        int end = Math.min(src.length(), fnIdx + 600);
        String body = src.substring(fnIdx, end).replaceAll("\\s+", "");
        return body.contains(",par4+y,")
                || body.contains(",par4+(y")
                || body.contains(",y+par4,")
                || body.contains(",posY+y,");
    }
}
