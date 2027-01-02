package net.suzumiya.crosstie.server;

import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.suzumiya.crosstie.network.CrossTiePacketHandler;
import net.suzumiya.crosstie.network.MessageMaterialOverrideDelta;
import net.suzumiya.crosstie.network.MessageMaterialOverrideSync;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * サーバー権威の材質上書き同期ストア。
 * 文字列パスとプリミティブ ID/座標のみ保持し、OpenGL やクライアント専用クラスを一切参照しない。
 */
public final class MaterialOverrideSyncStore {

    public static final int MAX_PATH_LENGTH = 256;

    /** dimId -> (UUID -> live entityId) */
    private static final Map<Integer, Map<UUID, Integer>> LIVE_ENTITY_IDS = new ConcurrentHashMap<Integer, Map<UUID, Integer>>();

    private MaterialOverrideSyncStore() {
    }

    public static boolean isValidPath(String path) {
        if (path == null || path.isEmpty() || path.length() > MAX_PATH_LENGTH) {
            return false;
        }
        return !path.contains("..");
    }

    public static void registerLiveEntity(Entity entity) {
        if (entity == null || entity.worldObj == null || entity.worldObj.isRemote || entity.worldObj.provider == null) {
            return;
        }
        int dimId = entity.worldObj.provider.dimensionId;
        Map<UUID, Integer> map = LIVE_ENTITY_IDS.get(dimId);
        if (map == null) {
            map = new ConcurrentHashMap<UUID, Integer>();
            LIVE_ENTITY_IDS.put(dimId, map);
        }
        map.put(entity.getPersistentID(), entity.getEntityId());
    }

    public static void setTextureSynced(Object target, int targetMat, String path) {
        if (target == null || !isValidPath(path)) {
            return;
        }
        int mat = targetMat & 0xFF;

        if (target instanceof Entity) {
            Entity entity = (Entity) target;
            World world = entity.worldObj;
            if (world == null || world.isRemote) {
                return;
            }
            registerLiveEntity(entity);
            MaterialOverrideWorldData data = MaterialOverrideWorldData.get(world);
            if (data == null) {
                return;
            }
            UUID uuid = entity.getPersistentID();
            Map<Integer, String> mats = data.entityOverrides.get(uuid);
            if (mats == null) {
                mats = new HashMap<Integer, String>();
                data.entityOverrides.put(uuid, mats);
            }
            if (path.equals(mats.get(mat))) {
                return; // 重複送信抑止
            }
            mats.put(mat, path);
            data.markDirty();

            int dimId = world.provider != null ? world.provider.dimensionId : 0;
            broadcastToDimension(world, MessageMaterialOverrideDelta.forEntitySet(dimId, entity.getEntityId(), mat, path));
        } else if (target instanceof TileEntity) {
            TileEntity te = (TileEntity) target;
            World world = te.getWorldObj();
            if (world == null || world.isRemote) {
                return;
            }
            MaterialOverrideWorldData data = MaterialOverrideWorldData.get(world);
            if (data == null) {
                return;
            }
            long key = MaterialOverrideWorldData.packBlockPos(te.xCoord, te.yCoord, te.zCoord);
            Map<Integer, String> mats = data.tileOverrides.get(key);
            if (mats == null) {
                mats = new HashMap<Integer, String>();
                data.tileOverrides.put(key, mats);
            }
            if (path.equals(mats.get(mat))) {
                return;
            }
            mats.put(mat, path);
            data.markDirty();

            int dimId = world.provider != null ? world.provider.dimensionId : 0;
            broadcastToDimension(world,
                    MessageMaterialOverrideDelta.forTileSet(dimId, te.xCoord, te.yCoord, te.zCoord, mat, path));
        }
    }

    public static void resetTextureSynced(Object target, int targetMat) {
        if (target == null) {
            return;
        }
        int mat = targetMat & 0xFF;

        if (target instanceof Entity) {
            Entity entity = (Entity) target;
            World world = entity.worldObj;
            if (world == null || world.isRemote) {
                return;
            }
            MaterialOverrideWorldData data = MaterialOverrideWorldData.get(world);
            if (data == null) {
                return;
            }
            UUID uuid = entity.getPersistentID();
            Map<Integer, String> mats = data.entityOverrides.get(uuid);
            if (mats == null || mats.remove(mat) == null) {
                return;
            }
            if (mats.isEmpty()) {
                data.entityOverrides.remove(uuid);
            }
            data.markDirty();

            int dimId = world.provider != null ? world.provider.dimensionId : 0;
            broadcastToDimension(world, MessageMaterialOverrideDelta.forEntityReset(dimId, entity.getEntityId(), mat));
        } else if (target instanceof TileEntity) {
            TileEntity te = (TileEntity) target;
            World world = te.getWorldObj();
            if (world == null || world.isRemote) {
                return;
            }
            MaterialOverrideWorldData data = MaterialOverrideWorldData.get(world);
            if (data == null) {
                return;
            }
            long key = MaterialOverrideWorldData.packBlockPos(te.xCoord, te.yCoord, te.zCoord);
            Map<Integer, String> mats = data.tileOverrides.get(key);
            if (mats == null || mats.remove(mat) == null) {
                return;
            }
            if (mats.isEmpty()) {
                data.tileOverrides.remove(key);
            }
            data.markDirty();

            int dimId = world.provider != null ? world.provider.dimensionId : 0;
            broadcastToDimension(world,
                    MessageMaterialOverrideDelta.forTileReset(dimId, te.xCoord, te.yCoord, te.zCoord, mat));
        }
    }

    public static void resetAllTexturesSynced(Object target) {
        if (target == null) {
            return;
        }
        if (target instanceof Entity) {
            Entity entity = (Entity) target;
            World world = entity.worldObj;
            if (world == null || world.isRemote) {
                return;
            }
            MaterialOverrideWorldData data = MaterialOverrideWorldData.get(world);
            if (data == null) {
                return;
            }
            if (data.entityOverrides.remove(entity.getPersistentID()) == null) {
                return;
            }
            data.markDirty();

            int dimId = world.provider != null ? world.provider.dimensionId : 0;
            broadcastToDimension(world, MessageMaterialOverrideDelta.forEntityResetAll(dimId, entity.getEntityId()));
        } else if (target instanceof TileEntity) {
            TileEntity te = (TileEntity) target;
            World world = te.getWorldObj();
            if (world == null || world.isRemote) {
                return;
            }
            MaterialOverrideWorldData data = MaterialOverrideWorldData.get(world);
            if (data == null) {
                return;
            }
            long key = MaterialOverrideWorldData.packBlockPos(te.xCoord, te.yCoord, te.zCoord);
            if (data.tileOverrides.remove(key) == null) {
                return;
            }
            data.markDirty();

            int dimId = world.provider != null ? world.provider.dimensionId : 0;
            broadcastToDimension(world,
                    MessageMaterialOverrideDelta.forTileResetAll(dimId, te.xCoord, te.yCoord, te.zCoord));
        }
    }

    public static String getTexture(Object target, int targetMat) {
        if (target == null) {
            return "";
        }
        int mat = targetMat & 0xFF;
        if (target instanceof Entity) {
            Entity entity = (Entity) target;
            World world = entity.worldObj;
            if (world == null || world.isRemote) {
                return "";
            }
            MaterialOverrideWorldData data = MaterialOverrideWorldData.get(world);
            if (data == null) {
                return "";
            }
            Map<Integer, String> mats = data.entityOverrides.get(entity.getPersistentID());
            String path = mats != null ? mats.get(mat) : null;
            return path != null ? path : "";
        } else if (target instanceof TileEntity) {
            TileEntity te = (TileEntity) target;
            World world = te.getWorldObj();
            if (world == null || world.isRemote) {
                return "";
            }
            MaterialOverrideWorldData data = MaterialOverrideWorldData.get(world);
            if (data == null) {
                return "";
            }
            long key = MaterialOverrideWorldData.packBlockPos(te.xCoord, te.yCoord, te.zCoord);
            Map<Integer, String> mats = data.tileOverrides.get(key);
            String path = mats != null ? mats.get(mat) : null;
            return path != null ? path : "";
        }
        return "";
    }

    public static void syncEntityToPlayer(Entity target, EntityPlayerMP player) {
        if (target == null || player == null || target.worldObj == null || target.worldObj.isRemote) {
            return;
        }
        registerLiveEntity(target);
        MaterialOverrideWorldData data = MaterialOverrideWorldData.get(target.worldObj);
        if (data == null) {
            return;
        }
        Map<Integer, String> mats = data.entityOverrides.get(target.getPersistentID());
        if (mats == null || mats.isEmpty()) {
            return;
        }
        int dimId = target.worldObj.provider != null ? target.worldObj.provider.dimensionId : 0;
        List<MessageMaterialOverrideSync.Entry> entries = new ArrayList<MessageMaterialOverrideSync.Entry>(mats.size());
        for (Map.Entry<Integer, String> e : mats.entrySet()) {
            entries.add(MessageMaterialOverrideSync.Entry.forEntity(target.getEntityId(), e.getKey(), e.getValue()));
        }
        CrossTiePacketHandler.INSTANCE.sendTo(new MessageMaterialOverrideSync(dimId, entries), player);
    }

    public static void syncChunkTilesToPlayer(World world, int chunkX, int chunkZ, EntityPlayerMP player) {
        if (world == null || world.isRemote || player == null) {
            return;
        }
        MaterialOverrideWorldData data = MaterialOverrideWorldData.get(world);
        if (data == null || data.tileOverrides.isEmpty()) {
            return;
        }
        int dimId = world.provider != null ? world.provider.dimensionId : 0;
        List<MessageMaterialOverrideSync.Entry> entries = new ArrayList<MessageMaterialOverrideSync.Entry>();
        for (Map.Entry<Long, Map<Integer, String>> teEntry : data.tileOverrides.entrySet()) {
            long packed = teEntry.getKey();
            int x = MaterialOverrideWorldData.unpackX(packed);
            int z = MaterialOverrideWorldData.unpackZ(packed);
            if ((x >> 4) != chunkX || (z >> 4) != chunkZ) {
                continue;
            }
            int y = MaterialOverrideWorldData.unpackY(packed);
            for (Map.Entry<Integer, String> m : teEntry.getValue().entrySet()) {
                entries.add(MessageMaterialOverrideSync.Entry.forTile(x, y, z, m.getKey(), m.getValue()));
            }
        }
        if (!entries.isEmpty()) {
            sendChunkedSync(dimId, entries, player);
        }
    }

    /**
     * ログイン・ディメンション移動時に、DH 遠景プロキシ分も含めてディメンション全体の
     * 稼働中 Entity & TileEntity のオーバーライドをプレイヤーへ一括同期する。
     */
    public static void syncDimensionToPlayer(World world, EntityPlayerMP player) {
        if (world == null || world.isRemote || player == null) {
            return;
        }
        MaterialOverrideWorldData data = MaterialOverrideWorldData.get(world);
        if (data == null) {
            return;
        }
        int dimId = world.provider != null ? world.provider.dimensionId : 0;
        List<MessageMaterialOverrideSync.Entry> entries = new ArrayList<MessageMaterialOverrideSync.Entry>();

        Map<UUID, Integer> liveIds = LIVE_ENTITY_IDS.get(dimId);
        if (liveIds != null && !data.entityOverrides.isEmpty()) {
            for (Map.Entry<UUID, Map<Integer, String>> ent : data.entityOverrides.entrySet()) {
                Integer entityId = liveIds.get(ent.getKey());
                if (entityId == null) {
                    continue;
                }
                for (Map.Entry<Integer, String> m : ent.getValue().entrySet()) {
                    entries.add(MessageMaterialOverrideSync.Entry.forEntity(entityId.intValue(), m.getKey(),
                            m.getValue()));
                }
            }
        }

        if (!data.tileOverrides.isEmpty()) {
            for (Map.Entry<Long, Map<Integer, String>> teEntry : data.tileOverrides.entrySet()) {
                long packed = teEntry.getKey();
                int x = MaterialOverrideWorldData.unpackX(packed);
                int y = MaterialOverrideWorldData.unpackY(packed);
                int z = MaterialOverrideWorldData.unpackZ(packed);
                for (Map.Entry<Integer, String> m : teEntry.getValue().entrySet()) {
                    entries.add(MessageMaterialOverrideSync.Entry.forTile(x, y, z, m.getKey(), m.getValue()));
                }
            }
        }

        if (!entries.isEmpty()) {
            sendChunkedSync(dimId, entries, player);
        }
    }

    private static void sendChunkedSync(int dimId, List<MessageMaterialOverrideSync.Entry> entries,
            EntityPlayerMP player) {
        final int batchSize = 64;
        for (int i = 0; i < entries.size(); i += batchSize) {
            int end = Math.min(entries.size(), i + batchSize);
            List<MessageMaterialOverrideSync.Entry> slice = new ArrayList<MessageMaterialOverrideSync.Entry>(
                    entries.subList(i, end));
            CrossTiePacketHandler.INSTANCE.sendTo(new MessageMaterialOverrideSync(dimId, slice), player);
        }
    }

    @SuppressWarnings("unchecked")
    private static void broadcastToDimension(World world, MessageMaterialOverrideDelta pkt) {
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null || server.getConfigurationManager() == null) {
            return;
        }
        int dimId = world.provider != null ? world.provider.dimensionId : 0;
        List<EntityPlayerMP> players = server.getConfigurationManager().playerEntityList;
        for (int i = 0; i < players.size(); i++) {
            EntityPlayerMP player = players.get(i);
            if (player != null && player.dimension == dimId) {
                CrossTiePacketHandler.INSTANCE.sendTo(pkt, player);
            }
        }
    }

    public static void onWorldUnload(int dimId) {
        LIVE_ENTITY_IDS.remove(dimId);
    }

    public static void clearAll() {
        LIVE_ENTITY_IDS.clear();
    }
}
