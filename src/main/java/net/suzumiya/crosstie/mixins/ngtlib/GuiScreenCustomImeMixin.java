package net.suzumiya.crosstie.mixins.ngtlib;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.gui.GuiScreenCustom;
import jp.ngt.ngtlib.gui.GuiTextFieldCustom;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * {@link GuiScreenCustom} を閉じる際にフォーカス中の {@link GuiTextFieldCustom} を確実に解除し、
 * IME 入力状態がゲーム画面に残留するのを防ぐクライアント専用 Mixin。
 */
@SideOnly(Side.CLIENT)
@Mixin(value = GuiScreenCustom.class, remap = false)
public abstract class GuiScreenCustomImeMixin extends GuiScreen {

    @Shadow
    protected List<GuiTextFieldCustom> textFields;

    @Shadow
    protected GuiTextField currentTextField;

    @Inject(method = { "onGuiClosed", "func_146281_b" }, at = @At("HEAD"), require = 0, remap = false)
    private void crosstie$releaseTextFieldFocusOnClose(CallbackInfo ci) {
        if (this.currentTextField != null) {
            this.currentTextField.setFocused(false);
            this.currentTextField = null;
        }
        if (this.textFields != null) {
            for (int i = 0; i < this.textFields.size(); i++) {
                GuiTextFieldCustom f = this.textFields.get(i);
                if (f != null && f.isFocused()) {
                    f.setFocused(false);
                }
            }
        }
    }
}
