package net.suzumiya.crosstie.mixins.rtm;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.client.dh.DistantHorizonsCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * EntityTrainBase の総合最適化:
 *
 * <ul>
 * <li><b>遠距離間引き（クライアント側のみ）</b>
 *   <ul>
 *     <li>DH 非導入時: 256m 以上離れた車両のクライアント側 onUpdate を 2 tick に 1 回へ間引き</li>
 *     <li>DH 導入かつ有効時: クライアント描画距離までは通常更新（間引きなし）、
 *         クライアント描画距離以遠〜DH 最大描画距離は 4〜8 tick に 1 回の控えめな更新に低減</li>
 *   </ul>
 *   ※サーバー側 ({@code !worldObj.isRemote}) には一切介入しないため、信号・ATS・編成ロジック等への影響はゼロ。
 * </li>
 * </ul>
 */
@Mixin(targets = "jp.ngt.rtm.entity.vehicle.EntityVehicleBase", remap = false)
public abstract class EntityTrainBaseOptimizationMixin {

    @Unique
    private static final double DISTANT_THRESHOLD_SQ = 256.0D * 256.0D;

    @Unique
    private static final int DISTANT_SKIP_INTERVAL = 2;

    @Unique
    private static final int DH_MID_SKIP_INTERVAL = 4;

    @Unique
    private static final int DH_FAR_SKIP_INTERVAL = 8;

    @Unique
    private int crosstie$distantSkipCounter = 0;

    /**
     * クライアント側の遠距離車両 onUpdate の実行頻度を距離に応じて低減する。
     */
    @Inject(method = { "onUpdate", "func_70071_h_" }, at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void crosstie$skipDistantUpdate(CallbackInfo ci) {
        if (!CrossTieConfig.trainDistantCullingEnabled) {
            return;
        }
        Entity entity = (Entity) (Object) this;
        if (!entity.worldObj.isRemote) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.renderViewEntity == null) {
            return;
        }
        double dx = entity.posX - mc.renderViewEntity.posX;
        double dz = entity.posZ - mc.renderViewEntity.posZ;
        double distSq = dx * dx + dz * dz;

        if (DistantHorizonsCompat.isDhRenderingActive()) {
            if (CrossTieConfig.isDHTrainRendererActivated && CrossTieConfig.farProxyEnabled) {
                this.crosstie$distantSkipCounter = 0;
                return;
            }
            double clientDistSq = DistantHorizonsCompat.getClientRenderDistanceSq(0);
            if (distSq <= clientDistSq) {
                this.crosstie$distantSkipCounter = 0;
                return;
            }
            // クライアント描画距離以遠は更新控えめ（2倍距離以遠はさらに控えめ）
            int interval = (distSq > clientDistSq * 4.0D) ? DH_FAR_SKIP_INTERVAL : DH_MID_SKIP_INTERVAL;
            if (++this.crosstie$distantSkipCounter % interval != 0) {
                ci.cancel();
            }
            return;
        }

        if (distSq > DISTANT_THRESHOLD_SQ) {
            if (++this.crosstie$distantSkipCounter % DISTANT_SKIP_INTERVAL != 0) {
                ci.cancel();
            }
        } else {
            this.crosstie$distantSkipCounter = 0;
        }
    }
}