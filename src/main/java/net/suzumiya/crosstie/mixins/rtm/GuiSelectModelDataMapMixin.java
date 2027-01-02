package net.suzumiya.crosstie.mixins.rtm;

import jp.ngt.rtm.gui.GuiSelectModel;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.client.datamap.CrossTieDataMapSession;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * {@code GuiSelectModel#openDataMapEditor()} の既存呼び出しのみを上書きし、
 * CrossTie のリアルタイム監視＆直接操作ウィンドウ（最前面固定・複数ウィンドウ・リサイズ対応）を開く Mixin。
 * {@code GuiSelectModel} 自体は閉じずそのまま維持する。
 */
@Mixin(targets = "jp.ngt.rtm.gui.GuiSelectModel", remap = false)
public abstract class GuiSelectModelDataMapMixin {

    @Inject(method = "openDataMapEditor", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void crosstie$openEnhancedDataMapWindow(CallbackInfo ci) {
        if (!CrossTieConfig.enableEnhancedDataMapEditor) {
            return;
        }
        if (CrossTieDataMapSession.INSTANCE.openFromGuiSelectModel((GuiSelectModel) (Object) this)) {
            ci.cancel();
        }
    }
}
