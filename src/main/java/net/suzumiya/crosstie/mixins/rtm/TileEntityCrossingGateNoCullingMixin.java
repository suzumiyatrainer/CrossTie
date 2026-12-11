package net.suzumiya.crosstie.mixins.rtm;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.rtm.block.tileentity.TileEntityCrossingGate;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.client.dh.DistantHorizonsCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@SuppressWarnings("all")
@Mixin(targets = "jp.ngt.rtm.block.tileentity.TileEntityMachineBase", remap = false)
public abstract class TileEntityCrossingGateNoCullingMixin {

    /**
     * クライアント描画距離 + 1 チャンク（DH 有効時は DH 最大描画距離）を上限とする。
     */
    @Unique
    private static double crosstie$getMaxRenderDistanceSq() {
        return DistantHorizonsCompat.getEffectiveRenderDistanceSq(1);
    }

    /**
     * @author CrossTie
     * @reason Prevent frustum culling: return INFINITE_EXTENT_AABB so that
     *         Angelica's TileEntityRenderBoundsRegistry classifies this as INFINITE
     *         and always renders it regardless of view direction.
     *         Uses @Inject because the method is inherited from TileEntityMachineBase,
     *         not directly declared in TileEntityCrossingGate, so @Overwrite would fail.
     */
    @Inject(method = "getRenderBoundingBox", at = @At("HEAD"), cancellable = true, remap = false)
    @SideOnly(Side.CLIENT)
    public void injectGetRenderBoundingBox(CallbackInfoReturnable<AxisAlignedBB> cir) {
        if (!CrossTieConfig.disableSignalCulling) {
            return;
        }
        if ((Object) this instanceof TileEntityCrossingGate) {
            cir.setReturnValue(TileEntity.INFINITE_EXTENT_AABB);
        }
    }

    /**
     * @author CrossTie
     * @reason Limit max render distance to (renderDistanceChunks * 32) blocks
     *         to avoid rendering crossing gates at extreme distances in non-Angelica environments.
     */
    @Inject(method = "getMaxRenderDistanceSquared", at = @At("HEAD"), cancellable = true, remap = false)
    @SideOnly(Side.CLIENT)
    public void injectMaxRenderDistanceSquared(CallbackInfoReturnable<Double> cir) {
        if (!CrossTieConfig.disableSignalCulling) {
            return;
        }
        if ((Object) this instanceof TileEntityCrossingGate) {
            cir.setReturnValue(crosstie$getMaxRenderDistanceSq());
        }
    }

}