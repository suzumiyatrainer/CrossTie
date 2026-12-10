package net.suzumiya.crosstie.mixins.mcte;

import jp.ngt.mcte.block.TileEntityMinesweeper;
import jp.ngt.mcte.editor.Editor;
import jp.ngt.mcte.editor.EntityEditor;
import jp.ngt.mcte.editor.WorldSnapshot;
import jp.ngt.ngtlib.block.BlockSet;
import jp.ngt.ngtlib.util.Stack;
import net.minecraft.block.BlockLeavesBase;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.suzumiya.crosstie.server.McteLastUndoManager;
import net.suzumiya.crosstie.server.SafeMcteQueue;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * {@link Editor} のブロック設置を {@link SafeMcteQueue} 経由に統合し、
 * スレッドセーフ化・Tick分割適用・高負荷スロットリングを導入する。
 */
@Mixin(value = Editor.class, remap = false)
public abstract class EditorSafeQueueMixin {

    @Shadow
    @Final
    private Stack<WorldSnapshot> history;

    @Shadow
    public abstract World getWorld();

    @Shadow
    public abstract EntityEditor getEntity();

    @Inject(method = "setBlock(IIILjp/ngt/ngtlib/block/BlockSet;)V", at = @At("HEAD"), cancellable = true, remap = false)
    private void crosstie$submitBlockToSafeQueue(int px, int py, int pz, BlockSet blockSet, CallbackInfo ci) {
        if (blockSet == null) {
            ci.cancel();
            return;
        }
        World world = this.getWorld();
        if (world == null || world.isRemote) {
            return;
        }

        int meta = blockSet.metadata;
        if (blockSet.block instanceof BlockLeavesBase && (meta < 4 || meta > 7)) {
            meta = (meta & 3) + 4;
        }

        boolean updateLight = true;
        if (McteLastUndoManager.isUndoRestoring()) {
            SafeMcteQueue.INSTANCE.submitForUndo(world, px, py, pz, blockSet.block, meta, blockSet.nbt, updateLight);
        } else {
            SafeMcteQueue.INSTANCE.submit(world, px, py, pz, blockSet.block, meta, blockSet.nbt, updateLight);
        }
        ci.cancel();
    }

    /**
     * {@code record()} で積まれたスナップショットをプレイヤー単位の直前Undo履歴にも保持する。
     */
    @Redirect(method = "record", at = @At(value = "INVOKE", target = "Ljp/ngt/ngtlib/util/Stack;push(Ljava/lang/Object;)V"), remap = false)
    private void crosstie$saveSnapshotForClearUndo(Stack<WorldSnapshot> stack, Object element) {
        WorldSnapshot snapshot = (WorldSnapshot) element;
        stack.push(snapshot);
        McteLastUndoManager.saveSnapshot((Editor) (Object) this, snapshot);
    }

    /**
     * {@code undo()} 実行時、自身の履歴が空でもクリア前に保存した直前操作を復元できるようにする。
     */
    @Inject(method = "undo", at = @At("HEAD"), cancellable = true, remap = false)
    private void crosstie$undoWithClearFallback(CallbackInfo ci) {
        Editor self = (Editor) (Object) this;
        WorldSnapshot snapshot = this.history.pop();
        if (snapshot != null) {
            McteLastUndoManager.beginUndoRestore();
            try {
                snapshot.restore(self);
            } finally {
                McteLastUndoManager.endUndoRestore();
            }
            WorldSnapshot nextTop = this.history.pop();
            if (nextTop != null) {
                this.history.push(nextTop);
            }
            McteLastUndoManager.updateOrRemoveAfterNormalUndo(self, nextTop);
        } else if (this.getEntity() != null) {
            McteLastUndoManager.undoLastForPlayer(this.getEntity().getPlayer());
        }
        ci.cancel();
    }

    /**
     * Minesweeper 生成時に 4096 ブロックを超えてキュー遅延が発生した場合でも {@code getTileEntity} の戻り値 null
     * による NPE を防止する。
     */
    @Redirect(method = "editBlocks", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;getTileEntity(III)Lnet/minecraft/tileentity/TileEntity;", remap = true), remap = false, require = 0)
    private TileEntity crosstie$guardNullMinesweeperTile(World world, int x, int y, int z) {
        TileEntity tile = world.getTileEntity(x, y, z);
        if (tile == null) {
            return new TileEntityMinesweeper();
        }
        return tile;
    }

    @Redirect(method = "editBlocks", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;func_147438_o(III)Lnet/minecraft/tileentity/TileEntity;", remap = false), remap = false, require = 0)
    private TileEntity crosstie$guardNullMinesweeperTileSrg(World world, int x, int y, int z) {
        TileEntity tile = world.getTileEntity(x, y, z);
        if (tile == null) {
            return new TileEntityMinesweeper();
        }
        return tile;
    }
}
