package net.suzumiya.crosstie.mixins.angelica;

import jp.ngt.ngtlib.renderer.GLHelper;
import jp.ngt.rtm.rail.TileEntityLargeRailCore;
import net.minecraft.client.Minecraft;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.accessors.rtm.ISwitchDynamicDisplayListHolder;
import net.suzumiya.crosstie.utils.CrossTieDiagnostics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Syncs block rebuild requests from Angelica/Celeritas to RTM rail TESR
 * lighting.
 * <p>
 * When a block update occurs (e.g., placing/removing a light source),
 * Angelica's
 * {@code scheduleRebuildForBlockArea()} rebuilds the chunk mesh but does not
 * notify
 * TESRs. This mixin detects RTM rail tile entities in the affected area and
 * forces
 * them to recompile their display lists so lighting updates are reflected
 * immediately.
 * <p>
 * 案C改善: チャンク一括ロード由来リビルド・未生成レール・50 tick（2.5秒）以内の連続発火を抑止し、
 * 静的レール再コンパイルの暴走を防止する。
 */
@Mixin(org.embeddedt.embeddium.impl.render.terrain.SimpleWorldRenderer.class)
public abstract class AngelicaRebuildSyncRTMRailMixin {

    /** 同一レールへの連続 rebuildSync 発火を抑止するクールダウン（tick: 50 tick = 2.5秒） */
    @Unique
    private static final long CROSSTIE$REBUILD_SYNC_COOLDOWN_TICKS = 50L;

    /**
     * Injected at the tail of scheduleRebuildForBlockArea to sync lighting to RTM
     * rails.
     */
    @Inject(method = "scheduleRebuildForBlockArea", at = @At("TAIL"), require = 0, remap = false)
    private void crosstie$syncRails(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, boolean important,
            CallbackInfo ci) {
        if (!CrossTieConfig.fixAngelicaRebuildSync) {
            return;
        }
        // チャンク全体一括ロード（例: S26PacketMapChunkBulk の 16x256x16 リビルド）は
        // 初回 DisplayList 生成や BRIGHTNESS_PENDING_RENDER_KEY で自動処理されるため除外する。
        if ((maxY - minY) >= 64 && (maxX - minX) >= 15 && (maxZ - minZ) >= 15) {
            return;
        }

        World clientWorld = Minecraft.getMinecraft().theWorld;
        if (clientWorld == null) {
            return;
        }
        long worldTime = clientWorld.getTotalWorldTime();

        // Iterate through chunks that intersect the rebuild region instead of the global TileEntity list.
        int chunkMinX = minX >> 4;
        int chunkMaxX = maxX >> 4;
        int chunkMinZ = minZ >> 4;
        int chunkMaxZ = maxZ >> 4;

        for (int cx = chunkMinX; cx <= chunkMaxX; cx++) {
            for (int cz = chunkMinZ; cz <= chunkMaxZ; cz++) {
                if (!clientWorld.getChunkProvider().chunkExists(cx, cz)) {
                    continue;
                }
                net.minecraft.world.chunk.Chunk chunk = clientWorld.getChunkFromChunkCoords(cx, cz);
                @SuppressWarnings("unchecked")
                java.util.Collection<TileEntity> chunkTiles = ((java.util.Map<?, TileEntity>) chunk.chunkTileEntityMap).values();
                for (TileEntity te : chunkTiles) {
                    if (te instanceof TileEntityLargeRailCore) {
                        TileEntityLargeRailCore rail = (TileEntityLargeRailCore) te;
                        int tx = te.xCoord;
                        int ty = te.yCoord;
                        int tz = te.zCoord;
                        if (tx >= minX && tx <= maxX && ty >= minY && ty <= maxY && tz >= minZ && tz <= maxZ) {
                            // まだ DisplayList が未生成のレールは !hasGLList で自動コンパイルされるためスキップ
                            if (rail.glLists == null || rail.glLists.length == 0 || !GLHelper.isValid(rail.glLists[0])) {
                                continue;
                            }
                            if (rail instanceof ISwitchDynamicDisplayListHolder) {
                                ISwitchDynamicDisplayListHolder holder = (ISwitchDynamicDisplayListHolder) rail;
                                long lastTick = holder.crosstie$getLastRebuildSyncTick();
                                if (lastTick != Long.MIN_VALUE
                                        && worldTime >= lastTick
                                        && (worldTime - lastTick) < CROSSTIE$REBUILD_SYNC_COOLDOWN_TICKS) {
                                    continue;
                                }
                                holder.crosstie$setLastRebuildSyncTick(worldTime);
                                holder.crosstie$incrementRebuildGeneration();
                                holder.crosstie$setLastRerenderReason(CrossTieDiagnostics.RAIL_COMPILE_REASON_REBUILD_SYNC);
                            }
                            rail.shouldRerenderRail = true;
                        }
                    }
                }
            }
        }
    }
}
