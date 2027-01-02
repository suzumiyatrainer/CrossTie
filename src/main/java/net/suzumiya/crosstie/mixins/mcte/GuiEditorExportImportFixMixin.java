package net.suzumiya.crosstie.mixins.mcte;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.mcte.gui.GuiEditor;
import net.minecraft.client.gui.GuiButton;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * {@link GuiEditor} の Export (502) / Import (503) 実行直後に
 * 空の {@code sendPacket()} が余分に連続送信されてサーバー側と競合するのを防ぐクライアント専用 Mixin。
 */
@SideOnly(Side.CLIENT)
@Mixin(value = GuiEditor.class, remap = false)
public abstract class GuiEditorExportImportFixMixin {

    @Shadow
    private void exportBlocks() {
    }

    @Shadow
    private void importBlocks() {
    }

    @Inject(method = { "actionPerformed", "func_146284_a" }, at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void crosstie$handleExportImportWithoutDuplicatePacket(GuiButton button, CallbackInfo ci) {
        if (button == null) {
            return;
        }
        if (button.id == 502) {
            this.exportBlocks();
            ci.cancel();
        } else if (button.id == 503) {
            this.importBlocks();
            ci.cancel();
        }
    }
}
