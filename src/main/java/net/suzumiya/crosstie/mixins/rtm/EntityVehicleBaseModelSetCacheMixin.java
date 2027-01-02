package net.suzumiya.crosstie.mixins.rtm;

import jp.ngt.rtm.entity.vehicle.EntityVehicleBase;
import jp.ngt.rtm.modelpack.cfg.VehicleBaseConfig;
import jp.ngt.rtm.modelpack.modelset.ModelSetVehicleBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * P2-T5: {@link EntityVehicleBase#getModelSet()} の超ホットパスにおける毎回の
 * {@code DataWatcher.getWatchableObjectString(20)}（{@code ReadWriteLock}＋{@code HashMap}）を
 * 1 Tick 1 回同期チェックのキャッシュで O(1) ロックレス化する。
 * 共通クラスのみ使用（専用サーバー非破綻）。
 */
@Mixin(value = EntityVehicleBase.class, remap = false)
public abstract class EntityVehicleBaseModelSetCacheMixin<T extends VehicleBaseConfig> {

    @Shadow
    private ModelSetVehicleBase<T> myModelSet;

    @Unique
    private int crosstie$modelSetVerifiedTick = Integer.MIN_VALUE;

    @Inject(method = "getModelSet", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void crosstie$fastReturnCachedModelSet(CallbackInfoReturnable<ModelSetVehicleBase<T>> cir) {
        ModelSetVehicleBase<T> cached = this.myModelSet;
        EntityVehicleBase<?> self = (EntityVehicleBase<?>) (Object) this;
        if (cached != null && !cached.isDummy() && this.crosstie$modelSetVerifiedTick == self.ticksExisted) {
            cir.setReturnValue(cached);
        }
    }

    @Inject(method = "getModelSet", at = @At("RETURN"), require = 0, remap = false)
    private void crosstie$markModelSetVerified(CallbackInfoReturnable<ModelSetVehicleBase<T>> cir) {
        ModelSetVehicleBase<T> res = cir.getReturnValue();
        if (res != null && !res.isDummy()) {
            EntityVehicleBase<?> self = (EntityVehicleBase<?>) (Object) this;
            this.crosstie$modelSetVerifiedTick = self.ticksExisted;
        }
    }

    @Inject(method = "setModelName", at = @At("HEAD"), require = 0, remap = false)
    private void crosstie$invalidateModelSetCacheOnSet(String par1, CallbackInfo ci) {
        this.crosstie$modelSetVerifiedTick = Integer.MIN_VALUE;
    }
}
