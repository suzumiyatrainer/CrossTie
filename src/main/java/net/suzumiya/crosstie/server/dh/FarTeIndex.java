package net.suzumiya.crosstie.server.dh;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import jp.ngt.rtm.block.tileentity.TileEntityConverterCore;
import jp.ngt.rtm.block.tileentity.TileEntityCrossingGate;
import jp.ngt.rtm.block.tileentity.TileEntityFlag;
import jp.ngt.rtm.block.tileentity.TileEntityFluorescent;
import jp.ngt.rtm.block.tileentity.TileEntityLight;
import jp.ngt.rtm.block.tileentity.TileEntityMachineBase;
import jp.ngt.rtm.block.tileentity.TileEntityOrnament;
import jp.ngt.rtm.block.tileentity.TileEntityPaint;
import jp.ngt.rtm.block.tileentity.TileEntityPoint;
import jp.ngt.rtm.block.tileentity.TileEntityRailroadSign;
import jp.ngt.rtm.block.tileentity.TileEntitySignBoard;
import jp.ngt.rtm.block.tileentity.TileEntityTurnstile;
import jp.ngt.rtm.electric.TileEntityConnectorBase;
import jp.ngt.rtm.electric.TileEntityElectricalWiring;
import jp.ngt.rtm.electric.TileEntityInsulator;
import jp.ngt.rtm.electric.TileEntitySignal;
import jp.ngt.rtm.rail.TileEntityLargeRailCore;
import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityCommandBlock;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.RegionFile;
import net.minecraft.world.chunk.storage.RegionFileCache;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.event.world.ChunkDataEvent;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.client.dh.DhWorldReadSetHook;
import net.suzumiya.crosstie.client.dh.DhWorldReadSetHook.BlockSnapshot;
import net.suzumiya.crosstie.dh.DhPersistentCacheIO;
import net.suzumiya.crosstie.dh.DhPersistentCacheIO.ServerCacheData;
import net.suzumiya.crosstie.network.CrossTiePacketHandler;
import net.suzumiya.crosstie.network.dh.MessageFarTeStateDelta;
import net.suzumiya.crosstie.network.dh.MessageFarTeStateDelta.SignalDelta;
import net.suzumiya.crosstie.network.dh.MessageFarTeStateDelta.SnapshotDelta;
import net.suzumiya.crosstie.network.dh.MessageFarTeSync;
import net.suzumiya.crosstie.network.dh.MessageFarTeSync.FarTeDescriptor;

import java.io.DataInputStream;
import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * サーバー側で RTM TileEntity の遠景プロキシ記述子をチャンク単位でインデックス化し、
 * プレイヤー周囲 {@code farProxyRangeChunks} 以内のチャンクをログイン直後から差分送信するマネージャ。
 *
 * <p>ロード済みチャンクだけでなく、未ロードの {@code .mca} リージョンファイルからも
 * チャンクをワールドへロードせずに {@code Level.TileEntities} NBT のみを軽量抽出するため、
 * プレイヤーがログインした直後（DH の LOD ロードと同時）に未訪問エリアのレールやホームドア等も
 * 即座にクライアントへ同期・描画できる。</p>
 */
public final class FarTeIndex {

    public static final FarTeIndex INSTANCE = new FarTeIndex();

    private static final int TICK_INTERVAL = 1;
    private static final int MAX_CHUNKS_PER_PLAYER_TICK = 32;
    /** 1 tick あたりの未ロード .mca スキャン時間予算 (8ms) — 160m 以遠も確実に同期完了させる */
    private static final long SCAN_BUDGET_NS = 8_000_000L;
    /** クライアント側のワールド・モデルパック初期化待ち猶予 (40 ticks = 2秒) */
    private static final int LOGIN_GRACE_TICKS = 40;

    /** dimId -> (packedChunkPos -> descriptors; empty list means scanned & no RTM TE) */
    private final Map<Integer, Map<Long, List<FarTeDescriptor>>> indexByDim =
            new HashMap<Integer, Map<Long, List<FarTeDescriptor>>>();

    /** playerUUID -> (dimId -> sent packedChunkPos set) */
    private final Map<UUID, Map<Integer, Set<Long>>> sentByPlayer =
            new HashMap<UUID, Map<Integer, Set<Long>>>();

    /** playerUUID -> remaining grace ticks before starting far TE sync */
    private final Map<UUID, Integer> graceTicksByPlayer = new HashMap<UUID, Integer>();

    private static final class PlayerSyncCursor {
        int dimId;
        int pcx;
        int pcz;
        int nextRing;
        int syncedRange;
    }

    /** playerUUID -> 前回スキャン済みリング位置（128c 圏内完了後の静止時 CPU 負荷を 0 に保つ） */
    private final Map<UUID, PlayerSyncCursor> syncCursorByPlayer = new HashMap<UUID, PlayerSyncCursor>();

    private int tickCounter = 0;

    private FarTeIndex() {
    }

    private static long packChunkPos(int cx, int cz) {
        return (((long) cx) << 32) | (cz & 0xFFFFFFFFL);
    }

    private Map<Long, List<FarTeDescriptor>> getDimMap(int dimId) {
        Map<Long, List<FarTeDescriptor>> map = indexByDim.get(dimId);
        if (map == null) {
            map = new HashMap<Long, List<FarTeDescriptor>>();
            indexByDim.put(dimId, map);
        }
        return map;
    }

    /** dimId -> (packedTePos -> Read-Set coords[]) */
    private final Map<Integer, Map<Long, long[]>> readSetsByDim = new HashMap<Integer, Map<Long, long[]>>();
    /** dimId -> (packedTePos -> last 64bit FNV-1a hash) */
    private final Map<Integer, Map<Long, Long>> lastReadSetHashByDim = new HashMap<Integer, Map<Long, Long>>();
    /** dimId -> (packedTePos -> last signalLevel) */
    private final Map<Integer, Map<Long, Byte>> lastSignalLevelByDim = new HashMap<Integer, Map<Long, Byte>>();
    /** 永続キャッシュが変更されたディメンション */
    private final Set<Integer> dirtyDims = new HashSet<Integer>();
    /** 永続キャッシュ読み込み済みディメンション */
    private final Set<Integer> loadedCacheDims = new HashSet<Integer>();
    /** 1秒 (20 tick) 差分監視用カウンタ */
    private int deltaTickCounter = 0;

    private Map<Long, long[]> getReadSetMap(int dimId) {
        Map<Long, long[]> map = readSetsByDim.get(dimId);
        if (map == null) {
            map = new HashMap<Long, long[]>();
            readSetsByDim.put(dimId, map);
        }
        return map;
    }

    private Map<Long, Long> getReadSetHashMap(int dimId) {
        Map<Long, Long> map = lastReadSetHashByDim.get(dimId);
        if (map == null) {
            map = new HashMap<Long, Long>();
            lastReadSetHashByDim.put(dimId, map);
        }
        return map;
    }

    private Map<Long, Byte> getSignalLevelMap(int dimId) {
        Map<Long, Byte> map = lastSignalLevelByDim.get(dimId);
        if (map == null) {
            map = new HashMap<Long, Byte>();
            lastSignalLevelByDim.put(dimId, map);
        }
        return map;
    }

    private static File getServerCacheFile(WorldServer ws) {
        File saveDir = ws.getChunkSaveLocation();
        if (saveDir == null || ws.provider == null) {
            return null;
        }
        File dataDir = new File(saveDir, "data");
        return new File(dataDir, "crosstie_dh_dim" + ws.provider.dimensionId + ".gz");
    }

    private void ensureServerCacheLoaded(WorldServer ws) {
        if (ws == null || ws.provider == null) {
            return;
        }
        int dimId = ws.provider.dimensionId;
        if (!loadedCacheDims.add(Integer.valueOf(dimId))) {
            return;
        }
        File file = getServerCacheFile(ws);
        if (file == null || !file.isFile()) {
            return;
        }
        ServerCacheData loaded = DhPersistentCacheIO.loadServer(file);
        if (!loaded.chunks.isEmpty()) {
            Map<Long, List<FarTeDescriptor>> dimMap = getDimMap(dimId);
            boolean skippedLegacySignal = false;
            for (Map.Entry<Long, List<FarTeDescriptor>> e : loaded.chunks.entrySet()) {
                List<FarTeDescriptor> list = e.getValue();
                boolean hasLegacySignal = false;
                if (list != null) {
                    for (int i = 0; i < list.size(); i++) {
                        FarTeDescriptor d = list.get(i);
                        if (d != null && d.kind == MessageFarTeSync.KIND_SIGNAL
                                && (d.railNbt == null || d.railNbt.getByte("sigBaseVer") < 3)) {
                            hasLegacySignal = true;
                            break;
                        }
                    }
                }
                if (hasLegacySignal) {
                    skippedLegacySignal = true;
                    continue;
                }
                if (!dimMap.containsKey(e.getKey())) {
                    dimMap.put(e.getKey(), list);
                }
            }
            if (skippedLegacySignal) {
                dirtyDims.add(Integer.valueOf(dimId));
            }
        }
        if (!loaded.readSets.isEmpty()) {
            getReadSetMap(dimId).putAll(loaded.readSets);
        }
    }

    private void flushServerCacheIfDirty(WorldServer ws) {
        if (ws == null || ws.provider == null) {
            return;
        }
        int dimId = ws.provider.dimensionId;
        if (!dirtyDims.remove(Integer.valueOf(dimId))) {
            return;
        }
        File file = getServerCacheFile(ws);
        if (file == null) {
            return;
        }
        ServerCacheData copy = new ServerCacheData();
        Map<Long, List<FarTeDescriptor>> dimMap = indexByDim.get(dimId);
        if (dimMap != null) {
            for (Map.Entry<Long, List<FarTeDescriptor>> e : dimMap.entrySet()) {
                if (e.getValue() != null && !e.getValue().isEmpty()) {
                    copy.chunks.put(e.getKey(), new ArrayList<FarTeDescriptor>(e.getValue()));
                }
            }
        }
        Map<Long, long[]> rsMap = readSetsByDim.get(dimId);
        if (rsMap != null) {
            for (Map.Entry<Long, long[]> e : rsMap.entrySet()) {
                if (e.getValue() != null && e.getValue().length > 0) {
                    copy.readSets.put(e.getKey(), e.getValue().clone());
                }
            }
        }
        DhPersistentCacheIO.saveServerAsync(file, copy);
    }

    public void registerReadSet(int dimId, int teX, int teY, int teZ, long[] coords) {
        if (coords == null || coords.length == 0 || coords.length > DhWorldReadSetHook.MAX_READ_SET_COORDS) {
            return;
        }
        long key = DhWorldReadSetHook.packBlockPos(teX, teY, teZ);
        Map<Long, long[]> map = getReadSetMap(dimId);
        long[] prev = map.get(Long.valueOf(key));
        if (prev != null && java.util.Arrays.equals(prev, coords)) {
            return;
        }
        map.put(Long.valueOf(key), coords.clone());
        getReadSetHashMap(dimId).remove(Long.valueOf(key));
        dirtyDims.add(Integer.valueOf(dimId));
    }

    @SubscribeEvent
    public void onWorldLoad(WorldEvent.Load event) {
        if (CrossTieConfig.farProxyEnabled && event.world instanceof WorldServer) {
            ensureServerCacheLoaded((WorldServer) event.world);
        }
    }

    @SubscribeEvent
    public void onWorldSave(WorldEvent.Save event) {
        if (CrossTieConfig.farProxyEnabled && event.world instanceof WorldServer) {
            flushServerCacheIfDirty((WorldServer) event.world);
        }
    }

    @SubscribeEvent
    public void onWorldUnload(WorldEvent.Unload event) {
        if (event.world instanceof WorldServer && event.world.provider != null) {
            WorldServer ws = (WorldServer) event.world;
            flushServerCacheIfDirty(ws);
            int dimId = ws.provider.dimensionId;
            indexByDim.remove(dimId);
            readSetsByDim.remove(dimId);
            lastReadSetHashByDim.remove(dimId);
            lastSignalLevelByDim.remove(dimId);
            loadedCacheDims.remove(Integer.valueOf(dimId));
            dirtyDims.remove(Integer.valueOf(dimId));
        }
    }

    @SubscribeEvent
    public void onBlockBreak(BlockEvent.BreakEvent event) {
        if (!CrossTieConfig.farProxyEnabled || !(event.world instanceof WorldServer) || event.world.provider == null) {
            return;
        }
        int dimId = event.world.provider.dimensionId;
        int x = event.x;
        int y = event.y;
        int z = event.z;
        long packedPos = DhWorldReadSetHook.packBlockPos(x, y, z);
        boolean removed = false;

        Map<Long, long[]> rsMap = readSetsByDim.get(dimId);
        if (rsMap != null && rsMap.remove(Long.valueOf(packedPos)) != null) {
            getReadSetHashMap(dimId).remove(Long.valueOf(packedPos));
            removed = true;
        }
        Map<Long, Byte> sigMap = lastSignalLevelByDim.get(dimId);
        if (sigMap != null && sigMap.remove(Long.valueOf(packedPos)) != null) {
            removed = true;
        }

        long chunkKey = packChunkPos(x >> 4, z >> 4);
        Map<Long, List<FarTeDescriptor>> dimMap = indexByDim.get(dimId);
        if (dimMap != null) {
            List<FarTeDescriptor> list = dimMap.get(Long.valueOf(chunkKey));
            if (list != null && !list.isEmpty()) {
                for (int i = list.size() - 1; i >= 0; i--) {
                    FarTeDescriptor d = list.get(i);
                    if (d.x == x && d.y == y && d.z == z) {
                        list.remove(i);
                        removed = true;
                    }
                }
            }
        }

        if (removed) {
            dirtyDims.add(Integer.valueOf(dimId));
            MinecraftServer server = MinecraftServer.getServer();
            if (server != null && server.getConfigurationManager() != null) {
                MessageFarTeStateDelta delta = new MessageFarTeStateDelta(dimId);
                delta.removedPositions.add(Long.valueOf(packedPos));
                @SuppressWarnings("unchecked")
                List<EntityPlayerMP> players = server.getConfigurationManager().playerEntityList;
                for (int p = 0; p < players.size(); p++) {
                    EntityPlayerMP pl = players.get(p);
                    if (pl != null && pl.worldObj == event.world) {
                        CrossTiePacketHandler.INSTANCE.sendTo(delta, pl);
                    }
                }
            }
        }
    }

    @SubscribeEvent
    public void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.player != null) {
            UUID uid = event.player.getUniqueID();
            sentByPlayer.remove(uid);
            syncCursorByPlayer.remove(uid);
            graceTicksByPlayer.put(uid, LOGIN_GRACE_TICKS);
        }
    }

    @SubscribeEvent
    public void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.player != null) {
            UUID uid = event.player.getUniqueID();
            sentByPlayer.remove(uid);
            syncCursorByPlayer.remove(uid);
            graceTicksByPlayer.remove(uid);
        }
    }

    @SubscribeEvent
    public void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.player != null) {
            UUID uid = event.player.getUniqueID();
            sentByPlayer.remove(uid);
            syncCursorByPlayer.remove(uid);
            graceTicksByPlayer.put(uid, LOGIN_GRACE_TICKS);
        }
    }

    @SubscribeEvent
    public void onChunkLoad(ChunkEvent.Load event) {
        if (!CrossTieConfig.farProxyEnabled || !(event.world instanceof WorldServer)) {
            return;
        }
        Chunk chunk = event.getChunk();
        if (chunk != null && event.world.provider != null) {
            indexLoadedChunk(event.world.provider.dimensionId, chunk);
        }
    }

    @SubscribeEvent
    public void onChunkSave(ChunkDataEvent.Save event) {
        if (!CrossTieConfig.farProxyEnabled || !(event.world instanceof WorldServer)) {
            return;
        }
        Chunk chunk = event.getChunk();
        if (chunk != null && event.world.provider != null) {
            int dimId = event.world.provider.dimensionId;
            indexLoadedChunk(dimId, chunk);
            long key = packChunkPos(chunk.xPosition, chunk.zPosition);
            for (Map<Integer, Set<Long>> dims : sentByPlayer.values()) {
                Set<Long> sent = dims.get(dimId);
                if (sent != null) {
                    sent.remove(key);
                }
            }
            syncCursorByPlayer.clear();
        }
    }

    public void clear() {
        indexByDim.clear();
        readSetsByDim.clear();
        lastReadSetHashByDim.clear();
        lastSignalLevelByDim.clear();
        loadedCacheDims.clear();
        dirtyDims.clear();
        sentByPlayer.clear();
        syncCursorByPlayer.clear();
        graceTicksByPlayer.clear();
    }

    private void indexLoadedChunk(int dimId, Chunk chunk) {
        List<FarTeDescriptor> list = extractFromLoadedChunk(chunk);
        long key = packChunkPos(chunk.xPosition, chunk.zPosition);
        getDimMap(dimId).put(key, list);

        // ライブチャンク照合 GC: このチャンク内に存在しなくなった TE の Read-Set / 信号キャッシュを即時破棄
        Set<Long> livePosSet = new HashSet<Long>();
        for (int i = 0; i < list.size(); i++) {
            FarTeDescriptor d = list.get(i);
            livePosSet.add(Long.valueOf(DhWorldReadSetHook.packBlockPos(d.x, d.y, d.z)));
        }
        int minX = chunk.xPosition << 4;
        int maxX = minX + 15;
        int minZ = chunk.zPosition << 4;
        int maxZ = minZ + 15;

        Map<Long, long[]> rsMap = readSetsByDim.get(dimId);
        if (rsMap != null && !rsMap.isEmpty()) {
            java.util.Iterator<Long> it = rsMap.keySet().iterator();
            while (it.hasNext()) {
                long p = it.next().longValue();
                int px = DhWorldReadSetHook.unpackX(p);
                int pz = DhWorldReadSetHook.unpackZ(p);
                if (px >= minX && px <= maxX && pz >= minZ && pz <= maxZ && !livePosSet.contains(Long.valueOf(p))) {
                    it.remove();
                    getReadSetHashMap(dimId).remove(Long.valueOf(p));
                }
            }
        }
        Map<Long, Byte> sigMap = lastSignalLevelByDim.get(dimId);
        if (sigMap != null && !sigMap.isEmpty()) {
            java.util.Iterator<Long> it = sigMap.keySet().iterator();
            while (it.hasNext()) {
                long p = it.next().longValue();
                int px = DhWorldReadSetHook.unpackX(p);
                int pz = DhWorldReadSetHook.unpackZ(p);
                if (px >= minX && px <= maxX && pz >= minZ && pz <= maxZ && !livePosSet.contains(Long.valueOf(p))) {
                    it.remove();
                }
            }
        }
        dirtyDims.add(Integer.valueOf(dimId));
    }

    private static List<FarTeDescriptor> extractFromLoadedChunk(Chunk chunk) {
        if (chunk.chunkTileEntityMap == null || chunk.chunkTileEntityMap.isEmpty()) {
            return Collections.emptyList();
        }
        List<FarTeDescriptor> list = null;
        @SuppressWarnings("unchecked")
        Collection<TileEntity> tiles = chunk.chunkTileEntityMap.values();
        for (TileEntity te : tiles) {
            FarTeDescriptor desc = descriptorFromTileEntity(te);
            if (desc != null) {
                if (list == null) {
                    list = new ArrayList<FarTeDescriptor>();
                }
                list.add(desc);
            }
        }
        return list != null ? list : Collections.<FarTeDescriptor>emptyList();
    }

    private static int resolveMachineSubKind(TileEntityMachineBase m) {
        if (m instanceof TileEntityLight) {
            return 1;
        }
        if (m instanceof TileEntityCrossingGate) {
            return 2;
        }
        if (m instanceof TileEntityTurnstile) {
            return 3;
        }
        if (m instanceof TileEntityPoint) {
            return 4;
        }
        return 0;
    }

    private static int packMachineMeta(int blockMeta, int subKind, boolean powered) {
        return (blockMeta & 0xF) | (powered ? 0x10 : 0) | ((subKind & 0x7) << 5);
    }

    private static FarTeDescriptor descriptorFromTileEntity(TileEntity te) {
        if (te == null) {
            return null;
        }
        try {
            int meta = (te.getWorldObj() != null) ? te.getBlockMetadata() : 0;
            if (te instanceof TileEntityLargeRailCore) {
                NBTTagCompound nbt = new NBTTagCompound();
                te.writeToNBT(nbt);
                return new FarTeDescriptor(MessageFarTeSync.KIND_RAIL,
                        te.xCoord, te.yCoord, te.zCoord, meta, "",
                        0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F, nbt);
            }
            if (te instanceof TileEntityMachineBase) {
                TileEntityMachineBase m = (TileEntityMachineBase) te;
                int subKind = resolveMachineSubKind(m);
                int packedMeta = packMachineMeta(meta, subKind, m.isGettingPower);
                NBTTagCompound stateNbt = null;
                try {
                    NBTTagCompound st = m.getResourceState().writeToNBT();
                    if (st != null && !st.hasNoTags()) {
                        stateNbt = st;
                    }
                } catch (Throwable ignored) {
                }
                return new FarTeDescriptor(MessageFarTeSync.KIND_MACHINE,
                        te.xCoord, te.yCoord, te.zCoord, packedMeta, m.getModelName(),
                        m.getOffsetX(), m.getOffsetY(), m.getOffsetZ(),
                        m.getRotationYaw(), m.getRotationPitch(), m.getRotationRoll(),
                        m.getScale(), stateNbt);
            }
            if (te instanceof TileEntityFluorescent) {
                return null; // DH 対象外
            }
            if (te instanceof TileEntityOrnament) {
                TileEntityOrnament o = (TileEntityOrnament) te;
                return new FarTeDescriptor(MessageFarTeSync.KIND_ORNAMENT,
                        te.xCoord, te.yCoord, te.zCoord, meta, o.getModelName(),
                        o.getOffsetX(), o.getOffsetY(), o.getOffsetZ(),
                        o.getRotationYaw(), o.getRotationPitch(), o.getRotationRoll(),
                        o.getScale() * o.getRandomScale(), null);
            }
            if (te instanceof TileEntitySignal) {
                TileEntitySignal s = (TileEntitySignal) te;
                int packedSigMeta = (s.blockDirection & 0xF) | ((s.getSignal() & 0xF) << 4);
                NBTTagCompound sigBaseNbt = buildSignalBaseNbt(s, meta);
                return new FarTeDescriptor(MessageFarTeSync.KIND_SIGNAL,
                        te.xCoord, te.yCoord, te.zCoord, packedSigMeta, s.getModelName(),
                        s.getOffsetX(), s.getOffsetY(), s.getOffsetZ(),
                        s.getRotation(),
                        s.getRotationPitch(), s.getRotationRoll(),
                        s.getScale(), sigBaseNbt);
            }
            if (te instanceof TileEntityConnectorBase) {
                TileEntityConnectorBase c = (TileEntityConnectorBase) te;
                return new FarTeDescriptor(MessageFarTeSync.KIND_CONNECTOR,
                        te.xCoord, te.yCoord, te.zCoord, meta, c.getModelName(),
                        c.getOffsetX(), c.getOffsetY(), c.getOffsetZ(),
                        c.getRotationYaw(), c.getRotationPitch(), c.getRotationRoll(),
                        c.getScale(), null);
            }
            if (te instanceof TileEntitySignBoard) {
                TileEntitySignBoard sb = (TileEntitySignBoard) te;
                NBTTagCompound nbt = new NBTTagCompound();
                sb.writeToNBT(nbt);
                String texName = nbt.getString("name");
                int packedMeta = (meta & 0xF) | ((sb.getDirection() & 0xF) << 4);
                return new FarTeDescriptor(MessageFarTeSync.KIND_SIGNBOARD,
                        te.xCoord, te.yCoord, te.zCoord, packedMeta, texName,
                        sb.getOffsetX(), sb.getOffsetY(), sb.getOffsetZ(),
                        sb.getRotationYaw(), sb.getRotationPitch(), sb.getRotationRoll(),
                        sb.getScale(), null);
            }
            if (te instanceof TileEntityRailroadSign) {
                TileEntityRailroadSign rrs = (TileEntityRailroadSign) te;
                NBTTagCompound nbt = new NBTTagCompound();
                rrs.writeToNBT(nbt);
                String texName = nbt.getString("textureName");
                int flip = (te.getWorldObj() != null
                        && te.getWorldObj().getBlock(te.xCoord, te.yCoord + 1, te.zCoord) != Blocks.air) ? 1 : 0;
                return new FarTeDescriptor(MessageFarTeSync.KIND_RAILROAD_SIGN,
                        te.xCoord, te.yCoord, te.zCoord, flip, texName,
                        rrs.getOffsetX(), rrs.getOffsetY(), rrs.getOffsetZ(),
                        rrs.getRotationYaw(), rrs.getRotationPitch(), rrs.getRotationRoll(),
                        rrs.getScale(), null);
            }
            if (te instanceof TileEntityFlag) {
                TileEntityFlag flag = (TileEntityFlag) te;
                NBTTagCompound nbt = new NBTTagCompound();
                flag.writeToNBT(nbt);
                String texName = nbt.getString("TextureName");
                return new FarTeDescriptor(MessageFarTeSync.KIND_FLAG,
                        te.xCoord, te.yCoord, te.zCoord, 0, texName,
                        0.0F, 0.0F, 0.0F,
                        flag.getRotationYaw(), flag.getRotationPitch(), flag.getRotationRoll(),
                        1.0F, null);
            }
            if (te instanceof TileEntityConverterCore) {
                TileEntityConverterCore conv = (TileEntityConverterCore) te;
                int packedMeta = (conv.getDirection() & 0xF) | ((conv.getMode() & 0xF) << 4);
                return new FarTeDescriptor(MessageFarTeSync.KIND_CONVERTER,
                        te.xCoord, te.yCoord, te.zCoord, packedMeta, "",
                        0.0F, 0.0F, 0.0F,
                        0.0F, conv.getPitch(), 0.0F,
                        1.0F, null);
            }
            if (te instanceof TileEntityPaint) {
                NBTTagCompound nbt = new NBTTagCompound();
                te.writeToNBT(nbt);
                return new FarTeDescriptor(MessageFarTeSync.KIND_PAINT,
                        te.xCoord, te.yCoord, te.zCoord, meta, "",
                        0.0F, 0.0F, 0.0F,
                        0.0F, 0.0F, 0.0F,
                        1.0F, nbt);
            }
        } catch (Throwable ignored) {
            return null;
        }
        return null;
    }

    /**
     * 未ロードチャンクの .mca リージョンファイルから {@code Level.TileEntities} NBT のみを
     * チャンクをロードせずに軽量読み取りする。
     */
    private static List<FarTeDescriptor> scanUnloadedChunkNbt(WorldServer ws, int cx, int cz) {
        try {
            File saveDir = ws.getChunkSaveLocation();
            if (saveDir == null) {
                return Collections.emptyList();
            }
            RegionFile region = RegionFileCache.createOrLoadRegionFile(saveDir, cx, cz);
            if (region == null) {
                return Collections.emptyList();
            }
            DataInputStream dis = region.getChunkDataInputStream(cx & 31, cz & 31);
            if (dis == null) {
                return Collections.emptyList();
            }
            NBTTagCompound root;
            try {
                root = CompressedStreamTools.read(dis);
            } finally {
                dis.close();
            }
            if (root == null || !root.hasKey("Level")) {
                return Collections.emptyList();
            }
            NBTTagCompound level = root.getCompoundTag("Level");
            if (ws.provider != null) {
                DhFarEntityTracker.INSTANCE.onUnloadedLevelNbt(ws.provider.dimensionId, cx, cz, level);
            }
            if (!level.hasKey("TileEntities")) {
                return Collections.emptyList();
            }
            NBTTagList teList = level.getTagList("TileEntities", 10);
            int count = teList.tagCount();
            if (count <= 0) {
                return Collections.emptyList();
            }

            List<FarTeDescriptor> result = null;
            for (int i = 0; i < count; i++) {
                NBTTagCompound nbt = teList.getCompoundTagAt(i);
                FarTeDescriptor desc = descriptorFromRawNbt(nbt, level);
                if (desc != null) {
                    if (result == null) {
                        result = new ArrayList<FarTeDescriptor>();
                    }
                    result.add(desc);
                }
            }
            return result != null ? result : Collections.<FarTeDescriptor>emptyList();
        } catch (Throwable ignored) {
            return Collections.emptyList();
        }
    }

    private static NBTTagCompound buildSignalBaseNbt(TileEntitySignal sig, int blockMeta) {
        if (sig == null) {
            return null;
        }
        NBTTagCompound out = new NBTTagCompound();
        out.setByte("sigBaseVer", (byte) 3);
        Block renderBlock = sig.getRenderBlock();
        if (renderBlock != null) {
            String blockName = Block.blockRegistry.getNameForObject(renderBlock);
            if (blockName != null && !blockName.isEmpty()) {
                out.setString("blockName", blockName);
            }
        }
        int meta4 = blockMeta & 0xF;
        out.setInteger("blockMeta", meta4);
        if (renderBlock != null && renderBlock != Blocks.air && renderBlock != jp.ngt.rtm.RTMBlock.signal
                && renderBlock.getRenderType() != -1 && !renderBlock.isOpaqueCube() && sig.getWorldObj() != null) {
            byte mask = 0;
            if (sig.yCoord + 1 < 256
                    && sig.getWorldObj().getBlock(sig.xCoord, sig.yCoord + 1, sig.zCoord) == renderBlock
                    && (sig.getWorldObj().getBlockMetadata(sig.xCoord, sig.yCoord + 1, sig.zCoord) & 0xF) == meta4) {
                mask |= 1;
            }
            if (sig.yCoord - 1 >= 0
                    && sig.getWorldObj().getBlock(sig.xCoord, sig.yCoord - 1, sig.zCoord) == renderBlock
                    && (sig.getWorldObj().getBlockMetadata(sig.xCoord, sig.yCoord - 1, sig.zCoord) & 0xF) == meta4) {
                mask |= 2;
            }
            if (mask != 0) {
                out.setByte("sameBaseUD", mask);
            }
        }
        try {
            NBTTagCompound stateTag = sig.getResourceState().writeToNBT();
            if (stateTag != null && !stateTag.hasNoTags()) {
                out.setTag("State", stateTag);
            }
        } catch (Throwable ignored) {
        }
        TileEntity orig = sig.getOrigTileEntity();
        if (orig != null) {
            NBTTagCompound origTag = new NBTTagCompound();
            orig.writeToNBT(origTag);
            out.setTag("BaseBlockData", origTag);
        }
        return out;
    }

    private static Block readBlockFromLevelNbt(NBTTagCompound level, int x, int y, int z) {
        if (level == null || y < 0 || y >= 256 || !level.hasKey("Sections")) {
            return null;
        }
        int targetSecY = y >> 4;
        NBTTagList sections = level.getTagList("Sections", 10);
        for (int i = 0; i < sections.tagCount(); i++) {
            NBTTagCompound sec = sections.getCompoundTagAt(i);
            if ((sec.getByte("Y") & 0xFF) == targetSecY) {
                int idx = ((y & 15) << 8) | ((z & 15) << 4) | (x & 15);
                int blockId = -1;
                if (sec.hasKey("Blocks16")) {
                    byte[] b16 = sec.getByteArray("Blocks16");
                    if (b16 != null && (idx * 2 + 1) < b16.length) {
                        blockId = (b16[idx * 2] & 0xFF) | ((b16[idx * 2 + 1] & 0xFF) << 8);
                    }
                } else if (sec.hasKey("Blocks")) {
                    byte[] blocks = sec.getByteArray("Blocks");
                    if (blocks != null && idx < blocks.length) {
                        blockId = blocks[idx] & 0xFF;
                        if (sec.hasKey("Add")) {
                            byte[] add = sec.getByteArray("Add");
                            if (add != null && (idx >> 1) < add.length) {
                                int ab = add[idx >> 1] & 0xFF;
                                int nib = (idx & 1) == 0 ? (ab & 0xF) : ((ab >> 4) & 0xF);
                                blockId |= (nib << 8);
                            }
                        }
                    }
                }
                return blockId >= 0 ? Block.getBlockById(blockId) : null;
            }
        }
        return null;
    }

    private static int readBlockMetaFromLevelNbt(NBTTagCompound level, int x, int y, int z) {
        if (level == null || y < 0 || y >= 256 || !level.hasKey("Sections")) {
            return 0;
        }
        int targetSecY = y >> 4;
        NBTTagList sections = level.getTagList("Sections", 10);
        for (int i = 0; i < sections.tagCount(); i++) {
            NBTTagCompound sec = sections.getCompoundTagAt(i);
            if ((sec.getByte("Y") & 0xFF) == targetSecY) {
                byte[] data = sec.getByteArray("Data");
                if (data == null || data.length < 2048) {
                    return 0;
                }
                int idx = ((y & 15) << 8) | ((z & 15) << 4) | (x & 15);
                int b = data[idx >> 1] & 0xFF;
                return (idx & 1) == 0 ? (b & 0xF) : ((b >> 4) & 0xF);
            }
        }
        return 0;
    }

    private static FarTeDescriptor descriptorFromRawNbt(NBTTagCompound nbt, NBTTagCompound level) {
        if (nbt == null) {
            return null;
        }
        String id = nbt.getString("id");
        if (id == null || id.isEmpty()) {
            return null;
        }

        int x = nbt.getInteger("x");
        int y = nbt.getInteger("y");
        int z = nbt.getInteger("z");

        // RTM 大型レール Core (KaizPatchX RTMRail.java の正確な登録名)
        if ("TERailCore".equals(id) || "TERailSectionCore".equals(id)
                || "TERailSwitchCore".equals(id) || "TERailSlopeCore".equals(id)
                || "TETurntableCore".equals(id)
                || id.contains("RailCore") || id.contains("RailSwitchCore") || id.contains("RailSlopeCore")) {
            return new FarTeDescriptor(MessageFarTeSync.KIND_RAIL,
                    x, y, z, 0, "",
                    0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F, (NBTTagCompound) nbt.copy());
        }

        // RTM 看板 (TESignBoard)
        if ("TESignBoard".equals(id)) {
            String texName = nbt.getString("name");
            int dir = nbt.getByte("dir") & 0xF;
            int blockMeta = nbt.hasKey("blockMeta") ? (nbt.getInteger("blockMeta") & 0xF) : 1;
            int packedMeta = blockMeta | (dir << 4);
            float ox = nbt.getFloat("offsetX");
            float oy = nbt.getFloat("offsetY");
            float oz = nbt.getFloat("offsetZ");
            float yaw = nbt.getFloat("Yaw");
            float pitch = nbt.hasKey("RotationPitch") ? nbt.getFloat("RotationPitch") : nbt.getFloat("Pitch");
            float roll = nbt.hasKey("RotationRoll") ? nbt.getFloat("RotationRoll") : nbt.getFloat("Roll");
            float scale = nbt.hasKey("Scale") ? nbt.getFloat("Scale") : 1.0F;
            if (scale <= 0.0F) scale = 1.0F;
            return new FarTeDescriptor(MessageFarTeSync.KIND_SIGNBOARD,
                    x, y, z, packedMeta, texName, ox, oy, oz, yaw, pitch, roll, scale, null);
        }

        // RTM 鉄道標識 (TERailroadSign)
        if ("TERailroadSign".equals(id)) {
            String texName = nbt.getString("textureName");
            float ox = nbt.getFloat("offsetX");
            float oy = nbt.getFloat("offsetY");
            float oz = nbt.getFloat("offsetZ");
            float yaw = nbt.getFloat("Yaw");
            float pitch = nbt.hasKey("RotationPitch") ? nbt.getFloat("RotationPitch") : nbt.getFloat("Pitch");
            float roll = nbt.hasKey("RotationRoll") ? nbt.getFloat("RotationRoll") : nbt.getFloat("Roll");
            float scale = nbt.hasKey("Scale") ? nbt.getFloat("Scale") : 1.0F;
            if (scale <= 0.0F) scale = 1.0F;
            return new FarTeDescriptor(MessageFarTeSync.KIND_RAILROAD_SIGN,
                    x, y, z, 0, texName, ox, oy, oz, yaw, pitch, roll, scale, null);
        }

        // RTM 旗 (TEFlag)
        if ("TEFlag".equals(id)) {
            String texName = nbt.getString("TextureName");
            float yaw = nbt.getFloat("Yaw");
            float pitch = nbt.hasKey("RotationPitch") ? nbt.getFloat("RotationPitch") : nbt.getFloat("Pitch");
            float roll = nbt.hasKey("RotationRoll") ? nbt.getFloat("RotationRoll") : nbt.getFloat("Roll");
            return new FarTeDescriptor(MessageFarTeSync.KIND_FLAG,
                    x, y, z, 0, texName, 0.0F, 0.0F, 0.0F, yaw, pitch, roll, 1.0F, null);
        }

        // RTM 転炉 Core (TEConverterCore)
        if ("TEConverterCore".equals(id)) {
            int dir = nbt.getByte("dir") & 0xF;
            int mode = nbt.getInteger("mode") & 0xF;
            return new FarTeDescriptor(MessageFarTeSync.KIND_CONVERTER,
                    x, y, z, dir | (mode << 4), "", 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F, null);
        }

        // RTM ペイント (TEPaint)
        if ("TEPaint".equals(id)) {
            return new FarTeDescriptor(MessageFarTeSync.KIND_PAINT,
                    x, y, z, 0, "", 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F, (NBTTagCompound) nbt.copy());
        }

        // DH 対象外（蛍光灯・鏡・マーカー等）
        if ("fluorescent".equals(id) || "TEMirror".equals(id) || "TEMarker".equals(id)) {
            return null;
        }

        // TileEntitySignal は小文字 "modelName"、それ以外は "ModelName" で保存される
        String modelName = nbt.hasKey("ModelName") ? nbt.getString("ModelName") : nbt.getString("modelName");
        if (modelName == null || modelName.isEmpty()) {
            if ("TECrossingGate".equals(id)) {
                modelName = "CrossingGate01R";
            } else if ("TETurnstile".equals(id)) {
                modelName = "Turnstile01";
            } else if ("TEPoint".equals(id)) {
                modelName = "Point01A";
            } else if ("TELight".equals(id)) {
                modelName = "SearchLight01";
            } else if ("TETicketVendor".equals(id)) {
                modelName = "TicketVendor01";
            } else if ("TESpeaker".equals(id)) {
                modelName = "Speaker01";
            } else {
                return null;
            }
        }

        float ox = nbt.getFloat("offsetX");
        float oy = nbt.getFloat("offsetY");
        float oz = nbt.getFloat("offsetZ");
        float yaw = nbt.getFloat("Yaw");
        float pitch = nbt.hasKey("RotationPitch") ? nbt.getFloat("RotationPitch") : nbt.getFloat("Pitch");
        float roll = nbt.hasKey("RotationRoll") ? nbt.getFloat("RotationRoll") : nbt.getFloat("Roll");
        float scale = nbt.hasKey("Scale") ? nbt.getFloat("Scale") : 1.0F;
        if (scale <= 0.0F) {
            scale = 1.0F;
        }

        // RTM 機械類 (TileEntityMachineBase 系: 踏切/ホームドア、改札機、転轍機、ライト、券売機、スピーカー等)
        if ("TECrossingGate".equals(id) || "TETurnstile".equals(id)
                || "TEPoint".equals(id) || "TELight".equals(id)
                || "TETicketVendor".equals(id) || "TESpeaker".equals(id)
                || id.contains("CrossingGate") || id.contains("Machine")) {
            int meta = nbt.hasKey("blockMeta") ? nbt.getInteger("blockMeta") : 1;
            int subKind = 0;
            if ("TELight".equals(id)) {
                subKind = 1;
            } else if ("TECrossingGate".equals(id) || id.contains("CrossingGate")) {
                subKind = 2;
            } else if ("TETurnstile".equals(id)) {
                subKind = 3;
            } else if ("TEPoint".equals(id)) {
                subKind = 4;
            }
            boolean powered = nbt.getBoolean("isGettingPower");
            int packedMeta = packMachineMeta(meta, subKind, powered);
            NBTTagCompound stateNbt = null;
            if (nbt.hasKey("State")) {
                NBTTagCompound st = nbt.getCompoundTag("State");
                if (st != null && !st.hasNoTags()) {
                    stateNbt = (NBTTagCompound) st.copy();
                }
            }
            return new FarTeDescriptor(MessageFarTeSync.KIND_MACHINE,
                    x, y, z, packedMeta, modelName, ox, oy, oz, yaw, pitch, roll, scale, stateNbt);
        }

        // RTM 信号機 (blockDir + Signal を meta にパック、斜め角度 Yaw を yaw に格納、元ブロック情報を railNbt に格納)
        if ("TESignal".equals(id) || id.contains("Signal")) {
            int dir = (nbt.hasKey("blockDir") ? nbt.getInteger("blockDir") : nbt.getInteger("Dir")) & 0xF;
            int sigLvl = nbt.getInteger("Signal") & 0xF;
            float sigYaw = nbt.hasKey("Yaw") ? nbt.getFloat("Yaw") : (dir * 90.0F);
            NBTTagCompound sigBaseNbt = new NBTTagCompound();
            sigBaseNbt.setByte("sigBaseVer", (byte) 3);
            String baseBlockName = nbt.getString("blockName");
            Block baseBlock = null;
            if (baseBlockName != null && !baseBlockName.isEmpty()) {
                sigBaseNbt.setString("blockName", baseBlockName);
                baseBlock = Block.getBlockFromName(baseBlockName);
            }
            int baseMeta = readBlockMetaFromLevelNbt(level, x, y, z) & 0xF;
            sigBaseNbt.setInteger("blockMeta", baseMeta);
            if (baseBlock != null && baseBlock != Blocks.air && baseBlock != jp.ngt.rtm.RTMBlock.signal
                    && baseBlock.getRenderType() != -1 && !baseBlock.isOpaqueCube()) {
                byte mask = 0;
                if (y + 1 < 256 && readBlockFromLevelNbt(level, x, y + 1, z) == baseBlock
                        && (readBlockMetaFromLevelNbt(level, x, y + 1, z) & 0xF) == baseMeta) {
                    mask |= 1;
                }
                if (y - 1 >= 0 && readBlockFromLevelNbt(level, x, y - 1, z) == baseBlock
                        && (readBlockMetaFromLevelNbt(level, x, y - 1, z) & 0xF) == baseMeta) {
                    mask |= 2;
                }
                if (mask != 0) {
                    sigBaseNbt.setByte("sameBaseUD", mask);
                }
            }
            if (nbt.hasKey("State")) {
                sigBaseNbt.setTag("State", nbt.getCompoundTag("State").copy());
            }
            if (nbt.hasKey("BaseBlockData")) {
                sigBaseNbt.setTag("BaseBlockData", nbt.getCompoundTag("BaseBlockData").copy());
            }
            return new FarTeDescriptor(MessageFarTeSync.KIND_SIGNAL,
                    x, y, z, dir | (sigLvl << 4), modelName, ox, oy, oz, sigYaw, pitch, roll, scale, sigBaseNbt);
        }

        // RTM 碍子・コネクタ
        if ("TEConnector".equals(id) || "TEInsulator".equals(id)
                || id.contains("Connector") || id.contains("Insulator")) {
            int meta = nbt.hasKey("blockMeta") ? nbt.getInteger("blockMeta") : 1;
            return new FarTeDescriptor(MessageFarTeSync.KIND_CONNECTOR,
                    x, y, z, meta, modelName, ox, oy, oz, yaw, pitch, roll, scale, null);
        }

        // RTM 装飾・足場・階段・パイプ・植物・架線柱
        if ("TEScaffold".equals(id) || "TEScaffoldStairs".equals(id)
                || "TEPipe".equals(id) || "TEPlantOrnament".equals(id)
                || "TEPole".equals(id) || id.contains("Ornament")) {
            float randScale = nbt.hasKey("RandomScale") ? nbt.getFloat("RandomScale") : 1.0F;
            if (randScale <= 0.0F) {
                randScale = 1.0F;
            }
            return new FarTeDescriptor(MessageFarTeSync.KIND_ORNAMENT,
                    x, y, z, 0, modelName, ox, oy, oz, yaw, pitch, roll, scale * randScale, null);
        }

        return null;
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !CrossTieConfig.farProxyEnabled) {
            return;
        }
        if (++deltaTickCounter >= 20) {
            deltaTickCounter = 0;
            MinecraftServer srv = MinecraftServer.getServer();
            if (srv != null && srv.getConfigurationManager() != null) {
                pollDynamicStateDeltas(srv, Math.max(CrossTieConfig.farProxyRangeChunks, 1));
            }
        }

        if (++tickCounter < TICK_INTERVAL) {
            return;
        }
        tickCounter = 0;

        MinecraftServer server = MinecraftServer.getServer();
        if (server == null || server.getConfigurationManager() == null) {
            return;
        }

        int range = Math.max(CrossTieConfig.farProxyRangeChunks, 1);
        @SuppressWarnings("unchecked")
        List<EntityPlayerMP> players = server.getConfigurationManager().playerEntityList;
        for (int p = 0; p < players.size(); p++) {
            EntityPlayerMP player = players.get(p);
            if (player == null || !(player.worldObj instanceof WorldServer) || player.worldObj.provider == null) {
                continue;
            }
            UUID uid = player.getUniqueID();
            Integer grace = graceTicksByPlayer.get(uid);
            if (grace != null && grace > 0) {
                graceTicksByPlayer.put(uid, grace - 1);
                continue;
            }
            syncPlayer((WorldServer) player.worldObj, player, range);
        }
    }

    private void syncPlayer(WorldServer ws, EntityPlayerMP player, int range) {
        int dimId = ws.provider.dimensionId;
        int pcx = ((int) Math.floor(player.posX)) >> 4;
        int pcz = ((int) Math.floor(player.posZ)) >> 4;

        UUID uid = player.getUniqueID();
        PlayerSyncCursor cursor = syncCursorByPlayer.get(uid);
        if (cursor == null) {
            cursor = new PlayerSyncCursor();
            cursor.dimId = dimId;
            cursor.pcx = pcx;
            cursor.pcz = pcz;
            cursor.nextRing = 0;
            cursor.syncedRange = range;
            syncCursorByPlayer.put(uid, cursor);
        } else if (cursor.dimId != dimId || cursor.pcx != pcx || cursor.pcz != pcz) {
            cursor.dimId = dimId;
            cursor.pcx = pcx;
            cursor.pcz = pcz;
            cursor.nextRing = 0;
            cursor.syncedRange = range;
        } else if (cursor.syncedRange != range) {
            if (range < cursor.syncedRange) {
                cursor.nextRing = Math.min(cursor.nextRing, range + 1);
            }
            cursor.syncedRange = range;
        }
        if (cursor.nextRing > range) {
            return;
        }

        Map<Integer, Set<Long>> playerDims = sentByPlayer.get(uid);
        if (playerDims == null) {
            playerDims = new HashMap<Integer, Set<Long>>();
            sentByPlayer.put(uid, playerDims);
        }
        Set<Long> sent = playerDims.get(dimId);
        if (sent == null) {
            sent = new HashSet<Long>();
            playerDims.put(dimId, sent);
        }

        Map<Long, List<FarTeDescriptor>> dimIndex = getDimMap(dimId);
        int sentThisTick = 0;
        long startNs = System.nanoTime();

        // プレイヤーの近くから外側へ向かってリング状に未送信チャンクをスキャン＆送信（前回完了リングの次から再開）
        for (int r = cursor.nextRing; r <= range && sentThisTick < MAX_CHUNKS_PER_PLAYER_TICK; r++) {
            if (System.nanoTime() - startNs >= SCAN_BUDGET_NS) {
                break;
            }
            boolean ringCompleted = true;
            if (r == 0) {
                sentThisTick += trySyncChunk(ws, dimId, dimIndex, sent, player, pcx, pcz);
                cursor.nextRing = 1;
                continue;
            }
            for (int dx = -r; dx <= r && sentThisTick < MAX_CHUNKS_PER_PLAYER_TICK; dx++) {
                if ((dx & 15) == 0 && System.nanoTime() - startNs >= SCAN_BUDGET_NS) {
                    ringCompleted = false;
                    break;
                }
                sentThisTick += trySyncChunk(ws, dimId, dimIndex, sent, player, pcx + dx, pcz - r);
                if (sentThisTick >= MAX_CHUNKS_PER_PLAYER_TICK) {
                    ringCompleted = false;
                    break;
                }
                sentThisTick += trySyncChunk(ws, dimId, dimIndex, sent, player, pcx + dx, pcz + r);
            }
            if (ringCompleted) {
                for (int dz = -r + 1; dz <= r - 1 && sentThisTick < MAX_CHUNKS_PER_PLAYER_TICK; dz++) {
                    if ((dz & 15) == 0 && System.nanoTime() - startNs >= SCAN_BUDGET_NS) {
                        ringCompleted = false;
                        break;
                    }
                    sentThisTick += trySyncChunk(ws, dimId, dimIndex, sent, player, pcx - r, pcz + dz);
                    if (sentThisTick >= MAX_CHUNKS_PER_PLAYER_TICK) {
                        ringCompleted = false;
                        break;
                    }
                    sentThisTick += trySyncChunk(ws, dimId, dimIndex, sent, player, pcx + r, pcz + dz);
                }
            }
            if (ringCompleted && sentThisTick < MAX_CHUNKS_PER_PLAYER_TICK) {
                cursor.nextRing = r + 1;
            } else {
                break;
            }
        }
    }

    private int trySyncChunk(WorldServer ws, int dimId, Map<Long, List<FarTeDescriptor>> dimIndex,
                             Set<Long> sent, EntityPlayerMP player, int cx, int cz) {
        long key = packChunkPos(cx, cz);
        if (sent.contains(key)) {
            return 0;
        }
        sent.add(key);

        List<FarTeDescriptor> list = dimIndex.get(key);
        if (list == null) {
            if (ws.getChunkProvider().chunkExists(cx, cz)) {
                Chunk loaded = ws.getChunkFromChunkCoords(cx, cz);
                list = (loaded != null) ? extractFromLoadedChunk(loaded) : Collections.<FarTeDescriptor>emptyList();
            } else {
                list = scanUnloadedChunkNbt(ws, cx, cz);
            }
            dimIndex.put(key, list);
            if (!list.isEmpty()) {
                dirtyDims.add(Integer.valueOf(dimId));
            }
        }

        if (!list.isEmpty()) {
            CrossTiePacketHandler.INSTANCE.sendTo(new MessageFarTeSync(dimId, cx, cz, list), player);
            return 1;
        }
        return 0;
    }

    /**
     * 20 tick (1秒) ごとに、サーバー上でロード中のチャンク（チャンクローダー・プレイヤー周辺）にある
     * 鉄道信号機 ({@link TileEntitySignal}) と Read-Set 登録済み動的 JS TE の状態変化のみを検出し、
     * 変化分だけを範囲内プレイヤーへ極小差分パケットで送信する。
     */
    private void pollDynamicStateDeltas(MinecraftServer server, int rangeChunks) {
        @SuppressWarnings("unchecked")
        List<EntityPlayerMP> players = server.getConfigurationManager().playerEntityList;
        if (players == null || players.isEmpty()) {
            return;
        }
        double maxDistSq = (double) (rangeChunks * 16) * (double) (rangeChunks * 16);

        // ディメンションごとにロード中プレイヤーをグルーピング
        Map<Integer, WorldServer> activeWorlds = new HashMap<Integer, WorldServer>();
        Map<Integer, List<EntityPlayerMP>> playersByDim = new HashMap<Integer, List<EntityPlayerMP>>();
        for (int i = 0; i < players.size(); i++) {
            EntityPlayerMP pl = players.get(i);
            if (pl == null || !(pl.worldObj instanceof WorldServer) || pl.worldObj.provider == null) {
                continue;
            }
            int dimId = pl.worldObj.provider.dimensionId;
            activeWorlds.put(Integer.valueOf(dimId), (WorldServer) pl.worldObj);
            List<EntityPlayerMP> list = playersByDim.get(Integer.valueOf(dimId));
            if (list == null) {
                list = new ArrayList<EntityPlayerMP>();
                playersByDim.put(Integer.valueOf(dimId), list);
            }
            list.add(pl);
        }

        for (Map.Entry<Integer, WorldServer> we : activeWorlds.entrySet()) {
            int dimId = we.getKey().intValue();
            WorldServer ws = we.getValue();
            ensureServerCacheLoaded(ws);
            List<EntityPlayerMP> dimPlayers = playersByDim.get(Integer.valueOf(dimId));
            if (dimPlayers == null || dimPlayers.isEmpty()) {
                continue;
            }

            List<SignalDelta> changedSignals = null;
            List<SnapshotDelta> changedSnapshots = null;
            List<Long> vanishedPositions = null;

            // 1. ロード済み TileEntity のモデル変更 & TileEntitySignal の現示レベル変化を検出
            Map<Long, Byte> sigMap = getSignalLevelMap(dimId);
            Map<Long, List<FarTeDescriptor>> dimIndex = indexByDim.get(dimId);
            Set<Long> modelDirtyChunks = null;
            @SuppressWarnings("unchecked")
            List<TileEntity> loadedTes = ws.loadedTileEntityList;
            for (int i = 0; i < loadedTes.size(); i++) {
                TileEntity te = loadedTes.get(i);
                if (te == null || te.isInvalid()) {
                    continue;
                }
                if (dimIndex != null && (te instanceof TileEntityMachineBase || te instanceof TileEntityOrnament
                        || te instanceof TileEntitySignal || te instanceof TileEntityConnectorBase)) {
                    long ck = packChunkPos(te.xCoord >> 4, te.zCoord >> 4);
                    List<FarTeDescriptor> chunkList = dimIndex.get(Long.valueOf(ck));
                    if (chunkList != null) {
                        String curModel = extractModelName(te);
                        for (int k = 0; k < chunkList.size(); k++) {
                            FarTeDescriptor d = chunkList.get(k);
                            if (d.x == te.xCoord && d.y == te.yCoord && d.z == te.zCoord && !curModel.equals(d.modelName)) {
                                if (modelDirtyChunks == null) {
                                    modelDirtyChunks = new HashSet<Long>();
                                }
                                modelDirtyChunks.add(Long.valueOf(ck));
                                break;
                            }
                        }
                    }
                }
                if (!(te instanceof TileEntitySignal)) {
                    continue;
                }
                TileEntitySignal sig = (TileEntitySignal) te;
                byte curLvl = (byte) (sig.getSignal() & 0xF);
                long packed = DhWorldReadSetHook.packBlockPos(sig.xCoord, sig.yCoord, sig.zCoord);
                Byte prev = sigMap.get(Long.valueOf(packed));
                if (prev == null || prev.byteValue() != curLvl) {
                    sigMap.put(Long.valueOf(packed), Byte.valueOf(curLvl));
                    // indexByDim 内の FarTeDescriptor も最新化して新規ログイン／再同期時のズレを防止
                    if (dimIndex != null) {
                        List<FarTeDescriptor> chunkList = dimIndex.get(Long.valueOf(packChunkPos(sig.xCoord >> 4, sig.zCoord >> 4)));
                        if (chunkList != null) {
                            for (int k = 0; k < chunkList.size(); k++) {
                                FarTeDescriptor d = chunkList.get(k);
                                if (d.kind == MessageFarTeSync.KIND_SIGNAL && d.x == sig.xCoord && d.y == sig.yCoord && d.z == sig.zCoord) {
                                    int newMeta = (d.meta & 0xF) | ((curLvl & 0xF) << 4);
                                    chunkList.set(k, new FarTeDescriptor(d.kind, d.x, d.y, d.z, newMeta, d.modelName,
                                            d.offsetX, d.offsetY, d.offsetZ, d.yaw, d.pitch, d.roll, d.scale, d.railNbt));
                                    dirtyDims.add(Integer.valueOf(dimId));
                                    break;
                                }
                            }
                        }
                    }
                    if (prev != null || curLvl != 0) {
                        if (changedSignals == null) {
                            changedSignals = new ArrayList<SignalDelta>();
                        }
                        changedSignals.add(new SignalDelta(sig.xCoord, sig.yCoord, sig.zCoord, curLvl));
                    }
                }
            }

            // 2. Read-Set 登録済み動的 JS TE のうち、サーバー上でロード中（チャンクローダー等）の座標ハッシュを監視
            //    WorldEdit/MCTE 等で BreakEvent なしに消去された TE もここで 1 秒以内に検知・GC 破棄する
            Map<Long, long[]> rsMap = readSetsByDim.get(dimId);
            if (rsMap != null && !rsMap.isEmpty()) {
                Map<Long, Long> hashMap = getReadSetHashMap(dimId);
                java.util.Iterator<Map.Entry<Long, long[]>> it = rsMap.entrySet().iterator();
                while (it.hasNext()) {
                    Map.Entry<Long, long[]> re = it.next();
                    long tePos = re.getKey().longValue();
                    int tx = DhWorldReadSetHook.unpackX(tePos);
                    int ty = DhWorldReadSetHook.unpackY(tePos);
                    int tz = DhWorldReadSetHook.unpackZ(tePos);
                    if (!ws.blockExists(tx, ty, tz)) {
                        continue; // サーバー側も未ロードなら完全スキップ（負荷ゼロ）
                    }
                    if (ws.getTileEntity(tx, ty, tz) == null) {
                        it.remove();
                        hashMap.remove(re.getKey());
                        dirtyDims.add(Integer.valueOf(dimId));
                        if (vanishedPositions == null) {
                            vanishedPositions = new ArrayList<Long>();
                        }
                        vanishedPositions.add(re.getKey());
                        continue;
                    }
                    long[] coords = re.getValue();
                    // Read-Set の一部でもサーバー側で未ロードの座標がある場合、
                    // 空または不完全なスナップショットでクライアントの正常キャッシュを上書きしてしまうためスキップする
                    if (!areAllCoordsLoaded(ws, coords)) {
                        continue;
                    }
                    long hash = computeReadSetHash(ws, coords);
                    Long prevHash = hashMap.get(re.getKey());
                    if (prevHash == null || prevHash.longValue() != hash) {
                        List<BlockSnapshot> snaps = captureReadSetSnapshots(ws, coords);
                        if (snaps.isEmpty()) {
                            continue;
                        }
                        hashMap.put(re.getKey(), Long.valueOf(hash));
                        if (changedSnapshots == null) {
                            changedSnapshots = new ArrayList<SnapshotDelta>();
                        }
                        changedSnapshots.add(new SnapshotDelta(tx, ty, tz, snaps));
                    }
                }
            }

            if (modelDirtyChunks != null && !modelDirtyChunks.isEmpty()) {
                for (Long ck : modelDirtyChunks) {
                    int mcx = (int) (ck.longValue() >> 32);
                    int mcz = (int) (long) ck.longValue();
                    if (ws.getChunkProvider().chunkExists(mcx, mcz)) {
                        Chunk loaded = ws.getChunkFromChunkCoords(mcx, mcz);
                        if (loaded != null) {
                            indexLoadedChunk(dimId, loaded);
                            List<FarTeDescriptor> updated = getDimMap(dimId).get(ck);
                            if (updated != null && !updated.isEmpty()) {
                                MessageFarTeSync syncPkt = new MessageFarTeSync(dimId, mcx, mcz, updated);
                                double centerX = (mcx << 4) + 8.0D;
                                double centerZ = (mcz << 4) + 8.0D;
                                for (int p = 0; p < dimPlayers.size(); p++) {
                                    EntityPlayerMP pl = dimPlayers.get(p);
                                    double dx = centerX - pl.posX;
                                    double dz = centerZ - pl.posZ;
                                    if (dx * dx + dz * dz <= maxDistSq) {
                                        CrossTiePacketHandler.INSTANCE.sendTo(syncPkt, pl);
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if ((changedSignals == null || changedSignals.isEmpty())
                    && (changedSnapshots == null || changedSnapshots.isEmpty())
                    && (vanishedPositions == null || vanishedPositions.isEmpty())) {
                continue;
            }

            // 範囲内のプレイヤーへ差分送信
            for (int p = 0; p < dimPlayers.size(); p++) {
                EntityPlayerMP pl = dimPlayers.get(p);
                MessageFarTeStateDelta pkt = new MessageFarTeStateDelta(dimId);
                if (changedSignals != null) {
                    for (int i = 0; i < changedSignals.size(); i++) {
                        SignalDelta sd = changedSignals.get(i);
                        double dx = sd.x - pl.posX;
                        double dz = sd.z - pl.posZ;
                        if (dx * dx + dz * dz <= maxDistSq) {
                            pkt.signalDeltas.add(sd);
                        }
                    }
                }
                if (changedSnapshots != null) {
                    for (int i = 0; i < changedSnapshots.size(); i++) {
                        SnapshotDelta sn = changedSnapshots.get(i);
                        double dx = sn.teX - pl.posX;
                        double dz = sn.teZ - pl.posZ;
                        if (dx * dx + dz * dz <= maxDistSq) {
                            pkt.snapshotDeltas.add(sn);
                        }
                    }
                }
                if (vanishedPositions != null) {
                    pkt.removedPositions.addAll(vanishedPositions);
                }
                if (!pkt.isEmpty()) {
                    CrossTiePacketHandler.INSTANCE.sendTo(pkt, pl);
                }
            }
        }
    }

    private static String extractModelName(TileEntity te) {
        if (te instanceof TileEntityMachineBase) {
            String n = ((TileEntityMachineBase) te).getModelName();
            return n != null ? n : "";
        }
        if (te instanceof TileEntityOrnament) {
            String n = ((TileEntityOrnament) te).getModelName();
            return n != null ? n : "";
        }
        if (te instanceof TileEntitySignal) {
            String n = ((TileEntitySignal) te).getModelName();
            return n != null ? n : "";
        }
        if (te instanceof TileEntityConnectorBase) {
            String n = ((TileEntityConnectorBase) te).getModelName();
            return n != null ? n : "";
        }
        return "";
    }

    private static boolean areAllCoordsLoaded(WorldServer ws, long[] coords) {
        if (coords == null || coords.length == 0) {
            return false;
        }
        for (int i = 0; i < coords.length; i++) {
            int x = DhWorldReadSetHook.unpackX(coords[i]);
            int y = DhWorldReadSetHook.unpackY(coords[i]);
            int z = DhWorldReadSetHook.unpackZ(coords[i]);
            if (!ws.blockExists(x, y, z)) {
                return false;
            }
        }
        return true;
    }

    private static long computeReadSetHash(WorldServer ws, long[] coords) {
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < coords.length; i++) {
            int x = DhWorldReadSetHook.unpackX(coords[i]);
            int y = DhWorldReadSetHook.unpackY(coords[i]);
            int z = DhWorldReadSetHook.unpackZ(coords[i]);
            if (!ws.blockExists(x, y, z)) {
                continue;
            }
            Block b = ws.getBlock(x, y, z);
            int id = Block.getIdFromBlock(b);
            int meta = ws.getBlockMetadata(x, y, z);
            h = (h ^ id) * 0x100000001b3L;
            h = (h ^ meta) * 0x100000001b3L;
            TileEntity te = ws.getTileEntity(x, y, z);
            if (te instanceof TileEntityCommandBlock) {
                String cmd = ((TileEntityCommandBlock) te).func_145993_a().func_145753_i();
                h = (h ^ (cmd != null ? cmd.hashCode() : 0)) * 0x100000001b3L;
            } else if (te instanceof TileEntityElectricalWiring) {
                TileEntityElectricalWiring ew = (TileEntityElectricalWiring) te;
                h = (h ^ (ew.isActivated ? 1 : 0)) * 0x100000001b3L;
                h = (h ^ DhWorldReadSetHook.readWiringSignalIfPresent(ew)) * 0x100000001b3L;
            }
        }
        return h;
    }

    private static List<BlockSnapshot> captureReadSetSnapshots(WorldServer ws, long[] coords) {
        List<BlockSnapshot> list = new ArrayList<BlockSnapshot>(coords.length);
        for (int i = 0; i < coords.length; i++) {
            int x = DhWorldReadSetHook.unpackX(coords[i]);
            int y = DhWorldReadSetHook.unpackY(coords[i]);
            int z = DhWorldReadSetHook.unpackZ(coords[i]);
            if (!ws.blockExists(x, y, z)) {
                continue;
            }
            Block b = ws.getBlock(x, y, z);
            String bName = Block.blockRegistry.getNameForObject(b);
            int meta = ws.getBlockMetadata(x, y, z);
            byte teKind = DhWorldReadSetHook.TE_KIND_NONE;
            String cmd = "";
            boolean act = false;
            int wSig = 0;
            TileEntity te = ws.getTileEntity(x, y, z);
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
