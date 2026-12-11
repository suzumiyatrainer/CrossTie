package net.suzumiya.crosstie.mixins.rtm;

import jp.ngt.rtm.electric.TileEntityConnectorBase;
import jp.ngt.rtm.modelpack.cfg.ConnectorConfig;
import jp.ngt.rtm.modelpack.modelset.ModelSetConnector;
import net.minecraft.nbt.NBTTagCompound;
import net.suzumiya.crosstie.accessors.rtm.IConnectorWirePosDirty;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Rebuilds RTM's transient connector endpoint after a tile entity is reloaded. */
@Mixin(value = TileEntityConnectorBase.class, remap = false)
public abstract class TileEntityConnectorWirePosMixin implements IConnectorWirePosDirty {

    @Unique
    private boolean crosstie$wirePosDirty = true;

    @Override
    public void crosstie$markWirePosDirty() {
        this.crosstie$wirePosDirty = true;
    }

    @Inject(method = "readFromNBT", at = @At("TAIL"), remap = false)
    private void crosstie$invalidateWirePosAfterRead(NBTTagCompound nbt, CallbackInfo ci) {
        this.crosstie$wirePosDirty = true;
    }

    @Inject(method = "setModelName", at = @At("TAIL"), remap = false)
    private void crosstie$invalidateWirePosAfterModelChange(String modelName, CallbackInfo ci) {
        this.crosstie$wirePosDirty = true;
    }

    @Inject(method = "getWirePos", at = @At("HEAD"), remap = false)
    private void crosstie$ensureWirePosInitialized(CallbackInfoReturnable<?> ci) {
        if (!this.crosstie$wirePosDirty) {
            return;
        }

        TileEntityConnectorBase connector = (TileEntityConnectorBase) (Object) this;
        ModelSetConnector modelSet = connector.getModelSet();
        if (modelSet == null || modelSet.isDummy()) {
            return;
        }

        ConnectorConfig config = modelSet.getConfig();
        if (config != null) {
            connector.updateWirePos(config);
            this.crosstie$wirePosDirty = false;
        }
    }
}
