package net.suzumiya.crosstie.server.dh;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import jp.ngt.rtm.block.tileentity.TileEntityMachineBase;
import jp.ngt.rtm.block.tileentity.TileEntityOrnament;
import jp.ngt.rtm.electric.TileEntityConnectorBase;
import jp.ngt.rtm.electric.TileEntitySignal;
import jp.ngt.rtm.rail.TileEntityLargeRailCore;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.RegionFile;
import net.minecraft.world.chunk.storage.RegionFileCache;
import net.minecraftforge.event.world.ChunkDataEvent;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.network.CrossTiePacketHandler;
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

    @SubscribeEvent
    public void onWorldUnload(WorldEvent.Unload event) {
        if (event.world instanceof WorldServer && event.world.provider != null) {
            indexByDim.remove(event.world.provider.dimensionId);
        }
    }

    @SubscribeEvent
    public void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.player != null) {
            UUID uid = event.player.getUniqueID();
            sentByPlayer.remove(uid);
            graceTicksByPlayer.put(uid, LOGIN_GRACE_TICKS);
        }
    }

    @SubscribeEvent
    public void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.player != null) {
            UUID uid = event.player.getUniqueID();
            sentByPlayer.remove(uid);
            graceTicksByPlayer.remove(uid);
        }
    }

    @SubscribeEvent
    public void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.player != null) {
            UUID uid = event.player.getUniqueID();
            sentByPlayer.remove(uid);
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
        }
    }

    public void clear() {
        indexByDim.clear();
        sentByPlayer.clear();
        graceTicksByPlayer.clear();
    }

    private void indexLoadedChunk(int dimId, Chunk chunk) {
        List<FarTeDescriptor> list = extractFromLoadedChunk(chunk);
        long key = packChunkPos(chunk.xPosition, chunk.zPosition);
        getDimMap(dimId).put(key, list);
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
                return new FarTeDescriptor(MessageFarTeSync.KIND_MACHINE,
                        te.xCoord, te.yCoord, te.zCoord, meta, m.getModelName(),
                        m.getOffsetX(), m.getOffsetY(), m.getOffsetZ(),
                        m.getRotationYaw(), m.getRotationPitch(), m.getRotationRoll(),
                        m.getScale(), null);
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
                return new FarTeDescriptor(MessageFarTeSync.KIND_SIGNAL,
                        te.xCoord, te.yCoord, te.zCoord, meta, s.getModelName(),
                        s.getOffsetX(), s.getOffsetY(), s.getOffsetZ(),
                        s.getBlockDirection(),
                        s.getRotationPitch(), s.getRotationRoll(),
                        s.getScale(), null);
            }
            if (te instanceof TileEntityConnectorBase) {
                TileEntityConnectorBase c = (TileEntityConnectorBase) te;
                return new FarTeDescriptor(MessageFarTeSync.KIND_CONNECTOR,
                        te.xCoord, te.yCoord, te.zCoord, meta, c.getModelName(),
                        c.getOffsetX(), c.getOffsetY(), c.getOffsetZ(),
                        c.getRotationYaw(), c.getRotationPitch(), c.getRotationRoll(),
                        c.getScale(), null);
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
                FarTeDescriptor desc = descriptorFromRawNbt(nbt);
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

    private static FarTeDescriptor descriptorFromRawNbt(NBTTagCompound nbt) {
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
                || id.contains("RailCore") || id.contains("RailSwitchCore") || id.contains("RailSlopeCore")) {
            return new FarTeDescriptor(MessageFarTeSync.KIND_RAIL,
                    x, y, z, 0, "",
                    0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F, (NBTTagCompound) nbt.copy());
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
            return new FarTeDescriptor(MessageFarTeSync.KIND_MACHINE,
                    x, y, z, meta, modelName, ox, oy, oz, yaw, pitch, roll, scale, null);
        }

        // RTM 信号機 (TileEntitySignal は "blockDir" に 0..3 の向きを保存し、RenderSignal は blockDir * 90F で回転)
        if ("TESignal".equals(id) || id.contains("Signal")) {
            int dir = nbt.hasKey("blockDir") ? nbt.getInteger("blockDir") : nbt.getInteger("Dir");
            return new FarTeDescriptor(MessageFarTeSync.KIND_SIGNAL,
                    x, y, z, 0, modelName, ox, oy, oz, dir * 90.0F, pitch, roll, scale, null);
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

        Map<Integer, Set<Long>> playerDims = sentByPlayer.get(player.getUniqueID());
        if (playerDims == null) {
            playerDims = new HashMap<Integer, Set<Long>>();
            sentByPlayer.put(player.getUniqueID(), playerDims);
        }
        Set<Long> sent = playerDims.get(dimId);
        if (sent == null) {
            sent = new HashSet<Long>();
            playerDims.put(dimId, sent);
        }

        Map<Long, List<FarTeDescriptor>> dimIndex = getDimMap(dimId);
        int sentThisTick = 0;
        long startNs = System.nanoTime();

        // プレイヤーの近くから外側へ向かってリング状に未送信チャンクをスキャン＆送信
        for (int r = 0; r <= range && sentThisTick < MAX_CHUNKS_PER_PLAYER_TICK; r++) {
            if (System.nanoTime() - startNs >= SCAN_BUDGET_NS) {
                break;
            }
            if (r == 0) {
                sentThisTick += trySyncChunk(ws, dimId, dimIndex, sent, player, pcx, pcz);
                continue;
            }
            for (int dx = -r; dx <= r && sentThisTick < MAX_CHUNKS_PER_PLAYER_TICK; dx++) {
                if (System.nanoTime() - startNs >= SCAN_BUDGET_NS) break;
                sentThisTick += trySyncChunk(ws, dimId, dimIndex, sent, player, pcx + dx, pcz - r);
                if (sentThisTick >= MAX_CHUNKS_PER_PLAYER_TICK) break;
                sentThisTick += trySyncChunk(ws, dimId, dimIndex, sent, player, pcx + dx, pcz + r);
            }
            for (int dz = -r + 1; dz <= r - 1 && sentThisTick < MAX_CHUNKS_PER_PLAYER_TICK; dz++) {
                if (System.nanoTime() - startNs >= SCAN_BUDGET_NS) break;
                sentThisTick += trySyncChunk(ws, dimId, dimIndex, sent, player, pcx - r, pcz + dz);
                if (sentThisTick >= MAX_CHUNKS_PER_PLAYER_TICK) break;
                sentThisTick += trySyncChunk(ws, dimId, dimIndex, sent, player, pcx + r, pcz + dz);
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
        }

        if (!list.isEmpty()) {
            CrossTiePacketHandler.INSTANCE.sendTo(new MessageFarTeSync(dimId, cx, cz, list), player);
            return 1;
        }
        return 0;
    }
}
