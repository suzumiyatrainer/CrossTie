package net.suzumiya.crosstie.client.dh;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.block.TileEntityPlaceable;
import jp.ngt.ngtlib.renderer.DisplayList;
import jp.ngt.ngtlib.renderer.GLHelper;
import jp.ngt.ngtlib.renderer.NGTRenderHelper;
import jp.ngt.ngtlib.renderer.NGTRenderer;
import jp.ngt.ngtlib.renderer.model.GroupObject;
import jp.ngt.ngtlib.renderer.model.IModelNGT;
import jp.ngt.rtm.render.ModelObject;
import jp.ngt.ngtlib.renderer.model.TextureSet;
import jp.ngt.ngtlib.util.NGTUtilClient;
import jp.ngt.rtm.RTMBlock;
import jp.ngt.rtm.block.tileentity.TileEntityConverterCore;
import jp.ngt.rtm.block.tileentity.TileEntityCrossingGate;
import jp.ngt.rtm.block.tileentity.TileEntityFlag;
import jp.ngt.rtm.block.tileentity.TileEntityFluorescent;
import jp.ngt.rtm.block.tileentity.TileEntityLight;
import jp.ngt.rtm.block.tileentity.TileEntityMachineBase;
import jp.ngt.rtm.block.tileentity.TileEntityOrnament;
import jp.ngt.rtm.block.tileentity.TileEntityPaint;
import jp.ngt.rtm.block.tileentity.TileEntityPoint;
import jp.ngt.rtm.block.tileentity.TileEntityPole;
import jp.ngt.rtm.block.tileentity.TileEntityRailroadSign;
import jp.ngt.rtm.block.tileentity.TileEntitySignBoard;
import jp.ngt.rtm.block.tileentity.TileEntityTurnstile;
import jp.ngt.rtm.electric.TileEntityConnectorBase;
import jp.ngt.rtm.electric.TileEntityInsulator;
import jp.ngt.rtm.electric.TileEntitySignal;
import jp.ngt.rtm.modelpack.ModelPackManager;
import jp.ngt.rtm.modelpack.cfg.MachineConfig;
import jp.ngt.rtm.modelpack.cfg.ModelConfig;
import jp.ngt.rtm.modelpack.modelset.ModelSetConnectorClient;
import jp.ngt.rtm.modelpack.modelset.ModelSetMachineClient;
import jp.ngt.rtm.modelpack.modelset.ModelSetOrnamentClient;
import jp.ngt.rtm.modelpack.modelset.ModelSetSignalClient;
import jp.ngt.rtm.modelpack.texture.FlagProperty;
import jp.ngt.rtm.modelpack.texture.RRSProperty;
import jp.ngt.rtm.modelpack.texture.SignBoardProperty;
import jp.ngt.rtm.modelpack.texture.TextureManager;
import jp.ngt.rtm.modelpack.texture.TextureManager.TexturePropertyType;
import jp.ngt.rtm.rail.TileEntityLargeRailCore;
import jp.ngt.rtm.render.BasicPartsRenderer;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityCommandBlock;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.suzumiya.crosstie.CrossTie;
import net.suzumiya.crosstie.client.dh.DhWorldReadSetHook.BlockSnapshot;
import net.suzumiya.crosstie.dh.DhPersistentCacheIO;
import net.suzumiya.crosstie.dh.DhPersistentCacheIO.ClientTeSnapshotEntry;
import net.suzumiya.crosstie.network.CrossTiePacketHandler;
import net.suzumiya.crosstie.network.dh.MessageFarTeStateDelta;
import net.suzumiya.crosstie.network.dh.MessageFarTeStateDelta.SignalDelta;
import net.suzumiya.crosstie.network.dh.MessageFarTeStateDelta.SnapshotDelta;
import net.suzumiya.crosstie.network.dh.MessageFarTeSync;
import net.suzumiya.crosstie.network.dh.MessageFarTeSync.FarTeDescriptor;
import net.suzumiya.crosstie.network.dh.MessageRegisterReadSet;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.FloatBuffer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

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

    private static final int MAX_CACHED_CHUNKS = 8192;

    /** 高速移動時に実 TE 準備完了後、Angelica/DH フェード完了までプロキシを重ねて隙間を消すオーバーラップ時間 (1000ms) */
    private static final long HANDOFF_OVERLAP_NANOS = 1_000_000_000L;

    /** 現在の GL_PROJECTION_MATRIX を読み取り遠クリップ面のみ書き換えるための再利用バッファ（Angelica ズーム完全互換） */
    private static final FloatBuffer PROJ_MATRIX_BUF = BufferUtils.createFloatBuffer(16);
    private static final FloatBuffer DH_PROJ_BUF = BufferUtils.createFloatBuffer(16);
    private static final FloatBuffer DH_MV_BUF = BufferUtils.createFloatBuffer(16);
    private static final float[] DH_MAT_TEMP = new float[16];

    /** DH パス（GlDhMetaRenderer.copyToMcTexture HEAD）での最終描画時刻 */
    private volatile long lastDhPassRenderNs = 0L;

    // P1-3/P1-4/P1-5: ホットパス再利用リスト・チャンク走査ダーティ管理・同期確認済み TE キャッシュ
    private final List<TileProxy> reusableDhDrawList = new ArrayList<TileProxy>(256);
    private final List<TileProxy> reusableDhPass1List = new ArrayList<TileProxy>(128);
    private final List<TileProxy> reusableLoadedPassList = new ArrayList<TileProxy>(128);
    private final List<TileProxy> reusableLoadedPass1List = new ArrayList<TileProxy>(128);
    private final List<TileProxy> reusableFarPassList = new ArrayList<TileProxy>(128);
    private final Set<TileEntity> verifiedLiveTiles = java.util.Collections
            .newSetFromMap(new WeakHashMap<TileEntity, Boolean>());
    private int lastScannedPlayerChunkX = Integer.MIN_VALUE;
    private int lastScannedPlayerChunkZ = Integer.MIN_VALUE;
    private int lastScannedClientChunks = -1;
    private boolean chunkScanDirty = true;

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
        boolean ownsGlList = true;
    }

    private static final class SharedModelEntry {
        List<MaterialPart> parts;
        List<MaterialPart> transparentParts;
        List<MaterialPart> lightParts;
        boolean compiled;
        boolean warmedUp;
        boolean scriptFailed;
        boolean scriptFailedWithNull;
    }

    private enum ProxyKind {
        MACHINE, ORNAMENT, SIGNAL, CONNECTOR, RAIL, SIGNBOARD, RAILROAD_SIGN, FLAG, CONVERTER, PAINT
    }

    private static final class TileProxy {
        final ProxyKind kind;
        final int x;
        final int y;
        final int z;
        int meta;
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
        final DhRailProxyRenderer.RailProxyHandle railHandle;
        DhSignalBaseRenderer.SignalBaseHandle signalBase;
        NBTTagCompound ornamentStateNbt;
        byte machineSubKind;
        boolean machinePowered;
        NBTTagCompound machineStateNbt;
        long liveReadySinceNs;
        long lastLiveSyncMs;

        TileProxy(ProxyKind kind, int x, int y, int z, int meta, int packedLight, float offsetX, float offsetY,
                float offsetZ, float yaw, float pitch, float roll, float scale, boolean rotateByMeta, boolean doCulling,
                Object modelSetRef, DhRailProxyRenderer.RailProxyHandle railHandle) {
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
            this.railHandle = railHandle;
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
    private int lastDhDrawnRails = 0;
    @SuppressWarnings("unused")
    private float lastDhProjM10 = 0.0F;
    @SuppressWarnings("unused")
    private float lastDhProjM14 = 0.0F;
    private boolean inDhFboPass = false;
    private int frameWaitingModel = 0;
    private int frameSkippedNull = 0;
    private int frameRailFailed = 0;

    private DhRtmProxyRenderer() {
        // ダミー TE の DataMap から実座標宛ての偽 PacketDataMap がサーバーへ送信され
        // 本物の TE の DataMap を破壊するのを完全防止する
        isolateDummyTeDataMap(dummyMachineTe);
        isolateDummyTeDataMap(dummyLightTe);
        isolateDummyTeDataMap(dummyCrossingGateTe);
        isolateDummyTeDataMap(dummyTurnstileTe);
        isolateDummyTeDataMap(dummyPointTe);
        isolateDummyTeDataMap(dummySignalTe);
        isolateDummyTeDataMap(dummyPoleTe);
    }

    private static void isolateDummyTeDataMap(jp.ngt.rtm.modelpack.IModelSelector te) {
        if (te == null) {
            return;
        }
        try {
            if (te.getResourceState() != null) {
                te.getResourceState().getDataMap().setEntity(null);
            }
        } catch (Throwable ignored) {
        }
    }

    private static long packChunkPos(int cx, int cz) {
        return (((long) cx) << 32) | (cz & 0xFFFFFFFFL);
    }

    @SubscribeEvent
    public void onWorldUnload(WorldEvent.Unload event) {
        if (event.world != null && event.world.isRemote) {
            flushClientCacheIfDirty();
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
            chunkScanDirty = true;
            List<TileProxy> cached = chunkCache.get(Long.valueOf(key));
            if (cached != null && !cached.isEmpty()) {
                for (int i = 0; i < cached.size(); i++) {
                    TileProxy p = cached.get(i);
                    TileEntity te = chunk.func_150806_e(p.x & 15, p.y, p.z & 15);
                    if (te != null && !te.isInvalid()) {
                        prefillLiveTileFromProxy(te, p);
                    }
                }
            }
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
            disposeProxyList(chunkCache.remove(key));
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
            // 再同期時も既存プロキシの liveReadySinceNs を引き継ぎ、近距離での 1 秒間二重描画を防止
            List<TileProxy> existingList = chunkCache.get(key);
            if (existingList != null && !existingList.isEmpty()) {
                for (int i = 0; i < proxies.size(); i++) {
                    TileProxy np = proxies.get(i);
                    for (int j = 0; j < existingList.size(); j++) {
                        TileProxy op = existingList.get(j);
                        if (op.x == np.x && op.y == np.y && op.z == np.z) {
                            np.liveReadySinceNs = op.liveReadySinceNs;
                            break;
                        }
                    }
                }
            }
            if (chunkCache.size() >= MAX_CACHED_CHUNKS && !chunkCache.containsKey(key)) {
                evictFarthestChunk();
            }
            disposeProxyList(chunkCache.put(key, proxies));
            scannedEmptyLoadedChunks.remove(key);
        } else {
            disposeProxyList(chunkCache.remove(key));
        }
        return !hasUnreadyModel;
    }

    private static boolean isModelNotReadyYet(FarTeDescriptor d) {
        if (d == null) {
            return false;
        }
        if (d.kind == MessageFarTeSync.KIND_RAIL) {
            return DhRailProxyRenderer.isRailModelNotReady(d.railNbt);
        }
        if (d.modelName == null || d.modelName.isEmpty()) {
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
                DhRailProxyRenderer.RailProxyHandle handle = DhRailProxyRenderer.createFromNbt(world, d.railNbt);
                if (handle == null) {
                    return null;
                }
                return new TileProxy(ProxyKind.RAIL, d.x, d.y, d.z, d.meta, defaultLight, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F,
                        0.0F, 1.0F, false, true, handle.mainModelSet, handle);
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
                int blockMeta = d.meta & 0xF;
                TileProxy p = new TileProxy(ProxyKind.MACHINE, d.x, d.y, d.z, blockMeta, defaultLight, d.offsetX,
                        d.offsetY, d.offsetZ, d.yaw, d.pitch, d.roll, d.scale, cfg != null && cfg.rotateByMetadata,
                        cfg == null || cfg.doCulling, set, null);
                p.machinePowered = ((d.meta & 0x10) != 0);
                p.machineSubKind = (byte) ((d.meta >>> 5) & 0x7);
                if (d.railNbt != null && !d.railNbt.hasNoTags()) {
                    p.machineStateNbt = (NBTTagCompound) d.railNbt.copy();
                }
                return p;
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
                TileProxy sigProxy = new TileProxy(ProxyKind.SIGNAL, d.x, d.y, d.z, d.meta, defaultLight, d.offsetX,
                        d.offsetY, d.offsetZ, d.yaw, d.pitch, d.roll, d.scale, false, true, set, null);
                sigProxy.signalBase = DhSignalBaseRenderer.createFromNbt(world, d.railNbt, d.x, d.y, d.z);
                return sigProxy;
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

            if (d.kind == MessageFarTeSync.KIND_SIGNBOARD) {
                SignBoardProperty prop = TextureManager.INSTANCE.getProperty(TexturePropertyType.SignBoard,
                        d.modelName);
                if (prop == null) {
                    return null;
                }
                return new TileProxy(ProxyKind.SIGNBOARD, d.x, d.y, d.z, d.meta, defaultLight, d.offsetX, d.offsetY,
                        d.offsetZ, d.yaw, d.pitch, d.roll, d.scale, false, true, prop, null);
            }

            if (d.kind == MessageFarTeSync.KIND_RAILROAD_SIGN) {
                RRSProperty prop = TextureManager.INSTANCE.getProperty(TexturePropertyType.RRS, d.modelName);
                if (prop == null) {
                    return null;
                }
                return new TileProxy(ProxyKind.RAILROAD_SIGN, d.x, d.y, d.z, d.meta, defaultLight, d.offsetX, d.offsetY,
                        d.offsetZ, d.yaw, d.pitch, d.roll, d.scale, false, true, prop, null);
            }

            if (d.kind == MessageFarTeSync.KIND_FLAG) {
                FlagProperty prop = TextureManager.INSTANCE.getProperty(TexturePropertyType.Flag, d.modelName);
                if (prop == null) {
                    return null;
                }
                return new TileProxy(ProxyKind.FLAG, d.x, d.y, d.z, d.meta, defaultLight, 0.0F, 0.0F, 0.0F, d.yaw,
                        d.pitch, d.roll, 1.0F, false, false, prop, null);
            }

            if (d.kind == MessageFarTeSync.KIND_CONVERTER) {
                return new TileProxy(ProxyKind.CONVERTER, d.x, d.y, d.z, d.meta, defaultLight, 0.0F, 0.0F, 0.0F, 0.0F,
                        d.pitch, 0.0F, 1.0F, false, true, null, null);
            }

            if (d.kind == MessageFarTeSync.KIND_PAINT) {
                if (d.railNbt == null) {
                    return null;
                }
                TileEntity te = TileEntity.createAndLoadEntity(d.railNbt);
                if (!(te instanceof TileEntityPaint)) {
                    return null;
                }
                te.setWorldObj(world);
                return new TileProxy(ProxyKind.PAINT, d.x, d.y, d.z, d.meta, defaultLight, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F,
                        0.0F, 1.0F, false, true, te, null);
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
            // チャンクアンロード直前にクライアント側 TE の signalLevel が 0 になっていても、
            // 直前までキャッシュしていた最新現示レベルを保持する
            List<TileProxy> prevList = chunkCache.get(key);
            if (prevList != null && !prevList.isEmpty()) {
                for (int i = 0; i < proxies.size(); i++) {
                    TileProxy np = proxies.get(i);
                    if (np.kind == ProxyKind.SIGNAL) {
                        for (int j = 0; j < prevList.size(); j++) {
                            TileProxy op = prevList.get(j);
                            if (op.kind == ProxyKind.SIGNAL && op.x == np.x && op.y == np.y && op.z == np.z) {
                                if (((np.meta >>> 4) & 0xF) == 0) {
                                    int oldSig = (op.meta >>> 4) & 0xF;
                                    if (oldSig > 0) {
                                        np.meta = (np.meta & 0xF) | (oldSig << 4);
                                    }
                                }
                                if (np.signalBase == null && op.signalBase != null) {
                                    np.signalBase = op.signalBase;
                                }
                                break;
                            }
                        }
                    }
                }
            }
            if (chunkCache.size() >= MAX_CACHED_CHUNKS) {
                evictFarthestChunk();
            }
            disposeProxyList(chunkCache.put(key, proxies));
        } else {
            disposeProxyList(chunkCache.remove(key));
        }
    }

    private static void disposeProxyList(List<TileProxy> list) {
        if (list == null) {
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            TileProxy p = list.get(i);
            if (p != null && p.railHandle != null) {
                DhRailProxyRenderer.disposeHandle(p.railHandle);
            }
        }
    }

    private void checkDimension(World world) {
        int dimId = world.provider != null ? world.provider.dimensionId : 0;
        if (dimId != currentDimId) {
            flushClientCacheIfDirty();
            clearAll();
            currentDimId = dimId;
            ensureClientCacheLoaded(world, dimId);
        }
    }

    private void clearAll() {
        for (List<TileProxy> list : chunkCache.values()) {
            disposeProxyList(list);
        }
        chunkCache.clear();
        scannedEmptyLoadedChunks.clear();
        incompleteLoadedChunks.clear();
        sharedModelCache.clear();
        signalSharedCache.clear();
        DhSignalBaseRenderer.clearCache();
        for (IndividualDlEntry ie : individualDisplayLists.values()) {
            ie.dispose();
        }
        individualDisplayLists.clear();
        clientSnapshotCache.clear();
        dynamicModelSets.clear();
        readSetRecordStage.clear();
        loggedDummySignals.clear();
        prefilledLiveTiles.clear();
        verifiedLiveTiles.clear();
        lastScannedPlayerChunkX = Integer.MIN_VALUE;
        lastScannedPlayerChunkZ = Integer.MIN_VALUE;
        lastScannedClientChunks = -1;
        chunkScanDirty = true;
        pendingStateDeltas.clear();
        clientCacheLoaded = false;
        clientCacheDirty = false;
        currentClientCacheFile = null;
    }

    // ---- 鉄道信号機 共有プール & 動的JS個体 DisplayList LRU & 永続キャッシュ ----

    private static final int MAX_INDIVIDUAL_DISPLAY_LISTS = 384;
    /** 0.2秒 (200ms = 4 tick) 絶対時刻スロット: 外部JSモデルを間引きなしでその時点の状態へ定期照合 */
    private static final class SignalCacheKey {
        final Object modelSetRef;
        final int signalLevel;
        final int quantizedDeltaYaw;

        @SuppressWarnings("unused")
        SignalCacheKey(Object modelSetRef, int signalLevel, int quantizedDeltaYaw) {
            this.modelSetRef = modelSetRef;
            this.signalLevel = signalLevel;
            this.quantizedDeltaYaw = quantizedDeltaYaw;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o)
                return true;
            if (!(o instanceof SignalCacheKey))
                return false;
            SignalCacheKey k = (SignalCacheKey) o;
            return this.modelSetRef == k.modelSetRef && this.signalLevel == k.signalLevel
                    && this.quantizedDeltaYaw == k.quantizedDeltaYaw;
        }

        @Override
        public int hashCode() {
            int h = System.identityHashCode(modelSetRef);
            h = 31 * h + signalLevel;
            h = 31 * h + quantizedDeltaYaw;
            return h;
        }
    }

    private static final class IndividualDlEntry {
        DisplayList dlPass0;
        DisplayList dlPass1;
        @SuppressWarnings("unused")
        boolean warmedUp;
        @SuppressWarnings("unused")
        boolean dirty = true;
        @SuppressWarnings("unused")
        boolean failed;
        @SuppressWarnings("unused")
        long lastBakeSlot = Long.MIN_VALUE;

        void dispose() {
            if (dlPass0 != null) {
                GLHelper.deleteGLList(dlPass0);
                dlPass0 = null;
            }
            if (dlPass1 != null) {
                GLHelper.deleteGLList(dlPass1);
                dlPass1 = null;
            }
        }
    }

    private final Map<SignalCacheKey, SharedModelEntry> signalSharedCache = new HashMap<SignalCacheKey, SharedModelEntry>();
    private final LinkedHashMap<Long, IndividualDlEntry> individualDisplayLists = new LinkedHashMap<Long, IndividualDlEntry>(
            64, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, IndividualDlEntry> eldest) {
            if (size() > MAX_INDIVIDUAL_DISPLAY_LISTS) {
                if (eldest.getValue() != null) {
                    eldest.getValue().dispose();
                }
                return true;
            }
            return false;
        }
    };
    private final Map<Long, ClientTeSnapshotEntry> clientSnapshotCache = new LinkedHashMap<Long, ClientTeSnapshotEntry>();
    /** Read-Set が 1 回以上記録された動的 ModelSetMachineClient の集合 */
    private final Set<Object> dynamicModelSets = java.util.Collections
            .newSetFromMap(new java.util.IdentityHashMap<Object, Boolean>());
    /** packedPos -> 初回録画時刻 (0L=2回目マージ録画も完了済み、>0L=1.5秒後に2回目マージ録画予定) */
    private final Map<Long, Long> readSetRecordStage = new HashMap<Long, Long>();
    /** Netty IO スレッドから受け取った差分を Client メインスレッドへ安全に受け渡すキュー */
    private final ConcurrentLinkedQueue<MessageFarTeStateDelta> pendingStateDeltas = new ConcurrentLinkedQueue<MessageFarTeStateDelta>();
    private static final byte MACHINE_SUB_GENERIC = 0;
    private static final byte MACHINE_SUB_LIGHT = 1;
    private static final byte MACHINE_SUB_CROSSING_GATE = 2;
    private static final byte MACHINE_SUB_TURNSTILE = 3;
    private static final byte MACHINE_SUB_POINT = 4;

    // Nashorn / Dynalink は実行時クラスが non-public (private) だと継承した public フィールド
    // (xCoord/yCoord/zCoord = field_145851_c/d/e 等) へのアクセスが undefined/null を返し、
    // JS スクリプト側で Math.floor(undefined) -> NaN -> 座標 (0, 0, 0) 誤参照を起こすため必ず public
    // にする。
    public static final class DummyLightTe extends TileEntityLight {
        @Override
        public Block getBlockType() {
            return RTMBlock.light;
        }

        void resetNormal() {
            this.normal = null;
        }
    }

    public static final class DummyCrossingGateTe extends TileEntityCrossingGate {
        @Override
        public Block getBlockType() {
            return RTMBlock.crossingGate;
        }
    }

    public static final class DummyTurnstileTe extends TileEntityTurnstile {
        @Override
        public Block getBlockType() {
            return RTMBlock.turnstile;
        }
    }

    public static final class DummyPointTe extends TileEntityPoint {
        @Override
        public Block getBlockType() {
            return RTMBlock.point;
        }
    }

    private final TileEntityLight dummyMachineTe = new TileEntityLight();
    private final DummyLightTe dummyLightTe = new DummyLightTe();
    private final DummyCrossingGateTe dummyCrossingGateTe = new DummyCrossingGateTe();
    private final DummyTurnstileTe dummyTurnstileTe = new DummyTurnstileTe();
    private final DummyPointTe dummyPointTe = new DummyPointTe();
    private final TileEntitySignal dummySignalTe = new TileEntitySignal();
    private final TileEntityPole dummyPoleTe = new TileEntityPole();
    private static final NBTTagCompound EMPTY_ORNAMENT_STATE = new NBTTagCompound();
    private final Set<Long> loggedDummySignals = new HashSet<Long>();
    private final Map<Long, String> lastDynDiagState = new HashMap<Long, String>();
    /**
     * チャンクロード直後にプリフィル済みのクライアント側 TileEntity（1回のみ先行反映し、後続の正規 NBT 同期や GUI 編集を上書きしない）
     */
    private final Set<TileEntity> prefilledLiveTiles = java.util.Collections
            .newSetFromMap(new WeakHashMap<TileEntity, Boolean>());

    private File currentClientCacheFile = null;
    private boolean clientCacheLoaded = false;
    private boolean clientCacheDirty = false;
    @SuppressWarnings("unused")
    private int frameRebakes = 0;

    private static File resolveClientCacheFile(World world, int dimId) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.mcDataDir == null) {
            return null;
        }
        String worldKey = "local";
        try {
            if (mc.isSingleplayer() && mc.getIntegratedServer() != null) {
                String folder = mc.getIntegratedServer().getFolderName();
                worldKey = "sp_" + Integer.toHexString((folder != null ? folder : "world").hashCode());
            } else {
                ServerData sd = mc.func_147104_D();
                if (sd != null && sd.serverIP != null) {
                    worldKey = "mp_" + Integer.toHexString(sd.serverIP.hashCode());
                }
            }
        } catch (Throwable ignored) {
        }
        File cacheDir = new File(new File(new File(mc.mcDataDir, "config"), "CrossTie"), "cache");
        return new File(cacheDir, worldKey + "_dim" + dimId + ".gz");
    }

    private void ensureClientCacheLoaded(World world, int dimId) {
        if (clientCacheLoaded) {
            return;
        }
        clientCacheLoaded = true;
        currentClientCacheFile = resolveClientCacheFile(world, dimId);
        if (currentClientCacheFile == null || !currentClientCacheFile.isFile()) {
            return;
        }
        Map<Long, ClientTeSnapshotEntry> loaded = DhPersistentCacheIO.loadClient(currentClientCacheFile);
        if (!loaded.isEmpty()) {
            clientSnapshotCache.putAll(loaded);
            // サーバーへ永続 Read-Set を登録してログイン直後から 1 秒差分監視を有効化
            for (Map.Entry<Long, ClientTeSnapshotEntry> e : loaded.entrySet()) {
                ClientTeSnapshotEntry val = e.getValue();
                if (val != null && val.readSet != null && val.readSet.length > 0) {
                    long pos = e.getKey().longValue();
                    int tx = DhWorldReadSetHook.unpackX(pos);
                    int ty = DhWorldReadSetHook.unpackY(pos);
                    int tz = DhWorldReadSetHook.unpackZ(pos);
                    CrossTiePacketHandler.INSTANCE
                            .sendToServer(new MessageRegisterReadSet(dimId, tx, ty, tz, val.readSet));
                }
            }
        }
    }

    public void flushClientCacheIfDirty() {
        if (!clientCacheDirty || currentClientCacheFile == null) {
            return;
        }
        clientCacheDirty = false;
        Map<Long, ClientTeSnapshotEntry> copy = new LinkedHashMap<Long, ClientTeSnapshotEntry>(clientSnapshotCache);
        DhPersistentCacheIO.saveClientAsync(currentClientCacheFile, copy);
    }

    /**
     * Netty IO スレッドから呼ばれる受信エントリ。 Map 競合および非 GL スレッドからの
     * {@code GLHelper.deleteGLList} クラッシュを防ぐため ロックフリーキューへ積み、Client
     * メインスレッドの描画開始時にドレイン適用する。
     */
    public void applyStateDelta(MessageFarTeStateDelta delta) {
        if (delta != null) {
            pendingStateDeltas.offer(delta);
        }
    }

    private void drainPendingStateDeltas() {
        MessageFarTeStateDelta delta;
        while ((delta = pendingStateDeltas.poll()) != null) {
            applyStateDeltaOnClientThread(delta);
        }
    }

    private void applyStateDeltaOnClientThread(MessageFarTeStateDelta delta) {
        if (delta == null || delta.dimId != currentDimId) {
            return;
        }
        int today = DhPersistentCacheIO.currentEpochDay();

        // 1. 鉄道信号機の現示レベル更新（共有プール参照が即座に切り替わる）
        for (int i = 0; i < delta.signalDeltas.size(); i++) {
            SignalDelta sd = delta.signalDeltas.get(i);
            long chunkKey = packChunkPos(sd.x >> 4, sd.z >> 4);
            List<TileProxy> list = chunkCache.get(Long.valueOf(chunkKey));
            if (list != null) {
                for (int j = 0; j < list.size(); j++) {
                    TileProxy p = list.get(j);
                    if (p.kind == ProxyKind.SIGNAL && p.x == sd.x && p.y == sd.y && p.z == sd.z) {
                        p.meta = (p.meta & 0xF) | ((sd.signalLevel & 0xF) << 4);
                        break;
                    }
                }
            }
        }

        // 2. 動的 JS TE の Read-Set スナップショット更新（次フレーム以降バジェット制で再焼き込み）
        for (int i = 0; i < delta.snapshotDeltas.size(); i++) {
            SnapshotDelta sn = delta.snapshotDeltas.get(i);
            if (sn.snapshots == null || sn.snapshots.isEmpty()) {
                // サーバー側アンロード等で空スナップショットが来た場合は既存キャッシュを破壊しない
                continue;
            }
            long tePos = DhWorldReadSetHook.packBlockPos(sn.teX, sn.teY, sn.teZ);
            Long boxed = Long.valueOf(tePos);
            ClientTeSnapshotEntry existing = clientSnapshotCache.get(boxed);
            long[] rs = (existing != null) ? existing.readSet : null;
            List<BlockSnapshot> mergedSnaps = sn.snapshots;
            if (existing != null && existing.snapshots != null && !existing.snapshots.isEmpty()) {
                // 既存スナップショットをベースに受信分を上書きマージし、部分欠落による空気誤判定を防ぐ
                Map<Long, BlockSnapshot> byPos = new LinkedHashMap<Long, BlockSnapshot>();
                for (int k = 0; k < existing.snapshots.size(); k++) {
                    BlockSnapshot bs = existing.snapshots.get(k);
                    byPos.put(Long.valueOf(DhWorldReadSetHook.packBlockPos(bs.x, bs.y, bs.z)), bs);
                }
                for (int k = 0; k < sn.snapshots.size(); k++) {
                    BlockSnapshot bs = sn.snapshots.get(k);
                    byPos.put(Long.valueOf(DhWorldReadSetHook.packBlockPos(bs.x, bs.y, bs.z)), bs);
                }
                mergedSnaps = new ArrayList<BlockSnapshot>(byPos.values());
            }
            if (rs == null) {
                rs = new long[mergedSnaps.size()];
                for (int k = 0; k < mergedSnaps.size(); k++) {
                    BlockSnapshot bs = mergedSnaps.get(k);
                    rs[k] = DhWorldReadSetHook.packBlockPos(bs.x, bs.y, bs.z);
                }
            }
            clientSnapshotCache.put(boxed, new ClientTeSnapshotEntry(today, rs, mergedSnaps));
            clientCacheDirty = true;
            IndividualDlEntry ind = individualDisplayLists.get(boxed);
            if (ind != null) {
                ind.dirty = true;
                ind.failed = false;
            }
        }

        // 3. 破壊・撤去された TE の即時 GC 削除（Client メインスレッドなので GLHelper.deleteGLList 安全）
        for (int i = 0; i < delta.removedPositions.size(); i++) {
            long pos = delta.removedPositions.get(i).longValue();
            Long boxed = Long.valueOf(pos);
            int rx = DhWorldReadSetHook.unpackX(pos);
            int ry = DhWorldReadSetHook.unpackY(pos);
            int rz = DhWorldReadSetHook.unpackZ(pos);
            long chunkKey = packChunkPos(rx >> 4, rz >> 4);
            List<TileProxy> list = chunkCache.get(Long.valueOf(chunkKey));
            if (list != null) {
                for (int j = list.size() - 1; j >= 0; j--) {
                    TileProxy p = list.get(j);
                    if (p.x == rx && p.y == ry && p.z == rz) {
                        list.remove(j);
                    }
                }
            }
            if (clientSnapshotCache.remove(boxed) != null) {
                clientCacheDirty = true;
            }
            IndividualDlEntry ind = individualDisplayLists.remove(boxed);
            if (ind != null) {
                ind.dispose();
            }
            readSetRecordStage.remove(boxed);
        }
    }

    private void evictFarthestChunk() {
        Minecraft mc = Minecraft.getMinecraft();
        EntityLivingBase view = (mc != null) ? mc.renderViewEntity : null;
        if (view == null) {
            for (List<TileProxy> list : chunkCache.values()) {
                disposeProxyList(list);
            }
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
            disposeProxyList(chunkCache.remove(farthestKey));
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
                DhRailProxyRenderer.RailProxyHandle handle = DhRailProxyRenderer.cloneFromLive(world,
                        (TileEntityLargeRailCore) te);
                if (handle == null) {
                    return null;
                }
                return new TileProxy(ProxyKind.RAIL, te.xCoord, te.yCoord, te.zCoord, 0, packedLight, 0.0F, 0.0F, 0.0F,
                        0.0F, 0.0F, 0.0F, 1.0F, false, true, handle.mainModelSet, handle);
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
                int meta = (world != null) ? (te.getBlockMetadata() & 0xF) : 1;
                TileProxy p = new TileProxy(ProxyKind.MACHINE, te.xCoord, te.yCoord, te.zCoord, meta, packedLight,
                        machine.getOffsetX(), machine.getOffsetY(), machine.getOffsetZ(), machine.getRotationYaw(),
                        machine.getRotationPitch(), machine.getRotationRoll(), machine.getScale(),
                        cfg != null && cfg.rotateByMetadata, cfg == null || cfg.doCulling, set, null);
                p.machinePowered = machine.isGettingPower;
                if (machine instanceof TileEntityLight) {
                    p.machineSubKind = MACHINE_SUB_LIGHT;
                } else if (machine instanceof TileEntityCrossingGate) {
                    p.machineSubKind = MACHINE_SUB_CROSSING_GATE;
                } else if (machine instanceof TileEntityTurnstile) {
                    p.machineSubKind = MACHINE_SUB_TURNSTILE;
                } else if (machine instanceof TileEntityPoint) {
                    p.machineSubKind = MACHINE_SUB_POINT;
                } else {
                    p.machineSubKind = MACHINE_SUB_GENERIC;
                }
                try {
                    NBTTagCompound st = machine.getResourceState().writeToNBT();
                    if (st != null && !st.hasNoTags()) {
                        p.machineStateNbt = st;
                    }
                } catch (Throwable ignored) {
                }
                return p;
            }

            if (te instanceof TileEntityFluorescent) {
                return null; // DH 対象外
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
                TileProxy ornProxy = new TileProxy(ProxyKind.ORNAMENT, te.xCoord, te.yCoord, te.zCoord, meta,
                        packedLight, orn.getOffsetX(), orn.getOffsetY(), orn.getOffsetZ(), orn.getRotationYaw(),
                        orn.getRotationPitch(), orn.getRotationRoll(), scale, false, true, set, null);
                try {
                    ornProxy.ornamentStateNbt = orn.getResourceState().writeToNBT();
                } catch (Throwable ignored) {
                }
                return ornProxy;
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
                int packedSigMeta = (sig.blockDirection & 0xF) | ((sig.getSignal() & 0xF) << 4);
                TileProxy sigProxy = new TileProxy(ProxyKind.SIGNAL, te.xCoord, te.yCoord, te.zCoord, packedSigMeta,
                        packedLight, sig.getOffsetX(), sig.getOffsetY(), sig.getOffsetZ(), sig.getRotation(),
                        sig.getRotationPitch(), sig.getRotationRoll(), sig.getScale(), false, true, set, null);
                sigProxy.signalBase = DhSignalBaseRenderer.createFromLive(world, sig);
                return sigProxy;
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

            if (te instanceof TileEntitySignBoard) {
                TileEntitySignBoard sb = (TileEntitySignBoard) te;
                SignBoardProperty prop = sb.getProperty();
                if (prop == null) {
                    return null;
                }
                int blockMeta = (world != null) ? te.getBlockMetadata() : 1;
                int packedMeta = (blockMeta & 0xF) | ((sb.getDirection() & 0xF) << 4);
                return new TileProxy(ProxyKind.SIGNBOARD, te.xCoord, te.yCoord, te.zCoord, packedMeta, packedLight,
                        sb.getOffsetX(), sb.getOffsetY(), sb.getOffsetZ(), sb.getRotationYaw(), sb.getRotationPitch(),
                        sb.getRotationRoll(), sb.getScale(), false, true, prop, null);
            }

            if (te instanceof TileEntityRailroadSign) {
                TileEntityRailroadSign rrs = (TileEntityRailroadSign) te;
                RRSProperty prop = rrs.getProperty();
                if (prop == null) {
                    return null;
                }
                int flip = (world != null && world.getBlock(te.xCoord, te.yCoord + 1, te.zCoord) != Blocks.air) ? 1 : 0;
                return new TileProxy(ProxyKind.RAILROAD_SIGN, te.xCoord, te.yCoord, te.zCoord, flip, packedLight,
                        rrs.getOffsetX(), rrs.getOffsetY(), rrs.getOffsetZ(), rrs.getRotationYaw(),
                        rrs.getRotationPitch(), rrs.getRotationRoll(), rrs.getScale(), false, true, prop, null);
            }

            if (te instanceof TileEntityFlag) {
                TileEntityFlag flag = (TileEntityFlag) te;
                FlagProperty prop = flag.getProperty();
                if (prop == null) {
                    return null;
                }
                return new TileProxy(ProxyKind.FLAG, te.xCoord, te.yCoord, te.zCoord, 0, packedLight, 0.0F, 0.0F, 0.0F,
                        flag.getRotationYaw(), flag.getRotationPitch(), flag.getRotationRoll(), 1.0F, false, false,
                        prop, null);
            }

            if (te instanceof TileEntityConverterCore) {
                TileEntityConverterCore conv = (TileEntityConverterCore) te;
                int packedMeta = (conv.getDirection() & 0xF) | ((conv.getMode() & 0xF) << 4);
                return new TileProxy(ProxyKind.CONVERTER, te.xCoord, te.yCoord, te.zCoord, packedMeta, packedLight,
                        0.0F, 0.0F, 0.0F, 0.0F, conv.getPitch(), 0.0F, 1.0F, false, true, null, null);
            }

            if (te instanceof TileEntityPaint) {
                return new TileProxy(ProxyKind.PAINT, te.xCoord, te.yCoord, te.zCoord, 0, packedLight, 0.0F, 0.0F, 0.0F,
                        0.0F, 0.0F, 0.0F, 1.0F, false, true, te, null);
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

    private static void deleteMaterialParts(List<MaterialPart> parts) {
        if (parts == null) {
            return;
        }
        for (int i = 0; i < parts.size(); i++) {
            MaterialPart p = parts.get(i);
            if (p != null && p.ownsGlList && p.glList != null) {
                GLHelper.deleteGLList(p.glList);
            }
        }
    }

    private static void restorePassBlendState(int pass, boolean inDhFbo, boolean reverseZ) {
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        GL11.glDepthFunc((inDhFbo && reverseZ) ? GL11.GL_GEQUAL : GL11.GL_LEQUAL);
        if (pass == 0) {
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDepthMask(true);
        } else if (pass >= 2) {
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDepthMask(true);
            GL11.glEnable(GL11.GL_ALPHA_TEST);
            GL11.glAlphaFunc(GL11.GL_GREATER, 0.05F);
            GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);
            float restoreUnits = inDhFbo ? (reverseZ ? 4.0F : -4.0F) : -2.0F;
            GL11.glPolygonOffset(0.0F, restoreUnits);
        } else {
            GL11.glDepthMask(false);
            GL11.glEnable(GL11.GL_BLEND);
            if (inDhFbo) {
                GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE,
                        GL11.GL_ONE_MINUS_SRC_ALPHA);
            } else {
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            }
            // pass == 1 へポリゴンオフセットを掛けるとホームドア戸袋内部の半透明ガラスが外板を突き抜けるため無効化
            GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
            GL11.glPolygonOffset(0.0F, 0.0F);
        }
    }

    /**
     * {@link ModelObject#render} と同等の前処理・後処理を行いつつ、{@code pass == 0} (通常)、
     * {@code pass == 1} (半透明)、{@code pass >= 2} (発光) を分離して安全に描画する。
     * <p>
     * DH FBO パス内では {@code glBlendFuncSeparate} を維持し、{@code ModelObject#render} による
     * {@code glBlendFunc} 上書き・{@code GL_BLEND} 無効化リークを防ぐ。
     * </p>
     */
    @SuppressWarnings("unchecked")
    private static void renderModelObjectSubPass(ModelObject modelObj, Object entity, ModelConfig cfg, int subPass,
            boolean inDhFbo) {
        if (subPass == 1 && !modelObj.alphaBlend) {
            return;
        }
        if (subPass >= 2 && !modelObj.light) {
            return;
        }
        GL11.glPushMatrix();
        try {
            modelObj.renderer.preRender(entity, cfg.smoothing, cfg.doCulling, 0.0F);
            if (!cfg.doCulling) {
                GL11.glDisable(GL11.GL_CULL_FACE);
            }
            if (cfg.smoothing) {
                GL11.glShadeModel(GL11.GL_SMOOTH);
            }

            if (subPass == 0) {
                modelObj.renderWithTexture(entity, 0, 0.0F);
            } else if (subPass == 1) {
                GL11.glEnable(GL11.GL_BLEND);
                if (inDhFbo) {
                    GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE,
                            GL11.GL_ONE_MINUS_SRC_ALPHA);
                } else {
                    GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                }
                modelObj.renderWithTexture(entity, 1, 0.0F);
            } else {
                GLHelper.disableLighting();
                GLHelper.setLightmapMaxBrightness();
                GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
                modelObj.renderWithTexture(entity, subPass, 0.0F);
                GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
                GLHelper.enableLighting();
            }

            if (cfg.smoothing) {
                GL11.glShadeModel(GL11.GL_FLAT);
            }
            GL11.glEnable(GL11.GL_CULL_FACE);
            modelObj.renderer.postRender(entity, cfg.smoothing, cfg.doCulling, 0.0F);
        } finally {
            if (cfg.smoothing) {
                GL11.glShadeModel(GL11.GL_FLAT);
            }
            GL11.glEnable(GL11.GL_CULL_FACE);
            if (subPass >= 2) {
                GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
                GLHelper.enableLighting();
            }
            GL11.glPopMatrix();
        }
    }

    /**
     * DisplayList 焼き込み専用: BLEND 関数やライティング切替を DisplayList 内に固定せず、 外側パス制御と両立する形で
     * {@code renderWithTexture} を記録する。
     */
    @SuppressWarnings("unchecked")
    private static void renderModelObjectForCompile(ModelObject modelObj, Object entity, ModelConfig cfg, int subPass) {
        GL11.glPushMatrix();
        try {
            modelObj.renderer.preRender(entity, cfg.smoothing, cfg.doCulling, 0.0F);
            if (!cfg.doCulling) {
                GL11.glDisable(GL11.GL_CULL_FACE);
            }
            if (cfg.smoothing) {
                GL11.glShadeModel(GL11.GL_SMOOTH);
            }
            modelObj.renderWithTexture(entity, subPass, 0.0F);
            if (cfg.smoothing) {
                GL11.glShadeModel(GL11.GL_FLAT);
            }
            GL11.glEnable(GL11.GL_CULL_FACE);
            modelObj.renderer.postRender(entity, cfg.smoothing, cfg.doCulling, 0.0F);
        } finally {
            if (cfg.smoothing) {
                GL11.glShadeModel(GL11.GL_FLAT);
            }
            GL11.glEnable(GL11.GL_CULL_FACE);
            GL11.glPopMatrix();
        }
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
            deleteMaterialParts(entry.parts);
            deleteMaterialParts(entry.transparentParts);
            deleteMaterialParts(entry.lightParts);
            entry.parts = null;
            entry.transparentParts = null;
            entry.lightParts = null;
            entry.compiled = false;
            entry.scriptFailed = false;
            entry.scriptFailedWithNull = false;
            entry.warmedUp = false;
        }

        // 既存 DisplayList がすべて有効ならそのまま返す
        if (entry.compiled && ((entry.parts != null && !entry.parts.isEmpty())
                || (entry.transparentParts != null && !entry.transparentParts.isEmpty())
                || (entry.lightParts != null && !entry.lightParts.isEmpty()))) {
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
            if (allValid && entry.lightParts != null) {
                for (int i = 0; i < entry.lightParts.size(); i++) {
                    if (!GLHelper.isValid(entry.lightParts.get(i).glList)) {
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
        // KaizPatchX 1.10.4 の AsyncCachedModel は ModelObject 初期化直後に compact() で
        // UNLOADED 状態になり、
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
                    renderModelObjectSubPass(modelObj, sampleEntity, cfg, 0, inDhFboPass);
                    if (modelObj.alphaBlend) {
                        renderModelObjectSubPass(modelObj, sampleEntity, cfg, 1, inDhFboPass);
                    }
                    if (modelObj.light) {
                        renderModelObjectSubPass(modelObj, sampleEntity, cfg, 2, inDhFboPass);
                    }
                    entry.warmedUp = true;
                    frameWaitingModel++;
                    return null;
                } catch (Throwable t) {
                    entry.scriptFailed = true;
                    entry.scriptFailedWithNull = (sampleEntity == null);
                }
            } else {
                // 2フレーム目: JS スクリプト (PartsRenderer) の pass 0 / pass 1 / pass 2 出力を分離して
                // DisplayList へ焼き込む
                DisplayList dl0 = GLHelper.generateGLList();
                boolean compiledOk = false;
                GLHelper.startCompile(dl0);
                try {
                    renderModelObjectForCompile(modelObj, sampleEntity, cfg, 0);
                    compiledOk = true;
                } catch (Throwable t) {
                    entry.scriptFailed = true;
                    entry.scriptFailedWithNull = (sampleEntity == null);
                } finally {
                    GLHelper.endCompile();
                }
                if (compiledOk) {
                    MaterialPart part0 = new MaterialPart();
                    part0.texture = null; // renderWithTexture 内でバインド済み
                    part0.glList = dl0;
                    List<MaterialPart> newParts = new ArrayList<MaterialPart>(1);
                    newParts.add(part0);

                    List<MaterialPart> newTransParts = null;
                    if (modelObj.alphaBlend) {
                        DisplayList dl1 = GLHelper.generateGLList();
                        boolean transOk = false;
                        GLHelper.startCompile(dl1);
                        try {
                            renderModelObjectForCompile(modelObj, sampleEntity, cfg, 1);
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

                    List<MaterialPart> newLightParts = null;
                    if (modelObj.light) {
                        DisplayList dl2 = GLHelper.generateGLList();
                        boolean lightOk = false;
                        GLHelper.startCompile(dl2);
                        try {
                            renderModelObjectForCompile(modelObj, sampleEntity, cfg, 2);
                            lightOk = true;
                        } catch (Throwable ignored) {
                        } finally {
                            GLHelper.endCompile();
                        }
                        if (lightOk) {
                            MaterialPart part2 = new MaterialPart();
                            part2.texture = null;
                            part2.glList = dl2;
                            newLightParts = new ArrayList<MaterialPart>(1);
                            newLightParts.add(part2);
                        } else {
                            GLHelper.deleteGLList(dl2);
                        }
                    }

                    entry.parts = newParts;
                    entry.transparentParts = newTransParts;
                    entry.lightParts = newLightParts;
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
        List<MaterialPart> newLightParts = null;
        if (validTextures.size() <= 1) {
            TextureSet ts = (validTextures.size() == 1) ? validTextures.get(0) : null;
            MaterialPart part = new MaterialPart();
            boolean isTrans = (ts != null && ts.doAlphaBlend);
            part.texture = (ts != null) ? ts.material.texture : null;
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
            if (ts != null && ts.subTextures != null && ts.subTextures.length > 0 && ts.subTextures[0] != null) {
                MaterialPart lightPart = new MaterialPart();
                lightPart.texture = ts.subTextures[0];
                lightPart.glList = dl;
                lightPart.ownsGlList = false;
                newLightParts = new ArrayList<MaterialPart>(1);
                newLightParts.add(lightPart);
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
                if (ts.subTextures != null && ts.subTextures.length > 0 && ts.subTextures[0] != null) {
                    MaterialPart lightPart = new MaterialPart();
                    lightPart.texture = ts.subTextures[0];
                    lightPart.glList = dl;
                    lightPart.ownsGlList = false;
                    if (newLightParts == null) {
                        newLightParts = new ArrayList<MaterialPart>();
                    }
                    newLightParts.add(lightPart);
                }
            }
        }

        entry.parts = newParts;
        entry.transparentParts = newTransParts;
        entry.lightParts = newLightParts;
        entry.compiled = !newParts.isEmpty() || (newTransParts != null && !newTransParts.isEmpty())
                || (newLightParts != null && !newLightParts.isEmpty());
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
        if (!chunkScanDirty && incompleteLoadedChunks.isEmpty()
                && pcx == lastScannedPlayerChunkX && pcz == lastScannedPlayerChunkZ
                && clientChunks == lastScannedClientChunks) {
            return;
        }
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
                    disposeProxyList(chunkCache.put(key, proxies));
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
        if (scanBudget > 0 && incompleteLoadedChunks.isEmpty()) {
            lastScannedPlayerChunkX = pcx;
            lastScannedPlayerChunkZ = pcz;
            lastScannedClientChunks = clientChunks;
            chunkScanDirty = false;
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
            if (te instanceof TileEntityFluorescent) {
                return false; // DH 対象外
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

    private static Field fDhRenderPass;
    private static long lastDhOpaqueCallNs = 0L;
    private static final java.util.Set<String> loggedDhPassNames = new java.util.HashSet<String>();

    private static String readDhRenderPassName(Object dhRenderParamObj) {
        if (fDhRenderPass == null) {
            return null;
        }
        try {
            Object v = fDhRenderPass.get(dhRenderParamObj);
            return v != null ? v.toString() : null;
        } catch (Throwable t) {
            return null;
        }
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
            try {
                fDhRenderPass = paramCls.getField("renderPass");
            } catch (Throwable ignored) {
                fDhRenderPass = null;
            }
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

    private boolean lastDhReverseZ = false;

    /**
     * Distant Horizons 3.4.x の {@code GlDhMetaRenderer#copyToMcTexture}
     * 直前に呼ばれる描画フック。 DH 自身のフレームバッファ（カラー＋深度）と DH 射影行列・モデルビュー行列上で遠景プロキシを描画することで、 手前の
     * DH LOD 地形（ブロック）と正しく深度テストを行い、X-Ray と Z ファイティングを根本解消する。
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
        drainPendingStateDeltas();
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
            if (!loadRowMajorMatrixToGlBuf(dhProj, DH_PROJ_BUF) || !loadRowMajorMatrixToGlBuf(dhMv, DH_MV_BUF)) {
                return;
            }
            lastDhProjM10 = DH_PROJ_BUF.get(10);
            lastDhProjM14 = DH_PROJ_BUF.get(14);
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
        lastDhReverseZ = isReverseZ;

        // DH が OPAQUE / TRANSPARENT(遅延) の 2 パスに分けて copyToMcTexture を呼ぶ場合、
        // 同一フレームで半透明 (pass == 1) を 2 回ブレンドして濃くなるため、同一フレーム内の 2 回目は描画しない。
        String dhPassName = readDhRenderPassName(dhRenderParamObj);
        if (net.suzumiya.crosstie.CrossTieConfig.farProxyDebugLogging && dhPassName != null
                && !loggedDhPassNames.contains(dhPassName)) {
            loggedDhPassNames.add(dhPassName);
            CrossTie.LOGGER.info("[CrossTie-DH-Proxy] copyToMcTexture renderPass={}", dhPassName);
        }
        if ("OPAQUE".equals(dhPassName)) {
            lastDhOpaqueCallNs = nowNs;
        } else if ("TRANSPARENT".equals(dhPassName) && lastDhOpaqueCallNs != 0L
                && nowNs - lastDhOpaqueCallNs < 50_000_000L) {
            lastDhOpaqueCallNs = 0L;
            return;
        }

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

        // P1-5: DH パス用水平視野角カリング（カメラ背後の遠景チャンクを除外）
        double yawRad = Math.toRadians(view.prevRotationYaw + (view.rotationYaw - view.prevRotationYaw) * pt);
        double lookX = -Math.sin(yawRad);
        double lookZ = Math.cos(yawRad);

        List<TileProxy> dhDrawList = reusableDhDrawList;
        List<TileProxy> dhPass1List = reusableDhPass1List;
        dhDrawList.clear();
        dhPass1List.clear();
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
            if (chunkDistSq > 48.0D * 48.0D) {
                double dot = chunkCenterX * lookX + chunkCenterZ * lookZ;
                if (dot < -0.35D * Math.sqrt(chunkDistSq) - 24.0D) {
                    continue;
                }
            }

            boolean chunkLoaded = false;
            if (world.getChunkProvider().chunkExists(cx, cz)) {
                Chunk loaded = world.getChunkFromChunkCoords(cx, cz);
                chunkLoaded = (loaded != null && !loaded.isEmpty());
            }

            List<TileProxy> list = mapEntry.getValue();
            if (chunkLoaded && !list.isEmpty()) {
                syncLoadedChunkProxies(world, list, nowNs);
            }
            for (int i = 0; i < list.size(); i++) {
                TileProxy proxy = list.get(i);
                double px = proxy.x + 0.5D - camX;
                double pz = proxy.z + 0.5D - camZ;
                double pDistSq = px * px + pz * pz;

                if (chunkLoaded && pDistSq <= farPassStartDistSq) {
                    if (pDistSq <= vanillaInnerDistSq && isLiveTileReady(world, proxy)) {
                        if (proxy.liveReadySinceNs == 0L) {
                            // 48m 以内の近距離ではフェード不要のため即時ハンドオフ（二重描画防止）
                            proxy.liveReadySinceNs = (pDistSq <= 48.0D * 48.0D) ? (nowNs - HANDOFF_OVERLAP_NANOS)
                                    : nowNs;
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
                // レールは Core 座標から最大数十m 先まで伸びるため、境界手前（vanillaInnerDistSq 以遠）から
                // DH パス側にも含めて 144m〜192m の途切れ（デッドゾーン）を防止する
                boolean inDhPass = !chunkLoaded || pDistSq >= farPassStartDistSq
                        || (proxy.kind == ProxyKind.RAIL && pDistSq >= vanillaInnerDistSq);
                if (inDhPass) {
                    dhDrawList.add(proxy);
                    // chunkLoaded な境界帯 (144m〜160m) の半透明 (pass == 1) は onRenderWorldLast 側の
                    // loadedPass1List に一本化し、DH FBO とバニラ側での二重合成（濃度2倍化）を防ぐ
                    if (!chunkLoaded) {
                        dhPass1List.add(proxy);
                    }
                }
            }
        }

        if (dhDrawList.isEmpty()) {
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
            frameRebakes = 0;
            frameDrawnRails = 0;
            inDhFboPass = true;
            DhRailProxyRenderer.beginFrame();
            // Pass 0-A: レール（道床リボン＋レール本体）を、他プロキシ（駅・信号・JS等）による
            // GL 状態・行列汚染を一切受けないクリーンな DH FBO 状態の最初に一括描画する
            if (net.suzumiya.crosstie.CrossTieConfig.farProxyRenderRails) {
                for (int i = 0; i < dhDrawList.size(); i++) {
                    TileProxy p = dhDrawList.get(i);
                    if (p.kind == ProxyKind.RAIL) {
                        renderRailProxy(p, p.x - camX, p.y - camY, p.z - camZ, pt);
                    }
                }
                frameDrawnRails += DhRailProxyRenderer.flushRailBatch(pt, true, isReverseZ);
            }
            lastDhDrawnRails = frameDrawnRails;

            // Pass 0-B: レール以外の不透明プロキシ（深度書き込み ON、BLEND OFF で alpha=1.0 を DH FBO へ確実に書き込む）
            DhFarLightGlowRenderer.beginFrame(mc.theWorld, pt);
            for (int i = 0; i < dhDrawList.size(); i++) {
                TileProxy p = dhDrawList.get(i);
                if (p.kind != ProxyKind.RAIL) {
                    renderProxy(p, camX, camY, camZ, pt, 0);
                }
            }

            // Pass 2: 発光 (pass > 1, 通常パスと完全分離・RTM 準拠の BLEND OFF / 深度書き込み ON + 定数バイアスのみ)
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDepthMask(true);
            GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);
            float lightUnits = isReverseZ ? 4.0F : -4.0F;
            GL11.glPolygonOffset(0.0F, lightUnits);
            for (int i = 0; i < dhDrawList.size(); i++) {
                renderProxy(dhDrawList.get(i), camX, camY, camZ, pt, 2);
            }

            // Pass 1: 半透明 (pass == 1, 深度書き込み OFF、glBlendFuncSeparate で空背景上でも alpha を保持)
            // DH FBO は DEPTH32F Reverse-Z で高精度のためポリゴンオフセットは無効化し、戸袋内部ガラスの突き抜けを防止
            if (dhPass1List != null && !dhPass1List.isEmpty()) {
                GL11.glDepthMask(false);
                GL11.glEnable(GL11.GL_BLEND);
                GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE,
                        GL11.GL_ONE_MINUS_SRC_ALPHA);
                GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
                GL11.glPolygonOffset(0.0F, 0.0F);
                for (int i = 0; i < dhPass1List.size(); i++) {
                    renderProxy(dhPass1List.get(i), camX, camY, camZ, pt, 1);
                }
            }
            // F-1: 信号現示の遠方ビルボードグロウを一括描画
            DhFarLightGlowRenderer.flush(true);
        } finally {
            inDhFboPass = false;
            GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
            GL11.glPolygonOffset(0.0F, 0.0F);
            GL11.glDepthMask(true);
            RenderHelper.disableStandardItemLighting();
            mc.entityRenderer.disableLightmap(pt);
            GL11.glPopAttrib();
            // Angelica 2.3.1 Core Profile GLSM では glPopAttrib エミュレーションが不完全な場合があるため
            // 深度関数・アルファ関数・ブレンド・テクスチャユニット・VAO/Program を明示的に完全復元する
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
        drainPendingStateDeltas();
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
        double baseVanillaInnerDist = (double) vanillaInnerChunks * 16.0D;
        double baseVanillaInnerDistSq = baseVanillaInnerDist * baseVanillaInnerDist;
        // DH の VanillaFade は (clientChunks - 3) チャンク付近（10c なら ~112m）から実 TE をフェード消去し始める。
        // 不透明/発光プロキシはこの手前境界から開始することで、119m〜128m の碍子等が半透明化・透明化するのを防ぐ。
        double opaqueFadeGuardDist = (double) Math.max(clientChunks - 3, 1) * 16.0D;
        // DH 実測のフェード開始距離（高速移動で近づく）に追従し、フェード開始前に必ずプロキシへ引き継ぐ
        double dhNearClip = DistantHorizonsCompat.getDhNearClipPlaneInBlocks();
        double dhFadeStart = (dhNearClip > 0.0D) ? (dhNearClip + 16.0D) * 1.5D : -1.0D;
        double dhFadeEnd = (dhNearClip > 0.0D) ? (dhNearClip + 16.0D) * 1.9D : -1.0D;
        if (dhFadeStart > 0.0D) {
            opaqueFadeGuardDist = Math.max(Math.min(opaqueFadeGuardDist, dhFadeStart - 4.0D), 32.0D);
        }
        double opaqueFadeGuardDistSq = opaqueFadeGuardDist * opaqueFadeGuardDist;
        // 半透明 (pass == 1) は、DH の vanilla_fade.frag が実際にフェードを開始する距離 (dhFadeStart) 未満で
        // 重ね描きすると 112m 付近で 2 重合成（濃度過多）になる。
        // 不透明側の 112m クランプを切り離し、dhFadeStart 実値（取得不可時は baseVanillaInnerDist）で判定する。
        double pass1FadeGuardDist = (dhFadeStart > 0.0D) ? Math.max(dhFadeStart, 32.0D) : baseVanillaInnerDist;
        double pass1FadeGuardDistSq = pass1FadeGuardDist * pass1FadeGuardDist;
        double vanillaInnerDist = Math.max(baseVanillaInnerDist - speedLeadBlocks, 48.0D);
        @SuppressWarnings("unused")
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
            if (!Float.isNaN(parsedNear) && !Float.isInfinite(parsedNear) && !Float.isNaN(parsedFar)
                    && !Float.isInfinite(parsedFar) && parsedNear > 0.001F && parsedFar > parsedNear + 1.0F) {
                vanillaNear = parsedNear;
                vanillaFar = parsedFar;
            }
        }
        double farExtendThreshold = Math.max((double) vanillaFar - 16.0D, (double) clientChunks * 16.0D);
        double farExtendThresholdSq = farExtendThreshold * farExtendThreshold;
        boolean dhPassActive = (nowNs - lastDhPassRenderNs) < 500_000_000L;

        frameDrawnModels = 0;
        frameDrawnRails = 0;
        frameWaitingModel = 0;
        frameSkippedNull = 0;
        frameRailFailed = 0;
        frameRebakes = 0;

        List<TileProxy> loadedPassList = reusableLoadedPassList;
        List<TileProxy> loadedPass1List = reusableLoadedPass1List;
        List<TileProxy> farPassList = reusableFarPassList;
        loadedPassList.clear();
        loadedPass1List.clear();
        farPassList.clear();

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
            if (chunkLoaded && !list.isEmpty()) {
                syncLoadedChunkProxies(world, list, nowNs);
            }
            for (int i = 0; i < list.size(); i++) {
                TileProxy proxy = list.get(i);
                double px = proxy.x + 0.5D - camX;
                double pz = proxy.z + 0.5D - camZ;
                double pDistSq = px * px + pz * pz;

                boolean liveReady = false;
                if (chunkLoaded && pDistSq <= farPassStartDistSq) {
                    liveReady = isLiveTileReady(world, proxy);
                    double opaqueCutoffSq = dhPassActive ? opaqueFadeGuardDistSq : baseVanillaInnerDistSq;
                    if (pDistSq <= opaqueCutoffSq && liveReady) {
                        if (proxy.liveReadySinceNs == 0L) {
                            proxy.liveReadySinceNs = (pDistSq <= 48.0D * 48.0D) ? (nowNs - HANDOFF_OVERLAP_NANOS)
                                    : nowNs;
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

                if (dhPassActive && !chunkLoaded) {
                    continue;
                }
                if (dhPassActive && pDistSq >= farPassStartDistSq) {
                    if (pDistSq < farExtendThresholdSq) {
                        loadedPass1List.add(proxy);
                    }
                    continue;
                }

                if (pDistSq < farExtendThresholdSq) {
                    loadedPassList.add(proxy);
                    if (!liveReady || (dhPassActive && pDistSq > pass1FadeGuardDistSq)) {
                        loadedPass1List.add(proxy);
                    }
                } else {
                    farPassList.add(proxy);
                }
            }
        }

        if (loadedPassList.isEmpty() && loadedPass1List.isEmpty() && farPassList.isEmpty()) {
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            return;
        }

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

        try {

            // パス 1: バニラ射影の farPlane 内は元の射影行列のまま描画
            // （深度バッファと完全一致し、手前ブロックでの X-Ray を防止）
            if ((loadedPassList != null && !loadedPassList.isEmpty())
                    || (loadedPass1List != null && !loadedPass1List.isEmpty())) {
                if (loadedPassList != null && !loadedPassList.isEmpty()) {
                    DhRailProxyRenderer.beginFrame();
                    GL11.glDisable(GL11.GL_BLEND);
                    GL11.glDepthMask(true);
                    // factor=0.0F（純粋な定数 1 ULP バイアスのみ）で同一モデル内の奥のかすめ角ポリゴンが
                    // 外板を追い越して 1px 水平線になる現象を物理的に防止する
                    GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);
                    GL11.glPolygonOffset(0.0F, -1.0F);
                    for (int i = 0; i < loadedPassList.size(); i++) {
                        GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);
                        GL11.glPolygonOffset(0.0F, -1.0F);
                        renderProxy(loadedPassList.get(i), camX, camY, camZ, pt, 0);
                    }
                    GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
                    GL11.glPolygonOffset(0.0F, 0.0F);
                    frameDrawnRails += DhRailProxyRenderer.flushRailBatch(pt, false, false);
                    GL11.glDisable(GL11.GL_BLEND);
                    GL11.glDepthMask(true);
                    GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);
                    GL11.glPolygonOffset(0.0F, -2.0F);
                    for (int i = 0; i < loadedPassList.size(); i++) {
                        renderProxy(loadedPassList.get(i), camX, camY, camZ, pt, 2);
                    }
                }
                if (loadedPass1List != null && !loadedPass1List.isEmpty()) {
                    GL11.glDepthMask(false);
                    GL11.glEnable(GL11.GL_BLEND);
                    GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                    GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
                    GL11.glPolygonOffset(0.0F, 0.0F);
                    for (int i = 0; i < loadedPass1List.size(); i++) {
                        renderProxy(loadedPass1List.get(i), camX, camY, camZ, pt, 1);
                    }
                }
                GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
                GL11.glPolygonOffset(0.0F, 0.0F);
                GL11.glDepthMask(true);
            }

            // パス 2: DH パス未稼働時のフォールバックのみ farPlane 拡張描画
            if (!dhPassActive && farPassList != null && !farPassList.isEmpty()) {
                DhRailProxyRenderer.beginFrame();
                DhFarLightGlowRenderer.beginFrame(world, pt);
                applyProjectionNearFar(vanillaNear, Math.max(farPlane, vanillaFar));
                GL11.glDisable(GL11.GL_BLEND);
                GL11.glDepthMask(true);
                for (int i = 0; i < farPassList.size(); i++) {
                    renderProxy(farPassList.get(i), camX, camY, camZ, pt, 0);
                }
                frameDrawnRails += DhRailProxyRenderer.flushRailBatch(pt, false, false);
                GL11.glDisable(GL11.GL_BLEND);
                GL11.glDepthMask(true);
                GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);
                GL11.glPolygonOffset(0.0F, -2.0F);
                for (int i = 0; i < farPassList.size(); i++) {
                    renderProxy(farPassList.get(i), camX, camY, camZ, pt, 2);
                }
                GL11.glDepthMask(false);
                GL11.glEnable(GL11.GL_BLEND);
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
                GL11.glPolygonOffset(0.0F, 0.0F);
                for (int i = 0; i < farPassList.size(); i++) {
                    renderProxy(farPassList.get(i), camX, camY, camZ, pt, 1);
                }
                DhFarLightGlowRenderer.flush(false);
                GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
                GL11.glPolygonOffset(0.0F, 0.0F);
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
                        "[CrossTie-DH-Proxy] rangeChunks={} clientChunks={} cacheChunks={} cacheM={} cacheR={} pendingSrv={} loadedPass={} loadedPass1={} farPass={} drawnM={} drawnR={} dhDrawnR={} dhRevZ={} dhNear={} dhFade=({}, {}) waitModel={} skipNull={} railFail={} snapCache={} m0={} m5={} m10={} m14={}",
                        rangeChunks, clientChunks, chunkCache.size(), cacheM, cacheR, pendingServerChunks.size(),
                        loadedPassList != null ? loadedPassList.size() : 0,
                        loadedPass1List != null ? loadedPass1List.size() : 0,
                        farPassList != null ? farPassList.size() : 0, frameDrawnModels, frameDrawnRails,
                        lastDhDrawnRails, lastDhReverseZ, dhNearClip, dhFadeStart, dhFadeEnd, frameWaitingModel,
                        frameSkippedNull, frameRailFailed, clientSnapshotCache.size(), PROJ_MATRIX_BUF.get(0),
                        PROJ_MATRIX_BUF.get(5), PROJ_MATRIX_BUF.get(10), PROJ_MATRIX_BUF.get(14));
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

    private static final long LIVE_PROXY_SYNC_INTERVAL_NANOS = 500_000_000L;

    /**
     * ロード済みチャンク内の {@link TileProxy} を実 TE と照合し、モデル変更・向き変更・オフセット変更・破壊を リアルタイムに
     * {@code chunkCache} へ反映する（0.5秒間隔、鉄道信号機の現示のみ常時同期）。
     */
    /**
     * 通常 TESR 描画 ({@code TileEntityRendererDispatcher#renderTileEntity}) の直前に呼ばれ、
     * チャンクロード直後〜{@code S35PacketUpdateTileEntity} 到着前の未同期 TE にキャッシュ済みの本物モデルを
     * 即時プリフィルすることで、デフォルトモデルが一瞬映るラグタイムを 0 フレームにする。
     *
     * @return {@code true} の場合、実 TE がまだ未準備/ダミー状態のため通常 TESR 描画を一時抑止する（DH プロキシ側が継続表示）
     */
    public boolean prepareOrGuardLiveTileBeforeRender(TileEntity te) {
        if (te == null || te.isInvalid() || verifiedLiveTiles.contains(te)
                || chunkCache.isEmpty() || !DistantHorizonsCompat.isDhRenderingActive()) {
            return false;
        }
        long key = packChunkPos(te.xCoord >> 4, te.zCoord >> 4);
        List<TileProxy> list = chunkCache.get(Long.valueOf(key));
        if (list == null || list.isEmpty()) {
            verifiedLiveTiles.add(te);
            return false;
        }
        TileProxy matched = null;
        for (int i = 0; i < list.size(); i++) {
            TileProxy p = list.get(i);
            if (p.x == te.xCoord && p.y == te.yCoord && p.z == te.zCoord) {
                matched = p;
                break;
            }
        }
        if (matched == null) {
            verifiedLiveTiles.add(te);
            return false;
        }
        prefillLiveTileFromProxy(te, matched);
        boolean guard = shouldGuardUnsyncedTileRender(te, matched);
        if (!guard) {
            verifiedLiveTiles.add(te);
        }
        return guard;
    }

    @SuppressWarnings("deprecation")
    private void prefillLiveTileFromProxy(TileEntity te, TileProxy proxy) {
        if (te == null || proxy == null || prefilledLiveTiles.contains(te)) {
            return;
        }
        prefilledLiveTiles.add(te);
        try {
            if (proxy.kind == ProxyKind.MACHINE && te instanceof TileEntityMachineBase) {
                TileEntityMachineBase machine = (TileEntityMachineBase) te;
                String cur = machine.getModelName();
                if ((cur == null || cur.isEmpty()) && proxy.modelSetRef instanceof ModelSetMachineClient) {
                    ModelConfig cfg = ((ModelSetMachineClient) proxy.modelSetRef).getConfig();
                    if (cfg != null && cfg.getName() != null && !cfg.getName().isEmpty()) {
                        machine.setModelName(cfg.getName());
                        applyPlaceableTransformFromProxy(machine, proxy);
                    }
                }
            } else if (proxy.kind == ProxyKind.ORNAMENT && te instanceof TileEntityOrnament) {
                TileEntityOrnament orn = (TileEntityOrnament) te;
                String cur = orn.getModelName();
                boolean isUnsyncedDefault = (cur == null || cur.isEmpty());
                if (!isUnsyncedDefault && orn instanceof TileEntityPole) {
                    // TileEntityPole#updateEntity は S35 到着前に "" を LinePole01 / IronFrame01 等へ
                    // 勝手に書き換えるため、初回プリフィル時は固定デフォルト名も未同期とみなして上書きする
                    String fixedDef = TileEntityPole.getFixedModelName(orn.getBlockMetadata());
                    isUnsyncedDefault = fixedDef.equals(cur) || "IronFrame01".equals(cur);
                }
                if (isUnsyncedDefault && proxy.modelSetRef instanceof ModelSetOrnamentClient) {
                    ModelConfig cfg = ((ModelSetOrnamentClient) proxy.modelSetRef).getConfig();
                    if (cfg != null && cfg.getName() != null && !cfg.getName().isEmpty()) {
                        orn.setModelNameNoSync(cfg.getName());
                        applyPlaceableTransformFromProxy(orn, proxy);
                        if (proxy.ornamentStateNbt != null && !proxy.ornamentStateNbt.hasNoTags()) {
                            orn.getResourceState().getDataMap().setEntity(null);
                            try {
                                orn.getResourceState().readFromNBT(proxy.ornamentStateNbt);
                            } catch (Throwable ignored) {
                            } finally {
                                orn.getResourceState().getDataMap().setEntity(orn);
                            }
                        }
                    }
                }
            } else if (proxy.kind == ProxyKind.SIGNAL && te instanceof TileEntitySignal) {
                TileEntitySignal sig = (TileEntitySignal) te;
                String cur = sig.getModelName();
                if ((cur == null || cur.isEmpty()) && proxy.modelSetRef instanceof ModelSetSignalClient) {
                    ModelConfig cfg = ((ModelSetSignalClient) proxy.modelSetRef).getConfig();
                    if (cfg != null && cfg.getName() != null && !cfg.getName().isEmpty()) {
                        sig.setModelName(cfg.getName());
                        sig.blockDirection = proxy.meta & 0xF;
                        sig.setSignal((proxy.meta >>> 4) & 0xF);
                        applyPlaceableTransformFromProxy(sig, proxy);
                        // 元ブロック / origTileEntity / ResourceState も同時プリフィルし、
                        // updateEntity による仮 LinePole01 生成や壁付きベース誤表示を防止する
                        if (proxy.signalBase != null) {
                            DhSignalBaseRenderer.applyToDummySignal(sig, proxy.signalBase);
                        }
                    }
                }
            } else if (proxy.kind == ProxyKind.CONNECTOR && te instanceof TileEntityConnectorBase) {
                TileEntityConnectorBase conn = (TileEntityConnectorBase) te;
                if (proxy.modelSetRef instanceof ModelSetConnectorClient) {
                    ModelConfig cfg = ((ModelSetConnectorClient) proxy.modelSetRef).getConfig();
                    String realName = (cfg != null) ? cfg.getName() : null;
                    String cur = conn.getModelName();
                    if (realName != null && !realName.isEmpty() && !realName.equals(cur) && conn.getOffsetX() == 0.0F
                            && conn.getOffsetY() == 0.0F && conn.getOffsetZ() == 0.0F
                            && conn.getRotationYaw() == 0.0F) {
                        conn.setModelName(realName);
                        applyPlaceableTransformFromProxy(conn, proxy);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void applyPlaceableTransformFromProxy(TileEntityPlaceable te, TileProxy proxy) {
        te.setOffset(proxy.offsetX, proxy.offsetY, proxy.offsetZ, false);
        te.setRotationYaw(proxy.yaw, false);
        te.setRotationPitch(proxy.pitch, false);
        te.setRotationRoll(proxy.roll, false);
        if (proxy.scale > 0.0F) {
            te.setScale(proxy.scale, false);
        }
    }

    private static boolean shouldGuardUnsyncedTileRender(TileEntity te, TileProxy proxy) {
        try {
            switch (proxy.kind) {
            case RAIL:
                return (te instanceof TileEntityLargeRailCore) && !((TileEntityLargeRailCore) te).isLoaded();
            case MACHINE:
                if (te instanceof TileEntityMachineBase) {
                    Object set = ((TileEntityMachineBase) te).getModelSet();
                    return !(set instanceof ModelSetMachineClient) || ((ModelSetMachineClient) set).isDummy();
                }
                return false;
            case ORNAMENT:
                if (te instanceof TileEntityOrnament) {
                    Object set = ((TileEntityOrnament) te).getModelSet();
                    return !(set instanceof ModelSetOrnamentClient) || ((ModelSetOrnamentClient) set).isDummy();
                }
                return false;
            case SIGNAL:
                if (te instanceof TileEntitySignal) {
                    Object set = ((TileEntitySignal) te).getModelSet();
                    return !(set instanceof ModelSetSignalClient) || ((ModelSetSignalClient) set).isDummy();
                }
                return false;
            case CONNECTOR:
                if (te instanceof TileEntityConnectorBase) {
                    Object set = ((TileEntityConnectorBase) te).getModelSet();
                    return !(set instanceof ModelSetConnectorClient) || ((ModelSetConnectorClient) set).isDummy();
                }
                return false;
            default:
                return false;
            }
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void syncLoadedChunkProxies(World world, List<TileProxy> list, long nowNs) {
        for (int i = list.size() - 1; i >= 0; i--) {
            TileProxy proxy = list.get(i);
            if (proxy.kind == ProxyKind.SIGNAL) {
                TileEntity te = world.getTileEntity(proxy.x, proxy.y, proxy.z);
                if (te instanceof TileEntitySignal) {
                    TileEntitySignal sig = (TileEntitySignal) te;
                    String sigName = sig.getModelName();
                    if (sigName == null || sigName.isEmpty()) {
                        prefillLiveTileFromProxy(sig, proxy);
                    } else {
                        proxy.meta = (sig.blockDirection & 0xF) | ((sig.getSignal() & 0xF) << 4);
                    }
                }
            }
            if (nowNs - proxy.lastLiveSyncMs < LIVE_PROXY_SYNC_INTERVAL_NANOS) {
                continue;
            }
            proxy.lastLiveSyncMs = nowNs;

            TileEntity te = world.getTileEntity(proxy.x, proxy.y, proxy.z);
            if (te == null || te.isInvalid()) {
                list.remove(i);
                continue;
            }
            prefillLiveTileFromProxy(te, proxy);
            if (shouldGuardUnsyncedTileRender(te, proxy)) {
                continue;
            }
            TileProxy fresh = createProxy(te);
            if (fresh == null) {
                continue;
            }
            if (isProxyStateChanged(proxy, fresh)) {
                fresh.liveReadySinceNs = proxy.liveReadySinceNs;
                fresh.lastLiveSyncMs = nowNs;
                list.set(i, fresh);
            } else if (proxy.kind == ProxyKind.SIGNAL && fresh.signalBase != null
                    && (proxy.signalBase == null || !proxy.signalBase.sameLookAs(fresh.signalBase))) {
                // 高速移動中は隣接ブロック/チャンクが後からロードされ、取付ブロックの上下連結（接着）判定や
                // 元ブロックが変化する。初回生成時の判定で固定されないよう最新の状態へ更新する。
                proxy.signalBase = fresh.signalBase;
            }
        }
    }

    private static boolean isProxyStateChanged(TileProxy a, TileProxy b) {
        if (a.kind != b.kind || a.meta != b.meta) {
            return true;
        }
        if (a.modelSetRef != b.modelSetRef) {
            return true;
        }
        if (a.machinePowered != b.machinePowered || a.machineSubKind != b.machineSubKind) {
            return true;
        }
        return a.yaw != b.yaw || a.pitch != b.pitch || a.roll != b.roll || a.scale != b.scale || a.offsetX != b.offsetX
                || a.offsetY != b.offsetY || a.offsetZ != b.offsetZ;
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
                if (te instanceof TileEntityOrnament && !(te instanceof TileEntityFluorescent)) {
                    Object set = ((TileEntityOrnament) te).getModelSet();
                    return (set instanceof ModelSetOrnamentClient) && !((ModelSetOrnamentClient) set).isDummy();
                }
                return false;
            case SIGNBOARD:
                return te instanceof TileEntitySignBoard;
            case RAILROAD_SIGN:
                return te instanceof TileEntityRailroadSign;
            case FLAG:
                return te instanceof TileEntityFlag;
            case CONVERTER:
                return te instanceof TileEntityConverterCore;
            case PAINT:
                return te instanceof TileEntityPaint;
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
        if (proxy.kind == ProxyKind.SIGNBOARD) {
            if (pass == 0) {
                renderSignBoardProxy(proxy, rx, ry, rz);
            }
            return;
        }
        if (proxy.kind == ProxyKind.RAILROAD_SIGN) {
            if (pass == 0) {
                renderRailroadSignProxy(proxy, rx, ry, rz);
            }
            return;
        }
        if (proxy.kind == ProxyKind.FLAG) {
            if (pass == 0) {
                renderFlagProxy(proxy, rx, ry, rz);
            }
            return;
        }
        if (proxy.kind == ProxyKind.CONVERTER) {
            if (pass == 0) {
                renderConverterProxy(proxy, rx, ry, rz);
            }
            return;
        }
        if (proxy.kind == ProxyKind.PAINT) {
            if (pass == 1) {
                renderPaintProxy(proxy, rx, ry, rz);
                restorePassBlendState(1, inDhFboPass, lastDhReverseZ);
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

        // 鉄道信号機: Parts 内部 DisplayList 直接描画で 180m 以遠の現示消失・compact() 消失を完全防止
        if (proxy.kind == ProxyKind.SIGNAL && modelObj != null && proxy.modelSetRef instanceof ModelSetSignalClient) {
            renderSignalSharedProxy(proxy, (ModelSetSignalClient) proxy.modelSetRef, modelObj, liveTe, world, rx, ry,
                    rz, pass);
            return;
        }

        // 動的 JS Machine: Read-Set 自動記録 & 仮想Worldオーバーライド付き個体 DisplayList LRU 描画
        if (proxy.kind == ProxyKind.MACHINE && modelObj != null && modelObj.renderer != null
                && !(modelObj.renderer instanceof BasicPartsRenderer)
                && proxy.modelSetRef instanceof ModelSetMachineClient) {
            if (tryRenderIndividualDynamicProxy(proxy, (ModelSetMachineClient) proxy.modelSetRef, modelObj, liveTe,
                    world, rx, ry, rz, pass)) {
                return;
            }
        }

        // スクリプト付き Ornament / 架線柱 (TileEntityPole 等):
        // SharedModelEntry へ 1 状態だけ焼き込むと BlockLinePole.isConnected や ResourceState が
        // 全個体で共有・破損（または model.renderAll() フォールバックで 1x1 塊化）するため、
        // Parts 内部 DisplayList を再利用して個体ごとに直接描画する
        if (proxy.kind == ProxyKind.ORNAMENT && modelObj != null && modelObj.renderer != null
                && !(modelObj.renderer instanceof BasicPartsRenderer)
                && proxy.modelSetRef instanceof ModelSetOrnamentClient) {
            renderScriptedOrnamentProxy(proxy, (ModelSetOrnamentClient) proxy.modelSetRef, modelObj, liveTe, world, rx,
                    ry, rz, pass);
            return;
        }

        SharedModelEntry entry = getOrCompileSharedModel(proxy.modelSetRef, modelObj, liveTe);
        if (entry == null) {
            return;
        }

        List<MaterialPart> targetParts;
        if (pass == 0) {
            targetParts = entry.parts;
        } else if (pass == 1) {
            targetParts = entry.transparentParts;
        } else {
            targetParts = entry.lightParts;
        }
        if (targetParts == null || targetParts.isEmpty()) {
            return;
        }
        if (pass == 0) {
            frameDrawnModels++;
        }

        GL11.glPushMatrix();
        GL11.glTranslatef((float) rx + 0.5F, (float) ry + 0.5F, (float) rz + 0.5F);

        if (proxy.kind == ProxyKind.CONNECTOR) {
            // RenderElectricalWiring#renderConnector と同一の変換順（offset → scale → roll → pitch
            // → yaw → meta%6 向き）。
            // 汎用 Machine 用のメタ回転・-0.5 平行移動を適用すると、側面設置の碍子が潰れて崩れる。
            GL11.glTranslatef(proxy.offsetX, proxy.offsetY, proxy.offsetZ);
            if (proxy.scale != 1.0F && proxy.scale > 0.0F) {
                GL11.glScalef(proxy.scale, proxy.scale, proxy.scale);
            }
            GL11.glRotatef(proxy.roll, 0.0F, 0.0F, 1.0F);
            GL11.glRotatef(proxy.pitch, 1.0F, 0.0F, 0.0F);
            GL11.glRotatef(proxy.yaw, 0.0F, 1.0F, 0.0F);
            switch (((proxy.meta % 6) + 6) % 6) {
            case 0:
                GL11.glRotatef(180.0F, 0.0F, 0.0F, 1.0F);
                break;
            case 2:
                GL11.glRotatef(180.0F, 0.0F, 1.0F, 0.0F);
                GL11.glRotatef(90.0F, 1.0F, 0.0F, 0.0F);
                break;
            case 3:
                GL11.glRotatef(90.0F, 1.0F, 0.0F, 0.0F);
                break;
            case 4:
                GL11.glRotatef(-90.0F, 0.0F, 1.0F, 0.0F);
                GL11.glRotatef(90.0F, 1.0F, 0.0F, 0.0F);
                break;
            case 5:
                GL11.glRotatef(90.0F, 0.0F, 1.0F, 0.0F);
                GL11.glRotatef(90.0F, 1.0F, 0.0F, 0.0F);
                break;
            default:
                break;
            }
        } else {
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

            // RenderOrnament は (x+0.5, y+0.5, z+0.5) を原点とし -0.5F を引かない（引くと0.5m下にズレて二重描画になる）
            if (proxy.kind != ProxyKind.ORNAMENT) {
                GL11.glTranslatef(0.0F, -0.5F, 0.0F);
            }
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
        }

        if (!proxy.doCulling) {
            GL11.glDisable(GL11.GL_CULL_FACE);
        }

        if (pass >= 2) {
            GLHelper.disableLighting();
            GLHelper.setLightmapMaxBrightness();
            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        }
        try {
            for (int i = 0; i < targetParts.size(); i++) {
                MaterialPart part = targetParts.get(i);
                if (part.texture != null) {
                    NGTUtilClient.bindTexture(part.texture);
                }
                GLHelper.callList(part.glList);
            }
        } finally {
            if (pass >= 2) {
                GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
                GLHelper.enableLighting();
            }
            if (!proxy.doCulling) {
                GL11.glEnable(GL11.GL_CULL_FACE);
            }
            if (pass >= 1) {
                restorePassBlendState(pass, inDhFboPass, lastDhReverseZ);
            }
            GL11.glPopMatrix();
        }
    }

    @SuppressWarnings("null")
    private void renderScriptedOrnamentProxy(TileProxy proxy, ModelSetOrnamentClient modelSet, ModelObject modelObj,
            TileEntity liveTe, World world, double rx, double ry, double rz, int pass) {
        ModelConfig cfg = modelSet.getConfig();
        if (cfg == null) {
            return;
        }
        if ((pass == 1 && !modelObj.alphaBlend) || (pass >= 2 && !modelObj.light)) {
            return;
        }

        TileEntityOrnament renderOrn;
        if (liveTe instanceof TileEntityOrnament) {
            renderOrn = (TileEntityOrnament) liveTe;
        } else {
            dummyPoleTe.xCoord = proxy.x;
            dummyPoleTe.yCoord = proxy.y;
            dummyPoleTe.zCoord = proxy.z;
            dummyPoleTe.blockMetadata = proxy.meta;
            dummyPoleTe.setWorldObj(world);
            String modelName = cfg.getName();
            if (!modelName.equals(dummyPoleTe.getModelName())) {
                dummyPoleTe.setModelNameNoSync(modelName);
            }
            applyPlaceableTransformFromProxy(dummyPoleTe, proxy);
            try {
                dummyPoleTe.getResourceState()
                        .readFromNBT(proxy.ornamentStateNbt != null ? proxy.ornamentStateNbt : EMPTY_ORNAMENT_STATE);
            } catch (Throwable ignored) {
            }
            renderOrn = dummyPoleTe;
        }

        GL11.glPushMatrix();
        GL11.glTranslatef((float) rx + 0.5F, (float) ry + 0.5F, (float) rz + 0.5F);
        GL11.glTranslatef(proxy.offsetX, proxy.offsetY, proxy.offsetZ);
        if (proxy.roll != 0.0F) {
            GL11.glRotatef(proxy.roll, 0.0F, 0.0F, 1.0F);
        }
        if (proxy.pitch != 0.0F) {
            GL11.glRotatef(proxy.pitch, 1.0F, 0.0F, 0.0F);
        }
        if (proxy.yaw != 0.0F) {
            GL11.glRotatef(proxy.yaw, 0.0F, 1.0F, 0.0F);
        }
        if (proxy.scale != 1.0F && proxy.scale > 0.0F) {
            GL11.glScalef(proxy.scale, proxy.scale, proxy.scale);
        }

        long tePos = DhWorldReadSetHook.packBlockPos(proxy.x, proxy.y, proxy.z);
        Long boxedPos = Long.valueOf(tePos);
        ClientTeSnapshotEntry snapEntry = clientSnapshotCache.get(boxedPos);
        long nowMs = System.currentTimeMillis();
        Map<Long, BlockSnapshot> overrideMap = null;
        if (liveTe == null) {
            // 未ロード遠景: 記録済みの周辺ブロックスナップショットを仮想 World として重ね、
            // BlockLinePole#isConnected 等の周辺判定が空気扱いになって最小モデル化するのを防ぐ
            overrideMap = (snapEntry != null) ? buildOverrideMap(snapEntry.snapshots)
                    : java.util.Collections.<Long, BlockSnapshot>emptyMap();
        }
        Long stageMs = readSetRecordStage.get(boxedPos);
        boolean recordThisDraw = (liveTe != null && world != null && pass == 0
                && DhWorldReadSetHook.getActiveContext() == null)
                && (stageMs == null || (stageMs.longValue() > 0L && nowMs - stageMs.longValue() >= 1500L));
        long[] recorded = null;
        if (recordThisDraw) {
            DhWorldReadSetHook.beginRecording();
        } else if (overrideMap != null) {
            DhWorldReadSetHook.beginOverride(overrideMap);
        }
        try {
            renderModelObjectSubPass(modelObj, renderOrn, cfg, pass, inDhFboPass);
            if (pass == 0) {
                frameDrawnModels++;
            }
        } catch (Throwable ignored) {
        } finally {
            if (recordThisDraw) {
                recorded = DhWorldReadSetHook.endRecording();
            } else if (overrideMap != null) {
                DhWorldReadSetHook.endOverride();
            }
            GLHelper.enableLighting();
            restorePassBlendState(pass, inDhFboPass, lastDhReverseZ);
            GL11.glPopMatrix();
        }
        if (recordThisDraw) {
            boolean isSecondPass = (stageMs != null);
            readSetRecordStage.put(boxedPos, Long.valueOf(isSecondPass ? 0L : nowMs));
            if (recorded != null && recorded.length > 0) {
                long[] merged = mergeReadSetCoords(snapEntry != null ? snapEntry.readSet : null, recorded);
                List<BlockSnapshot> snaps = captureClientReadSetSnapshots(world, merged);
                clientSnapshotCache.put(boxedPos,
                        new ClientTeSnapshotEntry(DhPersistentCacheIO.currentEpochDay(), merged, snaps));
                clientCacheDirty = true;
                if (world.provider != null) {
                    CrossTiePacketHandler.INSTANCE.sendToServer(
                            new MessageRegisterReadSet(world.provider.dimensionId, proxy.x, proxy.y, proxy.z, merged));
                }
            }
        }
    }

    private void renderRailProxy(TileProxy proxy, double rx, double ry, double rz, float partialTicks) {
        if (proxy.railHandle == null) {
            frameSkippedNull++;
            return;
        }
        if (proxy.railHandle.failed) {
            frameRailFailed++;
            return;
        }
        DhRailProxyRenderer.enqueueRail(proxy.railHandle, proxy.packedLight, rx, ry, rz);
    }

    private void renderSignBoardProxy(TileProxy proxy, double rx, double ry, double rz) {
        if (!(proxy.modelSetRef instanceof SignBoardProperty)) {
            return;
        }
        SignBoardProperty sbp = (SignBoardProperty) proxy.modelSetRef;
        int blockLight = proxy.packedLight & 0xFFFF;
        int skyLight = (proxy.packedLight >>> 16) & 0xFFFF;
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, (float) blockLight, (float) skyLight);

        GL11.glPushMatrix();
        GL11.glEnable(GL12.GL_RESCALE_NORMAL);
        GL11.glTranslatef((float) rx + 0.5F, (float) ry + 0.5F, (float) rz + 0.5F);

        float height = sbp.height / 2.0F;
        float width = sbp.width / 2.0F;
        float depth = sbp.depth / 2.0F;
        int meta = proxy.meta & 0xF;
        int dir = (proxy.meta >>> 4) & 0xF;
        float minV = 0.0F;
        float maxV = (sbp.frame > 1) ? (1.0F / (float) sbp.frame) : 1.0F;

        GL11.glRotatef((float) dir * -90.0F, 0.0F, 1.0F, 0.0F);
        if (meta == 0) {
            GL11.glTranslatef(0.0F, 0.5F - height, 0.0F);
        } else if (meta == 1) {
            GL11.glTranslatef(0.0F, height - 0.5F, 0.0F);
        } else {
            if ((dir == 1 && meta == 4) || (dir == 3 && meta == 5)) {
                GL11.glTranslatef(0.0F, 0.0F, depth - 0.5F);
            } else if ((dir == 0 && meta == 3) || (dir == 2 && meta == 2)) {
                GL11.glTranslatef(0.0F, 0.0F, depth - 0.5F);
            } else if ((dir == 1 && meta == 3) || (dir == 3 && meta == 2)) {
                GL11.glTranslatef(width - 0.5F, 0.0F, 0.0F);
            } else if ((dir == 0 && meta == 4) || (dir == 2 && meta == 5)) {
                GL11.glTranslatef(0.5F - width, 0.0F, 0.0F);
            } else if ((dir == 0 && meta == 5) || (dir == 2 && meta == 4)) {
                GL11.glTranslatef(width - 0.5F, 0.0F, 0.0F);
            } else {
                GL11.glTranslatef(0.5F - width, 0.0F, 0.0F);
            }
        }

        GL11.glTranslatef(proxy.offsetX, proxy.offsetY, proxy.offsetZ);
        if (proxy.roll != 0.0F)
            GL11.glRotatef(proxy.roll, 0.0F, 0.0F, 1.0F);
        if (proxy.pitch != 0.0F)
            GL11.glRotatef(proxy.pitch, 1.0F, 0.0F, 0.0F);
        if (proxy.yaw != 0.0F)
            GL11.glRotatef(proxy.yaw, 0.0F, 1.0F, 0.0F);
        if (proxy.scale != 1.0F && proxy.scale > 0.0F)
            GL11.glScalef(proxy.scale, proxy.scale, proxy.scale);

        GL11.glDisable(GL11.GL_LIGHTING);
        Tessellator tess = Tessellator.instance;
        NGTUtilClient.bindTexture(sbp.getTexture());
        double u0 = sbp.backTexture == 1 ? 0.5D : 1.0D;
        double u1 = sbp.backTexture == 1 ? 0.5D : 0.0D;
        tess.startDrawingQuads();
        tess.addVertexWithUV(width, -height, depth, u0, maxV);
        tess.addVertexWithUV(width, height, depth, u0, minV);
        tess.addVertexWithUV(-width, height, depth, 0.0D, minV);
        tess.addVertexWithUV(-width, -height, depth, 0.0D, maxV);
        if (sbp.backTexture == 2) {
            tess.draw();
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            tess.startDrawingQuads();
            tess.setColorRGBA_I(sbp.color, 255);
        }
        tess.addVertexWithUV(-width, -height, -depth, u1, maxV);
        tess.addVertexWithUV(-width, height, -depth, u1, minV);
        tess.addVertexWithUV(width, height, -depth, 1.0D, minV);
        tess.addVertexWithUV(width, -height, -depth, 1.0D, maxV);
        tess.draw();
        if (sbp.backTexture == 2) {
            GL11.glEnable(GL11.GL_TEXTURE_2D);
        }
        GL11.glEnable(GL11.GL_LIGHTING);
        GL11.glPopMatrix();
        frameDrawnModels++;
    }

    private void renderRailroadSignProxy(TileProxy proxy, double rx, double ry, double rz) {
        if (!(proxy.modelSetRef instanceof RRSProperty)) {
            return;
        }
        RRSProperty prop = (RRSProperty) proxy.modelSetRef;
        int blockLight = proxy.packedLight & 0xFFFF;
        int skyLight = (proxy.packedLight >>> 16) & 0xFFFF;
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, (float) blockLight, (float) skyLight);

        GL11.glPushMatrix();
        GL11.glEnable(GL12.GL_RESCALE_NORMAL);
        GL11.glTranslatef((float) rx + 0.5F, (float) ry, (float) rz + 0.5F);
        GL11.glTranslatef(proxy.offsetX, proxy.offsetY, proxy.offsetZ);
        if (proxy.scale != 1.0F && proxy.scale > 0.0F)
            GL11.glScalef(proxy.scale, proxy.scale, proxy.scale);
        if (proxy.roll != 0.0F)
            GL11.glRotatef(proxy.roll, 0.0F, 0.0F, 1.0F);
        if (proxy.pitch != 0.0F)
            GL11.glRotatef(proxy.pitch, 1.0F, 0.0F, 0.0F);
        if (proxy.yaw != 0.0F)
            GL11.glRotatef(proxy.yaw, 0.0F, 1.0F, 0.0F);

        boolean flipVertical = (proxy.meta != 0);
        GL11.glPushMatrix();
        GL11.glTranslatef(0.0F, flipVertical ? -0.25F : 1.25F, 0.0F);
        Tessellator tess = Tessellator.instance;
        NGTUtilClient.bindTexture(prop.getTexture());
        tess.startDrawingQuads();
        tess.setNormal(0.0F, 1.0F, 0.0F);
        tess.addVertexWithUV(0.25D, -0.25D, 0.0675D, 1.0D, 1.0D);
        tess.addVertexWithUV(0.25D, 0.25D, 0.0675D, 1.0D, 0.0D);
        tess.addVertexWithUV(-0.25D, 0.25D, 0.0675D, 0.0D, 0.0D);
        tess.addVertexWithUV(-0.25D, -0.25D, 0.0675D, 0.0D, 1.0D);
        tess.draw();

        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        tess.startDrawingQuads();
        tess.setColorOpaque_I(0);
        tess.addVertexWithUV(-0.25D, -0.25D, 0.0625D, 0.0D, 1.0D);
        tess.addVertexWithUV(-0.25D, 0.25D, 0.0625D, 0.0D, 0.0D);
        tess.addVertexWithUV(0.25D, 0.25D, 0.0625D, 1.0D, 0.0D);
        tess.addVertexWithUV(0.25D, -0.25D, 0.0625D, 1.0D, 1.0D);
        tess.draw();
        GL11.glPopMatrix();

        if (flipVertical) {
            GL11.glTranslatef(0.0F, -0.5F, 0.0F);
        }
        tess.startDrawingQuads();
        tess.setColorOpaque_I(0x404040);
        NGTRenderer.renderPole(tess, 0.0625D, 1.5D, false);
        tess.draw();
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_LIGHTING);
        GL11.glPopMatrix();
        frameDrawnModels++;
    }

    private void renderFlagProxy(TileProxy proxy, double rx, double ry, double rz) {
        if (!(proxy.modelSetRef instanceof FlagProperty)) {
            return;
        }
        FlagProperty prop = (FlagProperty) proxy.modelSetRef;
        int blockLight = proxy.packedLight & 0xFFFF;
        int skyLight = (proxy.packedLight >>> 16) & 0xFFFF;
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, (float) blockLight, (float) skyLight);

        GL11.glPushMatrix();
        GL11.glEnable(GL12.GL_RESCALE_NORMAL);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glTranslatef((float) rx + 0.5F, (float) ry + 1.0F, (float) rz + 0.5F);
        if (proxy.roll != 0.0F)
            GL11.glRotatef(proxy.roll, 0.0F, 0.0F, 1.0F);
        if (proxy.pitch != 0.0F)
            GL11.glRotatef(proxy.pitch, 1.0F, 0.0F, 0.0F);
        if (proxy.yaw != 0.0F)
            GL11.glRotatef(proxy.yaw, 0.0F, 1.0F, 0.0F);

        float h = prop.height;
        float w = prop.width;
        NGTUtilClient.bindTexture(prop.getTexture());
        Tessellator tess = Tessellator.instance;
        tess.startDrawingQuads();
        tess.setNormal(0.0F, 0.0F, 1.0F);
        tess.addVertexWithUV(0.0D, 0.0D, w, 1.0D, 0.0D);
        tess.addVertexWithUV(0.0D, -h, w, 1.0D, 1.0D);
        tess.addVertexWithUV(0.0D, -h, 0.0D, 0.0D, 1.0D);
        tess.addVertexWithUV(0.0D, 0.0D, 0.0D, 0.0D, 0.0D);
        tess.draw();

        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glPopMatrix();
        frameDrawnModels++;
    }

    private static final TileEntityConverterCore DUMMY_CONVERTER = new TileEntityConverterCore();

    private void renderConverterProxy(TileProxy proxy, double rx, double ry, double rz) {
        try {
            TileEntitySpecialRenderer tesr = TileEntityRendererDispatcher.instance
                    .getSpecialRendererByClass(TileEntityConverterCore.class);
            if (tesr == null) {
                return;
            }
            int blockLight = proxy.packedLight & 0xFFFF;
            int skyLight = (proxy.packedLight >>> 16) & 0xFFFF;
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, (float) blockLight, (float) skyLight);
            DUMMY_CONVERTER.setDirection((byte) (proxy.meta & 0xF));
            tesr.renderTileEntityAt(DUMMY_CONVERTER, rx, ry, rz, 0.0F);
            frameDrawnModels++;
        } catch (Throwable ignored) {
        }
    }

    private void renderPaintProxy(TileProxy proxy, double rx, double ry, double rz) {
        if (!(proxy.modelSetRef instanceof TileEntityPaint)) {
            return;
        }
        try {
            TileEntitySpecialRenderer tesr = TileEntityRendererDispatcher.instance
                    .getSpecialRendererByClass(TileEntityPaint.class);
            if (tesr == null) {
                return;
            }
            int blockLight = proxy.packedLight & 0xFFFF;
            int skyLight = (proxy.packedLight >>> 16) & 0xFFFF;
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, (float) blockLight, (float) skyLight);
            tesr.renderTileEntityAt((TileEntityPaint) proxy.modelSetRef, rx, ry, rz, 0.0F);
            frameDrawnModels++;
        } catch (Throwable ignored) {
        }
    }

    /**
     * 鉄道信号機 ({@link TileEntitySignal}) 専用: 外側 DisplayList 焼き込み
     * ({@code GLHelper.startCompile}) を行わず、 {@code Parts} 内部の既存 DisplayList
     * ({@code gLists[i]}) を直接再利用して {@code modelObj.render()} を呼ぶ。 これにより KaizPatchX
     * {@code CachedPolygonModel#compact()} による 180m 以遠の現示消失や 発光パス
     * ({@code pass == 2}) の DisplayList 内欠落を完全に防ぐ。
     */
    @SuppressWarnings("deprecation")
    private void renderSignalSharedProxy(TileProxy proxy, ModelSetSignalClient modelSet, ModelObject modelObj,
            TileEntity liveTe, World world, double rx, double ry, double rz, int pass) {
        ModelConfig cfg = modelSet.getConfig();
        if (cfg == null) {
            return;
        }
        // 発光のみ(alphaBlend なし)のモデルは、K-Signal と同様に不透明パス(深度書込み・BLEND OFF)内で
        // 発光パスも描画する。DH FBO の Pass 1/2 では 180m 以遠で発光ランプが描画されないため。
        boolean emissiveInOpaque = modelObj.light && !modelObj.alphaBlend;
        boolean skipSignalBody = (pass == 1 && !modelObj.alphaBlend)
                || (pass >= 2 && (emissiveInOpaque || !modelObj.light));
        boolean drawSignalBase = (proxy.signalBase != null)
                && (pass == 0 || (pass == 1 && proxy.signalBase.needsPass1()));
        if (skipSignalBody && !drawSignalBase) {
            return;
        }
        if (skipSignalBody) {
            DhSignalBaseRenderer.renderBase(proxy.signalBase, world, rx, ry, rz, pass, inDhFboPass && lastDhReverseZ);
            return;
        }

        int blockDir = proxy.meta & 0xF;
        int signalLevel = (proxy.meta >>> 4) & 0xF;
        float blockDirDeg = (float) blockDir * 90.0F;

        // F-1: 信号現示の遠方視認性ブースト用グロウ投入（正面視方向のみ）
        if (pass == 0 && net.suzumiya.crosstie.CrossTieConfig.farLightBoostEnabled && signalLevel > 0) {
            int sigColor = DhFarLightGlowRenderer.getSignalGlowColor(signalLevel);
            if (sigColor >= 0) {
                double gx = rx + 0.5D + proxy.offsetX;
                double gy = ry + 0.5D + proxy.offsetY;
                double gz = rz + 0.5D + proxy.offsetZ;
                double distSq = gx * gx + gy * gy + gz * gz;
                if (distSq > 64.0D * 64.0D) {
                    double dist = Math.sqrt(distSq);
                    double rad = Math.toRadians(blockDirDeg);
                    double fx = -Math.sin(rad);
                    double fz = Math.cos(rad);
                    // カメラ->信号機 の逆ベクトル（信号機->カメラ）との内積で背面透けを防止
                    double dot = (fx * (-gx) + fz * (-gz)) / dist;
                    if (dot > -0.15D) {
                        DhFarLightGlowRenderer.queueLight(gx, gy, gz, dist, 0.24F, sigColor, 0.85F);
                    }
                }
            }
        }

        TileEntitySignal renderSig;
        if (liveTe instanceof TileEntitySignal) {
            renderSig = (TileEntitySignal) liveTe;
            blockDirDeg = renderSig.getBlockDirection();
            // ロード中に最新現示・向きを proxy.meta へ常時同期（アンロード直後の全消灯防止）
            int liveSig = renderSig.getSignal() & 0xF;
            proxy.meta = (renderSig.blockDirection & 0xF) | (liveSig << 4);
        } else {
            dummySignalTe.xCoord = proxy.x;
            dummySignalTe.yCoord = proxy.y;
            dummySignalTe.zCoord = proxy.z;
            dummySignalTe.setWorldObj(world);
            String modelName = cfg.getName();
            if (!modelName.equals(dummySignalTe.getModelName())) {
                dummySignalTe.setModelName(modelName);
            }
            dummySignalTe.blockDirection = blockDir;
            dummySignalTe.setSignal(signalLevel);
            dummySignalTe.setRotation(proxy.yaw, false);
            dummySignalTe.tick = (int) ((System.currentTimeMillis() / 50L) & 0x7FFFFFFFL);
            DhSignalBaseRenderer.applyToDummySignal(dummySignalTe, proxy.signalBase);
            renderSig = dummySignalTe;
        }

        GL11.glPushMatrix();
        GL11.glTranslatef((float) rx + 0.5F, (float) ry, (float) rz + 0.5F);
        GL11.glTranslatef(proxy.offsetX, proxy.offsetY, proxy.offsetZ);
        if (proxy.scale != 1.0F && proxy.scale > 0.0F) {
            GL11.glScalef(proxy.scale, proxy.scale, proxy.scale);
        }
        if (proxy.roll != 0.0F)
            GL11.glRotatef(proxy.roll, 0.0F, 0.0F, 1.0F);
        if (proxy.pitch != 0.0F)
            GL11.glRotatef(proxy.pitch, 1.0F, 0.0F, 0.0F);
        if (blockDirDeg != 0.0F)
            GL11.glRotatef(blockDirDeg, 0.0F, 1.0F, 0.0F);

        try {
            if (pass == 0) {
                renderModelObjectSubPass(modelObj, renderSig, cfg, 0, inDhFboPass);
                if (emissiveInOpaque) {
                    GL11.glDisable(GL11.GL_BLEND);
                    GL11.glDepthMask(true);
                    GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);
                    float sigBias = (inDhFboPass && lastDhReverseZ) ? 4.0F : -4.0F;
                    GL11.glPolygonOffset(sigBias, sigBias);
                    try {
                        renderModelObjectSubPass(modelObj, renderSig, cfg, 2, inDhFboPass);
                    } finally {
                        GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
                        GL11.glPolygonOffset(0.0F, 0.0F);
                    }
                }
                frameDrawnModels++;
            } else if (pass == 1) {
                renderModelObjectSubPass(modelObj, renderSig, cfg, 1, inDhFboPass);
            } else {
                float sigBias = (inDhFboPass && lastDhReverseZ) ? 32.0F : -32.0F;
                GL11.glPolygonOffset(sigBias, sigBias);
                renderModelObjectSubPass(modelObj, renderSig, cfg, 2, inDhFboPass);
            }
            if (liveTe == null && (pass >= 2 || emissiveInOpaque)
                    && net.suzumiya.crosstie.CrossTieConfig.farProxyDebugLogging && !loggedDummySignals
                            .contains(Long.valueOf(DhWorldReadSetHook.packBlockPos(proxy.x, proxy.y, proxy.z)))) {
                loggedDummySignals.add(Long.valueOf(DhWorldReadSetHook.packBlockPos(proxy.x, proxy.y, proxy.z)));
                CrossTie.LOGGER.info(
                        "[CrossTie-DH-Proxy] Unloaded Signal draw at ({},{},{}) model={} sig={} dir={} yaw={} light={} alpha={}",
                        proxy.x, proxy.y, proxy.z, cfg.getName(), signalLevel, blockDir, proxy.yaw, modelObj.light,
                        modelObj.alphaBlend);
            }
        } catch (Throwable t) {
            if (net.suzumiya.crosstie.CrossTieConfig.farProxyDebugLogging) {
                CrossTie.LOGGER.warn("[CrossTie-DH-Proxy] Signal render error at ({},{},{}) pass={} sig={}: {}",
                        proxy.x, proxy.y, proxy.z, pass, signalLevel, t.toString());
            }
        } finally {
            GLHelper.enableLighting();
            restorePassBlendState(pass, inDhFboPass, lastDhReverseZ);
            GL11.glPopMatrix();
        }
        if (drawSignalBase) {
            DhSignalBaseRenderer.renderBase(proxy.signalBase, world, rx, ry, rz, pass, inDhFboPass && lastDhReverseZ);
        }
    }

    /**
     * 通常描画 ({@code RenderMachineCullingMixin}) に相乗りして 0 コストで Read-Set
     * を事前録画すべきか判定する。 近距離で 1 回でも視界に入ったカスタム JS Machine を確実に録画しておくことで、 一気に DH 遠景へ離れて
     * {@code liveTe == null} になっても静的キャッシュ落ちを完全に防ぐ。
     */
    /**
     * 指定の ModelSet が動的 JS モデル（Read-Set 参照あり）として判定済みか返す。
     */
    public boolean isDynamicModelSet(Object modelSetRef) {
        return modelSetRef != null && dynamicModelSets.contains(modelSetRef);
    }

    public boolean needsLiveReadSetRecord(TileEntityMachineBase te) {
        if (te == null || te.getWorldObj() == null || !DistantHorizonsCompat.isDhRenderingActive()) {
            return false;
        }
        Object rawSet = te.getModelSet();
        if (!(rawSet instanceof ModelSetMachineClient)) {
            return false;
        }
        ModelSetMachineClient modelSet = (ModelSetMachineClient) rawSet;
        if (modelSet.isDummy() || modelSet.modelObj == null || modelSet.modelObj.renderer == null
                || (modelSet.modelObj.renderer instanceof BasicPartsRenderer)) {
            return false;
        }
        long tePos = DhWorldReadSetHook.packBlockPos(te.xCoord, te.yCoord, te.zCoord);
        Long stageMs = readSetRecordStage.get(Long.valueOf(tePos));
        if (stageMs == null) {
            return true;
        }
        long s = stageMs.longValue();
        return s > 0L && (System.currentTimeMillis() - s >= 1500L);
    }

    /**
     * 通常描画相乗り録画の完了コールバック。
     */
    public void onLiveReadSetRecorded(TileEntityMachineBase te, long[] recorded) {
        if (te == null || te.getWorldObj() == null) {
            return;
        }
        World world = te.getWorldObj();
        checkDimension(world);
        long tePos = DhWorldReadSetHook.packBlockPos(te.xCoord, te.yCoord, te.zCoord);
        Long boxedPos = Long.valueOf(tePos);
        Long prevStage = readSetRecordStage.get(boxedPos);
        boolean isSecondPass = (prevStage != null);
        readSetRecordStage.put(boxedPos, Long.valueOf(isSecondPass ? 0L : System.currentTimeMillis()));

        if (recorded == null || recorded.length == 0) {
            return;
        }
        Object rawSet = te.getModelSet();
        if (rawSet instanceof ModelSetMachineClient) {
            dynamicModelSets.add(rawSet);
        }
        ClientTeSnapshotEntry existing = clientSnapshotCache.get(boxedPos);
        long[] merged = mergeReadSetCoords(existing != null ? existing.readSet : null, recorded);
        List<BlockSnapshot> snaps = captureClientReadSetSnapshots(world, merged);
        clientSnapshotCache.put(boxedPos,
                new ClientTeSnapshotEntry(DhPersistentCacheIO.currentEpochDay(), merged, snaps));
        clientCacheDirty = true;
        if (world.provider != null) {
            CrossTiePacketHandler.INSTANCE.sendToServer(
                    new MessageRegisterReadSet(world.provider.dimensionId, te.xCoord, te.yCoord, te.zCoord, merged));
        }
    }

    /**
     * 外部 JS を持つ Machine（道路信号機・発車標・踏切・ホームドア等）向け:
     * <ul>
     * <li>外側 DisplayList 焼き込み ({@code GLHelper.startCompile}) や
     * {@code SharedModelEntry} への 共有固定化を行わず、{@link DhWorldReadSetHook} の仮想 World
     * オーバーライド下で {@code modelObj.render()} を直接呼び出す。</li>
     * <li>KaizPatchX の {@code Parts} が既に保持するパーツ別 DisplayList ({@code gLists[i]})
     * を直接再利用するため、 共有キャッシュ落ちによるサイクル食い違い・{@code compact()} による描画消失・境界での色反転が一切起きず、
     * 0m〜160m〜432m の全距離で通常描画と 0ms 遅延で完全に一致する。</li>
     * </ul>
     */
    @SuppressWarnings("null")
    private boolean tryRenderIndividualDynamicProxy(TileProxy proxy, ModelSetMachineClient modelSet,
            ModelObject modelObj, TileEntity liveTe, World world, double rx, double ry, double rz, int pass) {
        ModelConfig cfg = modelSet.getConfig();
        if (cfg == null) {
            return false;
        }
        long tePos = DhWorldReadSetHook.packBlockPos(proxy.x, proxy.y, proxy.z);
        Long boxedPos = Long.valueOf(tePos);
        ClientTeSnapshotEntry snapEntry = clientSnapshotCache.get(boxedPos);
        long nowMs = System.currentTimeMillis();

        if (snapEntry != null) {
            dynamicModelSets.add(modelSet);
            snapEntry.lastSeenDay = DhPersistentCacheIO.currentEpochDay();
        }

        if ((pass == 1 && !modelObj.alphaBlend) || (pass >= 2 && !modelObj.light)) {
            return true;
        }

        Object renderTe = liveTe;
        Map<Long, BlockSnapshot> overrideMap = null;
        if (renderTe == null) {
            int tickVal = (int) ((nowMs / 50L) & 0x7FFFFFFFL);
            TileEntityMachineBase dummy;
            switch (proxy.machineSubKind) {
            case MACHINE_SUB_LIGHT:
                dummyLightTe.isGettingPower = proxy.machinePowered;
                dummyLightTe.resetNormal();
                dummy = dummyLightTe;
                break;
            case MACHINE_SUB_CROSSING_GATE:
                dummyCrossingGateTe.isGettingPower = proxy.machinePowered;
                dummyCrossingGateTe.barMoveCount = proxy.machinePowered ? 90 : 0;
                dummyCrossingGateTe.lightCount = proxy.machinePowered ? ((tickVal / 10) & 1) : -1;
                dummy = dummyCrossingGateTe;
                break;
            case MACHINE_SUB_TURNSTILE:
                dummyTurnstileTe.isGettingPower = proxy.machinePowered;
                dummy = dummyTurnstileTe;
                break;
            case MACHINE_SUB_POINT:
                dummyPointTe.isGettingPower = proxy.machinePowered;
                dummy = dummyPointTe;
                break;
            case MACHINE_SUB_GENERIC:
            default:
                // K-Signal 等の汎用 JS Machine は従来どおり素の dummyMachineTe を使用する。
                // blockMetadata / ResourceState / 固定 getBlockType() を上書きすると、スクリプトの
                // 周辺ブロック判定（空気判定）が変わり最小モデルへ落ちるため、元の挙動を厳密に維持する。
                dummy = dummyMachineTe;
                break;
            }
            dummy.xCoord = proxy.x;
            dummy.yCoord = proxy.y;
            dummy.zCoord = proxy.z;
            dummy.setWorldObj(world);
            if (proxy.machineSubKind == MACHINE_SUB_GENERIC) {
                dummy.setModelName(cfg.getName());
                dummy.setRotation(proxy.yaw, false);
            } else {
                dummy.blockMetadata = proxy.meta & 0xF;
                String modelName = cfg.getName();
                if (!modelName.equals(dummy.getModelName())) {
                    dummy.setModelName(modelName);
                }
                applyPlaceableTransformFromProxy(dummy, proxy);
                if (proxy.machineStateNbt != null && !proxy.machineStateNbt.hasNoTags()) {
                    try {
                        dummy.getResourceState().readFromNBT(proxy.machineStateNbt);
                    } catch (Throwable ignored) {
                    }
                }
            }
            dummy.tick = tickVal;
            renderTe = dummy;
            overrideMap = (snapEntry != null) ? buildOverrideMap(snapEntry.snapshots)
                    : java.util.Collections.<Long, BlockSnapshot>emptyMap();
        }

        Long stageMs = readSetRecordStage.get(boxedPos);
        boolean recordThisDraw = (liveTe != null && world != null && pass == 0
                && DhWorldReadSetHook.getActiveContext() == null)
                && (stageMs == null || (stageMs.longValue() > 0L && nowMs - stageMs.longValue() >= 1500L));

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
        if (proxy.roll != 0.0F)
            GL11.glRotatef(proxy.roll, 0.0F, 0.0F, 1.0F);
        if (proxy.pitch != 0.0F)
            GL11.glRotatef(proxy.pitch, 1.0F, 0.0F, 0.0F);
        float yaw = (proxy.rotateByMeta && proxy.meta == 0) ? -proxy.yaw : proxy.yaw;
        if (yaw != 0.0F)
            GL11.glRotatef(yaw, 0.0F, 1.0F, 0.0F);

        long[] recorded = null;
        if (recordThisDraw) {
            DhWorldReadSetHook.beginRecording();
        } else if (overrideMap != null) {
            DhWorldReadSetHook.beginOverride(overrideMap);
        }
        if (net.suzumiya.crosstie.CrossTieConfig.farProxyDebugLogging && pass == 0) {
            String mName = cfg.getName();
            if (mName != null && mName.contains("TrafficSignal")) {
                BlockSnapshot belowSnap = (overrideMap != null)
                        ? overrideMap.get(Long.valueOf(DhWorldReadSetHook.packBlockPos(proxy.x, proxy.y - 1, proxy.z)))
                        : null;
                String belowStr = (belowSnap != null) ? (belowSnap.blockName + ":" + belowSnap.meta) : "MISS";
                String state = "live=" + (liveTe != null) + ",dh=" + inDhFboPass + ",sub=" + proxy.machineSubKind
                        + ",snap="
                        + (snapEntry != null && snapEntry.snapshots != null ? snapEntry.snapshots.size() : -1) + ",ovr="
                        + (overrideMap != null ? overrideMap.size() : -1) + ",below=" + belowStr;
                if (!state.equals(lastDynDiagState.get(boxedPos))) {
                    lastDynDiagState.put(boxedPos, state);
                    CrossTie.LOGGER.info("[CrossTie-DH-Proxy] DynDiag {} ({},{},{}) {}", mName, proxy.x, proxy.y,
                            proxy.z, state);
                }
            }
        }
        try {
            renderModelObjectSubPass(modelObj, renderTe, cfg, pass, inDhFboPass);
            if (pass == 0) {
                frameDrawnModels++;
            }
        } catch (Throwable t) {
            if (net.suzumiya.crosstie.CrossTieConfig.farProxyDebugLogging) {
                CrossTie.LOGGER.warn("[CrossTie-DH-Proxy] Dynamic render error {} ({},{},{}) pass={}: {}",
                        cfg.getName(), proxy.x, proxy.y, proxy.z, pass, t.toString());
            }
        } finally {
            if (recordThisDraw) {
                recorded = DhWorldReadSetHook.endRecording();
            } else if (overrideMap != null) {
                DhWorldReadSetHook.endOverride();
            }
            GLHelper.enableLighting();
            restorePassBlendState(pass, inDhFboPass, lastDhReverseZ);
            GL11.glPopMatrix();
        }

        if (recordThisDraw) {
            boolean isSecondPass = (stageMs != null);
            readSetRecordStage.put(boxedPos, Long.valueOf(isSecondPass ? 0L : nowMs));
            if (recorded != null && recorded.length > 0) {
                long[] merged = mergeReadSetCoords(snapEntry != null ? snapEntry.readSet : null, recorded);
                List<BlockSnapshot> snaps = captureClientReadSetSnapshots(world, merged);
                clientSnapshotCache.put(boxedPos,
                        new ClientTeSnapshotEntry(DhPersistentCacheIO.currentEpochDay(), merged, snaps));
                clientCacheDirty = true;
                if (world.provider != null) {
                    CrossTiePacketHandler.INSTANCE.sendToServer(
                            new MessageRegisterReadSet(world.provider.dimensionId, proxy.x, proxy.y, proxy.z, merged));
                }
            }
        }
        return true;
    }

    private static long[] mergeReadSetCoords(long[] existing, long[] added) {
        if (existing == null || existing.length == 0) {
            return added;
        }
        java.util.LinkedHashSet<Long> set = new java.util.LinkedHashSet<Long>();
        for (int i = 0; i < existing.length && set.size() < DhWorldReadSetHook.MAX_READ_SET_COORDS; i++) {
            set.add(Long.valueOf(existing[i]));
        }
        for (int i = 0; i < added.length && set.size() < DhWorldReadSetHook.MAX_READ_SET_COORDS; i++) {
            set.add(Long.valueOf(added[i]));
        }
        long[] out = new long[set.size()];
        int idx = 0;
        for (Long v : set) {
            out[idx++] = v.longValue();
        }
        return out;
    }

    private static Map<Long, BlockSnapshot> buildOverrideMap(List<BlockSnapshot> snaps) {
        Map<Long, BlockSnapshot> map = new HashMap<Long, BlockSnapshot>();
        if (snaps != null) {
            for (int i = 0; i < snaps.size(); i++) {
                BlockSnapshot bs = snaps.get(i);
                map.put(Long.valueOf(DhWorldReadSetHook.packBlockPos(bs.x, bs.y, bs.z)), bs);
            }
        }
        return map;
    }

    private static List<BlockSnapshot> captureClientReadSetSnapshots(World world, long[] coords) {
        List<BlockSnapshot> list = new ArrayList<BlockSnapshot>(coords.length);
        for (int i = 0; i < coords.length; i++) {
            int x = DhWorldReadSetHook.unpackX(coords[i]);
            int y = DhWorldReadSetHook.unpackY(coords[i]);
            int z = DhWorldReadSetHook.unpackZ(coords[i]);
            if (!world.blockExists(x, y, z)) {
                continue;
            }
            Block b = world.getBlock(x, y, z);
            String bName = Block.blockRegistry.getNameForObject(b);
            int meta = world.getBlockMetadata(x, y, z);
            byte teKind = DhWorldReadSetHook.TE_KIND_NONE;
            String cmd = "";
            boolean act = false;
            int wSig = 0;
            TileEntity te = world.getTileEntity(x, y, z);
            if (te instanceof TileEntityCommandBlock) {
                teKind = DhWorldReadSetHook.TE_KIND_COMMAND_BLOCK;
                String c = ((TileEntityCommandBlock) te).func_145993_a().func_145753_i();
                cmd = (c != null) ? c : "";
            } else if (te instanceof TileEntityInsulator) {
                teKind = DhWorldReadSetHook.TE_KIND_INSULATOR;
                TileEntityInsulator ins = (TileEntityInsulator) te;
                act = ins.isActivated;
                wSig = DhWorldReadSetHook.readWiringSignalIfPresent(ins);
            }
            list.add(new BlockSnapshot(x, y, z, bName, meta, teKind, cmd, act, wSig));
        }
        return list;
    }
}
