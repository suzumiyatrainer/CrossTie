package net.suzumiya.crosstie.client.texture;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.renderer.texture.SimpleTexture;
import net.minecraft.util.ResourceLocation;
import net.suzumiya.crosstie.CrossTieConfig;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.function.IntSupplier;

/**
 * P3-3: {@code libspng} テクスチャデコードの安全ファサード。
 *
 * <p>{@code org.lwjgl.util.spng.*} および {@code org.lwjgl.system.*} を一切 import しないことで、
 * LWJGL2 環境・専用サーバー環境での {@code NoClassDefFoundError} を構造的に防止する。</p>
 */
@SideOnly(Side.CLIENT)
public final class SpngTextureUploader {

    private static volatile boolean probed = false;
    private static volatile boolean available = false;
    private static volatile boolean locFieldLookedUp = false;
    private static volatile Field simpleTextureLocationField = null;

    private SpngTextureUploader() {
    }

    public static ResourceLocation getSimpleTextureLocation(SimpleTexture tex) {
        if (tex == null) {
            return null;
        }
        if (!locFieldLookedUp) {
            locFieldLookedUp = true;
            for (Field f : SimpleTexture.class.getDeclaredFields()) {
                if (ResourceLocation.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    simpleTextureLocationField = f;
                    break;
                }
            }
        }
        Field f = simpleTextureLocationField;
        if (f == null) {
            return null;
        }
        try {
            return (ResourceLocation) f.get(tex);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static boolean isAvailable() {
        if (!CrossTieConfig.enableLibspngTextureDecode) {
            return false;
        }
        if (!probed) {
            synchronized (SpngTextureUploader.class) {
                if (!probed) {
                    boolean ok = false;
                    try {
                        Class.forName("org.lwjgl.util.spng.SPNG", false, SpngTextureUploader.class.getClassLoader());
                        ok = SpngNativeDecoder.probe();
                    } catch (Throwable ignored) {
                        ok = false;
                    }
                    available = ok;
                    probed = true;
                }
            }
        }
        return available;
    }

    public static boolean isPngSignature(byte[] bytes, int length) {
        if (bytes == null || length < 8) {
            return false;
        }
        return (bytes[0] & 0xFF) == 0x89
                && bytes[1] == 0x50
                && bytes[2] == 0x4E
                && bytes[3] == 0x47
                && bytes[4] == 0x0D
                && bytes[5] == 0x0A
                && bytes[6] == 0x1A
                && bytes[7] == 0x0A;
    }

    public static byte[] readAllBytes(InputStream is) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(8192);
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) >= 0) {
            if (n > 0) {
                bos.write(buf, 0, n);
            }
        }
        return bos.toByteArray();
    }

    public static boolean tryDecodeAndUploadPng(
            byte[] pngBytes, int length, IntSupplier glIdSupplier, boolean blur, boolean clamp) {
        if (!isAvailable() || !isPngSignature(pngBytes, length)) {
            return false;
        }
        return SpngNativeDecoder.decodeAndUpload(pngBytes, length, glIdSupplier, blur, clamp);
    }
}
