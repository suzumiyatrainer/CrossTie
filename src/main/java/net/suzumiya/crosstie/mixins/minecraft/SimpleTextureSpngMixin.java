package net.suzumiya.crosstie.mixins.minecraft;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.SimpleTexture;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.client.resources.IResource;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.client.resources.data.TextureMetadataSection;
import net.minecraft.util.ResourceLocation;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.client.texture.SpngTextureUploader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * P3-3: {@link SimpleTexture#loadTexture(IResourceManager)} の PNG 読込を
 * {@code lwjgl3ify} の {@code libspng} 直接デコード＆ゼロコピー GL アップロードで高速化する。
 * 非 PNG / 破損 PNG / アナグリフ時は単一 I/O のまま {@code ImageIO} へ自動フォールバックする。
 */
@Mixin(value = SimpleTexture.class, remap = false)
public abstract class SimpleTextureSpngMixin {

    @Inject(method = {"loadTexture", "func_110551_a"}, at = @At("HEAD"), cancellable = true, require = 0)
    private void crosstie$loadTextureWithLibspng(IResourceManager resourceManager, CallbackInfo ci) throws IOException {
        if (!CrossTieConfig.enableLibspngTextureDecode || !SpngTextureUploader.isAvailable()) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && mc.gameSettings != null && mc.gameSettings.anaglyph) {
            return;
        }
        SimpleTexture self = (SimpleTexture) (Object) this;
        ResourceLocation loc = SpngTextureUploader.getSimpleTextureLocation(self);
        if (loc == null) {
            return;
        }

        self.deleteGlTexture();
        InputStream is = null;
        try {
            IResource resource = resourceManager.getResource(loc);
            is = resource.getInputStream();

            boolean blur = false;
            boolean clamp = false;
            if (resource.hasMetadata()) {
                try {
                    TextureMetadataSection meta = (TextureMetadataSection) resource.getMetadata("texture");
                    if (meta != null) {
                        blur = meta.getTextureBlur();
                        clamp = meta.getTextureClamp();
                    }
                } catch (RuntimeException ignored) {
                }
            }

            byte[] bytes = SpngTextureUploader.readAllBytes(is);
            if (SpngTextureUploader.tryDecodeAndUploadPng(bytes, bytes.length, self::getGlTextureId, blur, clamp)) {
                ci.cancel();
                return;
            }

            // 単一 I/O ロスレスフォールバック
            BufferedImage bi = ImageIO.read(new ByteArrayInputStream(bytes, 0, bytes.length));
            if (bi != null) {
                TextureUtil.uploadTextureImageAllocate(self.getGlTextureId(), bi, blur, clamp);
                ci.cancel();
            }
        } finally {
            if (is != null) {
                is.close();
            }
        }
    }
}
