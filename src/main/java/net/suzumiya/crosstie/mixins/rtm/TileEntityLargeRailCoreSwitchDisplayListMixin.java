package net.suzumiya.crosstie.mixins.rtm;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.renderer.DisplayList;
import jp.ngt.ngtlib.renderer.GLHelper;
import jp.ngt.rtm.rail.TileEntityLargeRailBase;
import jp.ngt.rtm.rail.TileEntityLargeRailCore;
import net.suzumiya.crosstie.accessors.rtm.ISwitchDynamicDisplayListHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 2-6: {@link TileEntityLargeRailCore} の分岐レール静止時動的パーツ用 DisplayList を
 * 安全に解放管理するクライアント専用 Mixin。
 */
@SideOnly(Side.CLIENT)
@Mixin(value = TileEntityLargeRailCore.class, remap = false)
public abstract class TileEntityLargeRailCoreSwitchDisplayListMixin extends TileEntityLargeRailBase
        implements ISwitchDynamicDisplayListHolder {

    @Unique
    private DisplayList crosstie$switchDynamicGLList;

    @Unique
    private int crosstie$switchDynamicStateKey = Integer.MIN_VALUE;

    @Inject(method = "deleteGLList", at = @At("TAIL"), require = 0, remap = false)
    private void crosstie$onDeleteGLList(CallbackInfo ci) {
        this.crosstie$deleteSwitchDynamicGLList();
    }

    @Override
    public DisplayList crosstie$getSwitchDynamicGLList() {
        return this.crosstie$switchDynamicGLList;
    }

    @Override
    public void crosstie$setSwitchDynamicGLList(DisplayList list) {
        this.crosstie$switchDynamicGLList = list;
    }

    @Override
    public int crosstie$getSwitchDynamicStateKey() {
        return this.crosstie$switchDynamicStateKey;
    }

    @Override
    public void crosstie$setSwitchDynamicStateKey(int key) {
        this.crosstie$switchDynamicStateKey = key;
    }

    @Override
    public void crosstie$deleteSwitchDynamicGLList() {
        if (this.crosstie$switchDynamicGLList != null) {
            GLHelper.deleteGLList(this.crosstie$switchDynamicGLList);
            this.crosstie$switchDynamicGLList = null;
        }
        this.crosstie$switchDynamicStateKey = Integer.MIN_VALUE;
    }
}
