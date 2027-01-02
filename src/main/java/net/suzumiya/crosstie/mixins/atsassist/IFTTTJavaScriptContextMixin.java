package net.suzumiya.crosstie.mixins.atsassist;

import jp.kaiz.atsassistmod.block.tileentity.TileEntityIFTTT;
import jp.ngt.rtm.entity.train.EntityTrainBase;
import net.suzumiya.crosstie.script.ScriptOriginContext;
import net.suzumiya.crosstie.script.ScriptOriginMeta;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

/**
 * ATSAssistMod の IFTTT JavaScript 実行 ({@code doThat}) 時に
 * ワールド・座標・スクリプト名・設置者 UUID・列車名を {@link ScriptOriginContext} へ連携する Late Mixin。
 */
@Mixin(targets = "jp.kaiz.atsassistmod.ifttt.IFTTTContainer$That$ATSAssist$JavaScript", remap = false)
public abstract class IFTTTJavaScriptContextMixin {

    @Shadow
    private String jsText;

    @Shadow
    private UUID uuid;

    @Shadow
    private String scriptName;

    @Inject(method = "doThat", at = @At("HEAD"), require = 0)
    private void crosstie$pushAtsAssistContext(TileEntityIFTTT tile, EntityTrainBase train, boolean first,
            CallbackInfo ci) {
        String worldName = "world";
        int dimId = 0;
        int x = 0;
        int y = 0;
        int z = 0;
        if (tile != null) {
            x = tile.xCoord;
            y = tile.yCoord;
            z = tile.zCoord;
            if (tile.getWorldObj() != null) {
                if (tile.getWorldObj().getWorldInfo() != null
                        && tile.getWorldObj().getWorldInfo().getWorldName() != null) {
                    worldName = tile.getWorldObj().getWorldInfo().getWorldName();
                }
                if (tile.getWorldObj().provider != null) {
                    dimId = tile.getWorldObj().provider.dimensionId;
                }
            }
        }
        String trainName = "";
        if (train != null) {
            try {
                trainName = train.getModelName();
            } catch (Throwable ignored) {
            }
        }
        ScriptOriginMeta meta = ScriptOriginMeta.forAtsAssist(worldName, dimId, x, y, z,
                this.scriptName != null ? this.scriptName : "", this.uuid, trainName,
                this.jsText != null ? this.jsText : "");
        ScriptOriginContext.push(meta);
    }

    @Inject(method = "doThat", at = @At("RETURN"), require = 0)
    private void crosstie$popAtsAssistContext(TileEntityIFTTT tile, EntityTrainBase train, boolean first,
            CallbackInfo ci) {
        ScriptOriginContext.pop();
    }
}
