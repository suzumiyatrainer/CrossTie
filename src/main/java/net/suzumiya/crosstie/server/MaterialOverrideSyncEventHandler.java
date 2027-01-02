package net.suzumiya.crosstie.server;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent.PlayerChangedDimensionEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent.PlayerLoggedInEvent;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.event.entity.player.PlayerEvent.StartTracking;
import net.minecraftforge.event.world.ChunkWatchEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.suzumiya.crosstie.utils.texture.CrossTieTextureOverrideManager;

/**
 * 材質上書き状態の自動復元・途中参加/再接近/DH 遠景同期およびワールドアンロード時クリーンアップを管理するイベントハンドラ。
 */
public final class MaterialOverrideSyncEventHandler {

    public static final MaterialOverrideSyncEventHandler INSTANCE = new MaterialOverrideSyncEventHandler();

    private MaterialOverrideSyncEventHandler() {
    }

    @SubscribeEvent
    public void onEntityJoinWorld(EntityJoinWorldEvent event) {
        if (event.world != null && !event.world.isRemote && event.entity != null) {
            MaterialOverrideSyncStore.registerLiveEntity(event.entity);
        }
    }

    @SubscribeEvent
    public void onStartTracking(StartTracking event) {
        if (event.entityPlayer instanceof EntityPlayerMP && event.target != null) {
            MaterialOverrideSyncStore.syncEntityToPlayer(event.target, (EntityPlayerMP) event.entityPlayer);
        }
    }

    @SubscribeEvent
    public void onChunkWatch(ChunkWatchEvent.Watch event) {
        if (event.player != null && event.player.worldObj != null && !event.player.worldObj.isRemote
                && event.chunk != null) {
            MaterialOverrideSyncStore.syncChunkTilesToPlayer(event.player.worldObj, event.chunk.chunkXPos,
                    event.chunk.chunkZPos, event.player);
        }
    }

    @SubscribeEvent
    public void onPlayerLoggedIn(PlayerLoggedInEvent event) {
        if (event.player instanceof EntityPlayerMP && event.player.worldObj != null) {
            MaterialOverrideSyncStore.syncDimensionToPlayer(event.player.worldObj, (EntityPlayerMP) event.player);
        }
    }

    @SubscribeEvent
    public void onPlayerChangedDimension(PlayerChangedDimensionEvent event) {
        if (event.player instanceof EntityPlayerMP && event.player.worldObj != null) {
            MaterialOverrideSyncStore.syncDimensionToPlayer(event.player.worldObj, (EntityPlayerMP) event.player);
        }
    }

    @SubscribeEvent
    public void onWorldUnload(WorldEvent.Unload event) {
        if (event.world == null) {
            return;
        }
        if (event.world.isRemote) {
            CrossTieTextureOverrideManager.clearAll();
        } else if (event.world.provider != null) {
            MaterialOverrideSyncStore.onWorldUnload(event.world.provider.dimensionId);
        }
    }
}
