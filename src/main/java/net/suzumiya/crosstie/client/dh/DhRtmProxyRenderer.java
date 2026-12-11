package net.suzumiya.crosstie.client.dh;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.renderer.DisplayList;
import jp.ngt.ngtlib.renderer.GLHelper;
import jp.ngt.ngtlib.renderer.NGTRenderHelper;
import jp.ngt.ngtlib.renderer.model.GroupObject;
import jp.ngt.ngtlib.renderer.model.IModelNGT;
import jp.ngt.rtm.render.ModelObject;
import jp.ngt.ngtlib.renderer.model.TextureSet;
import jp.ngt.ngtlib.util.NGTUtilClient;
import jp.ngt.rtm.block.tileentity.TileEntityMachineBase;
import jp.ngt.rtm.block.tileentity.TileEntityOrnament;
import jp.ngt.rtm.electric.TileEntityConnectorBase;
import jp.ngt.rtm.electric.TileEntitySignal;
import jp.ngt.rtm.modelpack.ModelPackManager;
import jp.ngt.rtm.modelpack.cfg.MachineConfig;
import jp.ngt.rtm.modelpack.cfg.ModelConfig;
import jp.ngt.rtm.modelpack.modelset.ModelSetConnectorClient;
import jp.ngt.rtm.modelpack.modelset.ModelSetMachineClient;
import jp.ngt.rtm.modelpack.modelset.ModelSetOrnamentClient;
import jp.ngt.rtm.modelpack.modelset.ModelSetRailClient;
import jp.ngt.rtm.modelpack.modelset.ModelSetSignalClient;
import jp.ngt.rtm.rail.TileEntityLargeRailCore;
import jp.ngt.rtm.render.BasicPartsRenderer;
import jp.ngt.rtm.render.RailPartsRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.suzumiya.crosstie.CrossTie;
import net.suzumiya.crosstie.network.dh.MessageFarTeSync;
import net.suzumiya.crosstie.network.dh.MessageFarTeSync.FarTeDescriptor;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.FloatBuffer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Distant Horizons (DH) チャンク（バニラチャンクがアンロードされて DH の LOD のみが描画されている遠景領域）に、 RTM /
 * NGTLib の TileEntity（大型レール、機械類／踏切／ホームドア、装飾／ホーム／架線柱、信号機、碍子・コネクタ等）を
 * 確実なモデルとテクスチャで超軽量描画するプロキシレンダラー。
 *
 * <ul>
 * <li>DH 非導入・描画無効時は一切動作しない（オーバーヘッドゼロ）。</li>
 * <li>バニラチャンクが現在ロードされている領域は通常の RTM レンダラーに任せてスキップし、二重描画を防止する。</li>
 * <li>バニラチャンクがアンロードされた DH 遠景領域のみ、モデルセット単位で共有される静的 1-VBO DisplayList を 1 draw
 * call で描画する（JS スクリプト・アニメーション・TileEntity ロジックには一切非介入）。</li>
 * <li>バニラ FarClipPlane の外側まで確実に描画されるよう、描画時のみ {@code GL_PROJECTION} の遠クリップ面を DH
 * 最大描画距離まで一時拡張し、描画後に完全復元する。</li>
 * </ul>
 */
@SideOnly(Side.CLIENT)
public final class DhRtmProxyRenderer {

    public static final DhRtmProxyRenderer INSTANCE = new DhRtmProxyRenderer();

    private static final int MAX_CACHED_CHUNKS = 2048;

    /** 高速移動時に実 TE 準備完了後、Angelica/DH フェード完了までプロキシを重ねて隙間を消すオーバーラップ時間 (1000ms) */
    private static final long HANDOFF_OVERLAP_NANOS = 1_000_000_000L;

    /** 現在の GL_PROJECTION_MATRIX を読み取り遠クリップ面のみ書き換えるための再利用バッファ（Angelica ズーム完全互換） */
    private static final FloatBuffer PROJ_MATRIX_BUF = BufferUtils.createFloatBuffer(16);
    private static final FloatBuffer DH_PROJ_BUF = BufferUtils.createFloatBuffer(16);
    private static final FloatBuffer DH_MV_BUF = BufferUtils.createFloatBuffer(16);
    private static final float[] DH_MAT_TEMP = new float[16];

    /** DH パス（GlDhMetaRenderer.copyToMcTexture HEAD）での最終描画時刻 */
    private volatile long lastDhPassRenderNs = 0L;

    // DH DhApiRenderParam リフレクションキャッシュ
    private static boolean dhParamReflectInit = false;
    private static boolean dhParamReflectOk = false;
    private static Field fDhPartialTicks;
    private static Field fDhProjectionMatrix;
    private static Field fDhModelViewMatrix;
    private static Field fDhRenderDefinition;
    private static Method mPutValuesInArray;
    private static Method mGetDepthDirection;
    private static Field fFarDepth;

    private static final class MaterialPart {
        DisplayList glList;
        ResourceLocation texture;
    }

    private static final class SharedModelEntry {
        List<MaterialPart> parts;
        List<MaterialPart> transparentParts;
        boolean compiled;
        boolean warmedUp;
        boolean scriptFailed;
        boolean scriptFailedWithNull;
    }

    private enum ProxyKind {
        MACHINE, ORNAMENT, SIGNAL, CONNECTOR, RAIL
    }

    private static final class TileProxy {
        final ProxyKind kind;
        final int x;
        final int y;
        final int z;
        final int meta;
        final int packedLight;
        final float offsetX;
        final float offsetY;
        final float offsetZ;
        final float yaw;
        final float pitch;
        final float roll;
        final float scale;
        final boolean rotateByMeta;
        final boolean doCulling;
        final Object modelSetRef;
        final TileEntityLargeRailCore railRef;
        boolean railFailed;
        long liveReadySinceNs;

        TileProxy(ProxyKind kind, int x, int y, int z, int meta, int packedLight, float offsetX, float offsetY,
                float offsetZ, float yaw, float pitch, float roll, float scale, boolean rotateByMeta, boolean doCulling,
                Object modelSetRef, TileEntityLargeRailCore railRef) {
            this.kind = kind;
            this.x = x;
            this.y = y;
            this.z = z;
            this.meta = meta;
            this.packedLight = packedLight;
            this.offsetX = offsetX;
            this.offsetY = offsetY;
            this.offsetZ = offsetZ;
            this.yaw = yaw;
            this.pitch = pitch;
            this.roll = roll;
            this.scale = scale;
            this.rotateByMeta = rotateByMeta;
            this.doCulling = doCulling;
            this.modelSetRef = modelSetRef;
            this.railRef = railRef;
        }
    }

    @SuppressWarnings("unused")
    private static final class PendingChunkData {
        final int dimId;
        final int chunkX;
        final int chunkZ;
        final List<FarTeDescriptor> entries;

        PendingChunkData(int dimId, int chunkX, int chunkZ, List<FarTeDescriptor> entries) {
            this.dimId = dimId;
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.entries = entries;
        }
    }

    private final Map<Long, List<TileProxy>> chunkCache = new HashMap<Long, List<TileProxy>>();
    private final Map<Long, PendingChunkData> pendingServerChunks = new HashMap<Long, PendingChunkData>();
    private final Set<Long> scannedEmptyLoadedChunks = new HashSet<Long>();
    /** 一部の TE（ホームドア等）がまだ未同期/未解決だったロード済みチャンク（次フレーム以降で再スキャン） */
    private final Set<Long> incompleteLoadedChunks = new HashSet<Long>();
    private final WeakHashMap<Object, SharedModelEntry> sharedModelCache = new WeakHashMap<Object, SharedModelEntry>();
    private int currentDimId = Integer.MIN_VALUE;
    private long lastDebugLogNs = 0L;
    private int frameDrawnModels = 0;
    private int frameDrawnRails = 0;
    private int frameWaitingModel = 0;
    private int frameSkippedNull = 0;
    private int frameRailFailed = 0;

    private DhRtmProxyRenderer() {
    }

    private static long packChunkPos(int cx, int cz) {
        return (((long) cx) << 32) | (cz & 0xFFFFFFFFL);
    }

    @SubscribeEvent
    public void onWorldUnload(WorldEvent.Unload event) {
        if (event.world != null && event.world.isRemote) {
            clearAll();
            pendingServerChunks.clear();
        }
    }

    @SubscribeEvent
    public void onChunkLoad(ChunkEvent.Load event) {
        if (event.world == null || !event.world.isRemote) {
            return;
        }
        checkDimension(event.world);
        Chunk chunk = event.getChunk();
        if (chunk != null) {
            long key = packChunkPos(chunk.xPosition, chunk.zPosition);
            scannedEmptyLoadedChunks.remove(key);
            incompleteLoadedChunks.add(key);
        }
    }

    /**
     * サーバー側 {@code FarTeIndex} から同期されたチャンク単位の記述子を受信し、 未訪問エリアの DH 遠景キャッシュへ即座に反映する。
     * クライアント側のワールド・モデルパックが未準備の場合は破棄せず保留キューへ保持して後続フレームで再解決する。
     */
    public void applyServerChunkDescriptors(int dimId, int chunkX, int chunkZ, List<FarTeDescriptor> entries) {
        long key = packChunkPos(chunkX, chunkZ);
        if (entries == null || entries.isEmpty()) {
            pendingServerChunks.remove(key);
            chunkCache.remove(key);
            return;
        }

        Minecraft mc = Minecraft.getMinecraft();
        World world = (mc != null) ? mc.theWorld : null;
        if (world == null || world.provider == null || world.provider.dimensionId != dimId) {
            pendingServerChunks.put(key, new PendingChunkData(dimId, chunkX, chunkZ, entries));
            return;
        }
        checkDimension(world);
        if (!tryApplyDescriptors(world, key, entries)) {
            pendingServerChunks.put(key, new PendingChunkData(dimId, chunkX, chunkZ, entries));
        } else {
            pendingServerChunks.remove(key);
        }
    }

    private boolean tryApplyDescriptors(World world, long key, List<FarTeDescriptor> entries) {
        List<TileProxy> proxies = new ArrayList<TileProxy>(entries.size());
        boolean hasUnreadyModel = false;
        for (int i = 0; i < entries.size(); i++) {
            FarTeDescriptor d = entries.get(i);
            TileProxy proxy = createProxyFromDescriptor(world, d);
            if (proxy != null) {
                proxies.add(proxy);
            } else if (isModelNotReadyYet(d)) {
                hasUnreadyModel = true;
            }
        }

        if (hasUnreadyModel && proxies.isEmpty()) {
            return false;
        }

        if (!proxies.isEmpty()) {
            if (chunkCache.size() >= MAX_CACHED_CHUNKS && !chunkCache.containsKey(key)) {
                evictFarthestChunk();
            }
            chunkCache.put(key, proxies);
            scannedEmptyLoadedChunks.remove(key);
        } else {
            chunkCache.remove(key);
        }
        return !hasUnreadyModel;
    }

    private static boolean isModelNotReadyYet(FarTeDescriptor d) {
        if (d == null || d.modelName == null || d.modelName.isEmpty()) {
            return false;
        }
        try {
            if (d.kind == MessageFarTeSync.KIND_MACHINE) {
                Object rawSet = ModelPackManager.INSTANCE.getModelSet("ModelMachine", d.modelName);
                return (rawSet instanceof ModelSetMachineClient) && ((ModelSetMachineClient) rawSet).isDummy();
            }
            if (d.kind == MessageFarTeSync.KIND_ORNAMENT) {
                Object rawSet = ModelPackManager.INSTANCE.getModelSet("ModelOrnament", d.modelName);
                return (rawSet instanceof ModelSetOrnamentClient) && ((ModelSetOrnamentClient) rawSet).isDummy();
            }
            if (d.kind == MessageFarTeSync.KIND_SIGNAL) {
                Object rawSet = ModelPackManager.INSTANCE.getModelSet("ModelSignal", d.modelName);
                return (rawSet instanceof ModelSetSignalClient) && ((ModelSetSignalClient) rawSet).isDummy();
            }
            if (d.kind == MessageFarTeSync.KIND_CONNECTOR) {
                Object rawSet = ModelPackManager.INSTANCE.getModelSet("ModelConnector", d.modelName);
                return (rawSet instanceof ModelSetConnectorClient) && ((ModelSetConnectorClient) rawSet).isDummy();
            }
        } catch (Throwable ignored) {
            return false;
        }
        return false;
    }

    private static TileProxy createProxyFromDescriptor(World world, FarTeDescriptor d) {
        if (d == null) {
            return null;
        }
        try {
            // 遠景未ロードチャンクのため既定の屋外昼間明るさ (sky=15, block=0)
            int defaultLight = 0x00F00000;

            if (d.kind == MessageFarTeSync.KIND_RAIL) {
                if (d.railNbt == null) {
                    return null;
                }
                TileEntity te = TileEntity.createAndLoadEntity(d.railNbt);
                if (!(te instanceof TileEntityLargeRailCore)) {
                    return null;
                }
                TileEntityLargeRailCore rail = (TileEntityLargeRailCore) te;
                rail.setWorldObj(world);
                if (rail.getProperty() == null) {
                    return null;
                }
                Object rawSet = rail.getProperty().getModelSet();
                if (!(rawSet instanceof ModelSetRailClient)) {
                    return null;
                }
                return new TileProxy(ProxyKind.RAIL, d.x, d.y, d.z, d.meta, defaultLight, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F,
                        0.0F, 1.0F, false, true, rawSet, rail);
            }

            if (d.kind == MessageFarTeSync.KIND_MACHINE) {
                Object rawSet = ModelPackManager.INSTANCE.getModelSet("ModelMachine", d.modelName);
                if (!(rawSet instanceof ModelSetMachineClient)) {
                    return null;
                }
                ModelSetMachineClient set = (ModelSetMachineClient) rawSet;
                if (set.isDummy() || set.modelObj == null || set.modelObj.model == null) {
                    return null;
                }
                MachineConfig cfg = set.getConfig();
                return new TileProxy(ProxyKind.MACHINE, d.x, d.y, d.z, d.meta, defaultLight, d.offsetX, d.offsetY,
                        d.offsetZ, d.yaw, d.pitch, d.roll, d.scale, cfg != null && cfg.rotateByMetadata,
                        cfg == null || cfg.doCulling, set, null);
            }

            if (d.kind == MessageFarTeSync.KIND_ORNAMENT) {
                Object rawSet = ModelPackManager.INSTANCE.getModelSet("ModelOrnament", d.modelName);
                if (!(rawSet instanceof ModelSetOrnamentClient)) {
                    return null;
                }
                ModelSetOrnamentClient set = (ModelSetOrnamentClient) rawSet;
                if (set.isDummy() || set.model == null || set.model.model == null) {
                    return null;
                }
                return new TileProxy(ProxyKind.ORNAMENT, d.x, d.y, d.z, d.meta, defaultLight, d.offsetX, d.offsetY,
                        d.offsetZ, d.yaw, d.pitch, d.roll, d.scale, false, true, set, null);
            }

            if (d.kind == MessageFarTeSync.KIND_SIGNAL) {
                Object rawSet = ModelPackManager.INSTANCE.getModelSet("ModelSignal", d.modelName);
                if (!(rawSet instanceof ModelSetSignalClient)) {
                    return null;
                }
                ModelSetSignalClient set = (ModelSetSignalClient) rawSet;
                if (set.isDummy() || set.model == null || set.model.model == null) {
                    return null;
                }
                return new TileProxy(ProxyKind.SIGNAL, d.x, d.y, d.z, d.meta, defaultLight, d.offsetX, d.offsetY,
                        d.offsetZ, d.yaw, d.pitch, d.roll, d.scale, false, true, set, null);
            }

            if (d.kind == MessageFarTeSync.KIND_CONNECTOR) {
                Object rawSet = ModelPackManager.INSTANCE.getModelSet("ModelConnector", d.modelName);
                if (!(rawSet instanceof ModelSetConnectorClient)) {
                    return null;
                }
                ModelSetConnectorClient set = (ModelSetConnectorClient) rawSet;
                if (set.isDummy() || set.modelObj == null || set.modelObj.model == null) {
                    return null;
                }
                return new TileProxy(ProxyKind.CONNECTOR, d.x, d.y, d.z, d.meta, defaultLight, d.offsetX, d.offsetY,
                        d.offsetZ, d.yaw, d.pitch, d.roll, d.scale, true, true, set, null);
            }
        } catch (Throwable ignored) {
            return null;
        }
        return null;
    }

    @SubscribeEvent
    public void onChunkUnload(ChunkEvent.Unload event) {
        if (event.world == null || !event.world.isRemote) {
            return;
        }
        if (!DistantHorizonsCompat.isDhRenderingActive()) {
            return;
        }
        checkDimension(event.world);
        Chunk chunk = event.getChunk();
        if (chunk == null || chunk.chunkTileEntityMap == null || chunk.chunkTileEntityMap.isEmpty()) {
            return;
        }

        List<TileProxy> proxies = null;
        @SuppressWarnings("unchecked")
        Collection<TileEntity> tiles = chunk.chunkTileEntityMap.values();
        for (TileEntity te : tiles) {
            TileProxy proxy = createProxy(te);
            if (proxy != null) {
                if (proxies == null) {
                    proxies = new ArrayList<TileProxy>();
                }
                proxies.add(proxy);
            }
        }

        long key = packChunkPos(chunk.xPosition, chunk.zPosition);
        scannedEmptyLoadedChunks.remove(key);
        incompleteLoadedChunks.remove(key);
        if (proxies != null && !proxies.isEmpty()) {
            if (chunkCache.size() >= MAX_CACHED_CHUNKS) {
                evictFarthestChunk();
            }
            chunkCache.put(key, proxies);
        } else {
            chunkCache.remove(key);
        }
    }

    private void checkDimension(World world) {
        int dimId = world.provider != null ? world.provider.dimensionId : 0;
        if (dimId != currentDimId) {
            clearAll();
            currentDimId = dimId;
        }
    }

    private void clearAll() {
        chunkCache.clear();
        scannedEmptyLoadedChunks.clear();
        incompleteLoadedChunks.clear();
        sharedModelCache.clear();
    }

    private void evictFarthestChunk() {
        Minecraft mc = Minecraft.getMinecraft();
        EntityLivingBase view = (mc != null) ? mc.renderViewEntity : null;
        if (view == null) {
            chunkCache.clear();
            return;
        }
        int pcx = ((int) Math.floor(view.posX)) >> 4;
        int pcz = ((int) Math.floor(view.posZ)) >> 4;
        long farthestKey = 0L;
        long maxDistSq = -1L;
        for (Long key : chunkCache.keySet()) {
            int cx = (int) (key >> 32);
            int cz = (int) (long) key;
            long dx = cx - pcx;
            long dz = cz - pcz;
            long d2 = dx * dx + dz * dz;
            if (d2 > maxDistSq) {
                maxDistSq = d2;
                farthestKey = key;
            }
        }
        if (maxDistSq >= 0L) {
            chunkCache.remove(farthestKey);
        }
    }

    private static TileProxy createProxy(TileEntity te) {
        if (te == null) {
            return null;
        }
        try {
            World world = te.getWorldObj();
            int packedLight = (world != null) ? world.getLightBrightnessForSkyBlocks(te.xCoord, te.yCoord, te.zCoord, 0)
                    : 0x00F000F0;

            if (te instanceof TileEntityLargeRailCore) {
                TileEntityLargeRailCore rail = (TileEntityLargeRailCore) te;
                if (!rail.isLoaded() || rail.getProperty() == null) {
                    return null;
                }
                Object rawSet = rail.getProperty().getModelSet();
                if (!(rawSet instanceof ModelSetRailClient)) {
                    return null;
                }
                return new TileProxy(ProxyKind.RAIL, te.xCoord, te.yCoord, te.zCoord, 0, packedLight, 0.0F, 0.0F, 0.0F,
                        0.0F, 0.0F, 0.0F, 1.0F, false, true, rawSet, rail);
            }

            if (te instanceof TileEntityMachineBase) {
                TileEntityMachineBase machine = (TileEntityMachineBase) te;
                Object rawSet = machine.getModelSet();
                if (!(rawSet instanceof ModelSetMachineClient)) {
                    return null;
                }
                ModelSetMachineClient set = (ModelSetMachineClient) rawSet;
                if (set.isDummy() || set.modelObj == null || set.modelObj.model == null) {
                    return null;
                }
                MachineConfig cfg = set.getConfig();
                int meta = (world != null) ? te.getBlockMetadata() : 1;
                return new TileProxy(ProxyKind.MACHINE, te.xCoord, te.yCoord, te.zCoord, meta, packedLight,
                        machine.getOffsetX(), machine.getOffsetY(), machine.getOffsetZ(), machine.getRotationYaw(),
                        machine.getRotationPitch(), machine.getRotationRoll(), machine.getScale(),
                        cfg != null && cfg.rotateByMetadata, cfg == null || cfg.doCulling, set, null);
            }

            if (te instanceof TileEntityOrnament) {
                TileEntityOrnament orn = (TileEntityOrnament) te;
                Object rawSet = orn.getModelSet();
                if (!(rawSet instanceof ModelSetOrnamentClient)) {
                    return null;
                }
                ModelSetOrnamentClient set = (ModelSetOrnamentClient) rawSet;
                if (set.isDummy() || set.model == null || set.model.model == null) {
                    return null;
                }
                int meta = (world != null) ? te.getBlockMetadata() : 0;
                float scale = orn.getScale() * orn.getRandomScale();
                return new TileProxy(ProxyKind.ORNAMENT, te.xCoord, te.yCoord, te.zCoord, meta, packedLight,
                        orn.getOffsetX(), orn.getOffsetY(), orn.getOffsetZ(), orn.getRotationYaw(),
                        orn.getRotationPitch(), orn.getRotationRoll(), scale, false, true, set, null);
            }

            if (te instanceof TileEntitySignal) {
                TileEntitySignal sig = (TileEntitySignal) te;
                Object rawSet = sig.getModelSet();
                if (!(rawSet instanceof ModelSetSignalClient)) {
                    return null;
                }
                ModelSetSignalClient set = (ModelSetSignalClient) rawSet;
                if (set.isDummy() || set.model == null || set.model.model == null) {
                    return null;
                }
                return new TileProxy(ProxyKind.SIGNAL, te.xCoord, te.yCoord, te.zCoord, 0, packedLight,
                        sig.getOffsetX(), sig.getOffsetY(), sig.getOffsetZ(),
                        sig.getBlockDirection(), sig.getRotationPitch(), sig.getRotationRoll(),
                        sig.getScale(), false, true, set, null);
            }

            if (te instanceof TileEntityConnectorBase) {
                TileEntityConnectorBase conn = (TileEntityConnectorBase) te;
                Object rawSet = conn.getModelSet();
                if (!(rawSet instanceof ModelSetConnectorClient)) {
                    return null;
                }
                ModelSetConnectorClient set = (ModelSetConnectorClient) rawSet;
                if (set.isDummy() || set.modelObj == null || set.modelObj.model == null) {
                    return null;
                }
                int meta = (world != null) ? te.getBlockMetadata() : 1;
                return new TileProxy(ProxyKind.CONNECTOR, te.xCoord, te.yCoord, te.zCoord, meta, packedLight,
                        conn.getOffsetX(), conn.getOffsetY(), conn.getOffsetZ(), conn.getRotationYaw(),
                        conn.getRotationPitch(), conn.getRotationRoll(), conn.getScale(), true, true, set, null);
            }
        } catch (Throwable ignored) {
            return null;
        }
        return null;
    }

    private static ModelConfig extractModelConfig(Object modelSetRef) {
        if (modelSetRef instanceof ModelSetMachineClient) {
            return ((ModelSetMachineClient) modelSetRef).getConfig();
        }
        if (modelSetRef instanceof ModelSetOrnamentClient) {
            return ((ModelSetOrnamentClient) modelSetRef).getConfig();
        }
        if (modelSetRef instanceof ModelSetSignalClient) {
            return ((ModelSetSignalClient) modelSetRef).getConfig();
        }
        if (modelSetRef instanceof ModelSetConnectorClient) {
            return ((ModelSetConnectorClient) modelSetRef).getConfig();
        }
        return null;
    }

    private SharedModelEntry getOrCompileSharedModel(Object modelSetRef, ModelObject modelObj, Object sampleEntity) {
        if (modelObj == null || modelObj.model == null) {
            frameSkippedNull++;
            return null;
        }
        SharedModelEntry entry = sharedModelCache.get(modelSetRef);
        if (entry == null) {
            entry = new SharedModelEntry();
            sharedModelCache.put(modelSetRef, entry);
        }

        boolean isScripted = modelObj.renderer != null && !(modelObj.renderer instanceof BasicPartsRenderer);
        ModelConfig cfg = isScripted ? extractModelConfig(modelSetRef) : null;

        // null エンティティでフォールバック済みだったが、実 TE が得られた場合は JS 焼き込みへ昇格再コンパイル
        if (entry.compiled && entry.scriptFailedWithNull && sampleEntity != null && isScripted && cfg != null) {
            if (entry.parts != null) {
                for (int i = 0; i < entry.parts.size(); i++) {
                    GLHelper.deleteGLList(entry.parts.get(i).glList);
                }
            }
            if (entry.transparentParts != null) {
                for (int i = 0; i < entry.transparentParts.size(); i++) {
                    GLHelper.deleteGLList(entry.transparentParts.get(i).glList);
                }
            }
            entry.parts = null;
            entry.transparentParts = null;
            entry.compiled = false;
            entry.scriptFailed = false;
            entry.scriptFailedWithNull = false;
            entry.warmedUp = false;
        }

        // 既存 DisplayList がすべて有効ならそのまま返す
        if (entry.compiled && ((entry.parts != null && !entry.parts.isEmpty())
                || (entry.transparentParts != null && !entry.transparentParts.isEmpty()))) {
            boolean allValid = true;
            if (entry.parts != null) {
                for (int i = 0; i < entry.parts.size(); i++) {
                    if (!GLHelper.isValid(entry.parts.get(i).glList)) {
                        allValid = false;
                        break;
                    }
                }
            }
            if (allValid && entry.transparentParts != null) {
                for (int i = 0; i < entry.transparentParts.size(); i++) {
                    if (!GLHelper.isValid(entry.transparentParts.get(i).glList)) {
                        allValid = false;
                        break;
                    }
                }
            }
            if (allValid) {
                return entry;
            }
            entry.compiled = false;
        }

        if (GLHelper.isCompiling()) {
            frameWaitingModel++;
            return null;
        }

        IModelNGT model = modelObj.model;
        // KaizPatchX 1.10.4 の AsyncCachedModel は ModelObject 初期化直後に compact() で UNLOADED 状態になり、
        // 初回の getGroupObjects() で非同期ロードをキューに積んで空リストを返す。
        // ここで empty=true をキャッシュすると永久に描画不能になるため、空の間は毎フレーム待機・再試行する。
        List<GroupObject> groups = model.getGroupObjects();
        if (groups == null || groups.isEmpty()) {
            frameWaitingModel++;
            return null;
        }

        if (isScripted && cfg != null && !entry.scriptFailed) {
            if (!entry.warmedUp) {
                // 1フレーム目: DisplayList 外で Parts 内部の DisplayList をウォームアップ
                try {
                    modelObj.render(sampleEntity, cfg, 0, 0.0F);
                    if (modelObj.alphaBlend || modelObj.light) {
                        modelObj.render(sampleEntity, cfg, 1, 0.0F);
                    }
                    entry.warmedUp = true;
                    frameWaitingModel++;
                    return null;
                } catch (Throwable t) {
                    entry.scriptFailed = true;
                    entry.scriptFailedWithNull = (sampleEntity == null);
                }
            } else {
                // 2フレーム目: JS スクリプト (PartsRenderer) の pass 0 / pass 1 出力を DisplayList へ焼き込む
                DisplayList dl0 = GLHelper.generateGLList();
                boolean compiledOk = false;
                GLHelper.startCompile(dl0);
                try {
                    modelObj.render(sampleEntity, cfg, 0, 0.0F);
                    compiledOk = true;
                } catch (Throwable t) {
                    entry.scriptFailed = true;
                    entry.scriptFailedWithNull = (sampleEntity == null);
                } finally {
                    GLHelper.endCompile();
                }
                if (compiledOk) {
                    MaterialPart part0 = new MaterialPart();
                    part0.texture = null; // modelObj.render 内でバインド済み
                    part0.glList = dl0;
                    List<MaterialPart> newParts = new ArrayList<MaterialPart>(1);
                    newParts.add(part0);

                    List<MaterialPart> newTransParts = null;
                    if (modelObj.alphaBlend || modelObj.light) {
                        DisplayList dl1 = GLHelper.generateGLList();
                        boolean transOk = false;
                        GLHelper.startCompile(dl1);
                        try {
                            modelObj.render(sampleEntity, cfg, 1, 0.0F);
                            transOk = true;
                        } catch (Throwable ignored) {
                        } finally {
                            GLHelper.endCompile();
                        }
                        if (transOk) {
                            MaterialPart part1 = new MaterialPart();
                            part1.texture = null;
                            part1.glList = dl1;
                            newTransParts = new ArrayList<MaterialPart>(1);
                            newTransParts.add(part1);
                        } else {
                            GLHelper.deleteGLList(dl1);
                        }
                    }

                    entry.parts = newParts;
                    entry.transparentParts = newTransParts;
                    entry.compiled = true;
                    return entry;
                } else {
                    GLHelper.deleteGLList(dl0);
                }
            }
        }

        TextureSet[] textures = modelObj.textures;
        List<TextureSet> validTextures = new ArrayList<TextureSet>();
        if (textures != null) {
            for (int i = 0; i < textures.length; i++) {
                if (textures[i] != null && textures[i].material != null) {
                    validTextures.add(textures[i]);
                }
            }
        }

        List<MaterialPart> newParts = new ArrayList<MaterialPart>();
        List<MaterialPart> newTransParts = null;
        if (validTextures.size() <= 1) {
            MaterialPart part = new MaterialPart();
            boolean isTrans = (validTextures.size() == 1 && validTextures.get(0).doAlphaBlend);
            part.texture = (validTextures.size() == 1) ? validTextures.get(0).material.texture : null;
            DisplayList dl = GLHelper.generateGLList();
            GLHelper.startCompile(dl);
            try {
                model.renderAll(false);
            } finally {
                GLHelper.endCompile();
            }
            part.glList = dl;
            if (isTrans) {
                newTransParts = new ArrayList<MaterialPart>(1);
                newTransParts.add(part);
            } else {
                newParts.add(part);
            }
        } else {
            for (int i = 0; i < validTextures.size(); i++) {
                TextureSet ts = validTextures.get(i);
                MaterialPart part = new MaterialPart();
                part.texture = ts.material.texture;
                DisplayList dl = GLHelper.generateGLList();
                GLHelper.startCompile(dl);
                try {
                    NGTRenderHelper.renderCustomModelEveryParts(model, ts.material.id, true, false);
                } finally {
                    GLHelper.endCompile();
                }
                part.glList = dl;
                if (ts.doAlphaBlend) {
                    if (newTransParts == null) {
                        newTransParts = new ArrayList<MaterialPart>();
                    }
                    newTransParts.add(part);
                } else {
                    newParts.add(part);
                }
            }
        }

        entry.parts = newParts;
        entry.transparentParts = newTransParts;
        entry.compiled = !newParts.isEmpty() || (newTransParts != null && !newTransParts.isEmpty());
        return entry.compiled ? entry : null;
    }

    private void flushPendingAndMissingLoadedChunks(World world, EntityLivingBase view) {
        int dimId = (world.provider != null) ? world.provider.dimensionId : 0;

        if (!pendingServerChunks.isEmpty()) {
            int budget = 8;
            Iterator<Map.Entry<Long, PendingChunkData>> it = pendingServerChunks.entrySet().iterator();
            while (it.hasNext() && budget > 0) {
                Map.Entry<Long, PendingChunkData> entry = it.next();
                PendingChunkData data = entry.getValue();
                if (data.dimId == dimId) {
                    if (tryApplyDescriptors(world, entry.getKey(), data.entries)) {
                        it.remove();
                    }
                    budget--;
                }
            }
        }

        // クライアントに現在ロードされているチャンク（特に描画距離境界 128m〜160m 付近）のうち
        // chunkCache に未登録のものを 1 フレーム最大 2 チャンクずつ補完する
        int clientChunks = DistantHorizonsCompat.getClientRenderDistanceChunks();
        int pcx = ((int) Math.floor(view.posX)) >> 4;
        int pcz = ((int) Math.floor(view.posZ)) >> 4;
        int scanBudget = 2;
        for (int dx = -clientChunks; dx <= clientChunks && scanBudget > 0; dx++) {
            for (int dz = -clientChunks; dz <= clientChunks && scanBudget > 0; dz++) {
                int cx = pcx + dx;
                int cz = pcz + dz;
                long key = packChunkPos(cx, cz);
                boolean needsRetry = incompleteLoadedChunks.contains(key);
                if (!needsRetry && (chunkCache.containsKey(key) || scannedEmptyLoadedChunks.contains(key))) {
                    continue;
                }
                if (!world.getChunkProvider().chunkExists(cx, cz)) {
                    continue;
                }
                Chunk loaded = world.getChunkFromChunkCoords(cx, cz);
                if (loaded == null || loaded.isEmpty()) {
                    continue;
                }
                scanBudget--;
                if (loaded.chunkTileEntityMap == null || loaded.chunkTileEntityMap.isEmpty()) {
                    incompleteLoadedChunks.remove(key);
                    if (!chunkCache.containsKey(key)) {
                        scannedEmptyLoadedChunks.add(key);
                    }
                    continue;
                }
                List<TileProxy> proxies = null;
                boolean anyUnready = false;
                @SuppressWarnings("unchecked")
                Collection<TileEntity> tiles = loaded.chunkTileEntityMap.values();
                for (TileEntity te : tiles) {
                    TileProxy proxy = createProxy(te);
                    if (proxy != null) {
                        if (proxies == null) {
                            proxies = new ArrayList<TileProxy>();
                        }
                        proxies.add(proxy);
                    } else if (isLiveTeUnready(te)) {
                        anyUnready = true;
                    }
                }
                if (proxies != null && !proxies.isEmpty()) {
                    if (chunkCache.size() >= MAX_CACHED_CHUNKS && !chunkCache.containsKey(key)) {
                        evictFarthestChunk();
                    }
                    chunkCache.put(key, proxies);
                }
                if (anyUnready) {
                    incompleteLoadedChunks.add(key);
                } else {
                    incompleteLoadedChunks.remove(key);
                    if (proxies == null || proxies.isEmpty()) {
                        scannedEmptyLoadedChunks.add(key);
                    }
                }
            }
        }
    }

    private static boolean isLiveTeUnready(TileEntity te) {
        if (te == null) {
            return false;
        }
        try {
            if (te instanceof TileEntityLargeRailCore) {
                return !((TileEntityLargeRailCore) te).isLoaded();
            }
            if (te instanceof TileEntityMachineBase) {
                Object set = ((TileEntityMachineBase) te).getModelSet();
                return !(set instanceof ModelSetMachineClient) || ((ModelSetMachineClient) set).isDummy();
            }
            if (te instanceof TileEntityOrnament) {
                Object set = ((TileEntityOrnament) te).getModelSet();
                return !(set instanceof ModelSetOrnamentClient) || ((ModelSetOrnamentClient) set).isDummy();
            }
            if (te instanceof TileEntitySignal) {
                Object set = ((TileEntitySignal) te).getModelSet();
                return !(set instanceof ModelSetSignalClient) || ((ModelSetSignalClient) set).isDummy();
            }
            if (te instanceof TileEntityConnectorBase) {
                Object set = ((TileEntityConnectorBase) te).getModelSet();
                return !(set instanceof ModelSetConnectorClient) || ((ModelSetConnectorClient) set).isDummy();
            }
        } catch (Throwable ignored) {
            return false;
        }
        return false;
    }

    private static void ensureDhParamReflect(Object dhRenderParamObj) {
        if (dhParamReflectInit || dhRenderParamObj == null) {
            return;
        }
        dhParamReflectInit = true;
        try {
            Class<?> paramCls = dhRenderParamObj.getClass();
            fDhPartialTicks = paramCls.getField("partialTicks");
            fDhProjectionMatrix = paramCls.getField("dhProjectionMatrix");
            fDhModelViewMatrix = paramCls.getField("dhModelViewMatrix");
            fDhRenderDefinition = paramCls.getField("renderDefinition");
            Class<?> matCls = fDhProjectionMatrix.getType();
            mPutValuesInArray = matCls.getMethod("putValuesInArray", float[].class);
            Class<?> defCls = fDhRenderDefinition.getType();
            mGetDepthDirection = defCls.getMethod("getDepthDirection");
            Class<?> dirCls = mGetDepthDirection.getReturnType();
            fFarDepth = dirCls.getField("farDepth");
            dhParamReflectOk = true;
        } catch (Throwable t) {
            dhParamReflectOk = false;
            CrossTie.LOGGER.warn("[CrossTie-DH-Proxy] Failed to bind DhApiRenderParam reflection: {}", t.toString());
        }
    }

    private static boolean loadRowMajorMatrixToGlBuf(Object dhMat, FloatBuffer dest) {
        if (dhMat == null || mPutValuesInArray == null) {
            return false;
        }
        try {
            mPutValuesInArray.invoke(dhMat, DH_MAT_TEMP);
            // DhApiMat4f は行優先 (m00, m01, m02, m03, m10, ...) のため、OpenGL 列優先へ転置する
            dest.clear();
            for (int col = 0; col < 4; col++) {
                dest.put(DH_MAT_TEMP[col]);
                dest.put(DH_MAT_TEMP[4 + col]);
                dest.put(DH_MAT_TEMP[8 + col]);
                dest.put(DH_MAT_TEMP[12 + col]);
            }
            dest.flip();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Distant Horizons 3.4.x の {@code GlDhMetaRenderer#copyToMcTexture} 直前に呼ばれる描画フック。
     * DH 自身のフレームバッファ（カラー＋深度）と DH 射影行列・モデルビュー行列上で遠景プロキシを描画することで、
     * 手前の DH LOD 地形（ブロック）と正しく深度テストを行い、X-Ray と Z ファイティングを根本解消する。
     */
    public void renderInDhPass(Object dhRenderParamObj, int dhFramebufferId) {
        int rangeChunks = DistantHorizonsCompat.getEffectiveFarProxyRangeChunks();
        if (rangeChunks <= 0 || dhRenderParamObj == null) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        World world = mc.theWorld;
        EntityLivingBase view = mc.renderViewEntity;
        if (world == null || view == null) {
            return;
        }
        checkDimension(world);
        flushPendingAndMissingLoadedChunks(world, view);
        if (chunkCache.isEmpty()) {
            return;
        }

        ensureDhParamReflect(dhRenderParamObj);
        if (!dhParamReflectOk) {
            return;
        }

        float pt;
        boolean isReverseZ = false;
        try {
            pt = fDhPartialTicks.getFloat(dhRenderParamObj);
            Object dhProj = fDhProjectionMatrix.get(dhRenderParamObj);
            Object dhMv = fDhModelViewMatrix.get(dhRenderParamObj);
            if (!loadRowMajorMatrixToGlBuf(dhProj, DH_PROJ_BUF)
                    || !loadRowMajorMatrixToGlBuf(dhMv, DH_MV_BUF)) {
                return;
            }
            Object renderDef = fDhRenderDefinition.get(dhRenderParamObj);
            if (renderDef != null && mGetDepthDirection != null && fFarDepth != null) {
                Object dir = mGetDepthDirection.invoke(renderDef);
                if (dir != null) {
                    isReverseZ = fFarDepth.getFloat(dir) < 0.5F;
                }
            }
        } catch (Throwable t) {
            return;
        }

        long nowNs = System.nanoTime();
        lastDhPassRenderNs = nowNs;

        double proxyDist = (double) rangeChunks * 16.0D;
        double proxyDistSq = proxyDist * proxyDist;
        int clientChunks = DistantHorizonsCompat.getClientRenderDistanceChunks();
        double moveDx = view.posX - view.lastTickPosX;
        double moveDz = view.posZ - view.lastTickPosZ;
        double speedBlocksPerTick = Math.sqrt(moveDx * moveDx + moveDz * moveDz);
        double speedLeadBlocks = Math.min(speedBlocksPerTick * 24.0D, 48.0D);

        int vanillaInnerChunks = Math.max(clientChunks - 2, 1);
        double vanillaInnerDist = Math.max((double) vanillaInnerChunks * 16.0D - speedLeadBlocks, 48.0D);
        double vanillaInnerDistSq = vanillaInnerDist * vanillaInnerDist;
        int farPassStartChunks = Math.max(clientChunks - 1, 2);
        double farPassStartDist = (double) farPassStartChunks * 16.0D;
        double farPassStartDistSq = farPassStartDist * farPassStartDist;

        double camX = view.lastTickPosX + (view.posX - view.lastTickPosX) * pt;
        double camY = view.lastTickPosY + (view.posY - view.lastTickPosY) * pt;
        double camZ = view.lastTickPosZ + (view.posZ - view.lastTickPosZ) * pt;

        List<TileProxy> dhDrawList = null;
        for (Map.Entry<Long, List<TileProxy>> mapEntry : chunkCache.entrySet()) {
            long key = mapEntry.getKey();
            int cx = (int) (key >> 32);
            int cz = (int) key;

            double chunkCenterX = (cx << 4) + 8.0D - camX;
            double chunkCenterZ = (cz << 4) + 8.0D - camZ;
            double chunkDistSq = chunkCenterX * chunkCenterX + chunkCenterZ * chunkCenterZ;
            if (chunkDistSq > proxyDistSq) {
                continue;
            }

            boolean chunkLoaded = false;
            if (world.getChunkProvider().chunkExists(cx, cz)) {
                Chunk loaded = world.getChunkFromChunkCoords(cx, cz);
                chunkLoaded = (loaded != null && !loaded.isEmpty());
            }

            List<TileProxy> list = mapEntry.getValue();
            for (int i = 0; i < list.size(); i++) {
                TileProxy proxy = list.get(i);
                double px = proxy.x + 0.5D - camX;
                double pz = proxy.z + 0.5D - camZ;
                double pDistSq = px * px + pz * pz;

                if (chunkLoaded && pDistSq <= farPassStartDistSq) {
                    if (pDistSq <= vanillaInnerDistSq && isLiveTileReady(world, proxy)) {
                        if (proxy.liveReadySinceNs == 0L) {
                            proxy.liveReadySinceNs = nowNs;
                        }
                        if (nowNs - proxy.liveReadySinceNs >= HANDOFF_OVERLAP_NANOS) {
                            continue;
                        }
                    } else {
                        proxy.liveReadySinceNs = 0L;
                    }
                } else {
                    proxy.liveReadySinceNs = 0L;
                }

                // クライアント描画距離境界以遠を DH FBO 上で描画（DH 地形と直接深度テスト）
                if (!chunkLoaded || pDistSq >= farPassStartDistSq) {
                    if (dhDrawList == null) {
                        dhDrawList = new ArrayList<TileProxy>();
                    }
                    dhDrawList.add(proxy);
                }
            }
        }

        if (dhDrawList == null || dhDrawList.isEmpty()) {
            return;
        }

        int prevFbo = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        int prevProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int prevVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);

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

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT
                | GL11.GL_TEXTURE_BIT | GL11.GL_LIGHTING_BIT);
        mc.entityRenderer.enableLightmap(pt);
        OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
        GL11.glDisable(GL11.GL_FOG);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthFunc(isReverseZ ? GL11.GL_GEQUAL : GL11.GL_LEQUAL);
        GL11.glDepthMask(true);
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glAlphaFunc(GL11.GL_GREATER, 0.05F);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glEnable(GL12.GL_RESCALE_NORMAL);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        RenderHelper.enableStandardItemLighting();

        try {
            // Pass 0: 不透明（深度書き込み ON、BLEND OFF で alpha=1.0 を DH FBO へ確実に書き込む）
            for (int i = 0; i < dhDrawList.size(); i++) {
                renderProxy(dhDrawList.get(i), camX, camY, camZ, pt, 0);
            }

            // Pass 1: 半透明・発光（深度書き込み OFF、glBlendFuncSeparate で空背景上でも alpha を保持）
            GL11.glDepthMask(false);
            GL11.glEnable(GL11.GL_BLEND);
            GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA,
                    GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            for (int i = 0; i < dhDrawList.size(); i++) {
                renderProxy(dhDrawList.get(i), camX, camY, camZ, pt, 1);
            }
        } finally {
            GL11.glDepthMask(true);
            RenderHelper.disableStandardItemLighting();
            mc.entityRenderer.disableLightmap(pt);
            GL11.glPopAttrib();
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            if (prevVao != 0) {
                GL30.glBindVertexArray(prevVao);
            }
            if (prevProgram != 0) {
                GL20.glUseProgram(prevProgram);
            }
            if (dhFramebufferId > 0 && prevFbo != dhFramebufferId) {
                GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, prevFbo);
            }
        }
    }

    @SubscribeEvent
    public void onRenderWorldLast(RenderWorldLastEvent event) {
        int rangeChunks = DistantHorizonsCompat.getEffectiveFarProxyRangeChunks();
        if (rangeChunks <= 0) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        World world = mc.theWorld;
        EntityLivingBase view = mc.renderViewEntity;
        if (world == null || view == null) {
            return;
        }
        checkDimension(world);
        flushPendingAndMissingLoadedChunks(world, view);
        if (chunkCache.isEmpty()) {
            return;
        }

        double proxyDist = (double) rangeChunks * 16.0D;
        double proxyDistSq = proxyDist * proxyDist;
        int clientChunks = DistantHorizonsCompat.getClientRenderDistanceChunks();
        // 高速移動時（/rtm flyspeed や高速列車）は DH のフェード境界が手前（~100m）へ縮むため、
        // カメラ移動速度に応じてプロキシ開始距離を最大 48m 手前へ先読みしてフェードアウト→再出現を防止
        double moveDx = view.posX - view.lastTickPosX;
        double moveDz = view.posZ - view.lastTickPosZ;
        double speedBlocksPerTick = Math.sqrt(moveDx * moveDx + moveDz * moveDz);
        double speedLeadBlocks = Math.min(speedBlocksPerTick * 24.0D, 48.0D);

        int vanillaInnerChunks = Math.max(clientChunks - 2, 1);
        double vanillaInnerDist = Math.max((double) vanillaInnerChunks * 16.0D - speedLeadBlocks, 48.0D);
        double vanillaInnerDistSq = vanillaInnerDist * vanillaInnerDist;
        // 描画距離 - 1 チャンク（10c なら 144m）以遠は chunkLoaded のままでも必ずパス 2（farPlane 拡張）で描画
        int farPassStartChunks = Math.max(clientChunks - 1, 2);
        double farPassStartDist = (double) farPassStartChunks * 16.0D;
        double farPassStartDistSq = farPassStartDist * farPassStartDist;
        long nowNs = System.nanoTime();

        float pt = event.partialTicks;
        double camX = view.lastTickPosX + (view.posX - view.lastTickPosX) * pt;
        double camY = view.lastTickPosY + (view.posY - view.lastTickPosY) * pt;
        double camZ = view.lastTickPosZ + (view.posZ - view.lastTickPosZ) * pt;

        // 現在の GL_PROJECTION_MATRIX から FOV / アスペクト比を維持したまま遠クリップ面だけを拡張
        // （Angelica ズーム・RTM カメラ・ダッシュ FOV と 100% 互換）
        float farPlane = (float) Math.max(proxyDist * 1.5D, 512.0D);

        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        PROJ_MATRIX_BUF.clear();
        GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, PROJ_MATRIX_BUF);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);

        // 現在の射影行列からバニラ/Angelica の nearPlane・farPlane を抽出（X-Ray 防止）
        float m10 = PROJ_MATRIX_BUF.get(10);
        float m14 = PROJ_MATRIX_BUF.get(14);
        float vanillaNear = 0.05F;
        float vanillaFar = (float) Math.max((double) clientChunks * 32.0D, 128.0D);
        if (m10 < -1.000001F && m14 < 0.0F) {
            float parsedNear = m14 / (m10 - 1.0F);
            float parsedFar = m14 / (m10 + 1.0F);
            if (!Float.isNaN(parsedNear) && !Float.isInfinite(parsedNear)
                    && !Float.isNaN(parsedFar) && !Float.isInfinite(parsedFar)
                    && parsedNear > 0.001F && parsedFar > parsedNear + 1.0F) {
                vanillaNear = parsedNear;
                vanillaFar = parsedFar;
            }
        }
        double farExtendThreshold = Math.max((double) vanillaFar - 16.0D, (double) clientChunks * 16.0D);
        double farExtendThresholdSq = farExtendThreshold * farExtendThreshold;
        boolean dhPassActive = (nowNs - lastDhPassRenderNs) < 500_000_000L;

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        mc.entityRenderer.enableLightmap(pt);
        OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
        GL11.glDisable(GL11.GL_FOG);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthFunc(GL11.GL_LEQUAL);
        GL11.glDepthMask(true);
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glAlphaFunc(GL11.GL_GREATER, 0.05F);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glEnable(GL12.GL_RESCALE_NORMAL);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        RenderHelper.enableStandardItemLighting();

        frameDrawnModels = 0;
        frameDrawnRails = 0;
        frameWaitingModel = 0;
        frameSkippedNull = 0;
        frameRailFailed = 0;

        try {
            List<TileProxy> loadedPassList = null;
            List<TileProxy> farPassList = null;

            for (Map.Entry<Long, List<TileProxy>> mapEntry : chunkCache.entrySet()) {
                long key = mapEntry.getKey();
                int cx = (int) (key >> 32);
                int cz = (int) key;

                double chunkCenterX = (cx << 4) + 8.0D - camX;
                double chunkCenterZ = (cz << 4) + 8.0D - camZ;
                double chunkDistSq = chunkCenterX * chunkCenterX + chunkCenterZ * chunkCenterZ;
                if (chunkDistSq > proxyDistSq) {
                    continue;
                }

                // チャンク自体がロード中かどうかを確認（境界付近は TE 個別座標で判定してデッドゾーンを排除）
                boolean chunkLoaded = false;
                if (world.getChunkProvider().chunkExists(cx, cz)) {
                    Chunk loaded = world.getChunkFromChunkCoords(cx, cz);
                    chunkLoaded = (loaded != null && !loaded.isEmpty());
                }

                List<TileProxy> list = mapEntry.getValue();
                for (int i = 0; i < list.size(); i++) {
                    TileProxy proxy = list.get(i);
                    double px = proxy.x + 0.5D - camX;
                    double pz = proxy.z + 0.5D - camZ;
                    double pDistSq = px * px + pz * pz;

                    if (chunkLoaded && pDistSq <= farPassStartDistSq) {
                        if (pDistSq <= vanillaInnerDistSq && isLiveTileReady(world, proxy)) {
                            if (proxy.liveReadySinceNs == 0L) {
                                proxy.liveReadySinceNs = nowNs;
                            }
                            if (nowNs - proxy.liveReadySinceNs >= HANDOFF_OVERLAP_NANOS) {
                                continue;
                            }
                        } else {
                            proxy.liveReadySinceNs = 0L;
                        }
                    } else {
                        proxy.liveReadySinceNs = 0L;
                    }

                    // DH パスで描画済みの遠景領域は二重描画を避ける
                    if (dhPassActive && (!chunkLoaded || pDistSq >= farPassStartDistSq)) {
                        continue;
                    }

                    if (pDistSq < farExtendThresholdSq) {
                        if (loadedPassList == null) {
                            loadedPassList = new ArrayList<TileProxy>();
                        }
                        loadedPassList.add(proxy);
                    } else {
                        if (farPassList == null) {
                            farPassList = new ArrayList<TileProxy>();
                        }
                        farPassList.add(proxy);
                    }
                }
            }

            // パス 1: バニラ射影の farPlane 内は元の射影行列のまま描画
            // （深度バッファと完全一致し、手前ブロックでの X-Ray を防止）
            if (loadedPassList != null && !loadedPassList.isEmpty()) {
                GL11.glDisable(GL11.GL_BLEND);
                GL11.glDepthMask(true);
                for (int i = 0; i < loadedPassList.size(); i++) {
                    renderProxy(loadedPassList.get(i), camX, camY, camZ, pt, 0);
                }
                GL11.glDepthMask(false);
                GL11.glEnable(GL11.GL_BLEND);
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                for (int i = 0; i < loadedPassList.size(); i++) {
                    renderProxy(loadedPassList.get(i), camX, camY, camZ, pt, 1);
                }
                GL11.glDepthMask(true);
            }

            // パス 2: DH パス未稼働時のフォールバックのみ farPlane 拡張描画
            if (!dhPassActive && farPassList != null && !farPassList.isEmpty()) {
                applyProjectionNearFar(vanillaNear, Math.max(farPlane, vanillaFar));
                GL11.glDisable(GL11.GL_BLEND);
                GL11.glDepthMask(true);
                for (int i = 0; i < farPassList.size(); i++) {
                    renderProxy(farPassList.get(i), camX, camY, camZ, pt, 0);
                }
                GL11.glDepthMask(false);
                GL11.glEnable(GL11.GL_BLEND);
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                for (int i = 0; i < farPassList.size(); i++) {
                    renderProxy(farPassList.get(i), camX, camY, camZ, pt, 1);
                }
                GL11.glDepthMask(true);
            }

            if (net.suzumiya.crosstie.CrossTieConfig.farProxyDebugLogging && nowNs - lastDebugLogNs >= 5_000_000_000L) {
                lastDebugLogNs = nowNs;
                int cacheM = 0;
                int cacheR = 0;
                for (List<TileProxy> cl : chunkCache.values()) {
                    for (int i = 0; i < cl.size(); i++) {
                        if (cl.get(i).kind == ProxyKind.RAIL) {
                            cacheR++;
                        } else {
                            cacheM++;
                        }
                    }
                }
                CrossTie.LOGGER.info(
                        "[CrossTie-DH-Proxy] rangeChunks={} clientChunks={} cacheChunks={} cacheM={} cacheR={} pendingSrv={} loadedPass={} farPass={} drawnM={} drawnR={} waitModel={} skipNull={} railFail={} m0={} m5={} m10={} m14={}",
                        rangeChunks,
                        clientChunks,
                        chunkCache.size(),
                        cacheM,
                        cacheR,
                        pendingServerChunks.size(),
                        loadedPassList != null ? loadedPassList.size() : 0,
                        farPassList != null ? farPassList.size() : 0,
                        frameDrawnModels,
                        frameDrawnRails,
                        frameWaitingModel,
                        frameSkippedNull,
                        frameRailFailed,
                        PROJ_MATRIX_BUF.get(0),
                        PROJ_MATRIX_BUF.get(5),
                        PROJ_MATRIX_BUF.get(10),
                        PROJ_MATRIX_BUF.get(14));
            }
        } finally {
            RenderHelper.disableStandardItemLighting();
            mc.entityRenderer.disableLightmap(pt);
            GL11.glPopAttrib();
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
        }
    }

    private static void applyProjectionNearFar(float nearPlane, float farPlane) {
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        PROJ_MATRIX_BUF.put(10, -(farPlane + nearPlane) / (farPlane - nearPlane));
        PROJ_MATRIX_BUF.put(14, -(2.0F * farPlane * nearPlane) / (farPlane - nearPlane));
        PROJ_MATRIX_BUF.rewind();
        GL11.glLoadMatrix(PROJ_MATRIX_BUF);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
    }

    /**
     * 高速移動中にチャンクだけ先にロードされ、実 TE の NBT 同期／モデル解決が未完了の間は プロキシ描画を維持し、通常レンダラーが描画可能になった瞬間に
     * 0 遅延で切り替える。
     */
    private static boolean isLiveTileReady(World world, TileProxy proxy) {
        TileEntity te = world.getTileEntity(proxy.x, proxy.y, proxy.z);
        if (te == null) {
            return false;
        }
        try {
            switch (proxy.kind) {
            case RAIL:
                return (te instanceof TileEntityLargeRailCore) && ((TileEntityLargeRailCore) te).isLoaded();
            case MACHINE:
                if (te instanceof TileEntityMachineBase) {
                    Object set = ((TileEntityMachineBase) te).getModelSet();
                    return (set instanceof ModelSetMachineClient) && !((ModelSetMachineClient) set).isDummy();
                }
                return false;
            case ORNAMENT:
                if (te instanceof TileEntityOrnament) {
                    Object set = ((TileEntityOrnament) te).getModelSet();
                    return (set instanceof ModelSetOrnamentClient) && !((ModelSetOrnamentClient) set).isDummy();
                }
                return false;
            case SIGNAL:
                if (te instanceof TileEntitySignal) {
                    Object set = ((TileEntitySignal) te).getModelSet();
                    return (set instanceof ModelSetSignalClient) && !((ModelSetSignalClient) set).isDummy();
                }
                return false;
            case CONNECTOR:
                if (te instanceof TileEntityConnectorBase) {
                    Object set = ((TileEntityConnectorBase) te).getModelSet();
                    return (set instanceof ModelSetConnectorClient) && !((ModelSetConnectorClient) set).isDummy();
                }
                return false;
            default:
                return true;
            }
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void renderProxy(TileProxy proxy, double camX, double camY, double camZ, float partialTicks, int pass) {
        double rx = proxy.x - camX;
        double ry = proxy.y - camY;
        double rz = proxy.z - camZ;

        if (proxy.kind == ProxyKind.RAIL) {
            if (pass == 0 && net.suzumiya.crosstie.CrossTieConfig.farProxyRenderRails) {
                renderRailProxy(proxy, rx, ry, rz, partialTicks);
            }
            return;
        }

        // キャッシュしたブロック・空の明るさをライトマップへ反映
        int blockLight = proxy.packedLight & 0xFFFF;
        int skyLight = (proxy.packedLight >>> 16) & 0xFFFF;
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, (float) blockLight, (float) skyLight);

        ModelObject modelObj = null;
        if (proxy.modelSetRef instanceof ModelSetMachineClient) {
            modelObj = ((ModelSetMachineClient) proxy.modelSetRef).modelObj;
        } else if (proxy.modelSetRef instanceof ModelSetOrnamentClient) {
            modelObj = ((ModelSetOrnamentClient) proxy.modelSetRef).model;
        } else if (proxy.modelSetRef instanceof ModelSetSignalClient) {
            modelObj = ((ModelSetSignalClient) proxy.modelSetRef).model;
        } else if (proxy.modelSetRef instanceof ModelSetConnectorClient) {
            modelObj = ((ModelSetConnectorClient) proxy.modelSetRef).modelObj;
        }

        World world = Minecraft.getMinecraft().theWorld;
        TileEntity liveTe = (world != null && world.blockExists(proxy.x, proxy.y, proxy.z))
                ? world.getTileEntity(proxy.x, proxy.y, proxy.z)
                : null;
        SharedModelEntry entry = getOrCompileSharedModel(proxy.modelSetRef, modelObj, liveTe);
        if (entry == null) {
            return;
        }

        List<MaterialPart> targetParts = (pass == 0) ? entry.parts : entry.transparentParts;
        if (targetParts == null || targetParts.isEmpty()) {
            return;
        }
        if (pass == 0) {
            frameDrawnModels++;
        }

        GL11.glPushMatrix();
        GL11.glTranslatef((float) rx + 0.5F, (float) ry + 0.5F, (float) rz + 0.5F);

        if (proxy.rotateByMeta) {
            switch (proxy.meta) {
            case 0:
                GL11.glRotatef(180.0F, 0.0F, 0.0F, 1.0F);
                break;
            case 2:
                GL11.glRotatef(-90.0F, 1.0F, 0.0F, 0.0F);
                break;
            case 3:
                GL11.glRotatef(90.0F, 1.0F, 0.0F, 0.0F);
                break;
            case 4:
                GL11.glRotatef(90.0F, 0.0F, 0.0F, 1.0F);
                break;
            case 5:
                GL11.glRotatef(-90.0F, 0.0F, 0.0F, 1.0F);
                break;
            default:
                break;
            }
        }

        GL11.glTranslatef(0.0F, -0.5F, 0.0F);
        GL11.glTranslatef(proxy.offsetX, proxy.offsetY, proxy.offsetZ);

        if (proxy.scale != 1.0F && proxy.scale > 0.0F) {
            GL11.glScalef(proxy.scale, proxy.scale, proxy.scale);
        }
        if (proxy.roll != 0.0F) {
            GL11.glRotatef(proxy.roll, 0.0F, 0.0F, 1.0F);
        }
        if (proxy.pitch != 0.0F) {
            GL11.glRotatef(proxy.pitch, 1.0F, 0.0F, 0.0F);
        }
        float yaw = proxy.yaw;
        if (proxy.rotateByMeta && proxy.meta == 0) {
            yaw = -yaw;
        }
        if (yaw != 0.0F) {
            GL11.glRotatef(yaw, 0.0F, 1.0F, 0.0F);
        }

        if (!proxy.doCulling) {
            GL11.glDisable(GL11.GL_CULL_FACE);
        }

        for (int i = 0; i < targetParts.size(); i++) {
            MaterialPart part = targetParts.get(i);
            if (part.texture != null) {
                NGTUtilClient.bindTexture(part.texture);
            }
            GLHelper.callList(part.glList);
        }

        if (!proxy.doCulling) {
            GL11.glEnable(GL11.GL_CULL_FACE);
        }
        GL11.glPopMatrix();
    }

    private void renderRailProxy(TileProxy proxy, double rx, double ry, double rz, float partialTicks) {
        if (proxy.railFailed || proxy.railRef == null || !(proxy.modelSetRef instanceof ModelSetRailClient)) {
            if (proxy.railFailed) {
                frameRailFailed++;
            }
            return;
        }
        try {
            ModelSetRailClient modelSet = (ModelSetRailClient) proxy.modelSetRef;
            if (modelSet.model == null || !(modelSet.model.renderer instanceof RailPartsRenderer)) {
                frameSkippedNull++;
                return;
            }
            int blockLight = proxy.packedLight & 0xFFFF;
            int skyLight = (proxy.packedLight >>> 16) & 0xFFFF;
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, (float) blockLight, (float) skyLight);
            GL11.glPushMatrix();
            GL11.glEnable(GL11.GL_CULL_FACE);
            RailPartsRenderer renderer = (RailPartsRenderer) modelSet.model.renderer;
            renderer.renderRail(proxy.railRef, 0, rx, ry, rz, partialTicks);
            GL11.glPopMatrix();
            frameDrawnRails++;
        } catch (Throwable ignored) {
            // アンロード済みレールの例外で毎フレーム再試行・負荷増しないよう停止
            proxy.railFailed = true;
            frameRailFailed++;
        }
    }
}
