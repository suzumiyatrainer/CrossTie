package net.suzumiya.crosstie.late;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import net.suzumiya.crosstie.asm.CrossTieCorePlugin;
import net.suzumiya.crosstie.utils.ModDetector;
import net.suzumiya.crosstie.utils.WebCtcDirtyTracker;

@com.gtnewhorizon.gtnhmixins.LateMixin
@io.github.tox1cozz.mixinbooterlegacy.LateMixin
public class CrossTieLateMixinLoader
        implements io.github.tox1cozz.mixinbooterlegacy.ILateMixinLoader, com.gtnewhorizon.gtnhmixins.ILateMixinLoader {
    // For mixinbooterlegacy
    @Override
    public List<String> getMixinConfigs() {
        return Collections.singletonList("mixins.crosstie.late.json");
    }

    // For gtnhmixins
    @Override
    public String getMixinConfig() {
        return "mixins.crosstie.late.json";
    }

    @SuppressWarnings("null")
    @Override
    public List<String> getMixins(Set<String> loadedMods) {
        java.util.List<String> mixins = new java.util.ArrayList<>();
        if (loadedMods.contains("ATSAssistMod")) {
            mixins.add("atsassist.IFTTTUtilMixin");
            mixins.add("atsassist.IFTTTJavaScriptContextMixin");
        }
        if (loadedMods.contains("webctc") || loadedMods.contains("WebCTC")) {
            WebCtcDirtyTracker.setEnabled(true);
            if (isLegacyWebCtcPresent()) {
                mixins.add("webctc.RailCacheDataUpdateOptimizationMixin");
                mixins.add("webctc.SignalCacheDataUpdateOptimizationMixin");
                mixins.add("webctc.SignalRouterReflectionMixin");
                mixins.add("webctc.RailRouterTurningOptimizationMixin");
                mixins.add("webctc.RailGroupUtilsSignalLevelMixin");
            } else {
                // E-2: WebCTC 1.2.1+ (Kotlin 刷新版) 向け最適化
                mixins.add("webctcv121.RtmWorldSnapshotsV121Mixin");
                mixins.add("webctcv121.RtmRailGroupWorldV121Mixin");
            }
        }
        if (loadedMods.contains("RecipePlusMod")) {
            mixins.add("recipeplus.BlockExSlabGlassMixin");
            mixins.add("recipeplus.BlockExStairsGlassMixin");
            mixins.add("recipeplus.BlockExStairsGrassMixin");
        }
        if (cpw.mods.fml.relauncher.FMLLaunchHandler.side() == cpw.mods.fml.relauncher.Side.CLIENT
                && loadedMods.contains("distanthorizons")) {
            mixins.add("dh.GlDhMetaRendererProxyHookMixin");
            mixins.add("dh.DhBlockStateWrapperIgnoredMetaFixMixin");
            mixins.add("dh.DhNonFullBlockModelBakeMixin");
        }
        return mixins;
    }

    private static boolean isLegacyWebCtcPresent() {
        ModDetector detector = CrossTieCorePlugin.getModDetector();
        if (detector == null) {
            detector = new ModDetector(null);
        }
        return detector.isLegacyWebCtcPresent();
    }
}
