package net.suzumiya.crosstie.mixins.ngtlib;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.gui.GuiTextFieldCustom;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiTextField;
import net.suzumiya.crosstie.client.Lwjgl3ifyImeBridgeHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * NGTLib {@link GuiTextFieldCustom}（MCTE ミニチュア設定画面・RTM 検索/カスタム名入力欄等）で
 * lwjgl3ify 等の IME ブリッジによる日本語入力を有効化するクライアント専用 Mixin。
 *
 * <p>{@code GuiTextFieldCustom} は {@link GuiTextField} を継承しつつ {@code setFocused} /
 * {@code textboxKeyTyped} を {@code super} 呼び出し無しで完全オーバーライドしているため、
 * 親クラス側の IME フォーカスフックおよび {@code TextFieldHandler.textBuffer} が一切機能していなかった。
 * 本 Mixin で親フォーカス通知と IME 確定バッファの吸い上げを橋渡しする。</p>
 */
@SideOnly(Side.CLIENT)
@Mixin(value = GuiTextFieldCustom.class, remap = false)
public abstract class GuiTextFieldCustomImeMixin extends GuiTextField {

    protected GuiTextFieldCustomImeMixin(FontRenderer font, int x, int y, int w, int h) {
        super(font, x, y, w, h);
    }

    @Shadow
    protected FontRenderer fontRenderer;

    @Shadow
    protected String text;

    @Shadow
    protected int lineScrollOffset;

    @Shadow
    protected int cursorPosition;

    @Shadow
    protected boolean isFocused;

    @Shadow
    protected boolean isEnabled;

    @Shadow
    public abstract void writeText(String text);

    /**
     * lwjgl3ify の {@code GuiTextFieldExt#lwjgl3ify$getCaretOffset()} を
     * {@link GuiTextFieldCustom} 自身のフィールドでオーバーライドし、
     * 予測変換ウィンドウを実際のカーソル位置へ正確に追従させる。
     */
    @SuppressWarnings("unused")
    public int lwjgl3ify$getCaretOffset() {
        FontRenderer font = this.fontRenderer != null ? this.fontRenderer : Minecraft.getMinecraft().fontRenderer;
        if (font == null || this.text == null) {
            return 0;
        }
        int scroll = Math.max(0, Math.min(this.lineScrollOffset, this.text.length()));
        String visible = font.trimStringToWidth(this.text.substring(scroll), this.getWidth());
        int caret = Math.max(0, Math.min(this.cursorPosition - scroll, visible.length()));
        return font.getStringWidth(visible.substring(0, caret));
    }

    @Inject(method = { "setFocused", "func_146195_b" }, at = @At("TAIL"), require = 0, remap = false)
    private void crosstie$syncSuperFocusForIme(boolean focused, CallbackInfo ci) {
        super.setFocused(this.isFocused);
    }

    @Inject(method = { "textboxKeyTyped", "func_146201_a" }, at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void crosstie$consumeImeBufferOnKeyTyped(char word, int code, CallbackInfoReturnable<Boolean> cir) {
        if (!this.isFocused || !this.isEnabled) {
            return;
        }
        String imeText = Lwjgl3ifyImeBridgeHelper.consumePendingText();
        if (imeText != null && !imeText.isEmpty()) {
            this.writeText(imeText);
            cir.setReturnValue(Boolean.TRUE);
        }
    }

    @Inject(method = { "updateCursorCounter", "func_146178_a" }, at = @At("HEAD"), require = 0, remap = false)
    private void crosstie$consumeImeBufferOnTick(CallbackInfo ci) {
        if (!this.isFocused || !this.isEnabled) {
            return;
        }
        String imeText = Lwjgl3ifyImeBridgeHelper.consumePendingText();
        if (imeText != null && !imeText.isEmpty()) {
            this.writeText(imeText);
        }
    }
}
