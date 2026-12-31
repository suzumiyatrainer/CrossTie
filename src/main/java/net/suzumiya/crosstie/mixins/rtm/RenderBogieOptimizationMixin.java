package net.suzumiya.crosstie.mixins.rtm;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.rtm.entity.train.EntityBogie;
import jp.ngt.rtm.entity.train.EntityTrainBase;
import jp.ngt.rtm.entity.train.RenderBogie;
import jp.ngt.rtm.modelpack.modelset.ModelSetTrainClient;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import net.suzumiya.crosstie.client.dh.DhRtmEntityProxyRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * {@link RenderBogie} の読み込み直し・親列車同期待ち時に {@code bogie.getTrain() == null} または
 * ダミーモデルセットにより巨大な紫「？」ボックス（{@code renderMissingModel}）が描画される問題、
 * および DH 遠景側へ移譲済みの車両の台車をバニラ側で重複・未ロード描画する問題を抑止する Mixin。
 */
@SideOnly(Side.CLIENT)
@Mixin(value = RenderBogie.class, remap = false)
public abstract class RenderBogieOptimizationMixin extends Render {

    @Inject(method = { "doRender", "func_76986_a" }, at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void crosstie$guardBogieMissingModelAndDhHandoff(Entity entity, double x, double y, double z, float yaw,
            float pt, CallbackInfo ci) {
        if (!(entity instanceof EntityBogie)) {
            return;
        }
        EntityBogie bogie = (EntityBogie) entity;
        EntityTrainBase train = bogie.getTrain();
        // 読み込み直し・スポーン順ズレ・DataWatcher 未同期時の台車紫「？」描画を完全抑止
        if (train == null || train.isDead) {
            ci.cancel();
            return;
        }
        Object rawMs = train.getModelSet();
        if (!(rawMs instanceof ModelSetTrainClient) || ((ModelSetTrainClient) rawMs).isDummy()) {
            ci.cancel();
            return;
        }
        // DH FBO へ移譲済みの車両は renderBogies 側で描画済みのためバニラ重複・未ロード真っ黒描画を抑止
        double rx = (train.lastTickPosX + (train.posX - train.lastTickPosX) * pt) - RenderManager.renderPosX;
        double rz = (train.lastTickPosZ + (train.posZ - train.lastTickPosZ) * pt) - RenderManager.renderPosZ;
        if (DhRtmEntityProxyRenderer.INSTANCE.shouldCancelVanillaVehicleRender(train, rx, rz)) {
            ci.cancel();
        }
    }
}
