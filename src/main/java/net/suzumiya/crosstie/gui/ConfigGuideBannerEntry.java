package net.suzumiya.crosstie.gui;

import cpw.mods.fml.client.config.GuiConfig;
import cpw.mods.fml.client.config.GuiConfigEntries;
import cpw.mods.fml.client.config.IConfigElement;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.resources.I18n;
import net.suzumiya.crosstie.client.ui.CrossTieUiTheme;

/**
 * Config GUI の親カテゴリ（機能設定・パフォーマンス・互換性修正）を選択した際に
 * 右ペインへ CrossTie / KaizPatchX (RTM, NGTLib, MCTE) 関連の案内・Tips を表示する読み取り専用エントリー。
 */
@SideOnly(Side.CLIENT)
@SuppressWarnings({ "rawtypes", "unchecked" })
public class ConfigGuideBannerEntry extends GuiConfigEntries.ListEntryBase {

    private final boolean isHeader;
    private final String text;

    public ConfigGuideBannerEntry(GuiConfig owningScreen, GuiConfigEntries owningEntryList, IConfigElement configElement) {
        super(owningScreen, owningEntryList, configElement);
        this.btnUndoChanges.visible = false;
        this.btnUndoChanges.enabled = false;
        this.btnDefault.visible = false;
        this.btnDefault.enabled = false;
        String key = configElement.getLanguageKey();
        this.isHeader = key != null && key.endsWith(".header");
        this.text = key != null ? I18n.format(key) : "";
    }

    @Override
    public void drawEntry(int slotIndex, int x, int y, int listWidth, int slotHeight,
            net.minecraft.client.renderer.Tessellator tessellator, int mouseX, int mouseY, boolean isSelected) {
        int left = Math.max(8, this.owningEntryList.labelX);
        int right = Math.max(left + 120, this.owningEntryList.scrollBarX - 10);
        if (this.isHeader) {
            Gui.drawRect(left - 4, y + 1, right, y + slotHeight - 2, 0xCC1A242B);
            Gui.drawRect(left - 4, y + 1, left - 2, y + slotHeight - 2, CrossTieUiTheme.ARGB_ACCENT_PRIMARY);
            String trimmed = this.mc.fontRenderer.trimStringToWidth(this.text, right - left - 6);
            this.mc.fontRenderer.drawStringWithShadow(trimmed, left + 2, y + slotHeight / 2 - 4,
                    CrossTieUiTheme.RGB_ACCENT_SECONDARY);
        } else {
            Gui.drawRect(left - 4, y + 1, right, y + slotHeight - 2, 0x77141A20);
            String trimmed = this.mc.fontRenderer.trimStringToWidth("• " + this.text, right - left - 8);
            this.mc.fontRenderer.drawStringWithShadow(trimmed, left + 2, y + slotHeight / 2 - 4,
                    CrossTieUiTheme.RGB_TEXT_PRIMARY);
        }
    }

    @Override
    public void drawToolTip(int mouseX, int mouseY) {
        // ガイド行には不要なデフォルト値ツールチップを出さない
    }

    @Override
    public boolean mousePressed(int index, int x, int y, int mouseEvent, int relativeX, int relativeY) {
        return false;
    }

    @Override
    public void mouseReleased(int index, int x, int y, int mouseEvent, int relativeX, int relativeY) {
    }

    @Override
    public boolean isDefault() {
        return true;
    }

    @Override
    public void setToDefault() {
    }

    @Override
    public void keyTyped(char eventChar, int eventKey) {
    }

    @Override
    public void updateCursorCounter() {
    }

    @Override
    public void mouseClicked(int x, int y, int mouseEvent) {
    }

    @Override
    public boolean isChanged() {
        return false;
    }

    @Override
    public void undoChanges() {
    }

    @Override
    public boolean saveConfigElement() {
        return false;
    }

    @Override
    public Object getCurrentValue() {
        return "";
    }

    @Override
    public Object[] getCurrentValues() {
        return new Object[0];
    }
}
