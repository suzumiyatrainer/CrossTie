package net.suzumiya.crosstie.server.dh;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import jp.ngt.rtm.entity.EntityATC;
import jp.ngt.rtm.entity.EntityBumpingPost;
import jp.ngt.rtm.entity.EntityInstalledObject;
import jp.ngt.rtm.entity.EntityTrainDetector;
import jp.ngt.rtm.entity.EntityTransponder;
import jp.ngt.rtm.entity.train.EntityBogie;
import jp.ngt.rtm.entity.train.EntityFreightCar;
import jp.ngt.rtm.entity.train.EntityTanker;
import jp.ngt.rtm.entity.train.EntityTrain;
import jp.ngt.rtm.entity.train.EntityTrainBase;
import jp.ngt.rtm.entity.train.parts.EntityArtillery;
import jp.ngt.rtm.entity.train.parts.EntityCargo;
import jp.ngt.rtm.entity.train.parts.EntityCargoWithModel;
import jp.ngt.rtm.entity.train.parts.EntityContainer;
import jp.ngt.rtm.entity.train.parts.EntityTie;
import jp.ngt.rtm.entity.train.util.Formation;
import jp.ngt.rtm.entity.train.util.FormationEntry;
import jp.ngt.rtm.entity.vehicle.EntityCar;
import jp.ngt.rtm.entity.vehicle.EntityPlane;
import jp.ngt.rtm.entity.vehicle.EntityShip;
import jp.ngt.rtm.entity.vehicle.EntityVehicleBase;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.MathHelper;
import net.minecraft.util.Vec3;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.RegionFile;
import net.minecraft.world.chunk.storage.RegionFileCache;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.event.world.ChunkDataEvent;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.suzumiya.crosstie.CrossTie;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.network.CrossTiePacketHandler;
import net.suzumiya.crosstie.network.dh.MessageFarEntityDelta;
import net.suzumiya.crosstie.network.dh.MessageFarEntityDelta.EntityDelta;
import net.suzumiya.crosstie.network.dh.MessageFarEntitySync;
import net.suzumiya.crosstie.network.dh.MessageFarEntitySync.EntityDescriptor;
import org.apache.commons.codec.binary.Base64;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * サーバー側（Dedicated / Integrated 共通）の DH 遠景エンティティ追跡・差分同期マネージャ。
 *
 * <ul>
 * <li><b>DH Mod 非依存</b>・Client クラス参照ゼロのため専用サーバーで安全に動作する。</li>
 * <li>クライアントからの Opt-in 能力通知（{@code MessageDhEntityClientCaps}）に基づき、 DH 未導入・機能
 * OFF のプレイヤーへは 1 バイトも送信しない。</li>
 * <li>稼働中エンティティは {@link EntityJoinWorldEvent} ベースで O(対象数) 追跡し、 未ロード
 * {@code .mca} の停車列車・設置物は {@link FarTeIndex} からの相乗り＋ 2ms/tick 予算補完＋サーバー永続
 * {@code .gz} キャッシュで極軽量に抽出する。</li>
 * <li>{@code EntityFloor}（座席）は親車両の config からクライアント側でインライン描画するため完全除外。</li>
 * <li>{@code EntityBogie}（台車）は親車両から位置・回転を同期するため独立 Entity としては追跡しない。</li>
 * </ul>
 */
public final class DhFarEntityTracker {

    public static final DhFarEntityTracker INSTANCE = new DhFarEntityTracker();

    private static final int CACHE_MAGIC = 0x43544445; // "CTDE"
    private static final byte CACHE_VERSION = 1;

    private static final long MCA_SCAN_BUDGET_NS = 2_000_000L; // 2ms / tick
    private static final int MAX_FULL_PER_PACKET = 12;
    private static final int MAX_FULL_PER_PLAYER_TICK = 16;
    private static final int MAX_DELTA_PER_PACKET = 48;
    private static final int MAX_EST_BYTES_PER_PACKET = 16384;
    private static final int POSE_SYNC_INTERVAL_TICKS = 3; // RTMEntity.FREQ_VEHICLE と同位相
    private static final double MIN_POSE_DIFF_SQ = 1.0E-4D;
    private static final float MIN_ANGLE_DIFF = 0.05F;
    private static final float MIN_SPEED_DIFF = 1.0E-4F;

    private static final ExecutorService CACHE_IO = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "CrossTie-DH-EntityCacheIO");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        }
    });

    /** EntityList.classToStringMapping から起動時に動的解決した実登録名 -> KIND */
    private static Map<String, Byte> resolvedEntityIdToKind = null;

    private static void ensureEntityIdMap() {
        if (resolvedEntityIdToKind != null) {
            return;
        }
        Map<String, Byte> map = new HashMap<String, Byte>();
        registerClassId(map, EntityTrain.class, MessageFarEntitySync.KIND_TRAIN, "RTM.E.Train");
        registerClassId(map, EntityFreightCar.class, MessageFarEntitySync.KIND_FREIGHT_CAR, "RTM.E.FreightCar");
        registerClassId(map, EntityTanker.class, MessageFarEntitySync.KIND_TANKER, "RTM.E.Tanker");
        registerClassId(map, EntityCar.class, MessageFarEntitySync.KIND_CAR, "RTM.E.Car");
        registerClassId(map, EntityShip.class, MessageFarEntitySync.KIND_SHIP, "RTM.E.Ship");
        registerClassId(map, EntityPlane.class, MessageFarEntitySync.KIND_PLANE, "RTM.E.Plane");
        registerClassId(map, EntityContainer.class, MessageFarEntitySync.KIND_CONTAINER, "RTM.E.Container");
        registerClassId(map, EntityArtillery.class, MessageFarEntitySync.KIND_ARTILLERY, "RTM.E.Artillery");
        registerClassId(map, EntityTie.class, MessageFarEntitySync.KIND_TIE, "RTM.E.Tie");
        registerClassId(map, EntityBumpingPost.class, MessageFarEntitySync.KIND_BUMPING_POST, "RTM.E.BumpingPost");
        registerClassId(map, EntityATC.class, MessageFarEntitySync.KIND_ATC, "RTM.E.ATC");
        registerClassId(map, EntityTrainDetector.class, MessageFarEntitySync.KIND_TRAIN_DETECTOR,
                "RTM.E.TrainDetector");
        registerClassId(map, EntityTransponder.class, MessageFarEntitySync.KIND_TRANSPONDER, "RTM.E.Transponder");
        resolvedEntityIdToKind = map;
    }

    private static void registerClassId(Map<String, Byte> map, Class<?> cls, byte kind, String shortName) {
        Byte boxed = Byte.valueOf(kind);
        try {
            Object mapped = EntityList.classToStringMapping.get(cls);
            if (mapped instanceof String && !((String) mapped).isEmpty()) {
                map.put((String) mapped, boxed);
            }
        } catch (Throwable ignored) {
        }
        map.put(shortName, boxed);
        map.put("RTM." + shortName, boxed);
    }

    private static byte resolveEntityKind(Entity e) {
        if (e == null)
            return -1;
        if (e instanceof EntityFreightCar)
            return MessageFarEntitySync.KIND_FREIGHT_CAR;
        if (e instanceof EntityTanker)
            return MessageFarEntitySync.KIND_TANKER;
        if (e instanceof EntityTrain)
            return MessageFarEntitySync.KIND_TRAIN;
        if (e instanceof EntityCar)
            return MessageFarEntitySync.KIND_CAR;
        if (e instanceof EntityShip)
            return MessageFarEntitySync.KIND_SHIP;
        if (e instanceof EntityPlane)
            return MessageFarEntitySync.KIND_PLANE;
        if (e instanceof EntityContainer)
            return MessageFarEntitySync.KIND_CONTAINER;
        if (e instanceof EntityArtillery)
            return MessageFarEntitySync.KIND_ARTILLERY;
        if (e instanceof EntityTie)
            return MessageFarEntitySync.KIND_TIE;
        if (e instanceof EntityBumpingPost)
            return MessageFarEntitySync.KIND_BUMPING_POST;
        if (e instanceof EntityATC)
            return MessageFarEntitySync.KIND_ATC;
        if (e instanceof EntityTrainDetector)
            return MessageFarEntitySync.KIND_TRAIN_DETECTOR;
        if (e instanceof EntityTransponder)
            return MessageFarEntitySync.KIND_TRANSPONDER;
        return -1;
    }

    private static final class TrackedLive {
        final Entity entity;
        final byte kind;
        final int entityId;
        final long uuidMost;
        final long uuidLeast;

        double lastX;
        double lastY;
        double lastZ;
        float lastYaw;
        float lastPitch;
        float lastRoll;
        float lastSpeed;
        byte lastLight;
        String lastModelName = "";
        byte[] lastTrainState;
        byte lastCabDir;
        long lastFormationId;
        byte lastEntryId;
        byte lastEntryDir;
        short lastFormationSize;
        short lastB0Yaw, lastB0Pitch, lastB0Roll;
        short lastB1Yaw, lastB1Pitch, lastB1Roll;
        float lastBarrelYaw, lastBarrelPitch;
        long lastStateNbtHash;
        boolean hasStateNbt;
        NBTTagCompound lastStateNbt;
        boolean initialized;
        boolean poseDirty;

        TrackedLive(Entity entity, byte kind) {
            this.entity = entity;
            this.kind = kind;
            this.entityId = entity.getEntityId();
            UUID uuid = entity.getUniqueID();
            this.uuidMost = (uuid != null) ? uuid.getMostSignificantBits() : 0L;
            this.uuidLeast = (uuid != null) ? uuid.getLeastSignificantBits() : 0L;
        }
    }

    private static final class PlayerCaps {
        boolean enabled;
        boolean includeVehicles;
        int requestedRangeChunks;
        int clientRenderDistChunks;
        int dimId = Integer.MIN_VALUE;
        int pcx;
        int pcz;
        int nextScanRing;
        int lastScanRange;
        final Set<Integer> knownEntityIds = new HashSet<Integer>();
        final Set<Long> scannedMcaChunks = new HashSet<Long>();
    }

    private static final class DimState {
        final Map<Integer, TrackedLive> liveById = new HashMap<Integer, TrackedLive>();
        final Set<Long> liveUuids = new HashSet<Long>(); // XOR hash cache for quick check
        final Map<Long, List<EntityDescriptor>> mcaChunks = new HashMap<Long, List<EntityDescriptor>>();
        final Map<Integer, EntityDescriptor> mcaByVirtualId = new HashMap<Integer, EntityDescriptor>();
        final Map<Long, EntityDescriptor> mcaByUuidHash = new HashMap<Long, EntityDescriptor>();
        final List<Integer> pendingRemoves = new ArrayList<Integer>();
        boolean cacheLoaded;
        boolean cacheDirty;
        boolean initialLiveScanned;
    }

    private final Map<Integer, DimState> dims = new HashMap<Integer, DimState>();
    private final Map<UUID, PlayerCaps> playersCaps = new HashMap<UUID, PlayerCaps>();

    private DhFarEntityTracker() {
    }

    private static long packChunkPos(int cx, int cz) {
        return (((long) cx) << 32) | (cz & 0xFFFFFFFFL);
    }

    private static long uuidKey(long most, long least) {
        return most ^ Long.rotateLeft(least, 17);
    }

    private static int computeVirtualEntityId(long uuidMost, long uuidLeast) {
        long h = uuidMost ^ (uuidLeast * 0x9E3779B97F4A7C15L);
        int id = (int) (h ^ (h >>> 32));
        if (id >= 0) {
            id = -(id + 2);
        }
        if (id == -1 || id == Integer.MIN_VALUE) {
            id = -2;
        }
        return id;
    }

    private DimState getDim(int dimId) {
        DimState st = dims.get(Integer.valueOf(dimId));
        if (st == null) {
            st = new DimState();
            dims.put(Integer.valueOf(dimId), st);
        }
        return st;
    }

    /**
     * クライアントからの Opt-in 能力通知を反映する。
     */
    public void updatePlayerCaps(EntityPlayerMP player, boolean enabled, int effectiveRangeChunks,
            int clientRenderDistChunks, boolean includeVehicles) {
        if (player == null) {
            return;
        }
        UUID uid = player.getUniqueID();
        PlayerCaps caps = playersCaps.get(uid);
        if (caps == null) {
            caps = new PlayerCaps();
            playersCaps.put(uid, caps);
        }
        boolean wasEnabled = caps.enabled;
        boolean wasIncludeVehicles = caps.includeVehicles;
        caps.enabled = enabled;
        caps.includeVehicles = enabled && includeVehicles;
        caps.requestedRangeChunks = Math.max(0, effectiveRangeChunks);
        caps.clientRenderDistChunks = Math.max(2, clientRenderDistChunks);
        if (!enabled) {
            caps.knownEntityIds.clear();
            caps.scannedMcaChunks.clear();
            caps.nextScanRing = 0;
        } else if (!wasEnabled || wasIncludeVehicles != caps.includeVehicles) {
            caps.knownEntityIds.clear();
            caps.nextScanRing = 0;
        }
    }

    @SubscribeEvent
    public void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.player != null) {
            playersCaps.remove(event.player.getUniqueID());
        }
    }

    @SubscribeEvent
    public void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.player != null) {
            PlayerCaps caps = playersCaps.get(event.player.getUniqueID());
            if (caps != null) {
                caps.knownEntityIds.clear();
                caps.scannedMcaChunks.clear();
                caps.dimId = Integer.MIN_VALUE;
                caps.nextScanRing = 0;
            }
        }
    }

    @SubscribeEvent
    public void onWorldLoad(WorldEvent.Load event) {
        if (event.world instanceof WorldServer && event.world.provider != null) {
            ensureCacheLoaded((WorldServer) event.world);
        }
    }

    @SubscribeEvent
    public void onWorldSave(WorldEvent.Save event) {
        if (event.world instanceof WorldServer && event.world.provider != null) {
            flushCacheIfDirty((WorldServer) event.world);
        }
    }

    @SubscribeEvent
    public void onWorldUnload(WorldEvent.Unload event) {
        if (event.world instanceof WorldServer && event.world.provider != null) {
            WorldServer ws = (WorldServer) event.world;
            flushCacheIfDirty(ws);
            dims.remove(Integer.valueOf(ws.provider.dimensionId));
        }
    }

    @SubscribeEvent
    public void onEntityJoinWorld(EntityJoinWorldEvent event) {
        if (event.world == null || event.world.isRemote || event.world.provider == null || event.entity == null) {
            return;
        }
        byte kind = resolveEntityKind(event.entity);
        if (kind < 0) {
            return;
        }
        int dimId = event.world.provider.dimensionId;
        DimState dim = getDim(dimId);
        TrackedLive tl = new TrackedLive(event.entity, kind);
        dim.liveById.put(Integer.valueOf(tl.entityId), tl);
        dim.liveUuids.add(Long.valueOf(uuidKey(tl.uuidMost, tl.uuidLeast)));

        // 同 UUID の .mca 仮想エントリがあれば実体へシームレス切替するため削除通知を積む
        EntityDescriptor oldMca = dim.mcaByUuidHash.remove(Long.valueOf(uuidKey(tl.uuidMost, tl.uuidLeast)));
        if (oldMca != null) {
            dim.mcaByVirtualId.remove(Integer.valueOf(oldMca.entityId));
            dim.pendingRemoves.add(Integer.valueOf(oldMca.entityId));
        }
    }

    @SubscribeEvent
    public void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.world instanceof WorldServer) || event.world.provider == null || event.getChunk() == null) {
            return;
        }
        Chunk chunk = event.getChunk();
        int dimId = event.world.provider.dimensionId;
        DimState dim = getDim(dimId);
        long key = packChunkPos(chunk.xPosition, chunk.zPosition);
        // ロードされたチャンクの古い .mca 記述子を除去し、実 Entity 側へ移行
        List<EntityDescriptor> old = dim.mcaChunks.remove(Long.valueOf(key));
        if (old != null && !old.isEmpty()) {
            for (int i = 0; i < old.size(); i++) {
                EntityDescriptor d = old.get(i);
                dim.mcaByVirtualId.remove(Integer.valueOf(d.entityId));
                dim.mcaByUuidHash.remove(Long.valueOf(uuidKey(d.uuidMost, d.uuidLeast)));
                dim.pendingRemoves.add(Integer.valueOf(d.entityId));
            }
            dim.cacheDirty = true;
        }
        // チャンク内既存 Entity の取りこぼし補完
        if (chunk.entityLists != null) {
            for (int i = 0; i < chunk.entityLists.length; i++) {
                @SuppressWarnings("rawtypes")
                List el = chunk.entityLists[i];
                if (el == null)
                    continue;
                for (int j = 0; j < el.size(); j++) {
                    Object o = el.get(j);
                    if (o instanceof Entity) {
                        Entity e = (Entity) o;
                        byte kind = resolveEntityKind(e);
                        if (kind >= 0 && !dim.liveById.containsKey(Integer.valueOf(e.getEntityId()))) {
                            TrackedLive tl = new TrackedLive(e, kind);
                            dim.liveById.put(Integer.valueOf(tl.entityId), tl);
                            dim.liveUuids.add(Long.valueOf(uuidKey(tl.uuidMost, tl.uuidLeast)));
                        }
                    }
                }
            }
        }
    }

    @SubscribeEvent
    public void onChunkSave(ChunkDataEvent.Save event) {
        if (!CrossTieConfig.farProxyEnabled) {
            return;
        }
        if (!(event.world instanceof WorldServer) || event.world.provider == null || event.getChunk() == null) {
            return;
        }
        Chunk chunk = event.getChunk();
        int dimId = event.world.provider.dimensionId;
        DimState dim = getDim(dimId);
        List<EntityDescriptor> list = null;
        if (chunk.entityLists != null) {
            for (int i = 0; i < chunk.entityLists.length; i++) {
                @SuppressWarnings("rawtypes")
                List el = chunk.entityLists[i];
                if (el == null)
                    continue;
                for (int j = 0; j < el.size(); j++) {
                    Object o = el.get(j);
                    if (o instanceof Entity) {
                        Entity e = (Entity) o;
                        if (e.isDead)
                            continue;
                        byte kind = resolveEntityKind(e);
                        if (kind < 0)
                            continue;
                        EntityDescriptor d = buildDescriptorFromLive(e, kind);
                        if (d != null) {
                            d.entityId = computeVirtualEntityId(d.uuidMost, d.uuidLeast);
                            d.flags |= MessageFarEntitySync.FLAG_FROM_MCA;
                            if (list == null) {
                                list = new ArrayList<EntityDescriptor>();
                            }
                            list.add(d);
                        }
                    }
                }
            }
        }
        long key = packChunkPos(chunk.xPosition, chunk.zPosition);
        if (list != null && !list.isEmpty()) {
            dim.mcaChunks.put(Long.valueOf(key), list);
            dim.cacheDirty = true;
        } else if (dim.mcaChunks.remove(Long.valueOf(key)) != null) {
            dim.cacheDirty = true;
        }
    }

    @SubscribeEvent
    public void onChunkUnload(ChunkEvent.Unload event) {
        if (!CrossTieConfig.farProxyEnabled) {
            return;
        }
        if (!(event.world instanceof WorldServer) || event.world.provider == null || event.getChunk() == null) {
            return;
        }
        Chunk chunk = event.getChunk();
        int dimId = event.world.provider.dimensionId;
        DimState dim = dims.get(Integer.valueOf(dimId));
        if (dim == null) {
            return;
        }
        // Forge 1.7.10 のチャンクアンロード時は Entity.isDead が false のまま loadedEntityList から外れるため、
        // ここで liveById / liveUuids から確実に除去し、未変更チャンク（ChunkDataEvent.Save 未発火）でも
        // 車止め・ATC・検知器・列車が消えないよう、その場で仮想記述子を生成して mcaChunks / mcaByVirtualId へ移行する
        List<EntityDescriptor> unloadedList = null;
        if (chunk.entityLists != null) {
            for (int i = 0; i < chunk.entityLists.length; i++) {
                @SuppressWarnings("rawtypes")
                List el = chunk.entityLists[i];
                if (el == null)
                    continue;
                for (int j = 0; j < el.size(); j++) {
                    Object o = el.get(j);
                    if (o instanceof Entity) {
                        Entity e = (Entity) o;
                        TrackedLive removed = dim.liveById.remove(Integer.valueOf(e.getEntityId()));
                        if (removed != null) {
                            dim.liveUuids.remove(Long.valueOf(uuidKey(removed.uuidMost, removed.uuidLeast)));
                            dim.pendingRemoves.add(Integer.valueOf(removed.entityId));
                        }
                        if (!e.isDead) {
                            byte kind = resolveEntityKind(e);
                            if (kind >= 0) {
                                EntityDescriptor d = buildDescriptorFromLive(e, kind);
                                if (d != null) {
                                    d.entityId = computeVirtualEntityId(d.uuidMost, d.uuidLeast);
                                    d.flags |= MessageFarEntitySync.FLAG_FROM_MCA;
                                    if (unloadedList == null) {
                                        unloadedList = new ArrayList<EntityDescriptor>();
                                    }
                                    unloadedList.add(d);
                                }
                            }
                        }
                    }
                }
            }
        }
        long key = packChunkPos(chunk.xPosition, chunk.zPosition);
        if (unloadedList != null && !unloadedList.isEmpty()) {
            dim.mcaChunks.put(Long.valueOf(key), unloadedList);
            dim.cacheDirty = true;
        }
        // アンロードされたチャンクの仮想エントリを mcaByVirtualId へ登録
        List<EntityDescriptor> saved = dim.mcaChunks.get(Long.valueOf(key));
        if (saved != null && !saved.isEmpty()) {
            for (int i = 0; i < saved.size(); i++) {
                EntityDescriptor d = saved.get(i);
                long uk = uuidKey(d.uuidMost, d.uuidLeast);
                if (!dim.liveUuids.contains(Long.valueOf(uk))) {
                    dim.mcaByVirtualId.put(Integer.valueOf(d.entityId), d);
                    dim.mcaByUuidHash.put(Long.valueOf(uk), d);
                }
            }
        }
    }

    /**
     * {@link FarTeIndex} の {@code scanUnloadedChunkNbt} から 1 行相乗りで呼ばれる。 二重 ZLIB
     * 解凍・二重ディスク I/O ゼロで未ロードチャンクの {@code Level.Entities} を抽出する。
     */
    public void onUnloadedLevelNbt(int dimId, int cx, int cz, NBTTagCompound level) {
        if (!CrossTieConfig.farProxyEnabled || level == null) {
            return;
        }
        extractMcaEntitiesFromLevel(dimId, cx, cz, level);
    }

    private void extractMcaEntitiesFromLevel(int dimId, int cx, int cz, NBTTagCompound level) {
        long key = packChunkPos(cx, cz);
        DimState dim = getDim(dimId);
        if (dim.mcaChunks.containsKey(Long.valueOf(key))) {
            return;
        }
        if (!level.hasKey("Entities", 9)) {
            dim.mcaChunks.put(Long.valueOf(key), java.util.Collections.<EntityDescriptor>emptyList());
            return;
        }
        ensureEntityIdMap();
        NBTTagList entities = level.getTagList("Entities", 10);
        int count = entities.tagCount();
        List<EntityDescriptor> list = null;
        for (int i = 0; i < count; i++) {
            NBTTagCompound nbt = entities.getCompoundTagAt(i);
            String idStr = nbt.getString("id");
            if (idStr == null || idStr.isEmpty()) {
                continue;
            }
            Byte kindObj = resolvedEntityIdToKind.get(idStr);
            if (kindObj == null) {
                continue;
            }
            EntityDescriptor d = buildDescriptorFromNbt(nbt, kindObj.byteValue());
            if (d != null) {
                if (list == null) {
                    list = new ArrayList<EntityDescriptor>();
                }
                list.add(d);
            }
        }
        if (list != null && !list.isEmpty()) {
            dim.mcaChunks.put(Long.valueOf(key), list);
            for (int i = 0; i < list.size(); i++) {
                EntityDescriptor d = list.get(i);
                long uk = uuidKey(d.uuidMost, d.uuidLeast);
                if (!dim.liveUuids.contains(Long.valueOf(uk))) {
                    dim.mcaByVirtualId.put(Integer.valueOf(d.entityId), d);
                    dim.mcaByUuidHash.put(Long.valueOf(uk), d);
                }
            }
            dim.cacheDirty = true;
        } else {
            dim.mcaChunks.put(Long.valueOf(key), java.util.Collections.<EntityDescriptor>emptyList());
        }
    }

    private static EntityDescriptor buildDescriptorFromNbt(NBTTagCompound nbt, byte kind) {
        try {
            long uuidMost = nbt.getLong("UUIDMost");
            long uuidLeast = nbt.getLong("UUIDLeast");
            if (uuidMost == 0L && uuidLeast == 0L) {
                return null;
            }
            EntityDescriptor d = new EntityDescriptor();
            d.entityId = computeVirtualEntityId(uuidMost, uuidLeast);
            d.uuidMost = uuidMost;
            d.uuidLeast = uuidLeast;
            d.kind = kind;
            d.flags = MessageFarEntitySync.FLAG_FROM_MCA;

            NBTTagList posList = nbt.getTagList("Pos", 6);
            if (posList.tagCount() >= 3) {
                d.x = posList.func_150309_d(0);
                d.y = posList.func_150309_d(1);
                d.z = posList.func_150309_d(2);
            }
            if (MessageFarEntitySync.isInstalledKind(kind) && nbt.hasKey("PositionX")) {
                d.x = nbt.getDouble("PositionX");
                d.y = nbt.getDouble("PositionY");
                d.z = nbt.getDouble("PositionZ");
            }
            NBTTagList rotList = nbt.getTagList("Rotation", 5);
            if (rotList.tagCount() >= 2) {
                d.yaw = rotList.func_150308_e(0);
                d.pitch = rotList.func_150308_e(1);
            }
            if (MessageFarEntitySync.isInstalledKind(kind) && nbt.hasKey("RotationYaw")) {
                d.yaw = nbt.getFloat("RotationYaw");
                d.pitch = nbt.getFloat("RotationPitch");
            }
            d.roll = nbt.getFloat("RotationRoll");
            d.packedLight = (byte) 0xF0; // 未ロードチャンクは屋外昼間既定 (sky=15, block=0)

            if (nbt.hasKey("trainName")) {
                d.modelName = nbt.getString("trainName");
            } else {
                d.modelName = nbt.getString("ModelName");
            }
            if (nbt.hasKey("State", 10)) {
                NBTTagCompound st = nbt.getCompoundTag("State");
                if (!st.hasNoTags()) {
                    d.stateNbt = (NBTTagCompound) st.copy();
                    d.flags |= MessageFarEntitySync.FLAG_HAS_STATE_NBT;
                }
            }

            if (MessageFarEntitySync.isTrainKind(kind)) {
                d.flags |= MessageFarEntitySync.FLAG_HAS_TRAIN;
                d.trainState = decodeBase64State(nbt.getString("byteArray"));
                d.cabDir = nbt.getByte("cabDir");
                if (nbt.hasKey("FormationEntry", 10)) {
                    NBTTagCompound fe = nbt.getCompoundTag("FormationEntry");
                    d.formationId = fe.getLong("FormationId");
                    d.entryId = fe.getByte("EntryPos");
                    d.entryDir = fe.getByte("EntryDir");
                    d.formationSize = (short) fe.getInteger("FormationSize");
                }
                d.bogie0Yaw = d.yaw;
                d.bogie1Yaw = d.yaw;
            } else if (MessageFarEntitySync.isCargoKind(kind)) {
                if (nbt.getBoolean("Independent")) {
                    d.flags |= MessageFarEntitySync.FLAG_INDEPENDENT;
                } else {
                    // 積載貨車は親車両がロード済みなら親と連動。未ロード時は絶対位置で表示
                    d.flags |= MessageFarEntitySync.FLAG_INDEPENDENT;
                }
                if (kind == MessageFarEntitySync.KIND_ARTILLERY) {
                    d.flags |= MessageFarEntitySync.FLAG_HAS_ARTILLERY;
                    d.barrelYaw = nbt.getFloat("barrelYaw");
                    d.barrelPitch = nbt.getFloat("barrelPitch");
                }
            }
            return d;
        } catch (Throwable ignored) {
            return null;
        }
    }

    // P1-11: 毎 Tick の Map 生成を回避する再利用フィールド（サーバーメインスレッド専用）
    private final Map<Integer, List<EntityDelta>> reusableDeltasByDim = new HashMap<Integer, List<EntityDelta>>();
    private final Map<Integer, List<Integer>> reusableRemovesByDim = new HashMap<Integer, List<Integer>>();

    public void clear() {
        dims.clear();
        playersCaps.clear();
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        // サーバー側は farProxyEnabled を全体スイッチとし、実処理はクライアント Opt-in 時のみ実行する
        // （Opt-in プレイヤーが 0 人の間は anyOptIn=false で 0 コスト即帰還）
        if (!CrossTieConfig.farProxyEnabled) {
            return;
        }
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null || server.getConfigurationManager() == null) {
            return;
        }
        @SuppressWarnings("unchecked")
        List<EntityPlayerMP> players = server.getConfigurationManager().playerEntityList;
        if (players == null || players.isEmpty()) {
            return;
        }

        // Opt-in プレイヤーが 1 人もいなければ処理コスト 0 で即帰還
        boolean anyOptIn = false;
        for (int i = 0; i < players.size(); i++) {
            EntityPlayerMP p = players.get(i);
            if (p != null) {
                PlayerCaps c = playersCaps.get(p.getUniqueID());
                if (c != null && c.enabled && c.requestedRangeChunks > 0) {
                    anyOptIn = true;
                    break;
                }
            }
        }
        if (!anyOptIn) {
            return;
        }

        long worldTime = server.getEntityWorld() != null ? server.getEntityWorld().getTotalWorldTime() : 0L;
        boolean poseTick = (worldTime % POSE_SYNC_INTERVAL_TICKS) == 0L;
        int serverViewDist = server.getConfigurationManager().getViewDistance();
        int cfgMaxRange = Math.max(CrossTieConfig.farProxyRangeChunks, 1);

        // 1. ディメンションごとのライブ Entity 状態更新 & 差分収集（Map 再利用）
        Map<Integer, List<EntityDelta>> deltasByDim = this.reusableDeltasByDim;
        Map<Integer, List<Integer>> removesByDim = this.reusableRemovesByDim;
        deltasByDim.clear();
        removesByDim.clear();

        for (Map.Entry<Integer, DimState> de : dims.entrySet()) {
            int dimId = de.getKey().intValue();
            DimState dim = de.getValue();
            if (!dim.pendingRemoves.isEmpty()) {
                removesByDim.put(Integer.valueOf(dimId), new ArrayList<Integer>(dim.pendingRemoves));
                dim.pendingRemoves.clear();
            }

            List<EntityDelta> deltaList = null;
            Iterator<Map.Entry<Integer, TrackedLive>> it = dim.liveById.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<Integer, TrackedLive> entry = it.next();
                TrackedLive tl = entry.getValue();
                Entity e = tl.entity;
                if (e == null || e.isDead || e.worldObj == null || e.worldObj.provider == null
                        || e.worldObj.provider.dimensionId != dimId) {
                    it.remove();
                    dim.liveUuids.remove(Long.valueOf(uuidKey(tl.uuidMost, tl.uuidLeast)));
                    List<Integer> rem = removesByDim.get(Integer.valueOf(dimId));
                    if (rem == null) {
                        rem = new ArrayList<Integer>();
                        removesByDim.put(Integer.valueOf(dimId), rem);
                    }
                    rem.add(Integer.valueOf(tl.entityId));
                    continue;
                }

                // 設置物エンティティは静的扱いで DELTA を送らない
                if (MessageFarEntitySync.isInstalledKind(tl.kind)) {
                    continue;
                }

                EntityDelta delta = collectLiveDelta(tl, poseTick);
                if (delta != null) {
                    if (deltaList == null) {
                        deltaList = new ArrayList<EntityDelta>();
                    }
                    deltaList.add(delta);
                }
            }
            if (deltaList != null && !deltaList.isEmpty()) {
                deltasByDim.put(Integer.valueOf(dimId), deltaList);
            }
        }

        // 2. 各 Opt-in プレイヤーへ撤去・新規 FULL・差分・未相乗り .mca 補完を送信
        for (int i = 0; i < players.size(); i++) {
            EntityPlayerMP player = players.get(i);
            if (player == null || !(player.worldObj instanceof WorldServer) || player.worldObj.provider == null) {
                continue;
            }
            PlayerCaps caps = playersCaps.get(player.getUniqueID());
            if (caps == null || !caps.enabled || caps.requestedRangeChunks <= 0) {
                continue;
            }
            WorldServer ws = (WorldServer) player.worldObj;
            int dimId = ws.provider.dimensionId;
            DimState dim = getDim(dimId);
            ensureCacheLoaded(ws);
            if (!dim.initialLiveScanned) {
                dim.initialLiveScanned = true;
                @SuppressWarnings("rawtypes")
                List loaded = ws.loadedEntityList;
                if (loaded != null) {
                    for (int li = 0; li < loaded.size(); li++) {
                        Object o = loaded.get(li);
                        if (o instanceof Entity) {
                            Entity le = (Entity) o;
                            if (le.isDead)
                                continue;
                            byte kind = resolveEntityKind(le);
                            if (kind >= 0 && !dim.liveById.containsKey(Integer.valueOf(le.getEntityId()))) {
                                TrackedLive tl = new TrackedLive(le, kind);
                                dim.liveById.put(Integer.valueOf(tl.entityId), tl);
                                dim.liveUuids.add(Long.valueOf(uuidKey(tl.uuidMost, tl.uuidLeast)));
                            }
                        }
                    }
                }
            }

            int maxRange = Math.min(caps.requestedRangeChunks, cfgMaxRange);
            double maxDist = (double) maxRange * 16.0D;
            double maxDistSq = maxDist * maxDist;
            // 専用サーバー view-distance とクライアント描画距離の小さい方から 3 チャンク手前を基準にする
            int innerChunks = Math.max(Math.min(serverViewDist, caps.clientRenderDistChunks) - 3, 1);
            double innerDistSq = (double) (innerChunks * 16) * (double) (innerChunks * 16);

            if (caps.dimId != dimId) {
                caps.dimId = dimId;
                caps.knownEntityIds.clear();
                caps.scannedMcaChunks.clear();
                caps.nextScanRing = 0;
            }

            // 未相乗り .mca チャンクの軽量補完（2ms/tick 予算）
            scanMissingMcaChunksForPlayer(ws, dim, player, caps, maxRange);

            // 撤去通知
            List<Integer> remList = removesByDim.get(Integer.valueOf(dimId));
            if (remList != null && !remList.isEmpty()) {
                MessageFarEntitySync remMsg = new MessageFarEntitySync(dimId);
                for (int r = 0; r < remList.size(); r++) {
                    Integer id = remList.get(r);
                    if (caps.knownEntityIds.remove(id)) {
                        remMsg.removes.add(id);
                    }
                }
                if (!remMsg.removes.isEmpty()) {
                    CrossTiePacketHandler.INSTANCE.sendTo(remMsg, player);
                }
            }

            // 範囲外離脱した knownEntityIds の整理と新規 FULL 送信（レート制限付き）
            int fullSent = 0;
            MessageFarEntitySync fullMsg = null;
            int fullEstBytes = 16;

            for (TrackedLive tl : dim.liveById.values()) {
                boolean isInstalled = MessageFarEntitySync.isInstalledKind(tl.kind);
                if (!caps.includeVehicles && !isInstalled) {
                    continue;
                }
                double dx = tl.entity.posX - player.posX;
                double dz = tl.entity.posZ - player.posZ;
                double distSq = dx * dx + dz * dz;
                Integer idObj = Integer.valueOf(tl.entityId);

                if (distSq > maxDistSq) {
                    if (caps.knownEntityIds.remove(idObj)) {
                        if (fullMsg == null)
                            fullMsg = new MessageFarEntitySync(dimId);
                        fullMsg.removes.add(idObj);
                    }
                    continue;
                }
                if (!caps.knownEntityIds.contains(idObj) && fullSent < MAX_FULL_PER_PLAYER_TICK) {
                    EntityDescriptor d = buildDescriptorFromLive(tl.entity, tl.kind);
                    if (d != null) {
                        int est = estimateDescriptorBytes(d);
                        if (fullMsg != null && (fullMsg.adds.size() >= MAX_FULL_PER_PACKET
                                || fullEstBytes + est > MAX_EST_BYTES_PER_PACKET)) {
                            CrossTiePacketHandler.INSTANCE.sendTo(fullMsg, player);
                            fullMsg = null;
                            fullEstBytes = 16;
                        }
                        if (fullMsg == null)
                            fullMsg = new MessageFarEntitySync(dimId);
                        fullMsg.adds.add(d);
                        fullEstBytes += est;
                        caps.knownEntityIds.add(idObj);
                        fullSent++;
                    }
                }
            }

            // .mca 仮想エンティティの新規 FULL 送信
            if (fullSent < MAX_FULL_PER_PLAYER_TICK && !dim.mcaByVirtualId.isEmpty()) {
                for (EntityDescriptor d : dim.mcaByVirtualId.values()) {
                    if (fullSent >= MAX_FULL_PER_PLAYER_TICK)
                        break;
                    if (!caps.includeVehicles && !MessageFarEntitySync.isInstalledKind(d.kind)) {
                        continue;
                    }
                    Integer idObj = Integer.valueOf(d.entityId);
                    double dx = d.x - player.posX;
                    double dz = d.z - player.posZ;
                    double distSq = dx * dx + dz * dz;
                    if (distSq > maxDistSq) {
                        if (caps.knownEntityIds.remove(idObj)) {
                            if (fullMsg == null)
                                fullMsg = new MessageFarEntitySync(dimId);
                            fullMsg.removes.add(idObj);
                        }
                        continue;
                    }
                    if (!caps.knownEntityIds.contains(idObj)) {
                        int est = estimateDescriptorBytes(d);
                        if (fullMsg != null && (fullMsg.adds.size() >= MAX_FULL_PER_PACKET
                                || fullEstBytes + est > MAX_EST_BYTES_PER_PACKET)) {
                            CrossTiePacketHandler.INSTANCE.sendTo(fullMsg, player);
                            fullMsg = null;
                            fullEstBytes = 16;
                        }
                        if (fullMsg == null)
                            fullMsg = new MessageFarEntitySync(dimId);
                        fullMsg.adds.add(d);
                        fullEstBytes += est;
                        caps.knownEntityIds.add(idObj);
                        fullSent++;
                    }
                }
            }

            if (fullMsg != null && (!fullMsg.adds.isEmpty() || !fullMsg.removes.isEmpty())) {
                CrossTiePacketHandler.INSTANCE.sendTo(fullMsg, player);
            }

            // DELTA バッチ送信（自動分割、設置物のみモードでは DELTA 送信不要）
            List<EntityDelta> dimDeltas = caps.includeVehicles ? deltasByDim.get(Integer.valueOf(dimId)) : null;
            if (dimDeltas != null && !dimDeltas.isEmpty()) {
                MessageFarEntityDelta dMsg = null;
                int dEst = 12;
                for (int k = 0; k < dimDeltas.size(); k++) {
                    EntityDelta ed = dimDeltas.get(k);
                    if (!caps.knownEntityIds.contains(Integer.valueOf(ed.entityId))) {
                        continue;
                    }
                    int est = estimateDeltaBytes(ed);
                    if (dMsg != null
                            && (dMsg.entries.size() >= MAX_DELTA_PER_PACKET || dEst + est > MAX_EST_BYTES_PER_PACKET)) {
                        CrossTiePacketHandler.INSTANCE.sendTo(dMsg, player);
                        dMsg = null;
                        dEst = 12;
                    }
                    if (dMsg == null)
                        dMsg = new MessageFarEntityDelta(dimId);
                    dMsg.entries.add(ed);
                    dEst += est;
                }
                if (dMsg != null && !dMsg.entries.isEmpty()) {
                    CrossTiePacketHandler.INSTANCE.sendTo(dMsg, player);
                }
            }
        }
    }

    private void scanMissingMcaChunksForPlayer(WorldServer ws, DimState dim, EntityPlayerMP player, PlayerCaps caps,
            int range) {
        int pcx = ((int) Math.floor(player.posX)) >> 4;
        int pcz = ((int) Math.floor(player.posZ)) >> 4;
        if (caps.pcx != pcx || caps.pcz != pcz) {
            caps.pcx = pcx;
            caps.pcz = pcz;
            caps.nextScanRing = 0;
            caps.lastScanRange = range;
        } else if (range != caps.lastScanRange) {
            if (range < caps.lastScanRange) {
                caps.nextScanRing = Math.min(caps.nextScanRing, range + 1);
            }
            caps.lastScanRange = range;
        }
        if (caps.nextScanRing > range) {
            return;
        }
        File saveDir = ws.getChunkSaveLocation();
        if (saveDir == null) {
            return;
        }
        int dimId = ws.provider.dimensionId;
        long startNs = System.nanoTime();
        for (int r = caps.nextScanRing; r <= range; r++) {
            if (System.nanoTime() - startNs >= MCA_SCAN_BUDGET_NS) {
                break;
            }
            boolean ringDone = true;
            if (r == 0) {
                scanOneMcaChunk(saveDir, dimId, dim, pcx, pcz);
                caps.nextScanRing = 1;
                continue;
            }
            for (int dx = -r; dx <= r; dx++) {
                if ((dx & 7) == 0 && System.nanoTime() - startNs >= MCA_SCAN_BUDGET_NS) {
                    ringDone = false;
                    break;
                }
                scanOneMcaChunk(saveDir, dimId, dim, pcx + dx, pcz - r);
                scanOneMcaChunk(saveDir, dimId, dim, pcx + dx, pcz + r);
            }
            if (ringDone) {
                for (int dz = -r + 1; dz <= r - 1; dz++) {
                    if ((dz & 7) == 0 && System.nanoTime() - startNs >= MCA_SCAN_BUDGET_NS) {
                        ringDone = false;
                        break;
                    }
                    scanOneMcaChunk(saveDir, dimId, dim, pcx - r, pcz + dz);
                    scanOneMcaChunk(saveDir, dimId, dim, pcx + r, pcz + dz);
                }
            }
            if (ringDone) {
                caps.nextScanRing = r + 1;
            } else {
                break;
            }
        }
    }

    private void scanOneMcaChunk(File saveDir, int dimId, DimState dim, int cx, int cz) {
        long key = packChunkPos(cx, cz);
        if (dim.mcaChunks.containsKey(Long.valueOf(key))) {
            return;
        }
        try {
            RegionFile region = RegionFileCache.createOrLoadRegionFile(saveDir, cx, cz);
            if (region == null) {
                dim.mcaChunks.put(Long.valueOf(key), java.util.Collections.<EntityDescriptor>emptyList());
                return;
            }
            DataInputStream dis = region.getChunkDataInputStream(cx & 31, cz & 31);
            if (dis == null) {
                dim.mcaChunks.put(Long.valueOf(key), java.util.Collections.<EntityDescriptor>emptyList());
                return;
            }
            NBTTagCompound root;
            try {
                root = CompressedStreamTools.read(dis);
            } finally {
                dis.close();
            }
            if (root != null && root.hasKey("Level", 10)) {
                extractMcaEntitiesFromLevel(dimId, cx, cz, root.getCompoundTag("Level"));
            } else {
                dim.mcaChunks.put(Long.valueOf(key), java.util.Collections.<EntityDescriptor>emptyList());
            }
        } catch (Throwable ignored) {
            dim.mcaChunks.put(Long.valueOf(key), java.util.Collections.<EntityDescriptor>emptyList());
        }
    }

    private static EntityDelta collectLiveDelta(TrackedLive tl, boolean poseTick) {
        Entity e = tl.entity;
        int mask = 0;

        float roll = 0.0F;
        float speed = 0.0F;
        String modelName = "";
        NBTTagCompound stateNbt = null;
        if (e instanceof EntityVehicleBase) {
            EntityVehicleBase<?> v = (EntityVehicleBase<?>) e;
            roll = v.getRoll();
            speed = v.getSpeed();
            modelName = safeString(v.getModelName());
            try {
                NBTTagCompound st = v.getResourceState().writeToNBT();
                if (st != null && !st.hasNoTags()) {
                    stateNbt = st;
                }
            } catch (Throwable ignored) {
            }
        } else if (e instanceof EntityCargoWithModel) {
            EntityCargoWithModel<?> c = (EntityCargoWithModel<?>) e;
            modelName = safeString(c.getModelName());
            try {
                NBTTagCompound st = c.getResourceState().writeToNBT();
                if (st != null && !st.hasNoTags()) {
                    stateNbt = st;
                }
            } catch (Throwable ignored) {
            }
        }

        double dx = e.posX - tl.lastX;
        double dy = e.posY - tl.lastY;
        double dz = e.posZ - tl.lastZ;
        boolean poseChanged = !tl.initialized || (dx * dx + dy * dy + dz * dz) > MIN_POSE_DIFF_SQ
                || Math.abs(e.rotationYaw - tl.lastYaw) > MIN_ANGLE_DIFF
                || Math.abs(e.rotationPitch - tl.lastPitch) > MIN_ANGLE_DIFF
                || Math.abs(roll - tl.lastRoll) > MIN_ANGLE_DIFF || Math.abs(speed - tl.lastSpeed) > MIN_SPEED_DIFF;
        if (poseChanged) {
            tl.poseDirty = true;
        }
        if (tl.poseDirty && (poseTick || !tl.initialized)) {
            mask |= MessageFarEntityDelta.DELTA_POSE;
        }

        byte light = samplePackedLight(e);
        if (!tl.initialized || light != tl.lastLight) {
            mask |= MessageFarEntityDelta.DELTA_LIGHT;
        }
        if (!tl.initialized || !modelName.equals(tl.lastModelName)) {
            mask |= MessageFarEntityDelta.DELTA_MODEL;
        }

        long stateHash = computeNbtHash(stateNbt);
        boolean hasNbt = (stateNbt != null);
        if (!tl.initialized || hasNbt != tl.hasStateNbt || (hasNbt && stateHash != tl.lastStateNbtHash)) {
            mask |= MessageFarEntityDelta.DELTA_STATE_NBT;
        }

        byte[] trainState = null;
        byte cabDir = 0;
        long formId = 0L;
        byte entryId = 0;
        byte entryDir = 0;
        short formSize = 0;
        short b0y = 0, b0p = 0, b0r = 0, b1y = 0, b1p = 0, b1r = 0;

        if (e instanceof EntityTrainBase) {
            EntityTrainBase t = (EntityTrainBase) e;
            String b64 = t.getDataWatcher().getWatchableObjectString(24);
            trainState = decodeBase64State(b64);
            cabDir = t.getCabDirection();
            if (!tl.initialized || tl.lastTrainState == null || !Arrays.equals(trainState, tl.lastTrainState)
                    || cabDir != tl.lastCabDir) {
                mask |= MessageFarEntityDelta.DELTA_TRAIN_STATE;
            }
            Formation f = t.getFormation();
            if (f != null) {
                formId = f.id;
                formSize = (short) f.size();
                FormationEntry fe = f.getEntry(t);
                if (fe != null) {
                    entryId = fe.entryId;
                    entryDir = fe.dir;
                }
            }
            if (!tl.initialized || formId != tl.lastFormationId || entryId != tl.lastEntryId
                    || entryDir != tl.lastEntryDir || formSize != tl.lastFormationSize) {
                mask |= MessageFarEntityDelta.DELTA_FORMATION;
            }
            EntityBogie b0 = t.getBogie(0);
            EntityBogie b1 = t.getBogie(1);
            b0y = MessageFarEntityDelta.packAngle(b0 != null ? b0.rotationYaw : t.rotationYaw);
            b0p = MessageFarEntityDelta.packAngle(b0 != null ? b0.rotationPitch : t.rotationPitch);
            b0r = MessageFarEntityDelta.packAngle(b0 != null ? b0.rotationRoll : t.rotationRoll);
            b1y = MessageFarEntityDelta.packAngle(b1 != null ? b1.rotationYaw : t.rotationYaw);
            b1p = MessageFarEntityDelta.packAngle(b1 != null ? b1.rotationPitch : -t.rotationPitch);
            b1r = MessageFarEntityDelta.packAngle(b1 != null ? b1.rotationRoll : t.rotationRoll);
            boolean bogieChanged = !tl.initialized || b0y != tl.lastB0Yaw || b0p != tl.lastB0Pitch
                    || b0r != tl.lastB0Roll || b1y != tl.lastB1Yaw || b1p != tl.lastB1Pitch || b1r != tl.lastB1Roll;
            if (bogieChanged && (poseTick || !tl.initialized)) {
                mask |= MessageFarEntityDelta.DELTA_BOGIE_ROT;
            }
        }

        float byaw = 0.0F, bpitch = 0.0F;
        if (e instanceof EntityArtillery) {
            EntityArtillery art = (EntityArtillery) e;
            byaw = art.getBarrelYaw();
            bpitch = art.getBarrelPitch();
            if (!tl.initialized || Math.abs(byaw - tl.lastBarrelYaw) > 0.1F
                    || Math.abs(bpitch - tl.lastBarrelPitch) > 0.1F) {
                mask |= MessageFarEntityDelta.DELTA_ARTILLERY;
            }
        }

        if (mask == 0) {
            return null;
        }

        EntityDelta d = new EntityDelta();
        d.entityId = tl.entityId;
        d.mask = (byte) mask;
        if ((mask & MessageFarEntityDelta.DELTA_POSE) != 0) {
            d.x = e.posX;
            d.y = e.posY;
            d.z = e.posZ;
            d.yaw = e.rotationYaw;
            d.pitch = e.rotationPitch;
            d.roll = roll;
            d.speed = speed;
            tl.lastX = e.posX;
            tl.lastY = e.posY;
            tl.lastZ = e.posZ;
            tl.lastYaw = e.rotationYaw;
            tl.lastPitch = e.rotationPitch;
            tl.lastRoll = roll;
            tl.lastSpeed = speed;
            tl.poseDirty = false;
        }
        if ((mask & MessageFarEntityDelta.DELTA_TRAIN_STATE) != 0) {
            d.trainState = trainState;
            d.cabDir = cabDir;
            tl.lastTrainState = trainState;
            tl.lastCabDir = cabDir;
        }
        if ((mask & MessageFarEntityDelta.DELTA_FORMATION) != 0) {
            d.formationId = formId;
            d.entryId = entryId;
            d.entryDir = entryDir;
            d.formationSize = formSize;
            tl.lastFormationId = formId;
            tl.lastEntryId = entryId;
            tl.lastEntryDir = entryDir;
            tl.lastFormationSize = formSize;
        }
        if ((mask & MessageFarEntityDelta.DELTA_MODEL) != 0) {
            d.modelName = modelName;
            tl.lastModelName = modelName;
        }
        if ((mask & MessageFarEntityDelta.DELTA_STATE_NBT) != 0) {
            d.stateNbt = stateNbt;
            tl.hasStateNbt = hasNbt;
            tl.lastStateNbtHash = stateHash;
            tl.lastStateNbt = stateNbt;
        }
        if ((mask & MessageFarEntityDelta.DELTA_LIGHT) != 0) {
            d.packedLight = light;
            tl.lastLight = light;
        }
        if ((mask & MessageFarEntityDelta.DELTA_BOGIE_ROT) != 0) {
            d.bogie0Yaw = b0y;
            d.bogie0Pitch = b0p;
            d.bogie0Roll = b0r;
            d.bogie1Yaw = b1y;
            d.bogie1Pitch = b1p;
            d.bogie1Roll = b1r;
            tl.lastB0Yaw = b0y;
            tl.lastB0Pitch = b0p;
            tl.lastB0Roll = b0r;
            tl.lastB1Yaw = b1y;
            tl.lastB1Pitch = b1p;
            tl.lastB1Roll = b1r;
        }
        if ((mask & MessageFarEntityDelta.DELTA_ARTILLERY) != 0) {
            d.barrelYaw = byaw;
            d.barrelPitch = bpitch;
            tl.lastBarrelYaw = byaw;
            tl.lastBarrelPitch = bpitch;
        }
        tl.initialized = true;
        return d;
    }

    private static EntityDescriptor buildDescriptorFromLive(Entity e, byte kind) {
        try {
            EntityDescriptor d = new EntityDescriptor();
            d.entityId = e.getEntityId();
            UUID uuid = e.getUniqueID();
            d.uuidMost = (uuid != null) ? uuid.getMostSignificantBits() : 0L;
            d.uuidLeast = (uuid != null) ? uuid.getLeastSignificantBits() : 0L;
            d.kind = kind;
            d.x = e.posX;
            d.y = e.posY;
            d.z = e.posZ;
            d.yaw = e.rotationYaw;
            d.pitch = e.rotationPitch;
            d.packedLight = samplePackedLight(e);

            if (e instanceof EntityVehicleBase) {
                EntityVehicleBase<?> v = (EntityVehicleBase<?>) e;
                d.roll = v.getRoll();
                d.speed = v.getSpeed();
                d.modelName = safeString(v.getModelName());
                try {
                    NBTTagCompound st = v.getResourceState().writeToNBT();
                    if (st != null && !st.hasNoTags()) {
                        d.stateNbt = st;
                        d.flags |= MessageFarEntitySync.FLAG_HAS_STATE_NBT;
                    }
                } catch (Throwable ignored) {
                }
            } else if (e instanceof EntityInstalledObject) {
                EntityInstalledObject io = (EntityInstalledObject) e;
                d.roll = io.rotationRoll;
                d.modelName = safeString(io.getModelName());
                try {
                    NBTTagCompound st = io.getResourceState().writeToNBT();
                    if (st != null && !st.hasNoTags()) {
                        d.stateNbt = st;
                        d.flags |= MessageFarEntitySync.FLAG_HAS_STATE_NBT;
                    }
                } catch (Throwable ignored) {
                }
            } else if (e instanceof EntityCargo) {
                EntityCargo c = (EntityCargo) e;
                d.flags |= MessageFarEntitySync.FLAG_HAS_CARGO;
                EntityVehicleBase<?> parent = c.getVehicle();
                if (parent != null) {
                    d.parentEntityId = parent.getEntityId();
                } else {
                    d.flags |= MessageFarEntitySync.FLAG_INDEPENDENT;
                }
                try {
                    Vec3 pv = Vec3.createVectorHelper(c.getDataWatcher().getWatchableObjectFloat(21),
                            c.getDataWatcher().getWatchableObjectFloat(22),
                            c.getDataWatcher().getWatchableObjectFloat(23));
                    d.partX = (float) pv.xCoord;
                    d.partY = (float) pv.yCoord;
                    d.partZ = (float) pv.zCoord;
                    d.cargoId = c.getDataWatcher().getWatchableObjectByte(24);
                } catch (Throwable ignored) {
                }
                if (c instanceof EntityCargoWithModel) {
                    EntityCargoWithModel<?> cm = (EntityCargoWithModel<?>) c;
                    d.modelName = safeString(cm.getModelName());
                    try {
                        NBTTagCompound st = cm.getResourceState().writeToNBT();
                        if (st != null && !st.hasNoTags()) {
                            d.stateNbt = st;
                            d.flags |= MessageFarEntitySync.FLAG_HAS_STATE_NBT;
                        }
                    } catch (Throwable ignored) {
                    }
                }
                if (c instanceof EntityArtillery) {
                    d.flags |= MessageFarEntitySync.FLAG_HAS_ARTILLERY;
                    d.barrelYaw = ((EntityArtillery) c).getBarrelYaw();
                    d.barrelPitch = ((EntityArtillery) c).getBarrelPitch();
                }
            }

            if (e instanceof EntityTrainBase) {
                EntityTrainBase t = (EntityTrainBase) e;
                d.flags |= MessageFarEntitySync.FLAG_HAS_TRAIN;
                d.trainState = decodeBase64State(t.getDataWatcher().getWatchableObjectString(24));
                d.cabDir = t.getCabDirection();
                Formation f = t.getFormation();
                if (f != null) {
                    d.formationId = f.id;
                    d.formationSize = (short) f.size();
                    FormationEntry fe = f.getEntry(t);
                    if (fe != null) {
                        d.entryId = fe.entryId;
                        d.entryDir = fe.dir;
                    }
                }
                EntityBogie b0 = t.getBogie(0);
                EntityBogie b1 = t.getBogie(1);
                d.bogie0Yaw = (b0 != null) ? b0.rotationYaw : t.rotationYaw;
                d.bogie0Pitch = (b0 != null) ? b0.rotationPitch : t.rotationPitch;
                d.bogie0Roll = (b0 != null) ? b0.rotationRoll : t.rotationRoll;
                d.bogie1Yaw = (b1 != null) ? b1.rotationYaw : t.rotationYaw;
                d.bogie1Pitch = (b1 != null) ? b1.rotationPitch : -t.rotationPitch;
                d.bogie1Roll = (b1 != null) ? b1.rotationRoll : t.rotationRoll;
            }
            return d;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static byte samplePackedLight(Entity e) {
        World w = e.worldObj;
        if (w == null) {
            return (byte) 0xF0;
        }
        int x = MathHelper.floor_double(e.posX);
        int y1 = MathHelper.floor_double(e.posY + 1.0D);
        int z = MathHelper.floor_double(e.posZ);
        if (y1 < 0)
            y1 = 0;
        if (y1 > 255)
            y1 = 255;
        if (!w.blockExists(x, y1, z)) {
            return (byte) 0xF0;
        }
        int sky = w.getSavedLightValue(EnumSkyBlock.Sky, x, y1, z) & 0xF;
        int blk = w.getSavedLightValue(EnumSkyBlock.Block, x, y1, z) & 0xF;
        // 列車床下がレール・ホーム等に重なって 0 になるのを防ぐため、車体上部 (+2) との最大値を採用
        int y2 = Math.min(y1 + 1, 255);
        int sky2 = w.getSavedLightValue(EnumSkyBlock.Sky, x, y2, z) & 0xF;
        int blk2 = w.getSavedLightValue(EnumSkyBlock.Block, x, y2, z) & 0xF;
        if (sky2 > sky)
            sky = sky2;
        if (blk2 > blk)
            blk = blk2;
        return (byte) ((sky << 4) | blk);
    }

    private static byte[] decodeBase64State(String b64) {
        if (b64 == null || b64.isEmpty()) {
            return new byte[16];
        }
        try {
            byte[] decoded = Base64.decodeBase64(b64);
            if (decoded == null || decoded.length == 0) {
                return new byte[16];
            }
            if (decoded.length >= 16) {
                return decoded;
            }
            byte[] padded = new byte[16];
            System.arraycopy(decoded, 0, padded, 0, decoded.length);
            return padded;
        } catch (Throwable ignored) {
            return new byte[16];
        }
    }

    private static long computeNbtHash(NBTTagCompound nbt) {
        if (nbt == null) {
            return 0L;
        }
        String s = nbt.toString();
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < s.length(); i++) {
            h ^= s.charAt(i);
            h *= 0x100000001b3L;
        }
        return h;
    }

    private static String safeString(String s) {
        return s != null ? s : "";
    }

    private static int estimateDescriptorBytes(EntityDescriptor d) {
        int b = 80 + (d.modelName != null ? d.modelName.length() * 2 : 0);
        if ((d.flags & MessageFarEntitySync.FLAG_HAS_TRAIN) != 0)
            b += 60;
        if ((d.flags & MessageFarEntitySync.FLAG_HAS_CARGO) != 0)
            b += 20;
        if ((d.flags & MessageFarEntitySync.FLAG_HAS_STATE_NBT) != 0 && d.stateNbt != null) {
            b += Math.min(2048, d.stateNbt.toString().length() * 2);
        }
        return b;
    }

    private static int estimateDeltaBytes(EntityDelta d) {
        int m = d.mask & 0xFF;
        int b = 8;
        if ((m & MessageFarEntityDelta.DELTA_POSE) != 0)
            b += 34;
        if ((m & MessageFarEntityDelta.DELTA_TRAIN_STATE) != 0)
            b += 17;
        if ((m & MessageFarEntityDelta.DELTA_FORMATION) != 0)
            b += 12;
        if ((m & MessageFarEntityDelta.DELTA_MODEL) != 0 && d.modelName != null)
            b += 4 + d.modelName.length() * 2;
        if ((m & MessageFarEntityDelta.DELTA_STATE_NBT) != 0 && d.stateNbt != null) {
            b += Math.min(2048, d.stateNbt.toString().length() * 2);
        }
        if ((m & MessageFarEntityDelta.DELTA_LIGHT) != 0)
            b += 1;
        if ((m & MessageFarEntityDelta.DELTA_BOGIE_ROT) != 0)
            b += 12;
        if ((m & MessageFarEntityDelta.DELTA_ARTILLERY) != 0)
            b += 8;
        return b;
    }

    // ---- 永続キャッシュ (.gz + CRC32 + アトミック置換) ----

    private static File getCacheFile(WorldServer ws) {
        File saveDir = ws.getChunkSaveLocation();
        if (saveDir == null || ws.provider == null) {
            return null;
        }
        return new File(new File(saveDir, "data"), "crosstie_dh_entities_dim" + ws.provider.dimensionId + ".gz");
    }

    private void ensureCacheLoaded(WorldServer ws) {
        if (ws == null || ws.provider == null) {
            return;
        }
        int dimId = ws.provider.dimensionId;
        DimState dim = getDim(dimId);
        if (dim.cacheLoaded) {
            return;
        }
        dim.cacheLoaded = true;
        File file = getCacheFile(ws);
        if (file == null || !file.isFile()) {
            return;
        }
        DataInputStream in = null;
        try {
            in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(new FileInputStream(file))));
            int magic = in.readInt();
            byte ver = in.readByte();
            if (magic != CACHE_MAGIC || ver != CACHE_VERSION) {
                return;
            }
            int chunkCount = in.readInt();
            for (int c = 0; c < chunkCount; c++) {
                long chunkKey = in.readLong();
                int count = in.readInt();
                if (count <= 0) {
                    dim.mcaChunks.put(Long.valueOf(chunkKey), java.util.Collections.<EntityDescriptor>emptyList());
                    continue;
                }
                List<EntityDescriptor> list = new ArrayList<EntityDescriptor>(count);
                for (int i = 0; i < count; i++) {
                    EntityDescriptor d = readDescriptorFromCache(in);
                    list.add(d);
                    long uk = uuidKey(d.uuidMost, d.uuidLeast);
                    if (!dim.liveUuids.contains(Long.valueOf(uk))) {
                        dim.mcaByVirtualId.put(Integer.valueOf(d.entityId), d);
                        dim.mcaByUuidHash.put(Long.valueOf(uk), d);
                    }
                }
                dim.mcaChunks.put(Long.valueOf(chunkKey), list);
            }
        } catch (Throwable t) {
            CrossTie.LOGGER.warn("[CrossTie-DH-Entity] Failed to load entity cache {}: {}", file.getName(),
                    t.toString());
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private void flushCacheIfDirty(WorldServer ws) {
        if (ws == null || ws.provider == null) {
            return;
        }
        final DimState dim = dims.get(Integer.valueOf(ws.provider.dimensionId));
        if (dim == null || !dim.cacheDirty) {
            return;
        }
        dim.cacheDirty = false;
        final File file = getCacheFile(ws);
        if (file == null) {
            return;
        }
        final Map<Long, List<EntityDescriptor>> snapshot = new HashMap<Long, List<EntityDescriptor>>();
        for (Map.Entry<Long, List<EntityDescriptor>> e : dim.mcaChunks.entrySet()) {
            if (e.getValue() != null && !e.getValue().isEmpty()) {
                snapshot.put(e.getKey(), new ArrayList<EntityDescriptor>(e.getValue()));
            }
        }
        CACHE_IO.submit(new Runnable() {
            @Override
            public void run() {
                File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
                try {
                    File parent = file.getParentFile();
                    if (parent != null && !parent.exists()) {
                        parent.mkdirs();
                    }
                    DataOutputStream out = new DataOutputStream(
                            new BufferedOutputStream(new GZIPOutputStream(new FileOutputStream(tmp))));
                    try {
                        out.writeInt(CACHE_MAGIC);
                        out.writeByte(CACHE_VERSION);
                        out.writeInt(snapshot.size());
                        for (Map.Entry<Long, List<EntityDescriptor>> e : snapshot.entrySet()) {
                            out.writeLong(e.getKey().longValue());
                            List<EntityDescriptor> list = e.getValue();
                            out.writeInt(list.size());
                            for (int i = 0; i < list.size(); i++) {
                                writeDescriptorToCache(out, list.get(i));
                            }
                        }
                    } finally {
                        out.close();
                    }
                    Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.ATOMIC_MOVE);
                } catch (Throwable ignored) {
                    try {
                        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    } catch (Throwable ignored2) {
                    }
                }
            }
        });
    }

    private static void writeDescriptorToCache(DataOutputStream out, EntityDescriptor d) throws java.io.IOException {
        out.writeInt(d.entityId);
        out.writeLong(d.uuidMost);
        out.writeLong(d.uuidLeast);
        out.writeByte(d.kind);
        out.writeByte(d.flags);
        out.writeUTF(d.modelName != null ? d.modelName : "");
        out.writeDouble(d.x);
        out.writeDouble(d.y);
        out.writeDouble(d.z);
        out.writeFloat(d.yaw);
        out.writeFloat(d.pitch);
        out.writeFloat(d.roll);
        out.writeFloat(d.speed);
        out.writeByte(d.packedLight);
        int f = d.flags & 0xFF;
        if ((f & MessageFarEntitySync.FLAG_HAS_TRAIN) != 0) {
            byte[] st = d.trainState;
            if (st == null || st.length < 16) {
                byte[] padded = new byte[16];
                if (st != null)
                    System.arraycopy(st, 0, padded, 0, st.length);
                out.write(padded);
            } else {
                out.write(st, 0, 16);
            }
            out.writeByte(d.cabDir);
            out.writeLong(d.formationId);
            out.writeByte(d.entryId);
            out.writeByte(d.entryDir);
            out.writeShort(d.formationSize);
            out.writeFloat(d.bogie0Yaw);
            out.writeFloat(d.bogie0Pitch);
            out.writeFloat(d.bogie0Roll);
            out.writeFloat(d.bogie1Yaw);
            out.writeFloat(d.bogie1Pitch);
            out.writeFloat(d.bogie1Roll);
        }
        if ((f & MessageFarEntitySync.FLAG_HAS_CARGO) != 0) {
            out.writeInt(d.parentEntityId);
            out.writeFloat(d.partX);
            out.writeFloat(d.partY);
            out.writeFloat(d.partZ);
            out.writeByte(d.cargoId);
        }
        if ((f & MessageFarEntitySync.FLAG_HAS_ARTILLERY) != 0) {
            out.writeFloat(d.barrelYaw);
            out.writeFloat(d.barrelPitch);
        }
        if ((f & MessageFarEntitySync.FLAG_HAS_STATE_NBT) != 0 && d.stateNbt != null) {
            byte[] compressed = CompressedStreamTools.compress(d.stateNbt);
            out.writeInt(compressed.length);
            out.write(compressed);
        } else if ((f & MessageFarEntitySync.FLAG_HAS_STATE_NBT) != 0) {
            out.writeInt(0);
        }
    }

    private static EntityDescriptor readDescriptorFromCache(DataInputStream in) throws java.io.IOException {
        EntityDescriptor d = new EntityDescriptor();
        d.entityId = in.readInt();
        d.uuidMost = in.readLong();
        d.uuidLeast = in.readLong();
        d.kind = in.readByte();
        d.flags = in.readByte();
        d.modelName = in.readUTF();
        d.x = in.readDouble();
        d.y = in.readDouble();
        d.z = in.readDouble();
        d.yaw = in.readFloat();
        d.pitch = in.readFloat();
        d.roll = in.readFloat();
        d.speed = in.readFloat();
        d.packedLight = in.readByte();
        int f = d.flags & 0xFF;
        if ((f & MessageFarEntitySync.FLAG_HAS_TRAIN) != 0) {
            d.trainState = new byte[16];
            in.readFully(d.trainState);
            d.cabDir = in.readByte();
            d.formationId = in.readLong();
            d.entryId = in.readByte();
            d.entryDir = in.readByte();
            d.formationSize = in.readShort();
            d.bogie0Yaw = in.readFloat();
            d.bogie0Pitch = in.readFloat();
            d.bogie0Roll = in.readFloat();
            d.bogie1Yaw = in.readFloat();
            d.bogie1Pitch = in.readFloat();
            d.bogie1Roll = in.readFloat();
        }
        if ((f & MessageFarEntitySync.FLAG_HAS_CARGO) != 0) {
            d.parentEntityId = in.readInt();
            d.partX = in.readFloat();
            d.partY = in.readFloat();
            d.partZ = in.readFloat();
            d.cargoId = in.readByte();
        }
        if ((f & MessageFarEntitySync.FLAG_HAS_ARTILLERY) != 0) {
            d.barrelYaw = in.readFloat();
            d.barrelPitch = in.readFloat();
        }
        if ((f & MessageFarEntitySync.FLAG_HAS_STATE_NBT) != 0) {
            int len = in.readInt();
            if (len > 0) {
                byte[] buf = new byte[len];
                in.readFully(buf);
                d.stateNbt = CompressedStreamTools.func_152457_a(buf, new net.minecraft.nbt.NBTSizeTracker(2097152L));
            }
        }
        return d;
    }
}
