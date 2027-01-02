package net.suzumiya.crosstie.late;

import net.suzumiya.crosstie.asm.CrossTieCorePlugin;
import net.suzumiya.crosstie.utils.ModDetector;
import net.suzumiya.crosstie.utils.WebCtcDirtyTracker;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.lib.tree.ClassNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public class CrossTieLateMixinPlugin implements IMixinConfigPlugin {

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.startsWith("net.suzumiya.crosstie.mixins.atsassist.")) {
            return cpw.mods.fml.common.Loader.isModLoaded("ATSAssistMod");
        }
        if (mixinClassName.startsWith("net.suzumiya.crosstie.mixins.webctc.")) {
            boolean hasWebCtc = cpw.mods.fml.common.Loader.isModLoaded("webctc")
                    || cpw.mods.fml.common.Loader.isModLoaded("WebCTC");
            if (!hasWebCtc) {
                return false;
            }
            ModDetector detector = CrossTieCorePlugin.getModDetector();
            if (detector == null) {
                detector = new ModDetector(null);
            }
            boolean isLegacy = detector.isLegacyWebCtcPresent();
            if (isLegacy) {
                WebCtcDirtyTracker.setEnabled(true);
            }
            return isLegacy;
        }
        if (mixinClassName.startsWith("net.suzumiya.crosstie.mixins.webctcv121.")) {
            boolean hasWebCtc = cpw.mods.fml.common.Loader.isModLoaded("webctc")
                    || cpw.mods.fml.common.Loader.isModLoaded("WebCTC");
            if (!hasWebCtc) {
                return false;
            }
            ModDetector detector = CrossTieCorePlugin.getModDetector();
            if (detector == null) {
                detector = new ModDetector(null);
            }
            boolean isModern = !detector.isLegacyWebCtcPresent();
            if (isModern) {
                WebCtcDirtyTracker.setEnabled(true);
            }
            return isModern;
        }
        if (mixinClassName.startsWith("net.suzumiya.crosstie.mixins.recipeplus.")) {
            return cpw.mods.fml.common.Loader.isModLoaded("RecipePlusMod");
        }
        if (mixinClassName.startsWith("net.suzumiya.crosstie.mixins.dh.")) {
            return cpw.mods.fml.relauncher.FMLLaunchHandler.side() == cpw.mods.fml.relauncher.Side.CLIENT
                    && cpw.mods.fml.common.Loader.isModLoaded("distanthorizons");
        }
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        List<String> mixins = new ArrayList<>();

        // ModDetector detector = CrossTieCorePlugin.getModDetector();

        return mixins;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
