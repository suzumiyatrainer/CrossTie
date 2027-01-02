package net.suzumiya.crosstie.client.texture;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.renderer.texture.TextureUtil;
import org.lwjgl.PointerBuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.spng.SPNG;
import org.lwjgl.util.spng.spng_ihdr;

import java.nio.ByteBuffer;
import java.util.function.IntSupplier;

/**
 * P3-3: LWJGL 3.4.3 の {@code libspng} による PNG 直接デコード＆ゼロコピー GL アップロード実体。
 *
 * <p>
 * 必ず {@link SpngTextureUploader} 経由でのみロード・呼び出しを行うこと（LWJGL2 / 専用サーバー隔離）。
 * </p>
 */
@SideOnly(Side.CLIENT)
final class SpngNativeDecoder {

    private static final int MAX_DIMENSION = 32768;
    private static final int SPNG_IMAGE_LIMIT = 2_097_152;
    private static final int SPNG_CHUNK_LIMIT = 1 << 30;

    private SpngNativeDecoder() {
    }

    static boolean probe() {
        long ctx = 0L;
        try {
            ctx = SPNG.spng_ctx_new(0);
            return ctx != 0L;
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (ctx != 0L) {
                try {
                    SPNG.spng_ctx_free(ctx);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    static boolean decodeAndUpload(byte[] pngBytes, int length, IntSupplier glIdSupplier, boolean blur, boolean clamp) {
        if (pngBytes == null || length < 8 || glIdSupplier == null) {
            return false;
        }
        ByteBuffer pngBuf = null;
        ByteBuffer pixels = null;
        long ctx = 0L;
        try {
            pngBuf = MemoryUtil.memAlloc(length);
            pngBuf.put(pngBytes, 0, length).flip();

            ctx = SPNG.spng_ctx_new(0);
            if (ctx == 0L) {
                return false;
            }
            if (SPNG.spng_set_image_limits(ctx, SPNG_IMAGE_LIMIT, SPNG_IMAGE_LIMIT) != 0) {
                return false;
            }
            if (SPNG.spng_set_chunk_limits(ctx, SPNG_CHUNK_LIMIT, SPNG_CHUNK_LIMIT) != 0) {
                return false;
            }
            if (SPNG.spng_set_png_buffer(ctx, pngBuf) != 0) {
                return false;
            }

            int width;
            int height;
            long byteLen;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                spng_ihdr ihdr = spng_ihdr.malloc(stack);
                if (SPNG.spng_get_ihdr(ctx, ihdr) != 0) {
                    return false;
                }
                width = ihdr.width();
                height = ihdr.height();
                if (width <= 0 || height <= 0 || width > MAX_DIMENSION || height > MAX_DIMENSION) {
                    return false;
                }
                PointerBuffer outSize = stack.mallocPointer(1);
                if (SPNG.spng_decoded_image_size(ctx, SPNG.SPNG_FMT_RGBA8, outSize) != 0) {
                    return false;
                }
                byteLen = outSize.get(0);
            }

            long expectedLen = (long) width * (long) height * 4L;
            if (byteLen != expectedLen || byteLen <= 0L || byteLen > Integer.MAX_VALUE) {
                return false;
            }

            pixels = MemoryUtil.memAlloc((int) byteLen);
            int rc = SPNG.nspng_decode_image(ctx, MemoryUtil.memAddress(pixels), byteLen, SPNG.SPNG_FMT_RGBA8,
                    SPNG.SPNG_DECODE_TRNS | SPNG.SPNG_DECODE_GAMMA);
            if (rc != 0) {
                return false;
            }

            int glId = glIdSupplier.getAsInt();
            if (glId < 0) {
                return false;
            }
            // Angelica / CoreTweaks / Iris TextureTracker の既存フックを正常発火させる
            TextureUtil.allocateTexture(glId, width, height);

            int filter = blur ? GL11.GL_LINEAR : GL11.GL_NEAREST;
            int wrap = clamp ? GL11.GL_CLAMP : GL11.GL_REPEAT;
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, filter);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, filter);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, wrap);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, wrap);

            // GL_UNPACK_* 4 状態を明示リセットしてからゼロコピー転送
            GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 4);

            pixels.position(0);
            pixels.limit((int) byteLen);
            GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, width, height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE,
                    pixels);
            return true;
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (ctx != 0L) {
                try {
                    SPNG.spng_ctx_free(ctx);
                } catch (Throwable ignored) {
                }
            }
            if (pngBuf != null) {
                MemoryUtil.memFree(pngBuf);
            }
            if (pixels != null) {
                MemoryUtil.memFree(pixels);
            }
        }
    }
}
