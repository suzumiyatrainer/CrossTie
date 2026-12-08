package net.suzumiya.crosstie.mixins.mcte;

import cpw.mods.fml.common.gameevent.InputEvent.KeyInputEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.mcte.MCTE;
import jp.ngt.mcte.MCTEKeyHandlerClient;
import jp.ngt.mcte.network.PacketMCTEKey;
import jp.ngt.ngtlib.util.NGTUtil;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.player.EntityPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * エディタをクリアした後（{@code EntityEditor} がワールドに存在しない状態）でも、
 * エディタアイテムを手に持っていれば Undo キーでサーバーへ Undo パケットを送信できるようにする。
 */
@SideOnly(Side.CLIENT)
@Mixin(value = MCTEKeyHandlerClient.class, remap = false)
public abstract class MCTEKeyHandlerClientUndoMixin {

    @Shadow
    @Final
    public static KeyBinding keyUndo;

    @Inject(method = "keyDown", at = @At("TAIL"), remap = false)
    private void crosstie$sendUndoEvenWithoutActiveEditor(KeyInputEvent event, CallbackInfo ci) {
        EntityPlayer player = NGTUtil.getClientPlayer();
        if (player != null && NGTUtil.isEquippedItem(player, MCTE.editor) && keyUndo.isPressed()) {
            MCTE.NETWORK_WRAPPER.sendToServer(new PacketMCTEKey(player, MCTE.KEY_Undo));
        }
    }
}
