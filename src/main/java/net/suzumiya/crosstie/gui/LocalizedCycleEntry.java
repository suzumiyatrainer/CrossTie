package net.suzumiya.crosstie.gui;

import cpw.mods.fml.client.config.GuiConfig;
import cpw.mods.fml.client.config.GuiConfigEntries;
import cpw.mods.fml.client.config.IConfigElement;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.resources.I18n;

import java.util.Locale;

/**
 * {@link IConfigElement#getValidValues()} を持つ文字列選択項目を
 * {@code <languageKey>.<lowercase_value>} の翻訳キーで表示するサイクルエントリー。
 * 左クリックで順送り、右クリックで逆順送り。
 */
@SideOnly(Side.CLIENT)
@SuppressWarnings({ "rawtypes", "unchecked" })
public class LocalizedCycleEntry extends GuiConfigEntries.ButtonEntry {

    private final String[] validValues;
    private final int beforeIndex;
    private final int defaultIndex;
    private int currentIndex;

    public LocalizedCycleEntry(GuiConfig owningScreen, GuiConfigEntries owningEntryList, IConfigElement configElement) {
        super(owningScreen, owningEntryList, configElement);
        String[] raw = configElement.getValidValues();
        this.validValues = (raw != null && raw.length > 0) ? raw : new String[] { String.valueOf(configElement.get()) };
        this.beforeIndex = indexOfIgnoreCase(String.valueOf(configElement.get()));
        this.defaultIndex = indexOfIgnoreCase(String.valueOf(configElement.getDefault()));
        this.currentIndex = this.beforeIndex;
        this.updateValueButtonText();
    }

    private int indexOfIgnoreCase(String target) {
        if (target != null) {
            for (int i = 0; i < this.validValues.length; i++) {
                if (target.equalsIgnoreCase(this.validValues[i])) {
                    return i;
                }
            }
        }
        return 0;
    }

    @Override
    public boolean mousePressed(int slotIndex, int x, int y, int mouseEvent, int relativeX, int relativeY) {
        if (this.btnValue.enabled && this.btnValue.visible
                && x >= this.btnValue.xPosition && y >= this.btnValue.yPosition
                && x < this.btnValue.xPosition + this.btnValue.width
                && y < this.btnValue.yPosition + this.btnValue.height) {
            if (mouseEvent == 0) {
                this.btnValue.func_146113_a(this.mc.getSoundHandler());
                this.currentIndex = (this.currentIndex + 1) % this.validValues.length;
                this.updateValueButtonText();
                return true;
            } else if (mouseEvent == 1) {
                this.btnValue.func_146113_a(this.mc.getSoundHandler());
                this.currentIndex = (this.currentIndex - 1 + this.validValues.length) % this.validValues.length;
                this.updateValueButtonText();
                return true;
            }
        }
        return super.mousePressed(slotIndex, x, y, mouseEvent, relativeX, relativeY);
    }

    @Override
    public void valueButtonPressed(int slotIndex) {
        // mousePressed で左/右クリックを直接処理する
    }

    @Override
    public void updateValueButtonText() {
        if (this.btnValue == null || this.validValues.length == 0) {
            return;
        }
        String value = this.validValues[this.currentIndex];
        String key = this.configElement.getLanguageKey() + "." + value.toLowerCase(Locale.ROOT);
        String translated = I18n.format(key);
        this.btnValue.displayString = key.equals(translated) ? value : translated;
    }

    @Override
    public boolean isDefault() {
        return this.currentIndex == this.defaultIndex;
    }

    @Override
    public void setToDefault() {
        if (this.enabled()) {
            this.currentIndex = this.defaultIndex;
            this.updateValueButtonText();
        }
    }

    @Override
    public boolean isChanged() {
        return this.currentIndex != this.beforeIndex;
    }

    @Override
    public void undoChanges() {
        if (this.enabled()) {
            this.currentIndex = this.beforeIndex;
            this.updateValueButtonText();
        }
    }

    @Override
    public boolean saveConfigElement() {
        if (this.enabled() && this.isChanged()) {
            this.configElement.set(this.validValues[this.currentIndex]);
            return this.configElement.requiresMcRestart();
        }
        return false;
    }

    @Override
    public String getCurrentValue() {
        return this.validValues[this.currentIndex];
    }

    @Override
    public String[] getCurrentValues() {
        return new String[] { this.validValues[this.currentIndex] };
    }
}
