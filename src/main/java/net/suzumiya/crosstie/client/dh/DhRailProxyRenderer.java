package net.suzumiya.crosstie.client.dh;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.renderer.DisplayList;
import jp.ngt.ngtlib.renderer.GLHelper;
import jp.ngt.ngtlib.renderer.model.Face;
import jp.ngt.ngtlib.renderer.model.GroupObject;
import jp.ngt.ngtlib.renderer.model.Vertex;
import jp.ngt.rtm.modelpack.ModelPackManager;
import jp.ngt.rtm.modelpack.cfg.RailConfig;
import jp.ngt.rtm.modelpack.modelset.ModelSetRailClient;
import jp.ngt.rtm.rail.TileEntityLargeRailCore;
import jp.ngt.rtm.rail.util.RailMap;
import jp.ngt.rtm.rail.util.RailProperty;
import jp.ngt.rtm.render.RailPartsRenderer;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraft.world.World;
import net.suzumiya.crosstie.CrossTie;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.client.CrossTieRailLodContext;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

/**
 * Distant Horizons (DH) 遠景プロキシにおける RTM 大型レール専用の描画・道床リボン・キャッシュ管理クラス。
 *
 * <ul>
 *   <li>実ワールドの {@link TileEntityLargeRailCore} とは独立した NBT クローン TE を保持し、
 *       チャンクアンロードによる {@code glLists} 破棄や状態干渉を完全に分離する。</li>
 *   <li>DH Pass 0 内で 2 サブパス分離描画を行う：
 *       <ul>
 *         <li>サブパス A：簡易道床リボン一括描画（{@link TextureMap#locationBlocksTexture} を 1 回だけバインドし、
 *             2.0m 刻み・3 クワッド/セグメントの軽量 DisplayList を連続再生）</li>
 *         <li>サブパス B：レール本体（メイン {@code index = 0} ＋ {@code subRails 1..N}）を
 *             {@link CrossTieRailLodContext} の DH 遠景フラグ下で描画</li>
 *       </ul>
 *   </li>
 *   <li>ポリゴンオフセットの階層（地面 LOD ＜ 道床リボン {@code ±8.0F} ＜ レール本体 {@code ±16.0F}）により、
 *       遠景の広レンジ深度バッファでも Z ファイティングや地面への沈み込みを防止する。</li>
 *   <li>1 フレームあたりの新規 DisplayList コンパイル数を上限管理し、遠景チャンク一括到着時のスパイクを抑止する。</li>
 * </ul>
 */
@SideOnly(Side.CLIENT)
public final class DhRailProxyRenderer {

    /** 1 フレームあたりの新規レール／道床 DisplayList コンパイル上限（スパイク防止） */
    private static final int MAX_COMPILES_PER_FRAME = 12;

    /** 遠景未ロードチャンクの既定屋外明るさ (sky=15, block=0) */
    private static final int DEFAULT_RAIL_LIGHT = 0x00F00000;

    /** 道床リボンのサンプリング間隔（メートル） */
    private static final double BALLAST_STEP_METERS = 2.0D;
    private static final int BALLAST_MIN_SPLIT = 2;
    private static final int BALLAST_MAX_SPLIT = 64;

    private static int frameCompiles = 0;
    private static int frameBatchSize = 0;
    private static final List<QueuedRailDraw> batchQueue = new ArrayList<QueuedRailDraw>(128);
    /** モデル自体にバラスト（道床）が造形されているかどうかのキャッシュ */
    private static final WeakHashMap<ModelSetRailClient, Boolean> builtInBallastCache =
            new WeakHashMap<ModelSetRailClient, Boolean>();

    private DhRailProxyRenderer() {
    }

    /**
     * DH 遠景レール 1 本分の独立ハンドル。
     */
    public static final class RailProxyHandle {
        public final TileEntityLargeRailCore rail;
        public final ModelSetRailClient mainModelSet;
        public DisplayList ballastGlList;
        public boolean ballastCompiled;
        public boolean failed;

        RailProxyHandle(TileEntityLargeRailCore rail, ModelSetRailClient mainModelSet) {
            this.rail = rail;
            this.mainModelSet = mainModelSet;
        }
    }

    private static final class QueuedRailDraw {
        RailProxyHandle handle;
        int packedLight;
        double rx;
        double ry;
        double rz;
    }

    /**
     * フレーム／パス開始時にコンパイルバジェットとバッチキューをリセットする。
     */
    public static void beginFrame() {
        frameCompiles = 0;
        frameBatchSize = 0;
    }

    /**
     * バッチ描画キューへレール 1 本を追加する（GC ゼロ再利用）。
     */
    public static void enqueueRail(RailProxyHandle handle, int packedLight, double rx, double ry, double rz) {
        if (handle == null || handle.failed) {
            return;
        }
        QueuedRailDraw item;
        if (frameBatchSize < batchQueue.size()) {
            item = batchQueue.get(frameBatchSize);
        } else {
            item = new QueuedRailDraw();
            batchQueue.add(item);
        }
        item.handle = handle;
        item.packedLight = packedLight;
        item.rx = rx;
        item.ry = ry;
        item.rz = rz;
        frameBatchSize++;
    }

    /**
     * {@code KIND_RAIL} の NBT が参照するレールモデルがまだダミー（モデルパック未準備）かどうかを判定する。
     */
    public static boolean isRailModelNotReady(NBTTagCompound railNbt) {
        if (railNbt == null || !railNbt.hasKey("Property")) {
            return false;
        }
        try {
            NBTTagCompound prop = railNbt.getCompoundTag("Property");
            String railModel = prop.getString("RailModel");
            if (railModel == null || railModel.isEmpty()) {
                return false;
            }
            Object rawSet = ModelPackManager.INSTANCE.getModelSet("ModelRail", railModel);
            return (rawSet instanceof ModelSetRailClient) && ((ModelSetRailClient) rawSet).isDummy();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * サーバー同期 NBT またはクローン済み NBT から、実ワールドと完全に独立した {@link RailProxyHandle} を生成する。
     */
    public static RailProxyHandle createFromNbt(World world, NBTTagCompound railNbt) {
        if (world == null || railNbt == null) {
            return null;
        }
        try {
            TileEntity te = TileEntity.createAndLoadEntity((NBTTagCompound) railNbt.copy());
            if (!(te instanceof TileEntityLargeRailCore)) {
                return null;
            }
            TileEntityLargeRailCore rail = (TileEntityLargeRailCore) te;
            rail.setWorldObj(world);
            if (!rail.isLoaded() || rail.getProperty() == null) {
                if (CrossTieConfig.farProxyDebugLogging) {
                    CrossTie.LOGGER.info("[CrossTie-DH-Rail] Skip unloaded/nullProp rail at ({},{},{}) class={}",
                            rail.xCoord, rail.yCoord, rail.zCoord, rail.getClass().getSimpleName());
                }
                return null;
            }
            Object rawSet = rail.getProperty().getModelSet();
            if (!(rawSet instanceof ModelSetRailClient)) {
                return null;
            }
            ModelSetRailClient modelSet = (ModelSetRailClient) rawSet;
            if (modelSet.isDummy() || modelSet.model == null || !(modelSet.model.renderer instanceof RailPartsRenderer)) {
                return null;
            }
            return new RailProxyHandle(rail, modelSet);
        } catch (Throwable t) {
            if (CrossTieConfig.farProxyDebugLogging) {
                CrossTie.LOGGER.warn("[CrossTie-DH-Rail] createFromNbt failed: {}", t.toString());
            }
            return null;
        }
    }

    /**
     * ロード済みチャンクの実 {@link TileEntityLargeRailCore} から NBT クローンを作成し、独立ハンドルを生成する。
     */
    public static RailProxyHandle cloneFromLive(World world, TileEntityLargeRailCore liveRail) {
        if (world == null || liveRail == null || !liveRail.isLoaded() || liveRail.getProperty() == null) {
            return null;
        }
        try {
            NBTTagCompound nbt = new NBTTagCompound();
            liveRail.writeToNBT(nbt);
            return createFromNbt(world, nbt);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * キューへ蓄積された全レールを「サブパス A：道床リボン一括描画 → サブパス B：レール本体描画」の
     * 2 サブパスで高速描画する。
     *
     * @return 実際に描画したレール本数
     */
    public static int flushRailBatch(float partialTicks, boolean applyDhPolygonOffset, boolean isReverseZ) {
        int count = frameBatchSize;
        if (count <= 0) {
            return 0;
        }

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_POLYGON_BIT
                | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_TEXTURE_BIT | GL11.GL_LIGHTING_BIT);
        try {
            // ---- サブパス A: 簡易道床リボン一括描画（ブロックアトラス 1 回バインド） ----
            renderBallastSubPass(count, applyDhPolygonOffset, isReverseZ);

            // ---- サブパス B: レール本体（メイン + subRails）描画 ----
            int drawn = 0;
            for (int i = 0; i < count; i++) {
                QueuedRailDraw item = batchQueue.get(i);
                if (renderRailBody(item.handle, item.packedLight, item.rx, item.ry, item.rz,
                        applyDhPolygonOffset, isReverseZ)) {
                    drawn++;
                }
                item.handle = null; // 参照解放
            }
            frameBatchSize = 0;
            return drawn;
        } finally {
            GL11.glPopAttrib();
        }
    }

    private static void renderBallastSubPass(int count, boolean applyDhPolygonOffset, boolean isReverseZ) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.getTextureManager() == null) {
            return;
        }

        boolean boundAtlas = false;
        GL11.glPushMatrix();
        OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthFunc((applyDhPolygonOffset && isReverseZ) ? GL11.GL_GEQUAL : GL11.GL_LEQUAL);
        GL11.glShadeModel(GL11.GL_SMOOTH);
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glAlphaFunc(GL11.GL_GREATER, 0.05F);
        GL11.glDepthMask(true);
        GL11.glEnable(GL12.GL_RESCALE_NORMAL);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);

        try {
            for (int i = 0; i < count; i++) {
                QueuedRailDraw item = batchQueue.get(i);
                RailProxyHandle handle = item.handle;
                if (handle == null || handle.failed || handle.rail == null) {
                    continue;
                }
                if (!handle.ballastCompiled) {
                    if (frameCompiles >= MAX_COMPILES_PER_FRAME) {
                        continue;
                    }
                    compileBallastRibbon(handle);
                    if (handle.ballastGlList != null) {
                        frameCompiles++;
                    }
                }
                if (handle.ballastGlList != null && GLHelper.isValid(handle.ballastGlList)) {
                    if (!boundAtlas) {
                        mc.getTextureManager().bindTexture(TextureMap.locationBlocksTexture);
                        boundAtlas = true;
                    }
                    int effectiveLight = (item.packedLight > 0) ? item.packedLight : DEFAULT_RAIL_LIGHT;
                    OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit,
                            (float) (effectiveLight & 0xFFFF), (float) ((effectiveLight >>> 16) & 0xFFFF));
                    GL11.glPushMatrix();
                    GL11.glTranslatef((float) item.rx, (float) item.ry, (float) item.rz);
                    GLHelper.callList(handle.ballastGlList);
                    GL11.glPopMatrix();
                }
            }
        } catch (Throwable ignored) {
        } finally {
            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
            GL11.glEnable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDepthMask(true);
            GL11.glPopMatrix();
        }
    }

    /**
     * モデル自体にバラスト（道床法面）が予め造形されているかを頂点範囲から自動判別する。
     * <ul>
     *   <li>バニラ標準の道床別体レール（枕木のみ）: 横幅 <= 2.7m かつ下端 Y >= -0.05m</li>
     *   <li>道床一体型レールモデル: 下端が地面下（Y < -0.05m）へ延びるか、横幅 > 2.7m に広がる</li>
     * </ul>
     */
    private static boolean hasBuiltInBallast(ModelSetRailClient modelSet) {
        if (modelSet == null) {
            return false;
        }
        Boolean cached = builtInBallastCache.get(modelSet);
        if (cached != null) {
            return cached.booleanValue();
        }
        boolean result = false;
        try {
            if (modelSet.model != null && modelSet.model.model != null) {
                List<GroupObject> groups = modelSet.model.model.getGroupObjects();
                if (groups != null) {
                    float minX = Float.MAX_VALUE;
                    float maxX = -Float.MAX_VALUE;
                    float minY = Float.MAX_VALUE;
                    for (int g = 0; g < groups.size(); g++) {
                        GroupObject go = groups.get(g);
                        if (go == null) {
                            continue;
                        }
                        if (go.name != null) {
                            String lower = go.name.toLowerCase();
                            if (lower.contains("ballast") || lower.contains("dosho") || lower.contains("bed")) {
                                result = true;
                                break;
                            }
                        }
                        if (go.faces == null) {
                            continue;
                        }
                        for (int f = 0; f < go.faces.size(); f++) {
                            Face face = go.faces.get(f);
                            if (face == null || face.vertices == null) {
                                continue;
                            }
                            for (int v = 0; v < face.vertices.length; v++) {
                                Vertex vert = face.vertices[v];
                                if (vert == null) {
                                    continue;
                                }
                                float vx = vert.getX();
                                float vy = vert.getY();
                                if (vx < minX) minX = vx;
                                if (vx > maxX) maxX = vx;
                                if (vy < minY) minY = vy;
                            }
                        }
                    }
                    if (!result && minX < maxX) {
                        if (minY < -0.05F || (maxX - minX) > 2.7F) {
                            result = true;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        builtInBallastCache.put(modelSet, Boolean.valueOf(result));
        return result;
    }

    /**
     * Core の {@link RailMap} と {@link RailProperty} から、2.0m 刻み・3 クワッド/セグメントの
     * 極軽量道床リボンを単一 {@link DisplayList} へコンパイルする。
     */
    private static void compileBallastRibbon(RailProxyHandle handle) {
        handle.ballastCompiled = true;
        TileEntityLargeRailCore rail = handle.rail;
        RailProperty prop = rail.getProperty();
        if (prop == null || prop.block == null || prop.block == Blocks.air) {
            return;
        }
        // モデル自体に予めバラストが造形されているレールは二重道床になるためリボン生成をスキップ
        if (hasBuiltInBallast(handle.mainModelSet)) {
            return;
        }
        RailMap[] maps = rail.getAllRailMaps();
        if (maps == null || maps.length == 0) {
            return;
        }

        Block block = prop.block;
        int meta = prop.blockMetadata;
        IIcon topIcon = null;
        IIcon sideIcon = null;
        try {
            topIcon = block.getIcon(1, meta);
            sideIcon = block.getIcon(2, meta);
        } catch (Throwable ignored) {
        }
        if (topIcon == null) {
            topIcon = Blocks.gravel.getIcon(1, 0);
        }
        if (sideIcon == null) {
            sideIcon = topIcon;
        }
        if (topIcon == null) {
            return;
        }

        int ballastWidth = 3;
        RailConfig cfg = (handle.mainModelSet != null) ? handle.mainModelSet.getConfig() : null;
        if (cfg != null && cfg.ballastWidth > 0) {
            ballastWidth = cfg.ballastWidth;
        }
        double halfW = (double) ballastWidth * 0.5D;
        // 通常チャンクの RenderBlockLargeRail と完全一致する上面高さ（地面下スカートも自然接続）
        double topOffset = (double) prop.blockHeight - 0.0625D;
        double botOffset = -0.0625D;

        double coreX = (double) rail.xCoord;
        double coreY = (double) rail.yCoord;
        double coreZ = (double) rail.zCoord;

        double topMinU = topIcon.getMinU();
        double topMaxU = topIcon.getMaxU();
        double topMinV = topIcon.getMinV();
        double topMaxV = topIcon.getMaxV();
        double sideMinU = sideIcon.getMinU();
        double sideMaxU = sideIcon.getMaxU();
        double sideMinV = sideIcon.getMinV();
        double sideMaxV = sideIcon.getMaxV();

        DisplayList dl = GLHelper.generateGLList(handle.ballastGlList);
        if (!GLHelper.isValid(dl)) {
            return;
        }
        handle.ballastGlList = dl;

        boolean compileFailed = false;
        GLHelper.startCompile(dl);
        try {
            Tessellator tess = Tessellator.instance;
            tess.startDrawingQuads();

            for (int m = 0; m < maps.length; m++) {
                RailMap rm = maps[m];
                if (rm == null) {
                    continue;
                }
                double length = rm.getLength();
                if (length <= 0.05D || Double.isNaN(length) || Double.isInfinite(length)) {
                    continue;
                }
                int split = (int) Math.ceil(length / BALLAST_STEP_METERS);
                if (split < BALLAST_MIN_SPLIT) {
                    split = BALLAST_MIN_SPLIT;
                } else if (split > BALLAST_MAX_SPLIT) {
                    split = BALLAST_MAX_SPLIT;
                }

                int pts = split + 1;
                double[] cx = new double[pts];
                double[] cy = new double[pts];
                double[] cz = new double[pts];
                double[] rollRad = new double[pts];
                for (int i = 0; i < pts; i++) {
                    double[] p = rm.getRailPos(split, i);
                    // RTM RailMap.getRailPos は {z, x} 順
                    cx[i] = p[1] - coreX;
                    cz[i] = p[0] - coreZ;
                    cy[i] = rm.getRailHeight(split, i) - coreY;
                    rollRad[i] = Math.toRadians((double) rm.getRailRoll(split, i));
                }

                double[] lxTop = new double[pts];
                double[] lyTop = new double[pts];
                double[] lzTop = new double[pts];
                double[] rxTop = new double[pts];
                double[] ryTop = new double[pts];
                double[] rzTop = new double[pts];
                double[] lyBot = new double[pts];
                double[] ryBot = new double[pts];

                for (int i = 0; i < pts; i++) {
                    double dx;
                    double dz;
                    if (i < pts - 1) {
                        dx = cx[i + 1] - cx[i];
                        dz = cz[i + 1] - cz[i];
                    } else {
                        dx = cx[i] - cx[i - 1];
                        dz = cz[i] - cz[i - 1];
                    }
                    double len = Math.sqrt(dx * dx + dz * dz);
                    double rightX;
                    double rightZ;
                    if (len > 1.0E-5D) {
                        rightX = -dz / len;
                        rightZ = dx / len;
                    } else {
                        rightX = 1.0D;
                        rightZ = 0.0D;
                    }

                    double cosR = Math.cos(rollRad[i]);
                    double sinR = Math.sin(rollRad[i]);
                    double hwX = rightX * halfW * cosR;
                    double hwZ = rightZ * halfW * cosR;
                    double hwY = halfW * sinR;

                    double baseTopY = cy[i] + topOffset;
                    double baseBotY = cy[i] + botOffset;

                    lxTop[i] = cx[i] - hwX;
                    lzTop[i] = cz[i] - hwZ;
                    lyTop[i] = baseTopY - hwY;
                    lyBot[i] = baseBotY - hwY;

                    rxTop[i] = cx[i] + hwX;
                    rzTop[i] = cz[i] + hwZ;
                    ryTop[i] = baseTopY + hwY;
                    ryBot[i] = baseBotY + hwY;
                }

                for (int i = 0; i < split; i++) {
                    int n = i + 1;
                    // 上面（法線 +Y, CCW: L_i -> R_i -> R_n -> L_n）
                    tess.setNormal(0.0F, 1.0F, 0.0F);
                    tess.setColorOpaque_F(1.0F, 1.0F, 1.0F);
                    tess.addVertexWithUV(lxTop[i], lyTop[i], lzTop[i], topMinU, topMinV);
                    tess.addVertexWithUV(rxTop[i], ryTop[i], rzTop[i], topMaxU, topMinV);
                    tess.addVertexWithUV(rxTop[n], ryTop[n], rzTop[n], topMaxU, topMaxV);
                    tess.addVertexWithUV(lxTop[n], lyTop[n], lzTop[n], topMinU, topMaxV);

                    // 左側面（外向き CCW: L_i_top -> L_n_top -> L_n_bot -> L_i_bot）
                    tess.setColorOpaque_F(0.75F, 0.75F, 0.75F);
                    tess.addVertexWithUV(lxTop[i], lyTop[i], lzTop[i], sideMinU, sideMinV);
                    tess.addVertexWithUV(lxTop[n], lyTop[n], lzTop[n], sideMaxU, sideMinV);
                    tess.addVertexWithUV(lxTop[n], lyBot[n], lzTop[n], sideMaxU, sideMaxV);
                    tess.addVertexWithUV(lxTop[i], lyBot[i], lzTop[i], sideMinU, sideMaxV);

                    // 右側面（外向き CCW: R_n_top -> R_i_top -> R_i_bot -> R_n_bot）
                    tess.addVertexWithUV(rxTop[n], ryTop[n], rzTop[n], sideMinU, sideMinV);
                    tess.addVertexWithUV(rxTop[i], ryTop[i], rzTop[i], sideMaxU, sideMinV);
                    tess.addVertexWithUV(rxTop[i], ryBot[i], rzTop[i], sideMaxU, sideMaxV);
                    tess.addVertexWithUV(rxTop[n], ryBot[n], rzTop[n], sideMinU, sideMaxV);
                }
            }

            tess.draw();
        } catch (Throwable ignored) {
            compileFailed = true;
        } finally {
            GLHelper.endCompile();
        }
        if (compileFailed) {
            GLHelper.deleteGLList(dl);
            handle.ballastGlList = null;
        }
    }

    private static boolean renderRailBody(RailProxyHandle handle, int packedLight, double rx, double ry, double rz,
            boolean applyDhPolygonOffset, boolean isReverseZ) {
        if (handle == null || handle.failed || handle.rail == null || handle.mainModelSet == null) {
            return false;
        }
        ModelSetRailClient modelSet = handle.mainModelSet;
        if (modelSet.model == null || !(modelSet.model.renderer instanceof RailPartsRenderer)) {
            return false;
        }

        TileEntityLargeRailCore rail = handle.rail;
        boolean compiled = isRailCompiled(rail);
        if (!compiled) {
            if (frameCompiles >= MAX_COMPILES_PER_FRAME) {
                return false;
            }
            frameCompiles++;
        }

        int effectiveLight = (packedLight > 0) ? packedLight : DEFAULT_RAIL_LIGHT;
        int blockLight = effectiveLight & 0xFFFF;
        int skyLight = (effectiveLight >>> 16) & 0xFFFF;

        boolean prevFarLod = CrossTieRailLodContext.isFarLodActive();
        boolean prevDhProxy = CrossTieRailLodContext.isDhRailProxyActive();
        int prevDhLight = CrossTieRailLodContext.getDhRailDefaultBrightness();

        CrossTieRailLodContext.setFarLodActive(true);
        CrossTieRailLodContext.setDhRailProxyActive(true);
        CrossTieRailLodContext.setDhRailDefaultBrightness(effectiveLight);

        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, (float) blockLight, (float) skyLight);
        GL11.glPushMatrix();
        OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthFunc((applyDhPolygonOffset && isReverseZ) ? GL11.GL_GEQUAL : GL11.GL_LEQUAL);
        GL11.glShadeModel(GL11.GL_SMOOTH);
        GL11.glDepthMask(true);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glAlphaFunc(GL11.GL_GREATER, 0.05F);
        GL11.glEnable(GL12.GL_RESCALE_NORMAL);
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);

        try {
            RailPartsRenderer mainRenderer = (RailPartsRenderer) modelSet.model.renderer;
            mainRenderer.renderRail(rail, 0, rx, ry, rz, 0.0F);

            List<RailProperty> subRails = rail.subRails;
            if (subRails != null && !subRails.isEmpty()) {
                for (int i = 0; i < subRails.size(); i++) {
                    RailProperty subProp = subRails.get(i);
                    if (subProp == null) {
                        continue;
                    }
                    Object rawSub = subProp.getModelSet();
                    if (!(rawSub instanceof ModelSetRailClient)) {
                        continue;
                    }
                    ModelSetRailClient subSet = (ModelSetRailClient) rawSub;
                    if (subSet.isDummy() || subSet.model == null || !(subSet.model.renderer instanceof RailPartsRenderer)) {
                        continue;
                    }
                    RailPartsRenderer subRenderer = (RailPartsRenderer) subSet.model.renderer;
                    subRenderer.renderRail(rail, i + 1, rx, ry, rz, 0.0F);
                }
            }
            return true;
        } catch (Throwable t) {
            if (CrossTieConfig.farProxyDebugLogging) {
                CrossTie.LOGGER.warn("[CrossTie-DH-Rail] renderRailBody failed at ({},{},{}): {}",
                        rail.xCoord, rail.yCoord, rail.zCoord, t.toString());
            }
            handle.failed = true;
            return false;
        } finally {
            CrossTieRailLodContext.setDhRailDefaultBrightness(prevDhLight);
            CrossTieRailLodContext.setDhRailProxyActive(prevDhProxy);
            CrossTieRailLodContext.setFarLodActive(prevFarLod);

            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
            GL11.glEnable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDepthMask(true);
            GL11.glEnable(GL12.GL_RESCALE_NORMAL);
            GL11.glPopMatrix();
        }
    }

    /**
     * レールハンドルの GPU DisplayList および外部スクリプト強参照を確実に解放する。
     */
    public static void disposeHandle(RailProxyHandle handle) {
        if (handle == null) {
            return;
        }
        if (handle.ballastGlList != null) {
            try {
                GLHelper.deleteGLList(handle.ballastGlList);
            } catch (Throwable ignored) {
            }
            handle.ballastGlList = null;
        }
        handle.ballastCompiled = false;
        if (handle.rail != null) {
            try {
                handle.rail.invalidate();
            } catch (Throwable ignored) {
            }
        }
    }

    private static boolean isRailCompiled(TileEntityLargeRailCore rail) {
        if (rail.glLists == null || rail.glLists.length == 0) {
            return false;
        }
        return GLHelper.isValid(rail.glLists[0]);
    }
}
