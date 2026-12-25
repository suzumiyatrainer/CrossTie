package net.suzumiya.crosstie.gui;

import cpw.mods.fml.client.config.DummyConfigElement;
import cpw.mods.fml.client.config.GuiConfig;
import cpw.mods.fml.client.config.IConfigElement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import net.minecraftforge.common.config.ConfigElement;
import net.minecraftforge.common.config.Configuration;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.Tags;

import java.util.ArrayList;
import java.util.List;

@SuppressWarnings({"rawtypes", "unchecked"})
public class CrossTieConfigGui extends GuiConfig {

    private final boolean initialGlassCtm;

    public CrossTieConfigGui(GuiScreen parent) {
        super(parent, getConfigElements(), Tags.MODID, false, false, I18n.format("crosstie.config.title"));
        this.initialGlassCtm = CrossTieConfig.enableGlassConnectedTextures;
    }

    private static List<IConfigElement> getConfigElements() {
        List<IConfigElement> elements = new ArrayList<>();

        if (CrossTieConfig.getConfig() != null) {
            elements.add(new ConfigElement(CrossTieConfig.getConfig().getCategory(Configuration.CATEGORY_GENERAL)));
            elements.add(new ConfigElement(CrossTieConfig.getConfig().getCategory("features")));
            elements.add(new ConfigElement(CrossTieConfig.getConfig().getCategory("performance")));
            elements.add(new ConfigElement(CrossTieConfig.getConfig().getCategory("fixes")));
        }

        // Custom category for RTM
        List<IConfigElement> rtmElements = new ArrayList<>();
        rtmElements.add(new DummyConfigElement.DummyCategoryElement(
                "reloadPacks",
                "crosstie.config.rtm.reloadPacks",
                ActionReloadEntry.class
        ));

        elements.add(new DummyConfigElement.DummyCategoryElement(
                "rtm",
                "crosstie.config.rtm",
                rtmElements
        ));

        return elements;
    }

    @Override
    public void drawToolTip(List stringList, int x, int y) {
        if (stringList != null && !stringList.isEmpty()) {
            List<String> sanitized = new ArrayList<String>(stringList.size());
            for (Object lineObj : stringList) {
                if (lineObj instanceof String) {
                    sanitized.add(((String) lineObj).replace("\\:", ":"));
                } else if (lineObj != null) {
                    sanitized.add(lineObj.toString().replace("\\:", ":"));
                }
            }
            super.drawToolTip(sanitized, x, y);
            return;
        }
        super.drawToolTip(stringList, x, y);
    }

    @Override
    public void onGuiClosed() {
        super.onGuiClosed();
        CrossTieConfig.saveAndSync();

        if (this.initialGlassCtm != CrossTieConfig.enableGlassConnectedTextures) {
            try {
                Minecraft mc = Minecraft.getMinecraft();
                if (mc != null) {
                    mc.refreshResources();
                }
            } catch (Throwable t) {
                // Ignore if called before fully initialized
            }
        }
    }
}
