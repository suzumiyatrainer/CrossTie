package net.suzumiya.crosstie.mixins.minecraft;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemRenderer;
import net.suzumiya.crosstie.client.VehiclePlayerLightHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 一人称視点の手・手持ちアイテム描画（{@link ItemRenderer#renderItemInFirstPerson(float)}）で
 * 特殊発光中 RTM 車両内のライトマップ補正を適用する Mixin。
 *
 * <p>
 * {@code OpenGlHelper.setLightmapTextureCoords} 呼び出し直後に割り込むことで、
 * Angelica の DynamicLights（{@code @Surround}）等と競合せず共存できる。
 * refmap 不在環境でも確実に動作するよう MCP 名・SRG 名の両方を定義し、
 * {@code @Shadow} フィールドには依存せず {@link Minecraft#getMinecraft()} を参照する。
 * </p>
 */
@Mixin(ItemRenderer.class)
public abstract class ItemRendererVehicleLightMixin {

    @Inject(
            method = { "renderItemInFirstPerson", "func_78440_a" },
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/OpenGlHelper;setLightmapTextureCoords(IFF)V",
                    shift = At.Shift.AFTER),
            require = 0)
    private void crosstie$boostFirstPersonHandVehicleLightMcp(float partialTicks, CallbackInfo ci) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && mc.thePlayer != null) {
            VehiclePlayerLightHelper.applyFirstPersonHandLight(mc.thePlayer);
        }
    }

    @Inject(
            method = { "renderItemInFirstPerson", "func_78440_a" },
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/OpenGlHelper;func_77475_a(IFF)V",
                    shift = At.Shift.AFTER),
            require = 0)
    private void crosstie$boostFirstPersonHandVehicleLightSrg(float partialTicks, CallbackInfo ci) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && mc.thePlayer != null) {
            VehiclePlayerLightHelper.applyFirstPersonHandLight(mc.thePlayer);
        }
    }
}
