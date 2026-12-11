package net.suzumiya.crosstie.mixins.vanilla;

import net.minecraft.world.chunk.Chunk;
import net.suzumiya.crosstie.server.dh.DistantHorizonsChunkSync;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * {@link Chunk#setChunkModified()} 時に、Distant Horizons (DH) 導入環境であれば
 * 変更されたチャンクを {@link DistantHorizonsChunkSync} へ通知する Mixin。
 *
 * <p>WorldEdit-Remastered の {@code //set}・{@code //paste}・{@code //undo} や
 * MCTE の大量編集で {@code PlayerInteractEvent} が発火しない場合でも、
 * DH の LOD 地形が自動的に最新状態へ更新されるようにする。</p>
 */
@Mixin(Chunk.class)
public abstract class ChunkModifiedDhSyncMixin {

    @Inject(method = { "setChunkModified", "func_76630_e" }, at = @At("TAIL"), require = 0)
    private void crosstie$notifyDhOnChunkModified(CallbackInfo ci) {
        Chunk self = (Chunk) (Object) this;
        if (self.worldObj != null && !self.worldObj.isRemote && DistantHorizonsChunkSync.isAvailable()) {
            DistantHorizonsChunkSync.INSTANCE.markChunkDirty(self.worldObj, self.xPosition, self.zPosition);
        }
    }
}
