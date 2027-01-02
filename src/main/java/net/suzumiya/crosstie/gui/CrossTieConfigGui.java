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
            elements.add(wrapCustomEntries(new ConfigElement(CrossTieConfig.getConfig().getCategory(Configuration.CATEGORY_GENERAL))));
            elements.add(wrapCustomEntries(new ConfigElement(CrossTieConfig.getConfig().getCategory("features"))));
            elements.add(wrapCustomEntries(new ConfigElement(CrossTieConfig.getConfig().getCategory("performance"))));
            elements.add(wrapCustomEntries(new ConfigElement(CrossTieConfig.getConfig().getCategory("fixes"))));
        }

        // Custom category for RTM
        List<IConfigElement> rtmElements = new ArrayList<>();
        rtmElements.add(new DummyConfigElement.DummyCategoryElement(
                "packManager",
                "crosstie.config.rtm.packManager",
                ActionPackManagerEntry.class
        ));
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

    private static IConfigElement wrapCustomEntries(IConfigElement element) {
        if (element == null) {
            return null;
        }
        if ("railInfoHudMode".equals(element.getName())) {
            return new CustomEntryConfigElement(element, RailInfoHudModeEntry.class);
        }
        if ("wiringOverlayMode".equals(element.getName())) {
            return new CustomEntryConfigElement(element, WiringOverlayModeEntry.class);
        }
        if ("packManagerViewMode".equals(element.getName())
                || "packManagerConfirmMode".equals(element.getName())
                || "scriptCrashReportShareScope".equals(element.getName())) {
            return new CustomEntryConfigElement(element, LocalizedCycleEntry.class);
        }
        if (element.isProperty()
                && element.getType() == cpw.mods.fml.client.config.ConfigGuiType.BOOLEAN
                && !element.isList()) {
            return new CustomEntryConfigElement(element, LocalizedBooleanEntry.class);
        }
        if (!element.isProperty()) {
            List<IConfigElement> children = element.getChildElements();
            if (children != null && !children.isEmpty()) {
                List<IConfigElement> wrappedChildren = new ArrayList<>(children.size());
                for (IConfigElement child : children) {
                    wrappedChildren.add(wrapCustomEntries(child));
                }
                List<String> order = CrossTieConfig.getOrderedItemNames(element.getQualifiedName());
                if (!order.isEmpty()) {
                    wrappedChildren.sort((a, b) -> {
                        int ia = order.indexOf(a.getName());
                        int ib = order.indexOf(b.getName());
                        if (ia == -1 && ib == -1) {
                            return String.CASE_INSENSITIVE_ORDER.compare(a.getName(), b.getName());
                        }
                        if (ia == -1) return 1;
                        if (ib == -1) return -1;
                        return Integer.compare(ia, ib);
                    });
                }
                appendParentCategoryGuides(element.getQualifiedName(), wrappedChildren);
                return new WrappedCategoryConfigElement(element, wrappedChildren);
            }
        }
        return element;
    }

    private static void appendParentCategoryGuides(String qualifiedName, List<IConfigElement> children) {
        String[] keys = null;
        if ("features".equals(qualifiedName)) {
            keys = new String[] {
                    "crosstie.config.guide.features.header",
                    "crosstie.config.guide.features.tip1",
                    "crosstie.config.guide.features.tip2",
                    "crosstie.config.guide.features.tip3",
                    "crosstie.config.guide.features.tip4",
                    "crosstie.config.guide.features.tip5"
            };
        } else if ("performance".equals(qualifiedName)) {
            keys = new String[] {
                    "crosstie.config.guide.performance.header",
                    "crosstie.config.guide.performance.tip1",
                    "crosstie.config.guide.performance.tip2",
                    "crosstie.config.guide.performance.tip3",
                    "crosstie.config.guide.performance.tip4"
            };
        } else if ("fixes".equals(qualifiedName)) {
            keys = new String[] {
                    "crosstie.config.guide.fixes.header",
                    "crosstie.config.guide.fixes.tip1",
                    "crosstie.config.guide.fixes.tip2",
                    "crosstie.config.guide.fixes.tip3"
            };
        }
        if (keys == null) {
            return;
        }
        for (int i = 0; i < keys.length; i++) {
            DummyConfigElement dummy = new DummyConfigElement(
                    "_guide_" + i,
                    "",
                    cpw.mods.fml.client.config.ConfigGuiType.STRING,
                    keys[i]
            );
            children.add(new CustomEntryConfigElement(dummy, ConfigGuideBannerEntry.class));
        }
    }

    private static class WrappedCategoryConfigElement implements IConfigElement {
        private final IConfigElement delegate;
        private final List<IConfigElement> children;

        WrappedCategoryConfigElement(IConfigElement delegate, List<IConfigElement> children) {
            this.delegate = delegate;
            this.children = children;
        }

        @Override public boolean isProperty() { return false; }
        @Override public Class<? extends cpw.mods.fml.client.config.GuiConfigEntries.IConfigEntry> getConfigEntryClass() { return this.delegate.getConfigEntryClass(); }
        @Override public Class<? extends cpw.mods.fml.client.config.GuiEditArrayEntries.IArrayEntry> getArrayEntryClass() { return this.delegate.getArrayEntryClass(); }
        @Override public String getName() { return this.delegate.getName(); }
        @Override public String getQualifiedName() { return this.delegate.getQualifiedName(); }
        @Override public String getLanguageKey() { return this.delegate.getLanguageKey(); }
        @Override public String getComment() { return this.delegate.getComment(); }
        @Override public List<IConfigElement> getChildElements() { return this.children; }
        @Override public cpw.mods.fml.client.config.ConfigGuiType getType() { return this.delegate.getType(); }
        @Override public boolean isList() { return this.delegate.isList(); }
        @Override public boolean isListLengthFixed() { return this.delegate.isListLengthFixed(); }
        @Override public int getMaxListLength() { return this.delegate.getMaxListLength(); }
        @Override public boolean isDefault() { return this.delegate.isDefault(); }
        @Override public Object getDefault() { return this.delegate.getDefault(); }
        @Override public Object[] getDefaults() { return this.delegate.getDefaults(); }
        @Override public void setToDefault() { this.delegate.setToDefault(); }
        @Override public boolean requiresWorldRestart() { return this.delegate.requiresWorldRestart(); }
        @Override public boolean showInGui() { return this.delegate.showInGui(); }
        @Override public boolean requiresMcRestart() { return this.delegate.requiresMcRestart(); }
        @Override public Object get() { return this.delegate.get(); }
        @Override public Object[] getList() { return this.delegate.getList(); }
        @Override public void set(Object value) { this.delegate.set(value); }
        @Override public void set(Object[] aVal) { this.delegate.set(aVal); }
        @Override public String[] getValidValues() { return this.delegate.getValidValues(); }
        @Override public Object getMinValue() { return this.delegate.getMinValue(); }
        @Override public Object getMaxValue() { return this.delegate.getMaxValue(); }
        @Override public java.util.regex.Pattern getValidationPattern() { return this.delegate.getValidationPattern(); }
    }

    private static final class CustomEntryConfigElement extends WrappedCategoryConfigElement {
        private final Class<? extends cpw.mods.fml.client.config.GuiConfigEntries.IConfigEntry> entryClass;

        CustomEntryConfigElement(IConfigElement delegate,
                Class<? extends cpw.mods.fml.client.config.GuiConfigEntries.IConfigEntry> entryClass) {
            super(delegate, delegate.getChildElements());
            this.entryClass = entryClass;
        }

        @Override public boolean isProperty() { return true; }
        @Override public Class<? extends cpw.mods.fml.client.config.GuiConfigEntries.IConfigEntry> getConfigEntryClass() { return this.entryClass; }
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
