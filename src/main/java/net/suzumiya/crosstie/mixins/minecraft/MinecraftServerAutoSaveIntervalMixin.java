package net.suzumiya.crosstie.mixins.minecraft;

import net.minecraft.server.MinecraftServer;
import net.suzumiya.crosstie.CrossTieConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * {@link MinecraftServer#tick()} の自動保存周期（バニラ既定 900 tick = 45 秒）を
 * {@link CrossTieConfig#autoSaveIntervalTicks}（既定 6000 tick = 5 分）へ変更する Mixin。
 *
 * <p>
 * {@code /save-on} を維持したまま保存間隔のみを延ばすことで、チャンクアンロード（メモリ解放）を
 * 正常に機能させつつ自動保存による定期スパイク頻度を抑える。
 * Hodgepodge の同機能（{@code MixinMinecraftServer_AutoSaveInterval}）が存在する環境では
 * {@link net.suzumiya.crosstie.mixins.CrossTieMixinPlugin} 側で本 Mixin をスキップし Hodgepodge を優先する。
 * </p>
 */
@Mixin(MinecraftServer.class)
public abstract class MinecraftServerAutoSaveIntervalMixin {

    @ModifyConstant(
            method = { "tick", "func_71217_p" },
            constant = @Constant(intValue = 900),
            require = 0)
    private int crosstie$modifyAutoSaveInterval(int original) {
        int configured = CrossTieConfig.autoSaveIntervalTicks;
        return configured >= 20 ? configured : 20;
    }
}
