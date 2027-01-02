package net.suzumiya.crosstie.mixins.mcte;

import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * MCTE ミニチュア（{@code ItemMiniature}）をヘルメット・チェストプレートだけでなく、
 * レギンス・ブーツを含む全 4 防具スロット（{@code armorType 0..3}）へ装備可能にする Mixin。
 */
@Mixin(targets = "jp.ngt.mcte.item.ItemMiniature", remap = false)
public abstract class ItemMiniatureArmorSlotsMixin {

    @Inject(method = "isValidArmor", at = @At("HEAD"), cancellable = true, remap = false)
    private void crosstie$allowAllArmorSlots(ItemStack stack, int armorType, Entity entity,
            CallbackInfoReturnable<Boolean> cir) {
        if (armorType >= 0 && armorType <= 3) {
            cir.setReturnValue(true);
        }
    }
}
