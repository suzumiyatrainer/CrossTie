package net.suzumiya.crosstie.mixins.rtm;

import jp.ngt.rtm.rail.RenderMarkerBlockBase;
import net.suzumiya.crosstie.utils.MarkerRenderState;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = RenderMarkerBlockBase.class, remap = false)
public abstract class RenderMarkerBlockBaseMixin {

    private static int crosstie$savedTextureId = 0;
    private static boolean crosstie$textureStateRedirected = false;

    @Unique
    private static boolean crosstie$shaderEnvChecked = false;
    @Unique
    private static java.lang.reflect.Field crosstie$optifineShaderPackLoadedField = null;

    private static boolean crosstie$isShaderEnabled() {
        if (jp.ngt.ngtlib.util.NGTUtilClient.usingShader()) {
            return true;
        }
        if (!crosstie$shaderEnvChecked) {
            crosstie$shaderEnvChecked = true;
            ClassLoader cl = RenderMarkerBlockBase.class.getClassLoader();
            boolean hasIris = false;
            try {
                if (cl != null && cl.getResource("net/coderbot/iris/pipeline/ShadowRenderer.class") != null) {
                    Class.forName("net.coderbot.iris.pipeline.ShadowRenderer", false, cl);
                    hasIris = true;
                }
            } catch (Throwable ignored) {
            }
            if (!hasIris) {
                try {
                    if (cl != null && cl.getResource("shadersmod/client/Shaders.class") != null) {
                        Class<?> clazz = Class.forName("shadersmod.client.Shaders", false, cl);
                        crosstie$optifineShaderPackLoadedField = clazz.getDeclaredField("shaderPackLoaded");
                        crosstie$optifineShaderPackLoadedField.setAccessible(true);
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        if (crosstie$optifineShaderPackLoadedField != null) {
            try {
                return crosstie$optifineShaderPackLoadedField.getBoolean(null);
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    @Redirect(method = "renderDistanceMark", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glDisable(I)V", remap = false))
    private void redirectGlDisable(int cap) {
        if (cap == GL11.GL_TEXTURE_2D && crosstie$isShaderEnabled()) {
            crosstie$savedTextureId = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, MarkerRenderState.getWhiteTexture());
            crosstie$textureStateRedirected = true;
        } else {
            GL11.glDisable(cap);
        }
    }

    @Redirect(method = "renderDistanceMark", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glEnable(I)V", remap = false))
    private void redirectGlEnable(int cap) {
        if (cap == GL11.GL_TEXTURE_2D && crosstie$textureStateRedirected) {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, crosstie$savedTextureId);
            crosstie$textureStateRedirected = false;
        } else {
            GL11.glEnable(cap);
        }
    }

    private static int crosstie$savedTextureIdGrid = 0;
    private static boolean crosstie$textureStateRedirectedGrid = false;

    @org.spongepowered.asm.mixin.injection.Inject(method = "renderGrid", at = @At("HEAD"))
    private void onRenderGridHead(jp.ngt.rtm.rail.TileEntityMarker marker,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if (crosstie$isShaderEnabled()) {
            crosstie$savedTextureIdGrid = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, MarkerRenderState.getWhiteTexture());
            crosstie$textureStateRedirectedGrid = true;
        }
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = "renderGrid", at = @At("RETURN"))
    private void onRenderGridReturn(jp.ngt.rtm.rail.TileEntityMarker marker,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if (crosstie$textureStateRedirectedGrid) {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, crosstie$savedTextureIdGrid);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            crosstie$textureStateRedirectedGrid = false;
        }
    }
}
