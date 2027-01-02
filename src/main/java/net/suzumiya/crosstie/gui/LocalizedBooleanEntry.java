package net.suzumiya.crosstie.gui;

import cpw.mods.fml.client.config.GuiConfig;
import cpw.mods.fml.client.config.GuiConfigEntries;
import cpw.mods.fml.client.config.IConfigElement;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.resources.I18n;
import net.minecraft.util.EnumChatFormatting;

/**
 * Config GUI の boolean 項目を各言語（オン / オフ、ON / OFF 等）で表示するエントリー。
 */
@SideOnly(Side.CLIENT)
@SuppressWarnings({ "rawtypes", "unchecked" })
public class LocalizedBooleanEntry extends GuiConfigEntries.ButtonEntry {

    private final boolean beforeValue;
    private boolean currentValue;

    public LocalizedBooleanEntry(GuiConfig owningScreen, GuiConfigEntries owningEntryList, IConfigElement configElement) {
        super(owningScreen, owningEntryList, configElement);
        this.beforeValue = Boolean.parseBoolean(String.valueOf(configElement.get()));
        this.currentValue = this.beforeValue;
        this.updateValueButtonText();
    }

    @Override
    public void updateValueButtonText() {
        if (this.btnValue == null) {
            return;
        }
        String label = I18n.format(this.currentValue
                ? "crosstie.config.value.true"
                : "crosstie.config.value.false");
        this.btnValue.displayString = (this.currentValue ? EnumChatFormatting.GREEN : EnumChatFormatting.RED) + label;
    }

    @Override
    public void valueButtonPressed(int slotIndex) {
        if (this.enabled()) {
            this.currentValue = !this.currentValue;
            this.updateValueButtonText();
        }
    }

    @Override
    public boolean isDefault() {
        return this.currentValue == Boolean.parseBoolean(String.valueOf(this.configElement.getDefault()));
    }

    @Override
    public void setToDefault() {
        if (this.enabled()) {
            this.currentValue = Boolean.parseBoolean(String.valueOf(this.configElement.getDefault()));
            this.updateValueButtonText();
        }
    }

    @Override
    public boolean isChanged() {
        return this.currentValue != this.beforeValue;
    }

    @Override
    public void undoChanges() {
        if (this.enabled()) {
            this.currentValue = this.beforeValue;
            this.updateValueButtonText();
        }
    }

    @Override
    public boolean saveConfigElement() {
        if (this.enabled() && this.isChanged()) {
            this.configElement.set(this.currentValue);
            return this.configElement.requiresMcRestart();
        }
        return false;
    }

    @Override
    public Boolean getCurrentValue() {
        return this.currentValue;
    }

    @Override
    public Boolean[] getCurrentValues() {
        return new Boolean[] { this.currentValue };
    }
}
