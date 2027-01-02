package net.suzumiya.crosstie.gui;

import cpw.mods.fml.client.config.GuiConfig;
import cpw.mods.fml.client.config.GuiConfigEntries;
import cpw.mods.fml.client.config.IConfigElement;
import net.minecraft.client.resources.I18n;
import net.suzumiya.crosstie.client.packmanager.GuiModelPackManager;

/**
 * Config GUI の RTM カテゴリに配置する「モデルパック管理 (PackManager)」ショートカットボタン。
 */
@SuppressWarnings({ "rawtypes" })
public class ActionPackManagerEntry extends GuiConfigEntries.ButtonEntry {

    public ActionPackManagerEntry(GuiConfig owningScreen, GuiConfigEntries owningEntryList,
            IConfigElement configElement) {
        super(owningScreen, owningEntryList, configElement);
        this.btnValue.displayString = I18n.format(configElement.getLanguageKey());
    }

    @Override
    public boolean mousePressed(int slotIndex, int x, int y, int mouseEvent, int relativeX, int relativeY) {
        if (this.btnValue.mousePressed(this.mc, x, y)) {
            this.btnValue.func_146113_a(this.mc.getSoundHandler());
            this.mc.displayGuiScreen(new GuiModelPackManager(this.owningScreen, false));
            return true;
        }
        return false;
    }

    @Override
    public Object[] getCurrentValues() {
        return new Object[0];
    }

    public Object getCurrentValue() {
        return null;
    }

    @Override
    public boolean saveConfigElement() {
        return false;
    }

    @Override
    public boolean isDefault() {
        return true;
    }

    @Override
    public void setToDefault() {
    }

    @Override
    public boolean isChanged() {
        return false;
    }

    @Override
    public void undoChanges() {
    }

    @Override
    public void updateValueButtonText() {
        this.btnValue.displayString = I18n.format(this.configElement.getLanguageKey());
    }

    @Override
    public void valueButtonPressed(int slotIndex) {
    }
}
