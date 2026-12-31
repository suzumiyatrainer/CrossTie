package net.suzumiya.crosstie.mixins.rtm;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.rtm.entity.train.parts.EntityFloor;
import jp.ngt.rtm.entity.train.parts.RenderSeat;
import jp.ngt.rtm.entity.vehicle.EntityVehicleBase;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import net.suzumiya.crosstie.client.dh.DhRtmEntityProxyRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * {@link RenderSeat} の読み込み直し・親車両同期待ち時に {@code entity.getVehicle() == null} となり
 * 巨大な紫「？」ボックス（{@code renderMissingModel}）が描画される問題、および
 * DH 遠景側へ移譲済みの車両の座席をバニラ側で重複・未ロード描画する問題を抑止する Mixin。
 */
@SideOnly(Side.CLIENT)
@Mixin(value = RenderSeat.class, remap = false)
public abstract class RenderSeatOptimizationMixin extends Render {

    @Inject(method = { "doRender", "func_76986_a" }, at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void crosstie$guardSeatMissingModelAndDhHandoff(Entity entity, double x, double y, double z, float yaw,
            float pt, CallbackInfo ci) {
        if (!(entity instanceof EntityFloor)) {
            return;
        }
        EntityFloor floor = (EntityFloor) entity;
        EntityVehicleBase<?> vehicle = floor.getVehicle();
        // 読み込み直し・スポーン順ズレ・DataWatcher 未同期・親チャンク未ロード時の紫「？」描画を完全抑止
        if (vehicle == null || vehicle.isDead) {
            ci.cancel();
            return;
        }
        // DH FBO へ移譲済みの車両は renderSeatsInline 側で描画済みのためバニラ重複・未ロード描画を抑止
        double rx = (vehicle.lastTickPosX + (vehicle.posX - vehicle.lastTickPosX) * pt) - RenderManager.renderPosX;
        double rz = (vehicle.lastTickPosZ + (vehicle.posZ - vehicle.lastTickPosZ) * pt) - RenderManager.renderPosZ;
        if (DhRtmEntityProxyRenderer.INSTANCE.shouldCancelVanillaVehicleRender(vehicle, rx, rz)) {
            ci.cancel();
        }
    }
}
