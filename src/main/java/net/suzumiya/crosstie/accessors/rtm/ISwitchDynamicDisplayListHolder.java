package net.suzumiya.crosstie.accessors.rtm;

import jp.ngt.ngtlib.renderer.DisplayList;

/**
 * 分岐レール静止時の動的パーツ用 DisplayList キャッシュ、および
 * 遠距離 LOD（案A）動的リプレイキャッシュ・診断メタデータを {@code TileEntityLargeRailCore} に保持させるアクセサ。
 */
public interface ISwitchDynamicDisplayListHolder {
    DisplayList crosstie$getSwitchDynamicGLList();

    void crosstie$setSwitchDynamicGLList(DisplayList list);

    int crosstie$getSwitchDynamicStateKey();

    void crosstie$setSwitchDynamicStateKey(int key);

    void crosstie$deleteSwitchDynamicGLList();

    // ---- 案A: 遠距離 LOD 動的リプレイキャッシュ（subRails 対応） ---- //

    DisplayList crosstie$getLodDynamicGLList(int railIndex);

    void crosstie$setLodDynamicGLList(int railIndex, DisplayList list);

    int crosstie$getLodDynamicStateKey(int railIndex);

    void crosstie$setLodDynamicStateKey(int railIndex, int key);

    void crosstie$deleteLodDynamicGLLists();

    boolean crosstie$isInFarLodTier();

    void crosstie$setInFarLodTier(boolean far);

    int crosstie$getDynamicWarmupFrames();

    void crosstie$incrementDynamicWarmupFrames();

    int crosstie$getRebuildGeneration();

    void crosstie$incrementRebuildGeneration();

    int crosstie$getLastRerenderReason();

    void crosstie$setLastRerenderReason(int reason);

    long crosstie$getLastRebuildSyncTick();

    void crosstie$setLastRebuildSyncTick(long tick);
}
