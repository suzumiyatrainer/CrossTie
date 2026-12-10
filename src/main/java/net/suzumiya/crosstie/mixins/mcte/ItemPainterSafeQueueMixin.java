package net.suzumiya.crosstie.mixins.mcte;

import jp.ngt.mcte.item.ItemPainter;
import net.minecraft.block.Block;
import net.minecraft.world.World;
import net.suzumiya.crosstie.server.SafeMcteQueue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * {@link ItemPainter} のブロック設置を {@link SafeMcteQueue} 経由に統合し、
 * 大半径ペイント時のサーバー負荷集中を防止する。
 */
@Mixin(value = ItemPainter.class, remap = false)
public abstract class ItemPainterSafeQueueMixin {

    @Redirect(
            method = "placeBlocks",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;setBlock(IIILnet/minecraft/block/Block;II)Z", remap = true),
            remap = false,
            require = 0)
    private boolean crosstie$submitPainterBlockToSafeQueue(
            World world, int x, int y, int z, Block block, int meta, int flags) {
        return SafeMcteQueue.INSTANCE.submit(world, x, y, z, block, meta, null, true);
    }

    @Redirect(
            method = "placeBlocks",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;func_147465_d(IIILnet/minecraft/block/Block;II)Z", remap = false),
            remap = false,
            require = 0)
    private boolean crosstie$submitPainterBlockToSafeQueueSrg(
            World world, int x, int y, int z, Block block, int meta, int flags) {
        return SafeMcteQueue.INSTANCE.submit(world, x, y, z, block, meta, null, true);
    }
}
