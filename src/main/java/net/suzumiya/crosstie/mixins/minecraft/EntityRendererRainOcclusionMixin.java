package net.suzumiya.crosstie.mixins.minecraft;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;
import net.suzumiya.crosstie.client.weather.VehicleWeatherManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * バニラ / OptiFine / Angelica 非 Instanced フォールバック環境での雨・雪描画および
 * 雨パーティクル生成時に、RTM 車両の屋根による遮蔽高さを反映する Mixin。
 */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererRainOcclusionMixin {

    @Inject(method = {"renderRainSnow", "func_78474_d"}, at = @At("HEAD"), require = 0)
    private void crosstie$onRenderRainSnowHead(float partialTicks, CallbackInfo ci) {
        VehicleWeatherManager.setPartialTicks(partialTicks);
    }

    @Inject(method = {"addRainParticles", "func_78484_h"}, at = @At("TAIL"), require = 0)
    private void crosstie$onAddRainParticlesTail(CallbackInfo ci) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && mc.theWorld != null) {
            VehicleWeatherManager.spawnVehicleRoofRainParticles(mc.theWorld);
        }
    }

    @Redirect(
            method = {"renderRainSnow", "func_78474_d", "addRainParticles", "func_78484_h"},
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/World;getPrecipitationHeight(II)I"
            ),
            require = 0
    )
    private int crosstie$redirectPrecipitationHeight(World world, int x, int z) {
        int defaultHeight = world.getPrecipitationHeight(x, z);
        return VehicleWeatherManager.getOccludedPrecipitationHeight(world, x, z, defaultHeight);
    }

    @Redirect(
            method = {"renderRainSnow", "func_78474_d", "addRainParticles", "func_78484_h"},
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/World;func_72874_g(II)I"
            ),
            require = 0
    )
    private int crosstie$redirectPrecipitationHeightSrg(World world, int x, int z) {
        int defaultHeight = world.getPrecipitationHeight(x, z);
        return VehicleWeatherManager.getOccludedPrecipitationHeight(world, x, z, defaultHeight);
    }

    @Redirect(
            method = {"renderRainSnow", "func_78474_d", "addRainParticles", "func_78484_h"},
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/multiplayer/WorldClient;getPrecipitationHeight(II)I"
            ),
            require = 0
    )
    private int crosstie$redirectPrecipitationHeightClient(WorldClient world, int x, int z) {
        int defaultHeight = world.getPrecipitationHeight(x, z);
        return VehicleWeatherManager.getOccludedPrecipitationHeight(world, x, z, defaultHeight);
    }

    @Redirect(
            method = {"renderRainSnow", "func_78474_d", "addRainParticles", "func_78484_h"},
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/multiplayer/WorldClient;func_72874_g(II)I"
            ),
            require = 0
    )
    private int crosstie$redirectPrecipitationHeightClientSrg(WorldClient world, int x, int z) {
        int defaultHeight = world.getPrecipitationHeight(x, z);
        return VehicleWeatherManager.getOccludedPrecipitationHeight(world, x, z, defaultHeight);
    }

    /**
     * 雨の音だけは車両で遮蔽しない（地形上の屋根が無い場所では通常音量・ピッチで再生する）。
     */
    @Redirect(
            method = {"addRainParticles", "func_78484_h"},
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/multiplayer/WorldClient;playSound(DDDLjava/lang/String;FFZ)V"
            ),
            require = 0
    )
    private void crosstie$unoccludeRainSoundClientMcp(
            WorldClient world, double x, double y, double z, String sound, float volume, float pitch, boolean distanceDelay) {
        crosstie$playUnoccludedRainSound(world, x, y, z, sound, volume, pitch, distanceDelay);
    }

    @Redirect(
            method = {"addRainParticles", "func_78484_h"},
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/multiplayer/WorldClient;func_72980_b(DDDLjava/lang/String;FFZ)V"
            ),
            require = 0
    )
    private void crosstie$unoccludeRainSoundClientSrg(
            WorldClient world, double x, double y, double z, String sound, float volume, float pitch, boolean distanceDelay) {
        crosstie$playUnoccludedRainSound(world, x, y, z, sound, volume, pitch, distanceDelay);
    }

    private static void crosstie$playUnoccludedRainSound(
            WorldClient world, double x, double y, double z, String sound, float volume, float pitch, boolean distanceDelay) {
        if ("ambient.weather.rain".equals(sound) && volume < 0.15F) {
            Minecraft mc = Minecraft.getMinecraft();
            EntityLivingBase view = mc != null ? mc.renderViewEntity : null;
            if (view != null) {
                int ox = MathHelper.floor_double(view.posX);
                int oy = MathHelper.floor_double(view.posY);
                int oz = MathHelper.floor_double(view.posZ);
                if (world.getPrecipitationHeight(ox, oz) <= oy) {
                    volume = 0.2F;
                    pitch = 1.0F;
                }
            }
        }
        world.playSound(x, y, z, sound, volume, pitch, distanceDelay);
    }
}
