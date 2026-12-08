package net.suzumiya.crosstie.mixins.mcte;

import jp.ngt.mcte.MCTE;
import jp.ngt.mcte.MCTEKeyHandlerServer;
import jp.ngt.mcte.editor.EditorManager;
import net.minecraft.entity.player.EntityPlayer;
import net.suzumiya.crosstie.server.McteLastUndoManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * エディタをクリアした状態（{@link EditorManager} に Editor が存在しない状態）でも
 * 直前の操作 1 回分を Undo できるようにするサーバー側キーハンドラ Mixin。
 */
@Mixin(value = MCTEKeyHandlerServer.class, remap = false)
public abstract class MCTEKeyHandlerServerUndoMixin {

    @Inject(method = "onKeyDown", at = @At("HEAD"), cancellable = true, remap = false)
    private void crosstie$allowUndoAfterEditorCleared(EntityPlayer player, byte keyCode, CallbackInfo ci) {
        if (keyCode == MCTE.KEY_Undo && player != null && EditorManager.INSTANCE.getEditor(player) == null) {
            McteLastUndoManager.undoLastForPlayer(player);
            ci.cancel();
        }
    }
}
