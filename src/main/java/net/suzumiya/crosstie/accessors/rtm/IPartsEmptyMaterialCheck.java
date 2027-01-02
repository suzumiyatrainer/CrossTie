package net.suzumiya.crosstie.accessors.rtm;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.rtm.render.PartsRenderer;

/**
 * {@code Parts.render()} の {@code HEAD} で {@code glPushMatrix()} の前に
 * 空マテリアルスキップ判定を行うためのクライアント専用インターフェース。
 */
@SideOnly(Side.CLIENT)
public interface IPartsEmptyMaterialCheck {

    boolean crosstie$shouldSkipEmptyMaterial(PartsRenderer<?, ?> renderer);
}
