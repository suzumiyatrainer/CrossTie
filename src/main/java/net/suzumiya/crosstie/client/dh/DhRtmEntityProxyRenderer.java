package net.suzumiya.crosstie.client.dh;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.math.NGTMath;
import jp.ngt.ngtlib.math.NGTVec;
import jp.ngt.ngtlib.math.Vec3;
import jp.ngt.ngtlib.renderer.GLHelper;
import jp.ngt.ngtlib.renderer.model.IModelNGT;
import jp.ngt.ngtlib.util.NGTUtilClient;
import jp.ngt.rtm.RTMConfig;
import jp.ngt.rtm.entity.EntityInstalledObject;
import jp.ngt.rtm.entity.train.EntityBogie;
import jp.ngt.rtm.entity.train.EntityTrainBase;
import jp.ngt.rtm.entity.train.parts.ModelCrossSeat;
import jp.ngt.rtm.entity.train.util.TrainState.TrainStateType;
import jp.ngt.rtm.entity.vehicle.EntityVehicleBase;
import jp.ngt.rtm.modelpack.ModelPackManager;
import jp.ngt.rtm.modelpack.cfg.FirearmConfig;
import jp.ngt.rtm.modelpack.cfg.MachineConfig;
import jp.ngt.rtm.modelpack.cfg.TrainConfig;
import jp.ngt.rtm.modelpack.cfg.VehicleBaseConfig;
import jp.ngt.rtm.modelpack.cfg.VehicleBaseConfig.Light;
import jp.ngt.rtm.modelpack.cfg.VehicleBaseConfig.Rollsign;
import jp.ngt.rtm.modelpack.modelset.ModelSetContainerClient;
import jp.ngt.rtm.modelpack.modelset.ModelSetFirearmClient;
import jp.ngt.rtm.modelpack.modelset.ModelSetMachineClient;
import jp.ngt.rtm.modelpack.modelset.ModelSetTrainClient;
import jp.ngt.rtm.modelpack.modelset.ModelSetVehicleBaseClient;
import jp.ngt.rtm.render.PartsRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.MathHelper;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.suzumiya.crosstie.CrossTie;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.client.CrossTieShadeModelTracker;
import net.suzumiya.crosstie.client.dh.DhFarEntityManager.DhShadowCargo;
import net.suzumiya.crosstie.client.dh.DhFarEntityManager.DhShadowInstalled;
import net.suzumiya.crosstie.client.dh.DhFarEntityManager.DhShadowTrain;
import net.suzumiya.crosstie.client.dh.DhFarEntityManager.DhShadowVehicle;
import net.suzumiya.crosstie.client.dh.DhFarEntityManager.ShadowEntry;
import net.suzumiya.crosstie.network.dh.MessageFarEntitySync;
import net.suzumiya.crosstie.utils.CrossTiePartsRenderContext;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.util.vector.Vector3f;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Distant Horizons (DH 3.5.0 / 1.7.10) 遠景 RTM 列車・車両・貨車・設置物エンティティプロキシレンダラー。
 *
 * <ul>
 * <li>{@code pass == 0} (通常不透明＋方向幕＋台車＋座席インライン＋積載物＋設置物)、 {@code pass == 1}
 * (半透明窓＋ライトエフェクト)、{@code pass == 2/3/4} (消灯・前照灯・尾灯) を完全サポート。</li>
 * <li>DH {@code dhMvmProjMatrix} から直接 6 平面抽出する球フラスタムカリングで視界外車両を即スキップ。</li>
 * <li>Iris シェーダー有効時（{@code copyToMcTexture} スキップ時）は
 * {@code activeOpenGlDhDepthTextureId} を参照する極小 GLSL 深度遮蔽シェーダーで X-Ray
 * を解消（非対応環境は自動降格）。</li>
 * </ul>
 */
@SideOnly(Side.CLIENT)
public final class DhRtmEntityProxyRenderer {

    public static final DhRtmEntityProxyRenderer INSTANCE = new DhRtmEntityProxyRenderer();

    private static final double LIGHT_EFFECT_MAX_DIST_SQ = 512.0D * 512.0D;
    private static final ResourceLocation SEAT_TEXTURE = new ResourceLocation("rtm", "textures/train/seat.png");

    private static final FloatBuffer PROJ_BUF = BufferUtils.createFloatBuffer(16);
    private static final FloatBuffer DH_PROJ_BUF = BufferUtils.createFloatBuffer(16);
    private static final FloatBuffer DH_MV_BUF = BufferUtils.createFloatBuffer(16);
    private static final float[] DH_MAT_TEMP = new float[16];
    private static final float[] DH_CLIP_TEMP = new float[16];
    /** 6 planes * (nx, ny, nz, d) */
    private static final float[] FRUSTUM_PLANES = new float[24];

    private static boolean renderingFarEntity = false;
    private volatile long lastDhPassRenderNs = 0L;

    /**
     * DH FBO へ早期切替してバニラ MC 描画（24-bit 深度バッファ）を止める安全な開始距離（ブロック）を返す。
     * {@code farPassStartDist = max(clientChunks - 1, 2) * 16} を基本とし、 DH の
     * {@code nearClipPlane + 8} より手前になってクリップされるのを防ぐ。
     */
    private static double getSafeDhVehicleHandoffDist() {
        int clientChunks = DistantHorizonsCompat.getClientRenderDistanceChunks();
        double farPassStartDist = (double) Math.max(clientChunks - 1, 2) * 16.0D;
        double dhNear = DistantHorizonsCompat.getDhNearClipPlaneInBlocks();
        if (dhNear > 0.0D) {
            return Math.max(farPassStartDist, dhNear + 8.0D);
        }
        return farPassStartDist;
    }

    /**
     * バニラ {@code RenderVehicleBase#doRender} の描画をキャンセルして DH FBO 側へ完全移譲すべきかを判定する。
     *
     * <p>
     * 未ロードチャンク（EmptyChunk ライトマップ 0 による真っ黒描画防止）および、 DH パス実稼働中の
     * {@code safeHandoffDist} 以遠（MC 24-bit 深度バッファ精度限界による 戸袋・引き戸の Z
     * ファイティング解消＋フェード帯以遠の冗長描画カット）で {@code true} を返す。
     * </p>
     */
    public boolean shouldCancelVanillaVehicleRender(Entity entity, double rx, double rz) {
        if (!CrossTieConfig.isDHTrainRendererActivated || !CrossTieConfig.farProxyEnabled) {
            return false;
        }
        if (renderingFarEntity || entity == null || entity.worldObj == null || !entity.worldObj.isRemote) {
            return false;
        }
        if (!DistantHorizonsCompat.isDhRenderingActive()) {
            return false;
        }
        if (!DhFarEntityManager.INSTANCE.hasShadow(entity.getEntityId())) {
            return false;
        }
        if (!DhFarEntityManager.isEntityChunkLoaded(entity.worldObj, entity)) {
            return true;
        }
        long nowNs = System.nanoTime();
        if (nowNs - lastDhPassRenderNs >= 500_000_000L) {
            return false;
        }
        int rangeChunks = DistantHorizonsCompat.getEffectiveFarProxyRangeChunks();
        if (rangeChunks <= 0) {
            return false;
        }
        double distSq = rx * rx + rz * rz;
        double maxDist = (double) rangeChunks * 16.0D;
        if (distSq > maxDist * maxDist) {
            return false;
        }
        double handoffDist = getSafeDhVehicleHandoffDist();
        return distSq >= handoffDist * handoffDist;
    }

    private long lastDhOpaqueCallNs = 0L;
    private long lastDebugLogNs = 0L;
    private int frameFrustumCulled = 0;
    private int frameNearSkipped = 0;
    private boolean lastDhReverseZ = false;
    private boolean inDhFboPass = false;

    // 共有座席モデル（R-09: 1 インスタンス再利用で DisplayList リーク不能化）
    private static ModelCrossSeat sharedSeatModel;
    private static ModelRenderer seatShape3;
    private static boolean seatReflectTried = false;

    // DH DhApiRenderParam リフレクションキャッシュ
    private static boolean dhReflectInit = false;
    private static boolean dhReflectOk = false;
    private static Field fDhPartialTicks;
    private static Field fDhProjectionMatrix;
    private static Field fDhModelViewMatrix;
    private static Field fDhMvmProjMatrix;
    private static Field fDhRenderDefinition;
    private static Field fDhRenderPass;
    private static Method mPutValuesInArray;
    private static Method mGetDepthDirection;
    private static Field fFarDepth;
    private static Field fDhActiveDepthTexId;
    private static boolean fDhActiveDepthChecked = false;

    // Iris フォールバック用 極小 GLSL 深度遮蔽シェーダー (R-11)
    private static boolean depthShaderTried = false;
    private static int depthShaderProgram = 0;
    private static int uDepthTexLoc = -1;
    private static int uMainTexLoc = -1;
    private static int uInvScreenLoc = -1;
    private static int uReverseZLoc = -1;

    private final List<RenderCandidate> opaqueList = new ArrayList<RenderCandidate>();
    private final List<RenderCandidate> transList = new ArrayList<RenderCandidate>();
    private final List<RenderCandidate> boundaryPass1List = new ArrayList<RenderCandidate>();
    private final NGTVec tempNormal = new NGTVec(0.0D, 0.0D, 1.0D);
    private final NGTVec tempLightVec = new NGTVec(0.0D, 0.0D, 1.0D);
    private final Vector3f tempLightVecF = new Vector3f();

    private static final class RenderCandidate {
        final ShadowEntry entry;
        final Entity renderEntity; // liveEntity (境界内/ダミー非該当) または shadowEntity
        final double x, y, z;
        final float yaw, pitch, roll;
        final double distSq;

        RenderCandidate(ShadowEntry entry, Entity renderEntity, double x, double y, double z, float yaw, float pitch,
                float roll, double distSq) {
            this.entry = entry;
            this.renderEntity = renderEntity;
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
            this.pitch = pitch;
            this.roll = roll;
            this.distSq = distSq;
        }
    }

    private static final Comparator<RenderCandidate> FAR_TO_NEAR = new Comparator<RenderCandidate>() {
        @Override
        public int compare(RenderCandidate a, RenderCandidate b) {
            return Double.compare(b.distSq, a.distSq);
        }
    };

    private DhRtmEntityProxyRenderer() {
    }

    /** {@code PartsRendererPickPassGuardMixin} から呼ばれ、DH 遠景描画中の PICK パスを抑止する */
    public static boolean isRenderingFarEntity() {
        return renderingFarEntity;
    }

    public void clearGlResources() {
        if (depthShaderProgram != 0) {
            try {
                GL20.glDeleteProgram(depthShaderProgram);
            } catch (Throwable ignored) {
            }
            depthShaderProgram = 0;
        }
        depthShaderTried = false;
    }

    private static void ensureDhReflect(Object dhRenderParamObj) {
        if (dhReflectInit || dhRenderParamObj == null) {
            return;
        }
        dhReflectInit = true;
        try {
            Class<?> cls = dhRenderParamObj.getClass();
            fDhPartialTicks = cls.getField("partialTicks");
            fDhProjectionMatrix = cls.getField("dhProjectionMatrix");
            fDhModelViewMatrix = cls.getField("dhModelViewMatrix");
            try {
                fDhMvmProjMatrix = cls.getField("dhMvmProjMatrix");
            } catch (Throwable ignored) {
                fDhMvmProjMatrix = null;
            }
            fDhRenderDefinition = cls.getField("renderDefinition");
            try {
                fDhRenderPass = cls.getField("renderPass");
            } catch (Throwable ignored) {
                fDhRenderPass = null;
            }
            Class<?> matCls = fDhProjectionMatrix.getType();
            mPutValuesInArray = matCls.getMethod("putValuesInArray", float[].class);
            Class<?> defCls = fDhRenderDefinition.getType();
            mGetDepthDirection = defCls.getMethod("getDepthDirection");
            fFarDepth = mGetDepthDirection.getReturnType().getField("farDepth");
            dhReflectOk = true;
        } catch (Throwable t) {
            dhReflectOk = false;
            CrossTie.LOGGER.warn("[CrossTie-DH-Entity] Failed to bind DhApiRenderParam reflection: {}", t.toString());
        }
    }

    private static boolean loadRowMajorToGlBuf(Object dhMat, FloatBuffer dest, float[] rawOut) {
        if (dhMat == null || mPutValuesInArray == null) {
            return false;
        }
        try {
            mPutValuesInArray.invoke(dhMat, rawOut);
            if (dest != null) {
                dest.clear();
                for (int col = 0; col < 4; col++) {
                    dest.put(rawOut[col]);
                    dest.put(rawOut[4 + col]);
                    dest.put(rawOut[8 + col]);
                    dest.put(rawOut[12 + col]);
                }
                dest.flip();
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 行優先 4x4 クリップ行列 ({@code dhMvmProjMatrix}) から Left/Right/Bottom/Top + 前方 (w>=0)
     * の 5 平面を抽出する。 Near/Far の Z 規約（Reverse-Z [0,1] / [-1,1]）に依存せず、遠方距離は maxDistSq
     * で判定するため誤カリングしない。
     */
    private static void extractFrustumPlanesFromRowMajor(float[] m) {
        // row0 = m[0..3], row1 = m[4..7], row3 = m[12..15]
        setPlane(0, m[12] + m[0], m[13] + m[1], m[14] + m[2], m[15] + m[3]); // Left
        setPlane(4, m[12] - m[0], m[13] - m[1], m[14] - m[2], m[15] - m[3]); // Right
        setPlane(8, m[12] + m[4], m[13] + m[5], m[14] + m[6], m[15] + m[7]); // Bottom
        setPlane(12, m[12] - m[4], m[13] - m[5], m[14] - m[6], m[15] - m[7]); // Top
        setPlane(16, m[12], m[13], m[14], m[15]); // In front of camera (w >= 0)
    }

    private static void setPlane(int offset, float a, float b, float c, float d) {
        float invLen = 1.0F / (float) Math.sqrt(a * a + b * b + c * c);
        if (!Float.isFinite(invLen)) {
            FRUSTUM_PLANES[offset] = 0.0F;
            FRUSTUM_PLANES[offset + 1] = 0.0F;
            FRUSTUM_PLANES[offset + 2] = 0.0F;
            FRUSTUM_PLANES[offset + 3] = 1.0F;
            return;
        }
        FRUSTUM_PLANES[offset] = a * invLen;
        FRUSTUM_PLANES[offset + 1] = b * invLen;
        FRUSTUM_PLANES[offset + 2] = c * invLen;
        FRUSTUM_PLANES[offset + 3] = d * invLen;
    }

    private static boolean isSphereInFrustum(double rx, double ry, double rz, float radius) {
        float fx = (float) rx;
        float fy = (float) ry;
        float fz = (float) rz;
        for (int i = 0; i < 20; i += 4) {
            if (FRUSTUM_PLANES[i] * fx + FRUSTUM_PLANES[i + 1] * fy + FRUSTUM_PLANES[i + 2] * fz
                    + FRUSTUM_PLANES[i + 3] < -radius) {
                return false;
            }
        }
        return true;
    }

    /**
     * DH 3.5.0 {@code GlDhMetaRenderer#copyToMcTexture} HEAD から呼ばれるメイン遠景描画フック。
     */
    @SuppressWarnings("null")
    public void renderInDhPass(Object dhRenderParamObj, int dhFramebufferId) {
        if (!CrossTieConfig.farProxyEnabled || dhRenderParamObj == null) {
            return;
        }
        int rangeChunks = DistantHorizonsCompat.getEffectiveFarProxyRangeChunks();
        if (rangeChunks <= 0) {
            return;
        }
        Map<Integer, ShadowEntry> shadows = DhFarEntityManager.INSTANCE.getShadows();
        if (shadows.isEmpty()) {
            if (CrossTieConfig.farProxyDebugLogging) {
                long nowEmpty = System.nanoTime();
                if (nowEmpty - lastDebugLogNs >= 5_000_000_000L) {
                    lastDebugLogNs = nowEmpty;
                    CrossTie.LOGGER.info("[CrossTie-DH-Entity] shadows=0 rangeChunks={}", rangeChunks);
                }
            }
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        World world = (mc != null) ? mc.theWorld : null;
        EntityLivingBase view = (mc != null) ? mc.renderViewEntity : null;
        if (world == null || view == null) {
            return;
        }

        ensureDhReflect(dhRenderParamObj);
        if (!dhReflectOk) {
            return;
        }

        float pt;
        boolean reverseZ = false;
        boolean hasFrustum = false;
        String passName = null;
        try {
            pt = fDhPartialTicks.getFloat(dhRenderParamObj);
            if (!loadRowMajorToGlBuf(fDhProjectionMatrix.get(dhRenderParamObj), DH_PROJ_BUF, DH_MAT_TEMP)
                    || !loadRowMajorToGlBuf(fDhModelViewMatrix.get(dhRenderParamObj), DH_MV_BUF, DH_MAT_TEMP)) {
                return;
            }
            if (fDhMvmProjMatrix != null) {
                Object clip = fDhMvmProjMatrix.get(dhRenderParamObj);
                if (clip != null && loadRowMajorToGlBuf(clip, null, DH_CLIP_TEMP)) {
                    extractFrustumPlanesFromRowMajor(DH_CLIP_TEMP);
                    hasFrustum = true;
                }
            }
            Object renderDef = fDhRenderDefinition.get(dhRenderParamObj);
            if (renderDef != null && mGetDepthDirection != null && fFarDepth != null) {
                Object dir = mGetDepthDirection.invoke(renderDef);
                if (dir != null) {
                    reverseZ = fFarDepth.getFloat(dir) < 0.5F;
                }
            }
            if (fDhRenderPass != null) {
                Object pv = fDhRenderPass.get(dhRenderParamObj);
                passName = (pv != null) ? pv.toString() : null;
            }
        } catch (Throwable t) {
            return;
        }

        long nowNs = System.nanoTime();
        lastDhPassRenderNs = nowNs;
        lastDhReverseZ = reverseZ;

        // DH が OPAQUE / TRANSPARENT に分けて copyToMcTexture を呼ぶ場合の二重ブレンド防止
        if ("OPAQUE".equals(passName)) {
            lastDhOpaqueCallNs = nowNs;
        } else if ("TRANSPARENT".equals(passName) && lastDhOpaqueCallNs != 0L
                && nowNs - lastDhOpaqueCallNs < 50_000_000L) {
            lastDhOpaqueCallNs = 0L;
            return;
        }

        double camX = view.lastTickPosX + (view.posX - view.lastTickPosX) * pt;
        double camY = view.lastTickPosY + (view.posY - view.lastTickPosY) * pt;
        double camZ = view.lastTickPosZ + (view.posZ - view.lastTickPosZ) * pt;

        double maxDist = (double) rangeChunks * 16.0D;
        double maxDistSq = maxDist * maxDist;
        int clientChunks = DistantHorizonsCompat.getClientRenderDistanceChunks();
        // TE (DhRtmProxyRenderer#renderInDhPass) と同一基準: farPassStartDist (clientChunks
        // - 1) 以遠または未ロードチャンクのみ DH FBO へ描画
        int farPassStartChunks = Math.max(clientChunks - 1, 2);
        double farPassStartDist = (double) farPassStartChunks * 16.0D;
        double farPassStartDistSq = farPassStartDist * farPassStartDist;

        opaqueList.clear();
        transList.clear();
        frameFrustumCulled = 0;
        frameNearSkipped = 0;
        for (ShadowEntry entry : shadows.values()) {
            collectRenderCandidate(world, entry, camX, camY, camZ, pt, maxDistSq, farPassStartDistSq, hasFrustum, true);
        }
        if (CrossTieConfig.farProxyDebugLogging && nowNs - lastDebugLogNs >= 5_000_000_000L) {
            lastDebugLogNs = nowNs;
            CrossTie.LOGGER.info(
                    "[CrossTie-DH-Entity] shadows={} opaque={} trans={} nearSkip={} frustumCull={} dhRevZ={} farStart={}",
                    shadows.size(), opaqueList.size(), transList.size(), frameNearSkipped, frameFrustumCulled, reverseZ,
                    (int) farPassStartDist);
        }
        if (opaqueList.isEmpty() && transList.isEmpty()) {
            return;
        }

        int prevFbo = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        int prevProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int prevVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        int prevDepthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);

        if (dhFramebufferId > 0 && prevFbo != dhFramebufferId) {
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, dhFramebufferId);
        }
        if (prevProgram != 0) {
            GL20.glUseProgram(0);
        }
        if (prevVao != 0) {
            GL30.glBindVertexArray(0);
        }

        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glLoadMatrix(DH_PROJ_BUF);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        GL11.glLoadMatrix(DH_MV_BUF);

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_TEXTURE_BIT
                | GL11.GL_LIGHTING_BIT);
        mc.entityRenderer.enableLightmap(pt);
        OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
        GL11.glDisable(GL11.GL_FOG);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthFunc(reverseZ ? GL11.GL_GEQUAL : GL11.GL_LEQUAL);
        GL11.glDepthMask(true);
        GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
        GL11.glPolygonOffset(0.0F, 0.0F);
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glAlphaFunc(GL11.GL_GREATER, 0.05F);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glEnable(GL12.GL_RESCALE_NORMAL);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        RenderHelper.enableStandardItemLighting();

        inDhFboPass = true;
        renderingFarEntity = true;
        try {
            renderAllPasses(world, pt, true, reverseZ, false);
        } finally {
            renderingFarEntity = false;
            inDhFboPass = false;
            CrossTieShadeModelTracker.applyShadeModel(GL11.GL_FLAT);
            GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
            GL11.glPolygonOffset(0.0F, 0.0F);
            GL11.glDepthMask(true);
            RenderHelper.disableStandardItemLighting();
            mc.entityRenderer.disableLightmap(pt);
            GL11.glPopAttrib();
            // Angelica 2.3.x Core Profile GLSM 対策: 深度関数・アルファ関数・ブレンド・VAO/Program を明示完全復元
            GL11.glDepthFunc(prevDepthFunc != 0 ? prevDepthFunc : GL11.GL_LEQUAL);
            GL11.glAlphaFunc(GL11.GL_GREATER, 0.1F);
            GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glEnable(GL11.GL_CULL_FACE);
            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
            OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL30.glBindVertexArray(prevVao);
            GL20.glUseProgram(prevProgram);
            if (dhFramebufferId > 0 && prevFbo != dhFramebufferId) {
                GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, prevFbo);
            }
        }
    }

    /**
     * 境界帯の {@code pass == 1} 補完および Iris シェーダー ON 時（{@code copyToMcTexture} 未通過時）の
     * 深度遮蔽付きフォールバック描画（R-11）。
     */
    @SuppressWarnings("null")
    @SubscribeEvent
    public void onRenderWorldLast(RenderWorldLastEvent event) {
        if (!CrossTieConfig.farProxyEnabled) {
            return;
        }
        int rangeChunks = DistantHorizonsCompat.getEffectiveFarProxyRangeChunks();
        if (rangeChunks <= 0) {
            return;
        }
        Map<Integer, ShadowEntry> shadows = DhFarEntityManager.INSTANCE.getShadows();
        if (shadows.isEmpty()) {
            if (CrossTieConfig.farProxyDebugLogging) {
                long nowEmpty = System.nanoTime();
                if (nowEmpty - lastDebugLogNs >= 5_000_000_000L) {
                    lastDebugLogNs = nowEmpty;
                    CrossTie.LOGGER.info("[CrossTie-DH-Entity] shadows=0 rangeChunks={}", rangeChunks);
                }
            }
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        World world = (mc != null) ? mc.theWorld : null;
        EntityLivingBase view = (mc != null) ? mc.renderViewEntity : null;
        if (world == null || view == null) {
            return;
        }

        long nowNs = System.nanoTime();
        boolean dhPassActive = (nowNs - lastDhPassRenderNs) < 500_000_000L;
        float pt = event.partialTicks;
        double camX = view.lastTickPosX + (view.posX - view.lastTickPosX) * pt;
        double camY = view.lastTickPosY + (view.posY - view.lastTickPosY) * pt;
        double camZ = view.lastTickPosZ + (view.posZ - view.lastTickPosZ) * pt;
        double maxDist = (double) rangeChunks * 16.0D;
        double maxDistSq = maxDist * maxDist;
        int clientChunks = DistantHorizonsCompat.getClientRenderDistanceChunks();
        double dhFadeStart = DistantHorizonsCompat.getDhVanillaFadeStartBlocks();
        double opaqueFadeGuardDist = (double) Math.max(clientChunks - 3, 1) * 16.0D;
        if (dhFadeStart > 0.0D) {
            opaqueFadeGuardDist = Math.max(Math.min(opaqueFadeGuardDist, dhFadeStart - 4.0D), 32.0D);
        }
        double opaqueFadeGuardDistSq = opaqueFadeGuardDist * opaqueFadeGuardDist;

        // DH パス稼働時は TE (DhRtmProxyRenderer) と完全同一ルールでロード済み境界帯の pass == 1 のみ補完
        // （pass1FadeGuardDist = dhFadeStart 実値以内では実 Entity と二重合成しない）
        if (dhPassActive) {
            boundaryPass1List.clear();
            int baseVanillaInnerChunks = Math.max(clientChunks - 2, 1);
            double baseVanillaInnerDist = (double) baseVanillaInnerChunks * 16.0D;
            double pass1FadeGuardDist = (dhFadeStart > 0.0D) ? Math.max(dhFadeStart, 32.0D) : baseVanillaInnerDist;
            double pass1FadeGuardDistSq = pass1FadeGuardDist * pass1FadeGuardDist;

            PROJ_BUF.clear();
            GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, PROJ_BUF);
            float pm10 = PROJ_BUF.get(10);
            float pm14 = PROJ_BUF.get(14);
            float vanillaFar = (float) Math.max((double) clientChunks * 32.0D, 128.0D);
            if (pm10 < -1.000001F && pm14 < 0.0F) {
                float parsedFar = pm14 / (pm10 + 1.0F);
                if (Float.isFinite(parsedFar) && parsedFar > 16.0F) {
                    vanillaFar = parsedFar;
                }
            }
            double farExtendThreshold = Math.max((double) vanillaFar - 16.0D, (double) clientChunks * 16.0D);
            double farExtendThresholdSq = farExtendThreshold * farExtendThreshold;

            boolean includeVehicles = CrossTieConfig.isDHTrainRendererActivated;
            for (ShadowEntry entry : shadows.values()) {
                boolean isInstalled = MessageFarEntitySync.isInstalledKind(entry.kind);
                if (!includeVehicles && !isInstalled) {
                    continue;
                }
                if (entry.shadowEntity instanceof EntityVehicleBase
                        || entry.shadowEntity instanceof EntityInstalledObject) {
                    Entity e = entry.liveActive ? world.getEntityByID(entry.entityId) : entry.shadowEntity;
                    if (e == null || e.isDead)
                        e = entry.shadowEntity;
                    if (!DhFarEntityManager.isEntityChunkLoaded(world, e)) {
                        // 未ロード遠景は DH FBO 側で pass == 1 を描画済みのためスキップ
                        continue;
                    }
                    double rx, ry, rz;
                    float yaw, pitch, roll;
                    if (e instanceof EntityInstalledObject) {
                        EntityInstalledObject io = (EntityInstalledObject) e;
                        rx = io.getPreciseRenderPosX() - camX;
                        ry = io.getPreciseRenderPosY() - camY;
                        rz = io.getPreciseRenderPosZ() - camZ;
                        yaw = io.getPreciseRenderYaw();
                        pitch = io.getPreciseRenderPitch();
                        roll = io.rotationRoll;
                    } else {
                        rx = (e.lastTickPosX + (e.posX - e.lastTickPosX) * pt) - camX;
                        ry = (e.lastTickPosY + (e.posY - e.lastTickPosY) * pt) - camY;
                        rz = (e.lastTickPosZ + (e.posZ - e.lastTickPosZ) * pt) - camZ;
                        yaw = e.prevRotationYaw
                                + MathHelper.wrapAngleTo180_float(e.rotationYaw - e.prevRotationYaw) * pt;
                        pitch = e.prevRotationPitch + (e.rotationPitch - e.prevRotationPitch) * pt;
                        roll = (e instanceof EntityVehicleBase)
                                ? (((EntityVehicleBase<?>) e).prevRotationRoll
                                        + (((EntityVehicleBase<?>) e).rotationRoll
                                                - ((EntityVehicleBase<?>) e).prevRotationRoll) * pt)
                                : 0.0F;
                    }
                    double distSq = rx * rx + rz * rz;
                    // DH 側へ早期移譲済みの車両は pass == 1 も DH FBO 側で描画するため二重合成を防止
                    if (e instanceof EntityVehicleBase && shouldCancelVanillaVehicleRender(e, rx, rz)) {
                        continue;
                    }
                    if (distSq > pass1FadeGuardDistSq && distSq < farExtendThresholdSq && distSq <= maxDistSq) {
                        boundaryPass1List.add(new RenderCandidate(entry, e, rx, ry, rz, yaw, pitch, roll, distSq));
                    }
                }
            }
            if (boundaryPass1List.isEmpty()) {
                return;
            }
            GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            mc.entityRenderer.enableLightmap(pt);
            OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
            renderingFarEntity = true;
            inDhFboPass = false;
            try {
                Collections.sort(boundaryPass1List, FAR_TO_NEAR);
                for (int i = 0; i < boundaryPass1List.size(); i++) {
                    RenderCandidate rc = boundaryPass1List.get(i);
                    if (rc.renderEntity instanceof EntityInstalledObject) {
                        renderInstalledObject(rc, 1, pt, false, false);
                    } else if (rc.renderEntity instanceof EntityVehicleBase) {
                        renderVehiclePass1(rc, pt, false, false);
                    }
                }
            } finally {
                renderingFarEntity = false;
                CrossTieShadeModelTracker.applyShadeModel(GL11.GL_FLAT);
                GL11.glDepthMask(true);
                mc.entityRenderer.disableLightmap(pt);
                GL11.glPopAttrib();
            }
            return;
        }

        // Iris シェーダー有効時フォールバック: farPlane 拡張 + 15 行 GLSL 深度遮蔽 (R-11)
        opaqueList.clear();
        transList.clear();
        for (ShadowEntry entry : shadows.values()) {
            collectRenderCandidate(world, entry, camX, camY, camZ, pt, maxDistSq, opaqueFadeGuardDistSq, false, false);
        }
        if (opaqueList.isEmpty() && transList.isEmpty()) {
            return;
        }

        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        PROJ_BUF.clear();
        GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, PROJ_BUF);
        float m10 = PROJ_BUF.get(10);
        float m14 = PROJ_BUF.get(14);
        float nearP = 0.05F;
        if (m10 < -1.000001F && m14 < 0.0F) {
            float parsed = m14 / (m10 - 1.0F);
            if (Float.isFinite(parsed) && parsed > 0.001F) {
                nearP = parsed;
            }
        }
        float farP = (float) Math.max(maxDist * 1.5D, 512.0D);
        PROJ_BUF.put(10, -(farP + nearP) / (farP - nearP));
        PROJ_BUF.put(14, -(2.0F * farP * nearP) / (farP - nearP));
        PROJ_BUF.rewind();
        GL11.glLoadMatrix(PROJ_BUF);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);

        int prevProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int dhDepthTex = getDhDepthTextureId();
        boolean useDepthShader = (dhDepthTex > 0) && ensureDepthCullShader();

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_TEXTURE_BIT
                | GL11.GL_LIGHTING_BIT);
        mc.entityRenderer.enableLightmap(pt);
        if (useDepthShader) {
            OpenGlHelper.setActiveTexture(GL13.GL_TEXTURE2);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, dhDepthTex);
            OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
            GL20.glUseProgram(depthShaderProgram);
            GL20.glUniform1i(uMainTexLoc, 0);
            GL20.glUniform1i(uDepthTexLoc, 2);
            GL20.glUniform2f(uInvScreenLoc, 1.0F / Math.max(mc.displayWidth, 1), 1.0F / Math.max(mc.displayHeight, 1));
            GL20.glUniform1i(uReverseZLoc, lastDhReverseZ ? 1 : 0);
        }
        GL11.glDisable(GL11.GL_FOG);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthFunc(GL11.GL_LEQUAL);
        GL11.glEnable(GL12.GL_RESCALE_NORMAL);
        RenderHelper.enableStandardItemLighting();

        renderingFarEntity = true;
        inDhFboPass = false;
        try {
            renderAllPasses(world, pt, false, false, true);
        } finally {
            renderingFarEntity = false;
            CrossTieShadeModelTracker.applyShadeModel(GL11.GL_FLAT);
            GL11.glDepthMask(true);
            RenderHelper.disableStandardItemLighting();
            mc.entityRenderer.disableLightmap(pt);
            if (useDepthShader) {
                OpenGlHelper.setActiveTexture(GL13.GL_TEXTURE2);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
                OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
                GL20.glUseProgram(prevProgram);
            }
            GL11.glPopAttrib();
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
        }
    }

    private void collectRenderCandidate(World world, ShadowEntry entry, double camX, double camY, double camZ, float pt,
            double maxDistSq, double opaqueFadeGuardDistSq, boolean hasFrustum, boolean inDhPass) {
        if (!CrossTieConfig.isDHTrainRendererActivated && !MessageFarEntitySync.isInstalledKind(entry.kind)) {
            return;
        }
        if (entry.shadowCargo != null) {
            DhShadowCargo c = entry.shadowCargo;
            double wx = c.x, wy = c.y, wz = c.z;
            float yaw = c.yaw, pitch = c.pitch, roll = c.roll;
            if (!c.independent) {
                ShadowEntry parent = DhFarEntityManager.INSTANCE.getShadows().get(Integer.valueOf(c.parentEntityId));
                if (parent != null && parent.shadowEntity != null) {
                    Entity p = parent.shadowEntity;
                    double px = p.prevPosX + (p.posX - p.prevPosX) * pt;
                    double py = p.prevPosY + (p.posY - p.prevPosY) * pt;
                    double pz = p.prevPosZ + (p.posZ - p.prevPosZ) * pt;
                    float pyaw = p.prevRotationYaw
                            + MathHelper.wrapAngleTo180_float(p.rotationYaw - p.prevRotationYaw) * pt;
                    float ppitch = p.prevRotationPitch + (p.rotationPitch - p.prevRotationPitch) * pt;
                    float proll = (p instanceof EntityVehicleBase) ? (((EntityVehicleBase<?>) p).prevRotationRoll
                            + (((EntityVehicleBase<?>) p).rotationRoll - ((EntityVehicleBase<?>) p).prevRotationRoll)
                                    * pt)
                            : 0.0F;
                    Vec3 off = new Vec3(c.partX, c.partY, c.partZ);
                    off = off.rotateAroundZ(-proll).rotateAroundX(ppitch).rotateAroundY(pyaw);
                    wx = px + off.getX();
                    wy = py + off.getY();
                    wz = pz + off.getZ();
                    yaw = pyaw;
                    pitch = ppitch;
                    roll = proll;
                }
            }
            double rx = wx - camX, ry = wy - camY, rz = wz - camZ;
            double distSq = rx * rx + rz * rz;
            if (distSq > maxDistSq || distSq <= opaqueFadeGuardDistSq) {
                return;
            }
            if (hasFrustum && !isSphereInFrustum(rx, ry, rz, 6.0F)) {
                return;
            }
            opaqueList.add(new RenderCandidate(entry, null, rx, ry, rz, yaw, pitch, roll, distSq));
            return;
        }

        Entity e = entry.shadowEntity;
        if (e == null) {
            return;
        }
        // R-06/R-10: ロード済みかつ準備完了の近距離実体が存在すればスキップ
        boolean chunkLoaded = DhFarEntityManager.isEntityChunkLoaded(world, e);
        if (entry.liveActive && entry.entityId >= 0) {
            Entity live = world.getEntityByID(entry.entityId);
            if (live != null && !live.isDead && DhFarEntityManager.isEntityChunkLoaded(world, live)) {
                chunkLoaded = true;
                double lrx = (live.lastTickPosX + (live.posX - live.lastTickPosX) * pt) - camX;
                double lrz = (live.lastTickPosZ + (live.posZ - live.lastTickPosZ) * pt) - camZ;
                if (lrx * lrx + lrz * lrz < opaqueFadeGuardDistSq) {
                    frameNearSkipped++;
                    return;
                }
                // フェード遷移帯（farPassStartDist 以遠）では実体を直接描画して 0 フレーム切替
                e = live;
            }
        }

        double rx, ry, rz;
        float yaw, pitch, roll;
        if (e instanceof EntityInstalledObject) {
            EntityInstalledObject io = (EntityInstalledObject) e;
            rx = io.getPreciseRenderPosX() - camX;
            ry = io.getPreciseRenderPosY() - camY;
            rz = io.getPreciseRenderPosZ() - camZ;
            yaw = io.getPreciseRenderYaw();
            pitch = io.getPreciseRenderPitch();
            roll = io.rotationRoll;
        } else {
            rx = (e.lastTickPosX + (e.posX - e.lastTickPosX) * pt) - camX;
            ry = (e.lastTickPosY + (e.posY - e.lastTickPosY) * pt) - camY;
            rz = (e.lastTickPosZ + (e.posZ - e.lastTickPosZ) * pt) - camZ;
            yaw = e.prevRotationYaw + MathHelper.wrapAngleTo180_float(e.rotationYaw - e.prevRotationYaw) * pt;
            pitch = e.prevRotationPitch + (e.rotationPitch - e.prevRotationPitch) * pt;
            roll = (e instanceof EntityVehicleBase) ? (((EntityVehicleBase<?>) e).prevRotationRoll
                    + (((EntityVehicleBase<?>) e).rotationRoll - ((EntityVehicleBase<?>) e).prevRotationRoll) * pt)
                    : 0.0F;
        }
        double distSq = rx * rx + rz * rz;
        if (distSq > maxDistSq) {
            return;
        }
        // TE (DhRtmProxyRenderer#renderInDhPass) と同一: chunkLoaded かつ境界手前は DH FBO
        // へ描画しない。
        // ただし EntityInstalledObject（車止め・ATC・検知器・地上子）は RTM の追跡距離が 160m 固定のため、
        // 描画距離 12c+ で実体がデスポーン済み (!entry.liveActive) の場合は nearSkip せず即座に引き継ぐ。
        boolean installedDespawned = (entry.shadowEntity instanceof EntityInstalledObject) && !entry.liveActive;
        if (inDhPass && chunkLoaded && !installedDespawned && distSq < opaqueFadeGuardDistSq) {
            frameNearSkipped++;
            return;
        }
        if (chunkLoaded && entry.shadowEntity instanceof EntityInstalledObject && !installedDespawned
                && distSq < opaqueFadeGuardDistSq) {
            frameNearSkipped++;
            return;
        }
        float cullRadius = 6.0F;
        if (e instanceof EntityTrainBase) {
            try {
                TrainConfig cfg = ((EntityTrainBase) e).getModelSet().getConfig();
                if (cfg != null) {
                    cullRadius = Math.max(cfg.trainDistance + 4.0F, 12.0F);
                }
            } catch (Throwable ignored) {
                cullRadius = 15.0F;
            }
        }
        if (hasFrustum && !isSphereInFrustum(rx, ry, rz, cullRadius)) {
            frameFrustumCulled++;
            return;
        }

        RenderCandidate rc = new RenderCandidate(entry, e, rx, ry, rz, yaw, pitch, roll, distSq);
        opaqueList.add(rc);
        if (e instanceof EntityVehicleBase) {
            try {
                Object raw = ((EntityVehicleBase<?>) e).getModelSet();
                if (raw instanceof ModelSetVehicleBaseClient) {
                    ModelSetVehicleBaseClient<?> ms = (ModelSetVehicleBaseClient<?>) raw;
                    if (!ms.isDummy() && ms.vehicleModel != null && (ms.vehicleModel.alphaBlend
                            || ms.getConfig().headLights != null || ms.getConfig().tailLights != null)) {
                        // TE (DhRtmProxyRenderer#renderInDhPass) と同一:
                        // chunkLoaded な境界帯のうちバニラ MC 描画が残る距離帯の pass == 1 は onRenderWorldLast 側へ一本化。
                        // ただし safeHandoffDist 以遠はバニラ車両描画をキャンセル済みのため DH FBO 側で pass == 1 を描画する。
                        double handoffDist = getSafeDhVehicleHandoffDist();
                        if (inDhPass && chunkLoaded && distSq < handoffDist * handoffDist) {
                            return;
                        }
                        transList.add(rc);
                    }
                }
            } catch (Throwable ignored) {
            }
        } else if (e instanceof EntityInstalledObject) {
            try {
                Object raw = ((EntityInstalledObject) e).getModelSet();
                if (raw instanceof ModelSetMachineClient) {
                    ModelSetMachineClient ms = (ModelSetMachineClient) raw;
                    if (!ms.isDummy() && ms.modelObj != null && ms.modelObj.alphaBlend) {
                        if (inDhPass && chunkLoaded && !installedDespawned) {
                            return;
                        }
                        transList.add(rc);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private void renderAllPasses(World world, float pt, boolean inDhFbo, boolean reverseZ, boolean skipLightEffect) {
        // F-1: 遠景ライト視認性ブースト開始
        DhFarLightGlowRenderer.beginFrame(world, pt);

        // 1. Pass 0: 通常不透明（車体 + 方向幕 + 台車 + 座席インライン + 積載物 + 設置物）
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glDepthMask(true);
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glAlphaFunc(GL11.GL_EQUAL, 1.0F);
        for (int i = 0; i < opaqueList.size(); i++) {
            RenderCandidate rc = opaqueList.get(i);
            if (rc.entry.shadowCargo != null) {
                renderCargoPass0(rc);
            } else if (rc.renderEntity instanceof EntityInstalledObject) {
                renderInstalledObject(rc, 0, pt, inDhFbo, reverseZ);
            } else if (rc.renderEntity instanceof EntityVehicleBase) {
                renderVehiclePass0(rc, pt, inDhFbo, reverseZ);
            }
        }
        GL11.glAlphaFunc(GL11.GL_GREATER, 0.1F);

        // 2. Pass > 1: 発光部 (pass = 2: 消灯 / 3: 前照灯 / 4: 尾灯 + 設置物・台車の発光)
        for (int i = 0; i < opaqueList.size(); i++) {
            RenderCandidate rc = opaqueList.get(i);
            if (rc.renderEntity instanceof EntityInstalledObject) {
                renderInstalledObject(rc, 2, pt, inDhFbo, reverseZ);
            } else if (rc.renderEntity instanceof EntityVehicleBase) {
                renderVehicleLights(rc, pt, inDhFbo, reverseZ);
            }
        }

        // 3. Pass 1: 半透明（窓ガラス・ライトエフェクト・設置物半透明）遠→近ソート
        if (!transList.isEmpty()) {
            Collections.sort(transList, FAR_TO_NEAR);
            for (int i = 0; i < transList.size(); i++) {
                RenderCandidate rc = transList.get(i);
                if (rc.renderEntity instanceof EntityInstalledObject) {
                    renderInstalledObject(rc, 1, pt, inDhFbo, reverseZ);
                } else {
                    renderVehiclePass1(rc, pt, inDhFbo, reverseZ);
                    if (!skipLightEffect && !NGTUtilClient.usingShader() && rc.distSq <= LIGHT_EFFECT_MAX_DIST_SQ) {
                        renderVehicleLightEffect(rc, inDhFbo);
                    }
                    if (CrossTieConfig.farLightBoostEnabled) {
                        queueVehicleFarLightGlow(rc);
                    }
                }
            }
        }

        // F-1: 前照灯・尾灯の遠方ビルボードグロウを一括描画（1 draw call）
        DhFarLightGlowRenderer.flush(inDhFbo);
    }

    private void queueVehicleFarLightGlow(RenderCandidate rc) {
        EntityVehicleBase<?> vehicle = (EntityVehicleBase<?>) rc.renderEntity;
        if (!(vehicle instanceof EntityTrainBase)) {
            return;
        }
        ModelSetVehicleBaseClient<?> modelSet;
        try {
            Object raw = vehicle.getModelSet();
            if (!(raw instanceof ModelSetVehicleBaseClient)) {
                return;
            }
            modelSet = (ModelSetVehicleBaseClient<?>) raw;
            if (modelSet.isDummy()) {
                return;
            }
        } catch (Throwable t) {
            return;
        }
        VehicleBaseConfig cfg = modelSet.getConfig();
        if (cfg == null || (cfg.headLights == null && cfg.tailLights == null)) {
            return;
        }
        EntityTrainBase train = (EntityTrainBase) vehicle;
        int dir = train.getTrainDirection();
        byte mode = train.getTrainState(TrainStateType.State_Light.id).data;
        if (mode <= 0) {
            return;
        }
        boolean b0 = train.getConnectedTrain(dir) == null;
        boolean b1 = train.getConnectedTrain(1 - dir) == null;
        boolean single = (cfg instanceof TrainConfig) && ((TrainConfig) cfg).isSingleTrain && b0 && b1;
        int renderModeHead = single ? (mode == 1 ? dir : (mode == 2 ? 2 : -1))
                : (((mode == 1 && b0) || mode == 2) ? 0 : -1);
        int renderModeTail = single ? (mode == 1 ? 1 - dir : (mode == 2 ? 2 : -1))
                : (((mode == 1 && !b0 && b1) || mode == 2) ? 0 : -1);
        if (renderModeHead < 0 && renderModeTail < 0) {
            return;
        }

        double dist = Math.sqrt(rc.distSq);
        float sky = (vehicle instanceof DhShadowTrain) ? ((((DhShadowTrain) vehicle).shadowPackedLight >>> 4) & 0xF)
                : 15;
        if (renderModeHead >= 0 && cfg.headLights != null) {
            for (Light l : cfg.headLights) {
                if (l == null || (l.type == 1 && sky > 10)) {
                    continue;
                }
                queueOneFarVehicleLight(rc, cfg, l, renderModeHead, dist, 0.90F);
            }
        }
        if (renderModeTail >= 0 && cfg.tailLights != null) {
            for (Light l : cfg.tailLights) {
                if (l == null || (l.type == 1 && sky > 10)) {
                    continue;
                }
                queueOneFarVehicleLight(rc, cfg, l, renderModeTail, dist, 0.80F);
            }
        }
    }

    private void queueOneFarVehicleLight(RenderCandidate rc, VehicleBaseConfig cfg, Light light, int mode, double dist,
            float baseAlpha) {
        if (mode == 2) {
            queueOneFarVehicleLight(rc, cfg, light, 0, dist, baseAlpha);
            queueOneFarVehicleLight(rc, cfg, light, 1, dist, baseAlpha);
            return;
        }
        float lx = light.pos[0] + cfg.offset[0];
        float ly = light.pos[1] + cfg.offset[1];
        float lz = (mode == 0 ? light.pos[2] : -light.pos[2]) + cfg.offset[2];

        this.tempLightVec.setValue(lx, ly, lz);
        this.tempLightVec.rotateAroundZ(NGTMath.toRadians(rc.roll));
        this.tempLightVec.rotateAroundX(NGTMath.toRadians(-rc.pitch));
        this.tempLightVec.rotateAroundY(NGTMath.toRadians(rc.yaw));

        double wx = rc.x + this.tempLightVec.xCoord;
        double wy = rc.y + this.tempLightVec.yCoord;
        double wz = rc.z + this.tempLightVec.zCoord;
        float baseRad = Math.max(0.18F, Math.min(0.65F, light.r * 1.4F));
        DhFarLightGlowRenderer.queueLight(wx, wy, wz, dist, baseRad, light.color, baseAlpha);
    }

    private void applyEntityLightmap(RenderCandidate rc) {
        Entity e = rc.renderEntity;
        int packed = 0;
        if (e instanceof DhShadowTrain) {
            packed = e.getBrightnessForRender(0.0F);
        } else if (e instanceof DhShadowVehicle) {
            byte pl = ((DhShadowVehicle) e).shadowPackedLight;
            packed = (((pl >>> 4) & 0xF) << 20) | ((pl & 0xF) << 4);
        } else if (e instanceof DhShadowInstalled) {
            byte pl = ((DhShadowInstalled) e).shadowPackedLight;
            packed = (((pl >>> 4) & 0xF) << 20) | ((pl & 0xF) << 4);
        } else if (e != null) {
            // 実 Entity でもチャンクがアンロード済み (EmptyChunk) だと getBrightnessForRender が 0（真っ黒）を返すため
            // 実チャンクが存在する場合のみ参照し、未ロードまたは 0 の場合はサーバー同期済みシャドウ光量へフォールバックする
            if (DhFarEntityManager.isEntityChunkLoaded(e.worldObj, e)) {
                packed = e.getBrightnessForRender(0.0F);
            }
            if (packed == 0 && rc.entry != null && rc.entry.shadowEntity != null) {
                Entity se = rc.entry.shadowEntity;
                if (se instanceof DhShadowTrain) {
                    packed = se.getBrightnessForRender(0.0F);
                } else if (se instanceof DhShadowVehicle) {
                    byte pl = ((DhShadowVehicle) se).shadowPackedLight;
                    packed = (((pl >>> 4) & 0xF) << 20) | ((pl & 0xF) << 4);
                } else if (se instanceof DhShadowInstalled) {
                    byte pl = ((DhShadowInstalled) se).shadowPackedLight;
                    packed = (((pl >>> 4) & 0xF) << 20) | ((pl & 0xF) << 4);
                }
            }
        }
        if (packed == 0) {
            packed = 0x00F00000;
        }
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, (float) (packed & 0xFFFF),
                (float) ((packed >>> 16) & 0xFFFF));
    }

    private void renderVehiclePass0(RenderCandidate rc, float pt, boolean inDhFbo, boolean reverseZ) {
        EntityVehicleBase<?> vehicle = (EntityVehicleBase<?>) rc.renderEntity;
        ModelSetVehicleBaseClient<?> modelSet;
        try {
            Object raw = vehicle.getModelSet();
            if (!(raw instanceof ModelSetVehicleBaseClient))
                return;
            modelSet = (ModelSetVehicleBaseClient<?>) raw;
            if (modelSet.isDummy() || modelSet.vehicleModel == null)
                return;
        } catch (Throwable t) {
            return;
        }
        VehicleBaseConfig cfg = modelSet.getConfig();
        applyEntityLightmap(rc);

        GL11.glPushMatrix();
        GL11.glTranslated(rc.x, rc.y, rc.z);
        GL11.glRotatef(rc.yaw, 0.0F, 1.0F, 0.0F);
        GL11.glRotatef(-rc.pitch, 1.0F, 0.0F, 0.0F);
        GL11.glRotatef(rc.roll, 0.0F, 0.0F, 1.0F);
        float[] off = cfg.offset;
        GL11.glTranslated(off[0], off[1], off[2]);

        CrossTiePartsRenderContext.setCurrentVehicle(vehicle);
        try {
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDepthMask(true);
            GL11.glEnable(GL11.GL_ALPHA_TEST);
            GL11.glAlphaFunc(GL11.GL_EQUAL, 1.0F);
            if (!cfg.doCulling)
                GL11.glDisable(GL11.GL_CULL_FACE);
            if (cfg.smoothing)
                CrossTieShadeModelTracker.applyShadeModel(GL11.GL_SMOOTH);

            modelSet.vehicleModel.renderWithTexture(vehicle, 0, pt);

            if (cfg.smoothing)
                CrossTieShadeModelTracker.applyShadeModel(GL11.GL_FLAT);
            if (!cfg.doCulling)
                GL11.glEnable(GL11.GL_CULL_FACE);
            GL11.glAlphaFunc(GL11.GL_GREATER, 0.1F);

            // 方向幕 (非 Stream 実装)
            if (modelSet.rollsignTexture != null && cfg.rollsigns != null && cfg.rollsignNames != null
                    && cfg.rollsignNames.length > 0) {
                renderRollsign(vehicle, modelSet, inDhFbo, reverseZ);
            }

            // 座席インライン描画 (EntityFloor 0 バイト・0 Entity)
            float[][] seats = DhFarEntityManager.INSTANCE.getVisibleSeatSlots(modelSet);
            if (seats.length > 0) {
                renderSeatsInline(vehicle, seats);
            }
        } catch (Throwable ignored) {
        } finally {
            CrossTiePartsRenderContext.setCurrentVehicle(null);
            restoreEntityPassGlState(0, inDhFbo, reverseZ);
            GL11.glPopMatrix();
        }

        // 台車描画 (RenderBogie 同一変換：親補間座標 + 回転済み bogiePos)
        if (vehicle instanceof EntityTrainBase && modelSet instanceof ModelSetTrainClient) {
            applyEntityLightmap(rc);
            renderBogies((EntityTrainBase) vehicle, (ModelSetTrainClient) modelSet, rc, pt, inDhFbo, reverseZ);
        }
    }

    private void renderBogies(EntityTrainBase train, ModelSetTrainClient modelSet, RenderCandidate rc, float pt,
            boolean inDhFbo, boolean reverseZ) {
        TrainConfig cfg = (TrainConfig) modelSet.getConfig();
        float[][] bPos = cfg.getBogiePos();
        if (bPos == null || modelSet.bogieModels == null) {
            return;
        }
        for (int i = 0; i < 2 && i < bPos.length && i < modelSet.bogieModels.length; i++) {
            EntityBogie bogie = train.getBogie(i);
            if (bogie == null || modelSet.bogieModels[i] == null)
                continue;
            Vec3 v = new Vec3(bPos[i][0], bPos[i][1], bPos[i][2]);
            v = v.rotateAroundX(rc.pitch).rotateAroundY(rc.yaw);
            float byaw = bogie.prevRotationYaw
                    + MathHelper.wrapAngleTo180_float(bogie.rotationYaw - bogie.prevRotationYaw) * pt;
            float bpitch = bogie.prevRotationPitch + (bogie.rotationPitch - bogie.prevRotationPitch) * pt;
            float broll = bogie.prevRotationRoll + (bogie.rotationRoll - bogie.prevRotationRoll) * pt;

            GL11.glPushMatrix();
            try {
                GL11.glDisable(GL11.GL_CULL_FACE);
                GL11.glTranslated(rc.x + v.getX(), rc.y + v.getY(), rc.z + v.getZ());
                GL11.glRotatef(byaw, 0.0F, 1.0F, 0.0F);
                GL11.glRotatef(-bpitch, 1.0F, 0.0F, 0.0F);
                GL11.glRotatef(broll, 0.0F, 0.0F, 1.0F);
                modelSet.bogieModels[i].render(bogie, cfg, 0, pt);
            } catch (Throwable ignored) {
            } finally {
                restoreEntityPassGlState(0, inDhFbo, reverseZ);
                GL11.glPopMatrix();
            }
        }
    }

    private void renderSeatsInline(EntityVehicleBase<?> vehicle, float[][] slots) {
        if (!seatReflectTried) {
            seatReflectTried = true;
            try {
                sharedSeatModel = new ModelCrossSeat();
                Field f = ModelCrossSeat.class.getDeclaredField("Shape3");
                f.setAccessible(true);
                seatShape3 = (ModelRenderer) f.get(sharedSeatModel);
            } catch (Throwable ignored) {
                sharedSeatModel = null;
                seatShape3 = null;
            }
        }
        if (sharedSeatModel == null) {
            return;
        }
        NGTUtilClient.bindTexture(SEAT_TEXTURE);
        if (seatShape3 != null) {
            seatShape3.rotateAngleX = (float) Math
                    .toRadians((float) vehicle.seatRotation * 17.0F / (float) EntityVehicleBase.MAX_SEAT_ROTATION);
        }
        for (int i = 0; i < slots.length; i++) {
            float[] s = slots[i];
            GL11.glPushMatrix();
            GL11.glTranslatef(s[0], s[1], s[2]);
            GL11.glScalef(1.0F, -1.0F, -1.0F);
            sharedSeatModel.render(vehicle, 0.0F, 0.0F, -0.1F, 0.0F, 0.0F, 0.0625F);
            GL11.glPopMatrix();
        }
    }

    private void renderRollsign(EntityVehicleBase<?> vehicle, ModelSetVehicleBaseClient<?> modelSet, boolean inDhFbo,
            boolean reverseZ) {
        Rollsign[] rollsigns = modelSet.getConfig().rollsigns;
        int nameCount = modelSet.getConfig().rollsignNames.length;
        if (rollsigns == null || nameCount <= 0) {
            return;
        }
        GL11.glPushMatrix();
        if (inDhFbo) {
            // factor=0.0F（定数バイアスのみ）でかすめ角ポリゴンの外板突き抜けを物理的に防止
            GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);
            float units = reverseZ ? 2.0F : -2.0F;
            GL11.glPolygonOffset(0.0F, units);
        }
        try {
            NGTUtilClient.bindTexture(modelSet.rollsignTexture);
            Tessellator tess = Tessellator.instance;
            for (int i = 0; i < rollsigns.length; i++) {
                Rollsign rs = rollsigns[i];
                if (rs == null || rs.uv == null || rs.pos == null)
                    continue;
                if (!rs.disableLighting) {
                    GLHelper.disableLighting();
                    GLHelper.setLightmapMaxBrightness();
                }
                float f0 = (rs.uv[3] - rs.uv[2]) / nameCount;
                float uMin = rs.uv[0];
                float uMax = rs.uv[1];
                float f1 = 0.0F;
                if (vehicle instanceof EntityTrainBase) {
                    EntityTrainBase train = (EntityTrainBase) vehicle;
                    f1 = rs.doAnimation ? train.getRollsignAnimation() : train.getTrainStateData(8);
                }
                float vMin = rs.uv[2] + f0 * f1;
                float vMax = rs.uv[2] + f0 * (f1 + 1.0F);
                tess.startDrawingQuads();
                for (int p = 0; p < rs.pos.length; p++) {
                    float[][] pos = rs.pos[p];
                    tess.addVertexWithUV(pos[3][0], pos[3][1], pos[3][2], uMin, vMin);
                    tess.addVertexWithUV(pos[2][0], pos[2][1], pos[2][2], uMin, vMax);
                    tess.addVertexWithUV(pos[1][0], pos[1][1], pos[1][2], uMax, vMax);
                    tess.addVertexWithUV(pos[0][0], pos[0][1], pos[0][2], uMax, vMin);
                }
                tess.draw();
                if (!rs.disableLighting) {
                    GLHelper.enableLighting();
                }
            }
        } finally {
            if (inDhFbo) {
                GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
                GL11.glPolygonOffset(0.0F, 0.0F);
            }
            GL11.glPopMatrix();
        }
    }

    /**
     * {@code RenderVehicleBase#renderLight} と完全同一条件で {@code pass = 2, 3, 4} を描画する。
     */
    private void renderVehicleLights(RenderCandidate rc, float pt, boolean inDhFbo, boolean reverseZ) {
        EntityVehicleBase<?> vehicle = (EntityVehicleBase<?>) rc.renderEntity;
        ModelSetVehicleBaseClient<?> modelSet;
        try {
            Object raw = vehicle.getModelSet();
            if (!(raw instanceof ModelSetVehicleBaseClient))
                return;
            modelSet = (ModelSetVehicleBaseClient<?>) raw;
            if (modelSet.isDummy() || modelSet.vehicleModel == null || !modelSet.vehicleModel.light)
                return;
        } catch (Throwable t) {
            return;
        }
        VehicleBaseConfig cfg = modelSet.getConfig();
        boolean isTrain = vehicle instanceof EntityTrainBase;
        int dir = 0;
        byte mode = 0;
        boolean b0 = false;
        boolean b1 = false;
        if (isTrain) {
            EntityTrainBase train = (EntityTrainBase) vehicle;
            dir = train.getTrainDirection();
            mode = train.getTrainState(TrainStateType.State_Light.id).data;
            b0 = train.getConnectedTrain(dir) == null;
            b1 = train.getConnectedTrain(1 - dir) == null;
        }
        boolean single = isTrain && (cfg instanceof TrainConfig) && ((TrainConfig) cfg).isSingleTrain && b0 && b1;

        applyEntityLightmap(rc);
        GL11.glPushMatrix();
        GL11.glTranslated(rc.x, rc.y, rc.z);
        GL11.glRotatef(rc.yaw, 0.0F, 1.0F, 0.0F);
        GL11.glRotatef(-rc.pitch, 1.0F, 0.0F, 0.0F);
        GL11.glRotatef(rc.roll, 0.0F, 0.0F, 1.0F);
        GL11.glTranslated(cfg.offset[0], cfg.offset[1], cfg.offset[2]);

        CrossTiePartsRenderContext.setCurrentVehicle(vehicle);
        try {
            if (!cfg.doCulling)
                GL11.glDisable(GL11.GL_CULL_FACE);
            if (cfg.smoothing)
                CrossTieShadeModelTracker.applyShadeModel(GL11.GL_SMOOTH);

            for (int i = 0; i < 3; i++) {
                boolean doRender;
                if (single) {
                    doRender = (i == 0) ? (mode == 0 || mode == 1)
                            : (i == 1 ? ((mode == 1 && dir == 0) || mode == 2)
                                    : ((mode == 1 && dir == 1) || mode == 2));
                } else {
                    doRender = (i == 0) ? (mode == 0 || mode == 1)
                            : (i == 1 ? ((mode == 1 && b0) || mode == 2) : ((mode == 1 && !b0 && b1) || mode == 2));
                }
                if (!doRender)
                    continue;
                if (i == 0) {
                    // pass == 2 は車内照明・ドア上部内装を含むためポリゴンオフセットを掛けず内壁浮きを防止
                    GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
                    GL11.glPolygonOffset(0.0F, 0.0F);
                    GL11.glDisable(GL11.GL_BLEND);
                    GL11.glDepthMask(true);
                    modelSet.vehicleModel.renderWithTexture(vehicle, 2, pt);
                } else {
                    // RenderVehicleBase と完全同一: pass == 3, 4 にもポリゴンオフセットを掛けない
                    // （slope-scaled factor が掛かると車内ドア枠のかすめ角ポリゴンが外壁を突き抜けて白いコの字線になる）
                    GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
                    GL11.glPolygonOffset(0.0F, 0.0F);
                    GLHelper.disableLighting();
                    GLHelper.setLightmapMaxBrightness();
                    GL11.glDepthMask(false);
                    GL11.glEnable(GL11.GL_BLEND);
                    if (inDhFbo) {
                        GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE,
                                GL11.GL_ONE_MINUS_SRC_ALPHA);
                    } else {
                        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                    }
                    GL11.glColor4f(1.0F, 1.0F, 1.0F, 0.8F);
                    modelSet.vehicleModel.renderWithTexture(vehicle, i + 2, pt);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (inDhFbo) {
                GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
                GL11.glPolygonOffset(0.0F, 0.0F);
            }
            CrossTiePartsRenderContext.setCurrentVehicle(null);
            restoreEntityPassGlState(2, inDhFbo, reverseZ);
            GL11.glPopMatrix();
        }
    }

    private void renderVehiclePass1(RenderCandidate rc, float pt, boolean inDhFbo, boolean reverseZ) {
        EntityVehicleBase<?> vehicle = (EntityVehicleBase<?>) rc.renderEntity;
        ModelSetVehicleBaseClient<?> modelSet;
        try {
            Object raw = vehicle.getModelSet();
            if (!(raw instanceof ModelSetVehicleBaseClient))
                return;
            modelSet = (ModelSetVehicleBaseClient<?>) raw;
            if (modelSet.isDummy() || modelSet.vehicleModel == null || !modelSet.vehicleModel.alphaBlend)
                return;
        } catch (Throwable t) {
            return;
        }
        VehicleBaseConfig cfg = modelSet.getConfig();
        applyEntityLightmap(rc);

        GL11.glPushMatrix();
        GL11.glTranslated(rc.x, rc.y, rc.z);
        GL11.glRotatef(rc.yaw, 0.0F, 1.0F, 0.0F);
        GL11.glRotatef(-rc.pitch, 1.0F, 0.0F, 0.0F);
        GL11.glRotatef(rc.roll, 0.0F, 0.0F, 1.0F);
        GL11.glTranslated(cfg.offset[0], cfg.offset[1], cfg.offset[2]);

        CrossTiePartsRenderContext.setCurrentVehicle(vehicle);
        try {
            if (!cfg.doCulling)
                GL11.glDisable(GL11.GL_CULL_FACE);
            if (cfg.smoothing)
                CrossTieShadeModelTracker.applyShadeModel(GL11.GL_SMOOTH);
            GL11.glDepthMask(false);
            GL11.glEnable(GL11.GL_BLEND);
            if (inDhFbo) {
                GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE,
                        GL11.GL_ONE_MINUS_SRC_ALPHA);
            } else {
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            }
            GL11.glEnable(GL11.GL_ALPHA_TEST);
            GL11.glAlphaFunc(GL11.GL_LESS, 1.0F);

            modelSet.vehicleModel.renderWithTexture(vehicle, 1, pt);
        } catch (Throwable ignored) {
        } finally {
            CrossTiePartsRenderContext.setCurrentVehicle(null);
            restoreEntityPassGlState(1, inDhFbo, reverseZ);
            GL11.glPopMatrix();
        }
    }

    private void renderVehicleLightEffect(RenderCandidate rc, boolean inDhFbo) {
        EntityVehicleBase<?> vehicle = (EntityVehicleBase<?>) rc.renderEntity;
        if (!(vehicle instanceof EntityTrainBase))
            return;
        ModelSetVehicleBaseClient<?> modelSet;
        try {
            Object raw = vehicle.getModelSet();
            if (!(raw instanceof ModelSetVehicleBaseClient))
                return;
            modelSet = (ModelSetVehicleBaseClient<?>) raw;
            if (modelSet.isDummy())
                return;
        } catch (Throwable t) {
            return;
        }
        VehicleBaseConfig cfg = modelSet.getConfig();
        if (cfg.headLights == null || cfg.tailLights == null)
            return;

        EntityTrainBase train = (EntityTrainBase) vehicle;
        int dir = train.getTrainDirection();
        byte mode = train.getTrainState(TrainStateType.State_Light.id).data;
        if (mode <= 0)
            return;

        boolean b0 = train.getConnectedTrain(dir) == null;
        boolean b1 = train.getConnectedTrain(1 - dir) == null;
        boolean single = (cfg instanceof TrainConfig) && ((TrainConfig) cfg).isSingleTrain && b0 && b1;
        int renderModeHead = single ? (mode == 1 ? dir : (mode == 2 ? 2 : -1))
                : (((mode == 1 && b0) || mode == 2) ? 0 : -1);
        int renderModeTail = single ? (mode == 1 ? 1 - dir : (mode == 2 ? 2 : -1))
                : (((mode == 1 && !b0 && b1) || mode == 2) ? 0 : -1);
        if (renderModeHead < 0 && renderModeTail < 0)
            return;

        int sky = (vehicle instanceof DhShadowTrain) ? ((((DhShadowTrain) vehicle).shadowPackedLight >>> 4) & 0xF) : 15;
        GL11.glPushMatrix();
        try {
            GL11.glTranslated(rc.x, rc.y, rc.z);
            GL11.glRotatef(rc.yaw, 0.0F, 1.0F, 0.0F);
            GL11.glRotatef(-rc.pitch, 1.0F, 0.0F, 0.0F);
            GL11.glRotatef(rc.roll, 0.0F, 0.0F, 1.0F);
            GL11.glTranslated(cfg.offset[0], cfg.offset[1], cfg.offset[2]);

            GLHelper.disableLighting();
            GLHelper.setLightmapMaxBrightness();
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDepthMask(false);
            GL11.glEnable(GL11.GL_BLEND);
            // DH FBO 内では alpha チャンネルを破壊しない glBlendFuncSeparate を使用
            if (inDhFbo) {
                GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO, GL11.GL_ONE);
            } else {
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            }
            CrossTieShadeModelTracker.applyShadeModel(GL11.GL_SMOOTH);

            this.tempNormal.setValue(0.0D, 0.0D, 1.0D);
            this.tempNormal.rotateAroundY(NGTMath.toRadians(vehicle.rotationYaw));
            this.tempNormal.rotateAroundZ(NGTMath.toRadians(vehicle.rotationPitch));
            this.tempLightVecF.set((float) this.tempNormal.xCoord, (float) this.tempNormal.yCoord,
                    (float) this.tempNormal.zCoord);

            if (renderModeHead >= 0) {
                for (Light l : cfg.headLights) {
                    if (l.type == 1 && sky > 10)
                        continue;
                    drawOneLightEffect(vehicle, l, renderModeHead);
                }
            }
            if (renderModeTail >= 0) {
                for (Light l : cfg.tailLights) {
                    if (l.type == 1 && sky > 10)
                        continue;
                    drawOneLightEffect(vehicle, l, renderModeTail);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            restoreEntityPassGlState(1, inDhFbo, lastDhReverseZ);
            GL11.glPopMatrix();
        }
    }

    private void drawOneLightEffect(EntityVehicleBase<?> vehicle, Light light, int mode) {
        if (mode == 2) {
            drawOneLightEffect(vehicle, light, 0);
            drawOneLightEffect(vehicle, light, 1);
            return;
        }
        this.tempLightVec.setValue(light.pos[0], light.pos[1], light.pos[2]);
        this.tempLightVec.rotateAroundY(NGTMath.toRadians(vehicle.rotationYaw));
        this.tempLightVec.rotateAroundZ(NGTMath.toRadians(vehicle.rotationPitch));
        this.tempLightVec.addVector(vehicle.posX, vehicle.posY, vehicle.posZ);

        GL11.glPushMatrix();
        GL11.glTranslatef(light.pos[0], light.pos[1], mode == 0 ? light.pos[2] : -light.pos[2]);
        if (mode == 1)
            GL11.glScalef(1.0F, 1.0F, -1.0F);
        PartsRenderer.renderLightEffectS(this.tempLightVecF, this.tempLightVec.xCoord, this.tempLightVec.yCoord,
                this.tempLightVec.zCoord, light.r, 0.0625F, 16.0F, light.color, light.type, mode == 1);
        GL11.glPopMatrix();
    }

    private void renderCargoPass0(RenderCandidate rc) {
        DhShadowCargo c = rc.entry.shadowCargo;
        if (c == null)
            return;
        int sky = ((c.packedLight >>> 4) & 0xF) << 4;
        int blk = (c.packedLight & 0xF) << 4;
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, (float) blk, (float) sky);

        GL11.glPushMatrix();
        try {
            GL11.glTranslated(rc.x, rc.y, rc.z);
            GL11.glRotatef(rc.yaw, 0.0F, 1.0F, 0.0F);
            GL11.glRotatef(-rc.pitch, 1.0F, 0.0F, 0.0F);
            GL11.glRotatef(rc.roll, 0.0F, 0.0F, 1.0F);

            if (c.kind == MessageFarEntitySync.KIND_CONTAINER) {
                if (c.containerSet == null || c.containerSet.isDummy()) {
                    c.containerSet = ModelPackManager.INSTANCE.getModelSet("ModelContainer", c.modelName);
                }
                if (c.containerSet instanceof ModelSetContainerClient && !c.containerSet.isDummy()) {
                    ModelSetContainerClient cs = (ModelSetContainerClient) c.containerSet;
                    NGTUtilClient.bindTexture(cs.texture);
                    cs.model.renderAll(cs.getConfig().smoothing);
                }
            } else if (c.kind == MessageFarEntitySync.KIND_ARTILLERY) {
                if (c.firearmSet == null || c.firearmSet.isDummy()) {
                    c.firearmSet = ModelPackManager.INSTANCE.getModelSet("ModelFirearm", c.modelName);
                }
                if (c.firearmSet instanceof ModelSetFirearmClient && !c.firearmSet.isDummy()) {
                    ModelSetFirearmClient fs = (ModelSetFirearmClient) c.firearmSet;
                    FirearmConfig cfg = fs.getConfig();
                    IModelNGT model = fs.model;
                    NGTUtilClient.bindTexture(fs.texture);
                    GL11.glTranslatef(cfg.modelPartsN.pos[0], cfg.modelPartsN.pos[1], cfg.modelPartsN.pos[2]);
                    model.renderOnly(RTMConfig.smoothing, cfg.modelPartsN.objects);
                    float[] py = cfg.modelPartsY.pos;
                    GL11.glTranslatef(py[0], py[1], py[2]);
                    GL11.glRotatef(c.barrelYaw, 0.0F, 1.0F, 0.0F);
                    GL11.glPushMatrix();
                    GL11.glTranslatef(-py[0], -py[1], -py[2]);
                    model.renderOnly(RTMConfig.smoothing, cfg.modelPartsY.objects);
                    GL11.glPopMatrix();
                    float[] px = cfg.modelPartsX.pos;
                    GL11.glTranslatef(px[0] - py[0], px[1] - py[1], px[2] - py[2]);
                    GL11.glRotatef(c.barrelPitch, 1.0F, 0.0F, 0.0F);
                    GL11.glPushMatrix();
                    GL11.glTranslatef(-px[0], -px[1], -px[2]);
                    model.renderOnly(RTMConfig.smoothing, cfg.modelPartsX.objects);
                    GL11.glPopMatrix();
                    float[] pb = cfg.modelPartsBarrel.pos;
                    GL11.glTranslatef(pb[0] - px[0], pb[1] - px[1], pb[2] - px[2]);
                    GL11.glTranslatef(-pb[0], -pb[1], -pb[2]);
                    model.renderOnly(RTMConfig.smoothing, cfg.modelPartsBarrel.objects);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            GL11.glPopMatrix();
        }
    }

    private void renderInstalledObject(RenderCandidate rc, int pass, float pt, boolean inDhFbo, boolean reverseZ) {
        EntityInstalledObject io = (EntityInstalledObject) rc.renderEntity;
        ModelSetMachineClient ms;
        try {
            Object raw = io.getModelSet();
            if (!(raw instanceof ModelSetMachineClient))
                return;
            ms = (ModelSetMachineClient) raw;
            if (ms.isDummy() || ms.modelObj == null)
                return;
            if (pass == 1 && !ms.modelObj.alphaBlend)
                return;
            if (pass >= 2 && !ms.modelObj.light)
                return;
        } catch (Throwable t) {
            return;
        }
        MachineConfig cfg = ms.getConfig();
        applyEntityLightmap(rc);
        GL11.glPushMatrix();
        try {
            GL11.glTranslated(rc.x, rc.y, rc.z);
            GL11.glRotatef(rc.yaw, 0.0F, 1.0F, 0.0F);
            if (cfg.followRailAngle) {
                GL11.glRotatef(rc.pitch, 1.0F, 0.0F, 0.0F);
                GL11.glRotatef(rc.roll, 0.0F, 0.0F, 1.0F);
            }
            if (pass == 1) {
                GL11.glDepthMask(false);
                GL11.glEnable(GL11.GL_BLEND);
                if (inDhFbo) {
                    GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE,
                            GL11.GL_ONE_MINUS_SRC_ALPHA);
                } else {
                    GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                }
                GL11.glAlphaFunc(GL11.GL_GREATER, 0.05F);
                ms.modelObj.render(io, cfg, 1, pt);
            } else if (pass >= 2) {
                GLHelper.disableLighting();
                GLHelper.setLightmapMaxBrightness();
                GL11.glAlphaFunc(GL11.GL_GREATER, 0.1F);
                ms.modelObj.render(io, cfg, 2, pt);
            } else {
                GL11.glAlphaFunc(GL11.GL_GREATER, 0.1F);
                ms.modelObj.render(io, cfg, 0, pt);
            }
        } catch (Throwable ignored) {
        } finally {
            restoreEntityPassGlState(pass, inDhFbo, reverseZ);
            GL11.glPopMatrix();
        }
    }

    /**
     * R-07: 重い {@code glPushAttrib} の代わりに汚染対象 7 ステートのみを高速復元する。
     */
    private static void restoreEntityPassGlState(int pass, boolean inDhFbo, boolean reverseZ) {
        CrossTieShadeModelTracker.applyShadeModel(GL11.GL_FLAT);
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthFunc((inDhFbo && reverseZ) ? GL11.GL_GEQUAL : GL11.GL_LEQUAL);
        GLHelper.enableLighting();
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        if (pass == 0) {
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDepthMask(true);
            GL11.glAlphaFunc(GL11.GL_EQUAL, 1.0F);
        } else {
            GL11.glAlphaFunc(GL11.GL_GREATER, 0.1F);
        }
    }

    // ---- R-11: Iris シェーダー ON 時用 15 行 GLSL 深度遮蔽シェーダー ----

    private static int getDhDepthTextureId() {
        if (!fDhActiveDepthChecked) {
            fDhActiveDepthChecked = true;
            try {
                Class<?> cls = Class.forName("com.seibel.distanthorizons.core.render.DhApiRenderProxy");
                fDhActiveDepthTexId = cls.getField("activeOpenGlDhDepthTextureId");
            } catch (Throwable ignored) {
                fDhActiveDepthTexId = null;
            }
        }
        if (fDhActiveDepthTexId == null) {
            return -1;
        }
        try {
            return fDhActiveDepthTexId.getInt(null);
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private static boolean ensureDepthCullShader() {
        if (depthShaderTried) {
            return depthShaderProgram != 0;
        }
        depthShaderTried = true;
        try {
            String vs = "#version 120\n" + "void main() {\n" + "  gl_TexCoord[0] = gl_MultiTexCoord0;\n"
                    + "  gl_FrontColor = gl_Color;\n" + "  gl_Position = ftransform();\n" + "}\n";
            String fs = "#version 120\n" + "uniform sampler2D uMainTex;\n" + "uniform sampler2D uDhDepth;\n"
                    + "uniform vec2 uInvScreen;\n" + "uniform int uReverseZ;\n" + "void main() {\n"
                    + "  float dhD = texture2D(uDhDepth, gl_FragCoord.xy * uInvScreen).r;\n"
                    + "  if (uReverseZ == 0) { if (dhD < 1.0 && gl_FragCoord.z > dhD) discard; }\n"
                    + "  else { if (dhD > 0.0 && gl_FragCoord.z < dhD) discard; }\n"
                    + "  vec4 c = texture2D(uMainTex, gl_TexCoord[0].xy) * gl_Color;\n" + "  if (c.a < 0.05) discard;\n"
                    + "  gl_FragColor = c;\n" + "}\n";
            int vsh = compileShader(GL20.GL_VERTEX_SHADER, vs);
            int fsh = compileShader(GL20.GL_FRAGMENT_SHADER, fs);
            if (vsh == 0 || fsh == 0)
                return false;
            int prog = GL20.glCreateProgram();
            GL20.glAttachShader(prog, vsh);
            GL20.glAttachShader(prog, fsh);
            GL20.glLinkProgram(prog);
            GL20.glDeleteShader(vsh);
            GL20.glDeleteShader(fsh);
            if (GL20.glGetProgrami(prog, GL20.GL_LINK_STATUS) == GL11.GL_FALSE) {
                GL20.glDeleteProgram(prog);
                return false;
            }
            depthShaderProgram = prog;
            uMainTexLoc = GL20.glGetUniformLocation(prog, "uMainTex");
            uDepthTexLoc = GL20.glGetUniformLocation(prog, "uDhDepth");
            uInvScreenLoc = GL20.glGetUniformLocation(prog, "uInvScreen");
            uReverseZLoc = GL20.glGetUniformLocation(prog, "uReverseZ");
            return true;
        } catch (Throwable ignored) {
            depthShaderProgram = 0;
            return false;
        }
    }

    private static int compileShader(int type, String src) {
        int s = GL20.glCreateShader(type);
        GL20.glShaderSource(s, src);
        GL20.glCompileShader(s);
        if (GL20.glGetShaderi(s, GL20.GL_COMPILE_STATUS) == GL11.GL_FALSE) {
            GL20.glDeleteShader(s);
            return 0;
        }
        return s;
    }
}
