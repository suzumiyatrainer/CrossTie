package net.suzumiya.crosstie.mixins.minecraft;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.suzumiya.crosstie.client.VehiclePlayerLightHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 特殊発光（{@code light} テクスチャ）または車内灯が点灯中の RTM 車両に乗車・立ち乗りしている
 * エンティティ（プレイヤー・モブ全般）の描画輝度を同期補正する Mixin（三人称・F5・他プレイヤー向け）。
 */
@Mixin(Entity.class)
public abstract class EntityVehicleLightMixin {

    @Inject(
            method = { "getBrightnessForRender", "func_70070_b" },
            at = @At("RETURN"),
            cancellable = true,
            require = 0)
    private void crosstie$boostVehicleOccupantBrightness(float partialTicks, CallbackInfoReturnable<Integer> cir) {
        Entity self = (Entity) (Object) this;
        if (!(self instanceof EntityLivingBase)) {
            return;
        }
        int original = cir.getReturnValueI();
        int boosted = VehiclePlayerLightHelper.applyVehicleLight(self, original);
        if (boosted != original) {
            cir.setReturnValue(boosted);
        }
    }
}
