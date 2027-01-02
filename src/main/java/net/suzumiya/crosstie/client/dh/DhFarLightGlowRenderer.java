package net.suzumiya.crosstie.client.dh;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import net.suzumiya.crosstie.CrossTieConfig;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

/**
 * F-1: Distant Horizons 遠景の「前照灯・尾灯・信号現示」遠方視認性ブースト用
 * 超軽量ビルボードグロウ一括レンダラー。
 *
 * <p>外部 PNG 不要で 64×64 の放射グロウ {@link DynamicTexture} を 1 枚だけ生成・共有し、
 * 1 フレーム内の全遠景ライトを 1 回の {@link Tessellator#draw()} で描画する。</p>
 */
@SideOnly(Side.CLIENT)
public final class DhFarLightGlowRenderer {

    private static final int MAX_QUEUED_LIGHTS = 256;
    private static final int TEX_SIZE = 64;
    private static final double START_DIST = 64.0D;
    private static final double FADE_IN_END_DIST = 128.0D;
    private static final double ANGULAR_FACTOR = 0.0045D;
    private static final float MIN_RADIUS = 0.25F;
    private static final float MAX_RADIUS = 8.5F;

    private static final double[] Q_RX = new double[MAX_QUEUED_LIGHTS];
    private static final double[] Q_RY = new double[MAX_QUEUED_LIGHTS];
    private static final double[] Q_RZ = new double[MAX_QUEUED_LIGHTS];
    private static final float[] Q_RADIUS = new float[MAX_QUEUED_LIGHTS];
    private static final float[] Q_R = new float[MAX_QUEUED_LIGHTS];
    private static final float[] Q_G = new float[MAX_QUEUED_LIGHTS];
    private static final float[] Q_B = new float[MAX_QUEUED_LIGHTS];
    private static final float[] Q_A = new float[MAX_QUEUED_LIGHTS];

    private static int queuedCount = 0;
    private static float currentEnvFactor = 1.0F;
    private static double currentMaxDist = 1536.0D;

    private static ResourceLocation glowTextureLoc = null;
    private static DynamicTexture glowDynamicTexture = null;

    private DhFarLightGlowRenderer() {
    }

    public static void beginFrame(World world, float partialTicks) {
        queuedCount = 0;
        if (!CrossTieConfig.farLightBoostEnabled || world == null) {
            currentEnvFactor = 0.0F;
            return;
        }

        double maxDist = Math.max(256.0D, Math.min(4096.0D, CrossTieConfig.farLightBoostMaxDist));
        currentMaxDist = maxDist;

        // 昼夜連続補間 (sunHeight: 昼=+1, 夕方=0, 夜=-1)
        float angle = world.getCelestialAngle(partialTicks);
        float sunHeight = (float) Math.cos(angle * Math.PI * 2.0D);
        // nightFactor: 昼=0.0, 薄暮=0.5, 夜=1.0
        float nightFactor = 1.0F - smoothstep(-0.22F, 0.22F, sunHeight);

        float timeFactor;
        if (CrossTieConfig.farLightBoostNightOnly) {
            timeFactor = nightFactor;
        } else {
            timeFactor = 0.25F + 0.75F * nightFactor;
        }

        float rainStrength = world.getRainStrength(partialTicks);
        float weatherMult = 1.0F + 0.35F * rainStrength;
        float userScale = Math.max(0.25F, Math.min(2.0F, CrossTieConfig.farLightBoostIntensity / 100.0F));

        currentEnvFactor = Math.min(1.6F, timeFactor * weatherMult * userScale);
    }

    public static void queueLight(double rx, double ry, double rz, double dist,
            float baseRadius, int rgbColor, float baseAlpha) {
        if (queuedCount >= MAX_QUEUED_LIGHTS || currentEnvFactor <= 0.01F) {
            return;
        }
        if (dist < START_DIST || dist > currentMaxDist) {
            return;
        }

        float fadeIn = smoothstep((float) START_DIST, (float) FADE_IN_END_DIST, (float) dist);
        float fadeOut = 1.0F - smoothstep((float) (currentMaxDist * 0.75D), (float) currentMaxDist, (float) dist);
        float alpha = Math.min(1.0F, baseAlpha * fadeIn * fadeOut * currentEnvFactor);
        if (alpha <= 0.02F) {
            return;
        }

        float drawRadius = (float) (baseRadius + dist * ANGULAR_FACTOR);
        if (drawRadius < MIN_RADIUS) {
            drawRadius = MIN_RADIUS;
        } else if (drawRadius > MAX_RADIUS) {
            drawRadius = MAX_RADIUS;
        }

        int idx = queuedCount++;
        Q_RX[idx] = rx;
        Q_RY[idx] = ry;
        Q_RZ[idx] = rz;
        Q_RADIUS[idx] = drawRadius;
        Q_R[idx] = ((rgbColor >>> 16) & 0xFF) / 255.0F;
        Q_G[idx] = ((rgbColor >>> 8) & 0xFF) / 255.0F;
        Q_B[idx] = (rgbColor & 0xFF) / 255.0F;
        Q_A[idx] = alpha;
    }

    public static void flush(boolean inDhFbo) {
        if (queuedCount <= 0) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) {
            queuedCount = 0;
            return;
        }
        ResourceLocation tex = ensureGlowTexture(mc);
        if (tex == null) {
            queuedCount = 0;
            return;
        }

        // カメラ基準の右・上ベクトル（完全ビルボード）
        float rxVec = ActiveRenderInfo.rotationX;
        float ryVec = 0.0F;
        float rzVec = ActiveRenderInfo.rotationZ;

        float uxVec = ActiveRenderInfo.rotationYZ;
        float uyVec = ActiveRenderInfo.rotationXZ;
        float uzVec = ActiveRenderInfo.rotationXY;

        // GL ステート退避
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        GL11.glPushMatrix();
        try {
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_FOG);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(false);
            GL11.glEnable(GL11.GL_BLEND);

            if (inDhFbo) {
                GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO, GL11.GL_ONE);
            } else {
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            }

            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240.0F, 240.0F);
            mc.getTextureManager().bindTexture(tex);

            Tessellator tess = Tessellator.instance;
            tess.startDrawingQuads();
            for (int i = 0; i < queuedCount; i++) {
                double x = Q_RX[i];
                double y = Q_RY[i];
                double z = Q_RZ[i];
                float rad = Q_RADIUS[i];

                double dxR = rxVec * rad;
                double dyR = ryVec * rad;
                double dzR = rzVec * rad;
                double dxU = uxVec * rad;
                double dyU = uyVec * rad;
                double dzU = uzVec * rad;

                tess.setColorRGBA_F(Q_R[i], Q_G[i], Q_B[i], Q_A[i]);
                tess.addVertexWithUV(x - dxR - dxU, y - dyR - dyU, z - dzR - dzU, 0.0D, 1.0D);
                tess.addVertexWithUV(x + dxR - dxU, y + dyR - dyU, z + dzR - dzU, 1.0D, 1.0D);
                tess.addVertexWithUV(x + dxR + dxU, y + dyR + dyU, z + dzR + dzU, 1.0D, 0.0D);
                tess.addVertexWithUV(x - dxR + dxU, y - dyR + dyU, z - dzR + dzU, 0.0D, 0.0D);
            }
            tess.draw();
        } catch (Throwable ignored) {
        } finally {
            queuedCount = 0;
            GL11.glDepthMask(true);
            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }

    /**
     * 信号機の現示レベルに応じた遠方グロウ色を返す。消灯時は {@code -1}。
     */
    public static int getSignalGlowColor(int signalLevel) {
        if (signalLevel <= 0) {
            return -1;
        }
        if (signalLevel == 1) {
            return 0xFF2E2E; // 赤（停止）
        }
        if (signalLevel == 2) {
            return 0xFFA62B; // 橙（警戒）
        }
        if (signalLevel == 3) {
            return 0xFFE042; // 黄（注意）
        }
        if (signalLevel == 4) {
            return 0xA3E635; // 黄緑（減速）
        }
        return 0x2EE68A; // 緑（進行）
    }

    public static void dispose() {
        if (glowDynamicTexture != null) {
            try {
                glowDynamicTexture.deleteGlTexture();
            } catch (Throwable ignored) {
            }
            glowDynamicTexture = null;
            glowTextureLoc = null;
        }
        queuedCount = 0;
    }

    private static ResourceLocation ensureGlowTexture(Minecraft mc) {
        if (glowTextureLoc != null) {
            return glowTextureLoc;
        }
        try {
            DynamicTexture dyn = new DynamicTexture(TEX_SIZE, TEX_SIZE);
            int[] data = dyn.getTextureData();
            float half = (TEX_SIZE - 1) * 0.5F;
            for (int y = 0; y < TEX_SIZE; y++) {
                float dy = (y - half) / half;
                for (int x = 0; x < TEX_SIZE; x++) {
                    float dx = (x - half) / half;
                    float dist = (float) Math.sqrt(dx * dx + dy * dy);
                    if (dist >= 1.0F) {
                        data[y * TEX_SIZE + x] = 0;
                        continue;
                    }
                    // 中心コア + 柔らかいガウシアンハロー
                    float core = (float) Math.exp(-(dist * dist) * 18.0F);
                    float halo = (float) Math.exp(-(dist * dist) * 4.5F) * 0.65F;
                    float a = Math.min(1.0F, Math.max(0.0F, core + halo));
                    a *= (1.0F - dist * dist); // 外周で確実に 0
                    int alpha = Math.round(a * 255.0F);
                    data[y * TEX_SIZE + x] = (alpha << 24) | 0x00FFFFFF;
                }
            }
            dyn.updateDynamicTexture();
            glowDynamicTexture = dyn;
            glowTextureLoc = mc.getTextureManager().getDynamicTextureLocation("crosstie_dh_far_glow", dyn);
            return glowTextureLoc;
        } catch (Throwable t) {
            return null;
        }
    }

    private static float smoothstep(float edge0, float edge1, float x) {
        if (edge1 <= edge0) {
            return x >= edge1 ? 1.0F : 0.0F;
        }
        float t = (x - edge0) / (edge1 - edge0);
        if (t <= 0.0F) {
            return 0.0F;
        }
        if (t >= 1.0F) {
            return 1.0F;
        }
        return t * t * (3.0F - 2.0F * t);
    }
}
