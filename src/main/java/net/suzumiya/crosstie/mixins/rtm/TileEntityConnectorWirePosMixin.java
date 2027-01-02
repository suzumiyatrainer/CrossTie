package net.suzumiya.crosstie.mixins.rtm;

import jp.ngt.ngtlib.math.Vec3;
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

/**
 * Rebuilds RTM's transient connector endpoint after a tile entity is reloaded
 * or whenever its offset/rotation changes on the client.
 */
@Mixin(value = TileEntityConnectorBase.class, remap = false)
public abstract class TileEntityConnectorWirePosMixin implements IConnectorWirePosDirty {

    @Unique
    private boolean crosstie$wirePosDirty = true;

    @Unique
    private float crosstie$lastOffsetX = Float.NaN;
    @Unique
    private float crosstie$lastOffsetY = Float.NaN;
    @Unique
    private float crosstie$lastOffsetZ = Float.NaN;
    @Unique
    private float crosstie$lastYaw = Float.NaN;
    @Unique
    private float crosstie$lastPitch = Float.NaN;
    @Unique
    private float crosstie$lastRoll = Float.NaN;
    @Unique
    private ModelSetConnector crosstie$lastModelSet = null;

    @Override
    public void crosstie$markWirePosDirty() {
        this.crosstie$wirePosDirty = true;
    }

    @Inject(method = { "readFromNBT", "func_145839_a" }, at = @At("TAIL"), require = 0, remap = false)
    private void crosstie$invalidateWirePosAfterRead(NBTTagCompound nbt, CallbackInfo ci) {
        this.crosstie$wirePosDirty = true;
    }

    @Inject(method = "setModelName", at = @At("TAIL"), require = 0, remap = false)
    private void crosstie$invalidateWirePosAfterModelChange(String modelName, CallbackInfo ci) {
        this.crosstie$wirePosDirty = true;
    }

    @Inject(method = "getWirePos", at = @At("HEAD"), require = 0, remap = false)
    private void crosstie$ensureWirePosInitialized(CallbackInfoReturnable<Vec3> ci) {
        TileEntityConnectorBase connector = (TileEntityConnectorBase) (Object) this;
        float ox = connector.getOffsetX();
        float oy = connector.getOffsetY();
        float oz = connector.getOffsetZ();
        float yaw = connector.getRotationYaw();
        float pitch = connector.getRotationPitch();
        float roll = connector.getRotationRoll();

        boolean transformChanged = ox != this.crosstie$lastOffsetX
                || oy != this.crosstie$lastOffsetY
                || oz != this.crosstie$lastOffsetZ
                || yaw != this.crosstie$lastYaw
                || pitch != this.crosstie$lastPitch
                || roll != this.crosstie$lastRoll;

        if (!this.crosstie$wirePosDirty && !transformChanged && connector.wirePos != Vec3.ZERO) {
            return;
        }

        ModelSetConnector modelSet = connector.getModelSet();
        if (modelSet == null || modelSet.isDummy()) {
            return;
        }

        ConnectorConfig config = modelSet.getConfig();
        if (config != null) {
            connector.updateWirePos(config);
            this.crosstie$lastOffsetX = ox;
            this.crosstie$lastOffsetY = oy;
            this.crosstie$lastOffsetZ = oz;
            this.crosstie$lastYaw = yaw;
            this.crosstie$lastPitch = pitch;
            this.crosstie$lastRoll = roll;
            this.crosstie$lastModelSet = modelSet;
            this.crosstie$wirePosDirty = false;
        }
    }
}
