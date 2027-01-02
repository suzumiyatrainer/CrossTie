package net.suzumiya.crosstie.mixins.mcte;

import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.entity.RenderBiped;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.ItemStack;
import net.minecraft.util.MathHelper;
import net.minecraftforge.client.IItemRenderer;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.suzumiya.crosstie.client.MiniatureArmorLightContext;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * MCTE ミニチュア装備描画（{@code RenderItemMiniature}）を拡張し、
 * <ul>
 *   <li>レギンス（slot 1）・ブーツ（slot 0）スロットの描画対応</li>
 *   <li>装備中ミニチュアの明るさを装着エンティティの現在輝度と同期</li>
 *   <li>ライトマップ破壊の防止</li>
 * </ul>
 * を行うクライアント専用 Mixin。
 */
@Mixin(targets = "jp.ngt.mcte.item.RenderItemMiniature", remap = false)
public abstract class RenderItemMiniatureArmorMixin {

    @Shadow(remap = false)
    private void renderArmor(ItemStack item) {
    }

    @Inject(method = "onRenderPlayer", at = @At("HEAD"), remap = false)
    private void crosstie$beginPlayerArmorLight(RenderPlayerEvent.Specials.Pre event, CallbackInfo ci) {
        if (event != null && event.entityPlayer != null) {
            int brightness = event.entityPlayer.getBrightnessForRender(event.partialRenderTick);
            MiniatureArmorLightContext.beginArmorRender(brightness);
        }
    }

    @Inject(method = "onRenderPlayer", at = @At("TAIL"), remap = false)
    private void crosstie$renderPlayerLowerArmorAndEnd(RenderPlayerEvent.Specials.Pre event, CallbackInfo ci) {
        try {
            if (event != null && event.entityPlayer != null && event.entityPlayer.inventory != null) {
                // Leggings (slot 1): 胴体・腰基準（スニーク追従）
                ItemStack leggings = event.entityPlayer.inventory.armorItemInSlot(1);
                if (leggings != null) {
                    GL11.glPushMatrix();
                    if (event.entityPlayer.isSneaking()) {
                        GL11.glRotatef(25.0F, 1.0F, 0.0F, 0.0F);
                    }
                    GL11.glTranslatef(0.0F, 1.0F, 0.0F);
                    this.renderArmor(leggings);
                    GL11.glPopMatrix();
                }

                // Boots (slot 0): 足元基準
                ItemStack boots = event.entityPlayer.inventory.armorItemInSlot(0);
                if (boots != null) {
                    GL11.glPushMatrix();
                    GL11.glTranslatef(0.0F, 1.5F, 0.0F);
                    this.renderArmor(boots);
                    GL11.glPopMatrix();
                }
            }
        } finally {
            MiniatureArmorLightContext.endArmorRender();
        }
    }

    @Inject(method = "onRenderLiving", at = @At("HEAD"), remap = false)
    private void crosstie$beginLivingArmorLight(RenderLivingEvent.Specials.Pre event, CallbackInfo ci) {
        if (event != null && event.renderer instanceof RenderBiped && event.entity instanceof EntityLiving) {
            int brightness = event.entity.getBrightnessForRender(0.0F);
            MiniatureArmorLightContext.beginArmorRender(brightness);
        }
    }

    @Inject(method = "onRenderLiving", at = @At("TAIL"), remap = false)
    private void crosstie$renderLivingLowerArmorAndEnd(RenderLivingEvent.Specials.Pre event, CallbackInfo ci) {
        if (event == null || !(event.renderer instanceof RenderBiped) || !(event.entity instanceof EntityLiving)) {
            return;
        }
        try {
            EntityLiving living = (EntityLiving) event.entity;
            ItemStack leggings = living.func_130225_q(1);
            ItemStack boots = living.func_130225_q(0);
            if (leggings != null || boots != null) {
                GL11.glPushMatrix();
                float f2 = living.renderYawOffset;
                float f3 = living.rotationYawHead;
                if (living.isRiding() && living.ridingEntity instanceof EntityLivingBase) {
                    EntityLivingBase mount = (EntityLivingBase) living.ridingEntity;
                    f2 = mount.renderYawOffset;
                    float f4 = MathHelper.wrapAngleTo180_float(f3 - f2);
                    if (f4 < -85.0F) {
                        f4 = -85.0F;
                    } else if (f4 >= 85.0F) {
                        f4 = 85.0F;
                    }
                    f2 = f3 - f4;
                    if (f4 * f4 > 2500.0F) {
                        f2 += f4 * 0.2F;
                    }
                }
                GL11.glTranslatef((float) event.x, (float) event.y, (float) event.z);
                GL11.glRotatef(180.0F - f2, 0.0F, 1.0F, 0.0F);
                if (living.deathTime > 0) {
                    float f33 = ((float) living.deathTime - 1.0F) / 20.0F * 1.6F;
                    f33 = MathHelper.sqrt_float(f33);
                    if (f33 > 1.0F) {
                        f33 = 1.0F;
                    }
                    GL11.glRotatef(f33 * 90.0F, 0.0F, 0.0F, 1.0F);
                }
                float f5 = 0.0625F;
                GL11.glEnable(GL12.GL_RESCALE_NORMAL);
                GL11.glScalef(-1.0F, -1.0F, 1.0F);
                GL11.glTranslatef(0.0F, -24.0F * f5 - 0.0078125F, 0.0F);

                if (leggings != null) {
                    GL11.glPushMatrix();
                    if (event.entity.isSneaking()) {
                        GL11.glRotatef(25.0F, 1.0F, 0.0F, 0.0F);
                    }
                    GL11.glTranslatef(0.0F, 1.0F, 0.0F);
                    this.renderArmor(leggings);
                    GL11.glPopMatrix();
                }

                if (boots != null) {
                    GL11.glPushMatrix();
                    GL11.glTranslatef(0.0F, 1.5F, 0.0F);
                    this.renderArmor(boots);
                    GL11.glPopMatrix();
                }

                GL11.glPopMatrix();
            }
        } finally {
            MiniatureArmorLightContext.endArmorRender();
        }
    }

    @Inject(method = "renderItem", at = @At("HEAD"), cancellable = true, remap = false)
    private void crosstie$renderArmorWithSyncedBrightness(IItemRenderer.ItemRenderType type, ItemStack item,
            Object[] data, CallbackInfo ci) {
        if (type == IItemRenderer.ItemRenderType.EQUIPPED
                && data != null && data.length > 0 && "isArmor".equals(data[0])
                && MiniatureArmorLightContext.isActive()) {
            MiniatureArmorLightContext.renderArmorMiniature(item);
            ci.cancel();
        }
    }

    /**
     * 元の {@code RenderItemMiniature#renderBlocks} 末尾の不要な {@code entityRenderer.enableLightmap(double)}
     * 呼び出しが、Angelica のエンティティバッチ描画中に {@code GL_TEXTURE} 行列を変更して
     * GLSM 警告・早期バッチフラッシュを引き起こすのを抑止する。
     */
    @Redirect(
            method = "renderBlocks",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/EntityRenderer;func_78463_b(D)V", remap = false),
            require = 0,
            remap = false)
    private void crosstie$skipRedundantEnableLightmapSrg(EntityRenderer renderer, double partialTicks) {
        // no-op: lightmap is already managed by the surrounding renderer
    }

    @Redirect(
            method = "renderBlocks",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/EntityRenderer;enableLightmap(D)V", remap = false),
            require = 0,
            remap = false)
    private void crosstie$skipRedundantEnableLightmapMcp(EntityRenderer renderer, double partialTicks) {
        // no-op: lightmap is already managed by the surrounding renderer
    }
}
