package net.suzumiya.crosstie.gui;

import cpw.mods.fml.client.config.GuiConfig;
import cpw.mods.fml.client.config.GuiConfigEntries;
import cpw.mods.fml.client.config.IConfigElement;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraft.client.resources.I18n;
import net.suzumiya.crosstie.client.hud.RailInfoHudMode;

/**
 * {@link RailInfoHudMode} 用の Config GUI サイクルエントリー。
 * 左クリックで順送り、右クリックで巻き戻し（逆順送り）を行う。
 */
@SideOnly(Side.CLIENT)
@SuppressWarnings({ "rawtypes", "unchecked" })
public class RailInfoHudModeEntry extends GuiConfigEntries.ButtonEntry {

    private RailInfoHudMode currentMode;
    private final RailInfoHudMode beforeMode;
    private final RailInfoHudMode defaultMode;

    public RailInfoHudModeEntry(GuiConfig owningScreen, GuiConfigEntries owningEntryList, IConfigElement configElement) {
        super(owningScreen, owningEntryList, configElement);
        Object val = configElement.get();
        Object def = configElement.getDefault();
        this.currentMode = RailInfoHudMode.fromConfigName(val != null ? val.toString() : null);
        this.beforeMode = this.currentMode;
        this.defaultMode = RailInfoHudMode.fromConfigName(def != null ? def.toString() : null);
        this.updateValueButtonText();
    }

    @Override
    public boolean mousePressed(int slotIndex, int x, int y, int mouseEvent, int relativeX, int relativeY) {
        if (this.btnValue.enabled && this.btnValue.visible
                && x >= this.btnValue.xPosition && y >= this.btnValue.yPosition
                && x < this.btnValue.xPosition + this.btnValue.width
                && y < this.btnValue.yPosition + this.btnValue.height) {
            if (mouseEvent == 0) {
                this.btnValue.func_146113_a(this.mc.getSoundHandler());
                this.currentMode = this.currentMode.next();
                this.updateValueButtonText();
                return true;
            } else if (mouseEvent == 1) {
                this.btnValue.func_146113_a(this.mc.getSoundHandler());
                this.currentMode = this.currentMode.prev();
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
        if (this.btnValue != null && this.currentMode != null) {
            this.btnValue.displayString = I18n.format(this.currentMode.langKey);
        }
    }

    @Override
    public boolean isDefault() {
        return this.currentMode == this.defaultMode;
    }

    @Override
    public void setToDefault() {
        if (this.enabled()) {
            this.currentMode = this.defaultMode;
            this.updateValueButtonText();
        }
    }

    @Override
    public boolean isChanged() {
        return this.currentMode != this.beforeMode;
    }

    @Override
    public void undoChanges() {
        if (this.enabled()) {
            this.currentMode = this.beforeMode;
            this.updateValueButtonText();
        }
    }

    @Override
    public boolean saveConfigElement() {
        if (this.enabled() && this.isChanged()) {
            this.configElement.set(this.currentMode.configName);
            return this.configElement.requiresMcRestart();
        }
        return false;
    }

    @Override
    public Object getCurrentValue() {
        return this.currentMode.configName;
    }

    @Override
    public Object[] getCurrentValues() {
        return new Object[] { this.currentMode.configName };
    }
}
