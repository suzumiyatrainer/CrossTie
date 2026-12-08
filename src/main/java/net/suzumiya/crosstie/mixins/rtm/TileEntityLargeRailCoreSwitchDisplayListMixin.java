package net.suzumiya.crosstie.mixins.rtm;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.ngtlib.renderer.DisplayList;
import jp.ngt.ngtlib.renderer.GLHelper;
import jp.ngt.rtm.rail.TileEntityLargeRailBase;
import jp.ngt.rtm.rail.TileEntityLargeRailCore;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.server.S35PacketUpdateTileEntity;
import net.suzumiya.crosstie.accessors.rtm.ISwitchDynamicDisplayListHolder;
import net.suzumiya.crosstie.client.CrossTieRailScriptLeakCleaner;
import net.suzumiya.crosstie.utils.CrossTieDiagnostics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Arrays;

/**
 * 2-6 + 案A/案C/タスク7: {@link TileEntityLargeRailCore} の
 * 分岐静止時動的キャッシュ、遠距離 LOD 動的リプレイキャッシュ（subRails 対応）、
 * 再コンパイル診断理由、および外部スクリプト強参照リーク解放を管理するクライアント専用 Mixin。
 */
@SideOnly(Side.CLIENT)
@Mixin(value = TileEntityLargeRailCore.class, remap = false)
public abstract class TileEntityLargeRailCoreSwitchDisplayListMixin extends TileEntityLargeRailBase
        implements ISwitchDynamicDisplayListHolder {

    @Unique
    private DisplayList crosstie$switchDynamicGLList;

    @Unique
    private int crosstie$switchDynamicStateKey = Integer.MIN_VALUE;

    @Unique
    private DisplayList[] crosstie$lodDynamicGLLists;

    @Unique
    private int[] crosstie$lodDynamicStateKeys;

    @Unique
    private boolean crosstie$inFarLodTier = false;

    @Unique
    private int crosstie$dynamicWarmupFrames = 0;

    @Unique
    private int crosstie$rebuildGeneration = 0;

    @Unique
    private int crosstie$lastRerenderReason = CrossTieDiagnostics.RAIL_COMPILE_REASON_OTHER;

    @Unique
    private long crosstie$lastRebuildSyncTick = Long.MIN_VALUE;

    @Inject(method = "deleteGLList", at = @At("TAIL"), require = 0, remap = false)
    private void crosstie$onDeleteGLList(CallbackInfo ci) {
        this.crosstie$cleanupAllClientRailCaches();
    }

    @Inject(method = "invalidate", at = @At("TAIL"), require = 0, remap = true)
    private void crosstie$onClientInvalidate(CallbackInfo ci) {
        if (this.worldObj != null && this.worldObj.isRemote) {
            this.crosstie$cleanupAllClientRailCaches();
        }
    }

    @Inject(method = "onDataPacket", at = @At("TAIL"), require = 0, remap = true)
    private void crosstie$onClientDataPacket(NetworkManager net, S35PacketUpdateTileEntity pkt, CallbackInfo ci) {
        this.crosstie$rebuildGeneration++;
        this.crosstie$lastRerenderReason = CrossTieDiagnostics.RAIL_COMPILE_REASON_DATA_PACKET;
    }

    @Unique
    private void crosstie$cleanupAllClientRailCaches() {
        this.crosstie$deleteSwitchDynamicGLList();
        this.crosstie$deleteLodDynamicGLLists();
        CrossTieRailScriptLeakCleaner.cleanupRailTileEntity((TileEntityLargeRailCore) (Object) this);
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

    @Unique
    private void crosstie$ensureLodCapacity(int railIndex) {
        int needed = railIndex + 1;
        if (this.crosstie$lodDynamicGLLists == null || this.crosstie$lodDynamicGLLists.length < needed) {
            this.crosstie$lodDynamicGLLists = (this.crosstie$lodDynamicGLLists == null)
                    ? new DisplayList[needed]
                    : Arrays.copyOf(this.crosstie$lodDynamicGLLists, needed);
        }
        if (this.crosstie$lodDynamicStateKeys == null || this.crosstie$lodDynamicStateKeys.length < needed) {
            int oldLen = (this.crosstie$lodDynamicStateKeys == null) ? 0 : this.crosstie$lodDynamicStateKeys.length;
            this.crosstie$lodDynamicStateKeys = (this.crosstie$lodDynamicStateKeys == null)
                    ? new int[needed]
                    : Arrays.copyOf(this.crosstie$lodDynamicStateKeys, needed);
            Arrays.fill(this.crosstie$lodDynamicStateKeys, oldLen, needed, Integer.MIN_VALUE);
        }
    }

    @Override
    public DisplayList crosstie$getLodDynamicGLList(int railIndex) {
        if (railIndex < 0 || this.crosstie$lodDynamicGLLists == null || railIndex >= this.crosstie$lodDynamicGLLists.length) {
            return null;
        }
        return this.crosstie$lodDynamicGLLists[railIndex];
    }

    @Override
    public void crosstie$setLodDynamicGLList(int railIndex, DisplayList list) {
        if (railIndex < 0) {
            return;
        }
        this.crosstie$ensureLodCapacity(railIndex);
        this.crosstie$lodDynamicGLLists[railIndex] = list;
    }

    @Override
    public int crosstie$getLodDynamicStateKey(int railIndex) {
        if (railIndex < 0 || this.crosstie$lodDynamicStateKeys == null || railIndex >= this.crosstie$lodDynamicStateKeys.length) {
            return Integer.MIN_VALUE;
        }
        return this.crosstie$lodDynamicStateKeys[railIndex];
    }

    @Override
    public void crosstie$setLodDynamicStateKey(int railIndex, int key) {
        if (railIndex < 0) {
            return;
        }
        this.crosstie$ensureLodCapacity(railIndex);
        this.crosstie$lodDynamicStateKeys[railIndex] = key;
    }

    @Override
    public void crosstie$deleteLodDynamicGLLists() {
        if (this.crosstie$lodDynamicGLLists != null) {
            for (int i = 0; i < this.crosstie$lodDynamicGLLists.length; i++) {
                DisplayList dl = this.crosstie$lodDynamicGLLists[i];
                if (dl != null) {
                    GLHelper.deleteGLList(dl);
                    this.crosstie$lodDynamicGLLists[i] = null;
                }
            }
            this.crosstie$lodDynamicGLLists = null;
        }
        this.crosstie$lodDynamicStateKeys = null;
        this.crosstie$dynamicWarmupFrames = 0;
    }

    @Override
    public boolean crosstie$isInFarLodTier() {
        return this.crosstie$inFarLodTier;
    }

    @Override
    public void crosstie$setInFarLodTier(boolean far) {
        this.crosstie$inFarLodTier = far;
    }

    @Override
    public int crosstie$getDynamicWarmupFrames() {
        return this.crosstie$dynamicWarmupFrames;
    }

    @Override
    public void crosstie$incrementDynamicWarmupFrames() {
        if (this.crosstie$dynamicWarmupFrames < 1000) {
            this.crosstie$dynamicWarmupFrames++;
        }
    }

    @Override
    public int crosstie$getRebuildGeneration() {
        return this.crosstie$rebuildGeneration;
    }

    @Override
    public void crosstie$incrementRebuildGeneration() {
        this.crosstie$rebuildGeneration++;
    }

    @Override
    public int crosstie$getLastRerenderReason() {
        return this.crosstie$lastRerenderReason;
    }

    @Override
    public void crosstie$setLastRerenderReason(int reason) {
        this.crosstie$lastRerenderReason = reason;
    }

    @Override
    public long crosstie$getLastRebuildSyncTick() {
        return this.crosstie$lastRebuildSyncTick;
    }

    @Override
    public void crosstie$setLastRebuildSyncTick(long tick) {
        this.crosstie$lastRebuildSyncTick = tick;
    }
}
