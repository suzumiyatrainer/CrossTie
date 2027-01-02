package net.suzumiya.crosstie.utils;

import jp.ngt.rtm.entity.train.EntityTrainBase;
import jp.ngt.rtm.entity.train.util.Formation;
import jp.ngt.rtm.entity.train.util.FormationEntry;
import net.minecraft.entity.Entity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.suzumiya.crosstie.server.MaterialOverrideSyncStore;
import net.suzumiya.crosstie.utils.texture.CrossTieTextureOverrideManager;

/**
 * JS-facing API for dynamic texture replacement (local & server-synced).
 * Exposed to scripts via:
 * {@code importPackage(Packages.net.suzumiya.crosstie.utils);}
 */
public class CrossTieMaterialUtils {

    /**
     * Dynamically replaces the texture for a specific material on a given object
     * (Entity or TileEntity) on the local client.
     */
    public static void setTexture(Object entity, int targetMat, String path) {
        CrossTieTextureOverrideManager.setTexture(entity, targetMat, path);
    }

    /**
     * Reverts the texture for a specific material on a given object
     * back to the default texture specified in the JSON model (local client).
     */
    public static void resetTexture(Object entity, int targetMat) {
        CrossTieTextureOverrideManager.resetTexture(entity, targetMat);
    }

    /**
     * Binds the texture for a specific material on a given object.
     * If an override is set, it binds the overridden texture.
     * Otherwise, it binds the provided default texture path.
     */
    public static void bindTexture(Object entity, int targetMat, String defaultPath) {
        CrossTieTextureOverrideManager.bindTexture(entity, targetMat, defaultPath);
    }

    /**
     * サーバー側で呼び出すと全クライアントへ同期＋WorldSavedData 永続化＋DH 遠景連携を行う。
     * クライアント側で呼び出した場合はローカルへ即時反映のみ行う。
     */
    public static void setTextureSynced(Object target, int targetMat, String path) {
        if (target == null || path == null) {
            return;
        }
        if (isServerSideObject(target)) {
            MaterialOverrideSyncStore.setTextureSynced(target, targetMat, path);
        } else {
            CrossTieTextureOverrideManager.setTexture(target, targetMat, path);
        }
    }

    /**
     * 指定材質の上書きを解除し、全クライアントへ同期・永続化データからも削除する。
     */
    public static void resetTextureSynced(Object target, int targetMat) {
        if (target == null) {
            return;
        }
        if (isServerSideObject(target)) {
            MaterialOverrideSyncStore.resetTextureSynced(target, targetMat);
        } else {
            CrossTieTextureOverrideManager.resetTexture(target, targetMat);
        }
    }

    /**
     * 対象 Entity / TileEntity の全材質上書きを一括解除し、全クライアントへ同期する。
     */
    public static void resetAllTexturesSynced(Object target) {
        if (target == null) {
            return;
        }
        if (isServerSideObject(target)) {
            MaterialOverrideSyncStore.resetAllTexturesSynced(target);
        } else {
            CrossTieTextureOverrideManager.resetAll(target);
        }
    }

    /**
     * 連結編成 ({@link Formation}) 内の全車両に対して {@link #setTextureSynced} を一括適用する。
     */
    public static void setFormationTextureSynced(Object trainObj, int targetMat, String path) {
        if (!(trainObj instanceof EntityTrainBase) || path == null) {
            return;
        }
        EntityTrainBase train = (EntityTrainBase) trainObj;
        Formation formation = train.getFormation();
        if (formation != null) {
            for (int i = 0; i < formation.size(); i++) {
                FormationEntry entry = formation.get(i);
                if (entry != null && entry.train != null) {
                    setTextureSynced(entry.train, targetMat, path);
                }
            }
        } else {
            setTextureSynced(train, targetMat, path);
        }
    }

    /**
     * 連結編成 ({@link Formation}) 内の全車両に対して {@link #resetTextureSynced} を一括適用する。
     */
    public static void resetFormationTextureSynced(Object trainObj, int targetMat) {
        if (!(trainObj instanceof EntityTrainBase)) {
            return;
        }
        EntityTrainBase train = (EntityTrainBase) trainObj;
        Formation formation = train.getFormation();
        if (formation != null) {
            for (int i = 0; i < formation.size(); i++) {
                FormationEntry entry = formation.get(i);
                if (entry != null && entry.train != null) {
                    resetTextureSynced(entry.train, targetMat);
                }
            }
        } else {
            resetTextureSynced(train, targetMat);
        }
    }

    /**
     * 現在のオーバーライドテクスチャパスを返す（未設定時は空文字）。サーバー・クライアント両対応。
     */
    public static String getTexture(Object target, int targetMat) {
        if (target == null) {
            return "";
        }
        if (isServerSideObject(target)) {
            return MaterialOverrideSyncStore.getTexture(target, targetMat);
        }
        return CrossTieTextureOverrideManager.getTexturePath(target, targetMat);
    }

    private static boolean isServerSideObject(Object target) {
        if (target instanceof Entity) {
            World w = ((Entity) target).worldObj;
            return w != null && !w.isRemote;
        }
        if (target instanceof TileEntity) {
            World w = ((TileEntity) target).getWorldObj();
            return w != null && !w.isRemote;
        }
        return false;
    }
}
