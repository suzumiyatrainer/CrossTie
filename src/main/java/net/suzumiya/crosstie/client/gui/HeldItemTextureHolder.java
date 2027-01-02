package net.suzumiya.crosstie.client.gui;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.rtm.modelpack.texture.ITextureHolder;
import jp.ngt.rtm.modelpack.texture.TextureManager;
import jp.ngt.rtm.modelpack.texture.TextureManager.TexturePropertyType;
import jp.ngt.rtm.modelpack.texture.TextureProperty;

/**
 * B-6: 看板・旗・停止位置目標（RRS）の空中右クリック選択時に、
 * 既存 {@code GuiSelectTexture} へ渡すクライアント専用 {@link ITextureHolder} ラッパー。
 */
@SideOnly(Side.CLIENT)
public final class HeldItemTextureHolder implements ITextureHolder<TextureProperty> {

    private final TexturePropertyType type;
    private String textureName;

    public HeldItemTextureHolder(TexturePropertyType type, String currentTextureName) {
        this.type = type;
        this.textureName = currentTextureName != null ? currentTextureName : "";
    }

    @Override
    public TextureProperty getProperty() {
        if (this.type == null || this.textureName == null || this.textureName.isEmpty()) {
            return null;
        }
        return TextureManager.INSTANCE.getProperty(this.type, this.textureName);
    }

    @Override
    public void setTexture(String name) {
        this.textureName = name != null ? name : "";
    }

    public String getTextureName() {
        return this.textureName;
    }

    @Override
    public TexturePropertyType getType() {
        return this.type;
    }
}
