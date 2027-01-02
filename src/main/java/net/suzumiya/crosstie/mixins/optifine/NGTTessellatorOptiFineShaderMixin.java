package net.suzumiya.crosstie.mixins.optifine;

import jp.ngt.ngtlib.renderer.NGTTessellator;
import net.minecraft.client.renderer.Tessellator;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import java.nio.ByteOrder;

@Mixin(value = NGTTessellator.class, remap = false)
public abstract class NGTTessellatorOptiFineShaderMixin {
    @Unique
    private static int crosstie$whiteTexture = -1;
    @Unique
    private static final boolean CROSSTIE_IS_LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;

    @Shadow private int vertexCount;
    @Shadow private int drawMode;
    @Shadow private boolean hasNormals;
    @Shadow private boolean hasBrightness;
    @Shadow private boolean hasColor;
    @Shadow private boolean hasTexture;
    @Shadow private int[] rawBuffer;
    @Shadow private int rawBufferSize;
    @Shadow private int rawBufferIndex;
    @Shadow public abstract void reset();
    @Shadow private boolean isDrawing;
    @Shadow private int drawVertexArray() { return 0; }

    @Unique
    private static volatile java.lang.reflect.Field crosstie$shaderPackLoadedField = null;
    @Unique
    private static volatile boolean crosstie$shaderFieldLookupDone = false;
    @Unique
    private static int crosstie$shaderCheckFrame = -1;
    @Unique
    private static boolean crosstie$cachedShaderEnabled = false;

    private boolean crosstie$isShaderEnabled() {
        int frame = net.suzumiya.crosstie.client.CrossTieRenderFrameTracker.getRenderFrame();
        if (frame == crosstie$shaderCheckFrame) {
            return crosstie$cachedShaderEnabled;
        }
        crosstie$shaderCheckFrame = frame;
        if (jp.ngt.ngtlib.util.NGTUtilClient.usingShader()) {
            crosstie$cachedShaderEnabled = true;
            return true;
        }
        if (!crosstie$shaderFieldLookupDone) {
            crosstie$shaderFieldLookupDone = true;
            try {
                ClassLoader cl = NGTTessellator.class.getClassLoader();
                if (cl != null && cl.getResource("shadersmod/client/Shaders.class") != null) {
                    Class<?> clazz = Class.forName("shadersmod.client.Shaders", false, cl);
                    java.lang.reflect.Field field = clazz.getDeclaredField("shaderPackLoaded");
                    field.setAccessible(true);
                    crosstie$shaderPackLoadedField = field;
                }
            } catch (Throwable ignored) {}
        }
        if (crosstie$shaderPackLoadedField != null) {
            try {
                crosstie$cachedShaderEnabled = crosstie$shaderPackLoadedField.getBoolean(null);
                return crosstie$cachedShaderEnabled;
            } catch (Throwable t) {
                crosstie$cachedShaderEnabled = false;
                return false;
            }
        }
        crosstie$cachedShaderEnabled = false;
        return false;
    }

    /**
     * @author Suzumiya
     * @reason Shader有効時にもMinecraftのTessellatorを使用して描画を正常化する。
     */
    @Overwrite
    public int draw() {
        if (!this.isDrawing) {
            throw new IllegalStateException("Not tesselating!");
        }
        this.isDrawing = false;

        if (crosstie$isShaderEnabled()) {
            return drawWithMinecraftTessellator();
        } else {
            return drawVertexArray();
        }
    }

    @Unique
    private int drawWithMinecraftTessellator() {
        Tessellator mc = Tessellator.instance;

        boolean textureDisabledByScript = false;
        int previousTexture = 0;
        if (!GL11.glIsEnabled(GL11.GL_TEXTURE_2D)) {
            previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            textureDisabledByScript = true;
            
            if (crosstie$whiteTexture == -1) {
                crosstie$whiteTexture = GL11.glGenTextures();
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, crosstie$whiteTexture);
                java.nio.ByteBuffer buffer = org.lwjgl.BufferUtils.createByteBuffer(4);
                buffer.put((byte) 255).put((byte) 255).put((byte) 255).put((byte) 255);
                buffer.flip();
                GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, 1, 1, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buffer);
            } else {
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, crosstie$whiteTexture);
            }
        }

        if (this.drawMode == GL11.GL_TRIANGLE_STRIP && this.vertexCount >= 3) {
            mc.startDrawing(GL11.GL_TRIANGLES);
            if (!this.hasNormals) {
                mc.setNormal(0.0F, 1.0F, 0.0F);
            }
            for (int i = 0; i < this.vertexCount - 2; i++) {
                int idx0, idx1, idx2;
                if ((i & 1) == 0) {
                    idx0 = i; idx1 = i + 1; idx2 = i + 2;
                } else {
                    idx0 = i + 1; idx1 = i; idx2 = i + 2;
                }
                crosstie$addVertexToMc(mc, idx0);
                crosstie$addVertexToMc(mc, idx1);
                crosstie$addVertexToMc(mc, idx2);
            }
        } else if (this.drawMode == GL11.GL_TRIANGLE_FAN && this.vertexCount >= 3) {
            mc.startDrawing(GL11.GL_TRIANGLES);
            if (!this.hasNormals) {
                mc.setNormal(0.0F, 1.0F, 0.0F);
            }
            for (int i = 0; i < this.vertexCount - 2; i++) {
                crosstie$addVertexToMc(mc, 0);
                crosstie$addVertexToMc(mc, i + 1);
                crosstie$addVertexToMc(mc, i + 2);
            }
        } else if (this.drawMode == GL11.GL_LINE_STRIP && this.vertexCount >= 2) {
            mc.startDrawing(GL11.GL_LINES);
            if (!this.hasNormals) {
                mc.setNormal(0.0F, 1.0F, 0.0F);
            }
            for (int i = 0; i < this.vertexCount - 1; i++) {
                crosstie$addVertexToMc(mc, i);
                crosstie$addVertexToMc(mc, i + 1);
            }
        } else {
            mc.startDrawing(this.drawMode);
            if (!this.hasNormals) {
                mc.setNormal(0.0F, 1.0F, 0.0F);
            }
            for (int i = 0; i < this.vertexCount; i++) {
                crosstie$addVertexToMc(mc, i);
            }
        }

        int result = mc.draw();

        if (textureDisabledByScript) {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, previousTexture);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
        }

        if (this.rawBufferSize > 0x20000 && this.rawBufferIndex < (this.rawBufferSize >> 3)) {
            this.rawBufferSize = 0x10000;
            this.rawBuffer = new int[this.rawBufferSize];
        }

        this.reset();
        return result;
    }

    @Unique
    private void crosstie$addVertexToMc(Tessellator mc, int i) {
        int base = i << 3;
        int[] buf = this.rawBuffer;
        if (this.hasNormals) {
            int n = buf[base + 6];
            float nx = ((byte) (n & 0xFF)) * (1.0F / 127.0F);
            float ny = ((byte) ((n >> 8) & 0xFF)) * (1.0F / 127.0F);
            float nz = ((byte) ((n >> 16) & 0xFF)) * (1.0F / 127.0F);
            mc.setNormal(nx, ny, nz);
        }
        if (this.hasBrightness) {
            mc.setBrightness(buf[base + 7]);
        }
        if (this.hasColor) {
            int c = buf[base + 5];
            int r, g, b, a;
            if (CROSSTIE_IS_LITTLE_ENDIAN) {
                r = c & 0xFF; g = (c >> 8) & 0xFF; b = (c >> 16) & 0xFF; a = (c >> 24) & 0xFF;
            } else {
                r = (c >> 24) & 0xFF; g = (c >> 16) & 0xFF; b = (c >> 8) & 0xFF; a = c & 0xFF;
            }
            mc.setColorRGBA(r, g, b, a);
        }
        float x = Float.intBitsToFloat(buf[base]);
        float y = Float.intBitsToFloat(buf[base + 1]);
        float z = Float.intBitsToFloat(buf[base + 2]);
        if (this.hasTexture) {
            float u = Float.intBitsToFloat(buf[base + 3]);
            float v = Float.intBitsToFloat(buf[base + 4]);
            mc.addVertexWithUV(x, y, z, u, v);
        } else {
            mc.addVertexWithUV(x, y, z, 0.0F, 0.0F);
        }
    }
}
