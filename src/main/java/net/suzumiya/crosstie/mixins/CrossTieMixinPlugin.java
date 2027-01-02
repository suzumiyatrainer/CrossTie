package net.suzumiya.crosstie.mixins;

import cpw.mods.fml.relauncher.FMLLaunchHandler;
import cpw.mods.fml.relauncher.Side;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.suzumiya.crosstie.asm.CrossTieCorePlugin;
import net.suzumiya.crosstie.utils.ModDetector;
import org.spongepowered.asm.lib.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

public class CrossTieMixinPlugin implements IMixinConfigPlugin {

    private boolean isClient;
    private ModDetector modDetector;

    @Override
    public void onLoad(String mixinPackage) {
        isClient = FMLLaunchHandler.side() == Side.CLIENT;

        // Try to get ModDetector from CorePlugin; may be null if injectData() hasn't
        // run yet. will be lazily resolved in shouldApplyMixin().
        modDetector = CrossTieCorePlugin.getModDetector();

        logDetectedCompatMods();

        // Angelica and PanoramaMaker compatibility
        // if (isModPresent("PanoramaMaker")) {
        // try {
        // Class<?> angelicaConfig =
        // Class.forName("com.gtnewhorizons.angelica.config.AngelicaConfig");
        // java.lang.reflect.Field field =
        // angelicaConfig.getField("enablePanoramaBlurShader");
        // field.set(null, false);
        // System.out.println("[CrossTie] Disabled Angelica's Panorama Blur because
        // PanoramaMaker is installed.");
        // } catch (Throwable t) {
        // // Ignore
        // }
        // }

        // Prevent Nashorn compiled classes from going through LaunchClassLoader's ASM
        // transformers, and add them to exclusions so they are delegated to
        // AppClassLoader
        try {
            if (net.minecraft.launchwrapper.Launch.classLoader != null) {
                Object classLoader = net.minecraft.launchwrapper.Launch.classLoader;
                java.lang.reflect.Method regTransEx = classLoader.getClass().getMethod("addTransformerExclusion",
                        String.class);

                regTransEx.invoke(classLoader, "jdk.nashorn.internal.");
                regTransEx.invoke(classLoader, "jdk.nashorn.api.scripting.");
                regTransEx.invoke(classLoader, "org.openjdk.nashorn.");

                java.lang.reflect.Method addClassEx = classLoader.getClass().getMethod("addClassLoaderExclusion",
                        String.class);
                addClassEx.invoke(classLoader, "jdk.nashorn.");
                addClassEx.invoke(classLoader, "org.openjdk.nashorn.");

                // Clear invalidClasses cache in case it was already attempted and failed
                try {
                    java.lang.reflect.Field invalidClassesField = classLoader.getClass()
                            .getDeclaredField("invalidClasses");
                    invalidClassesField.setAccessible(true);
                    ((java.util.Set<?>) invalidClassesField.get(classLoader)).clear();
                } catch (Exception e) {
                    System.err.println("[CrossTie] Failed to clear invalidClasses: " + e.getMessage());
                }

                System.out.println(
                        "[CrossTie] Registered Nashorn transformer and classloader exceptions in LaunchClassLoader via reflection");
            }
        } catch (Throwable t) {
            System.err.println(
                    "[CrossTie] Failed to register Nashorn exceptions in LaunchClassLoader: " + t.getMessage());
        }
    }

    /**
     * Lazily resolve the ModDetector. If the CorePlugin's detector was not yet
     * available during {@link #onLoad}, retry here since {@code injectData()} will
     * have been called by the time mixins are actually applied.
     */
    /**
     * RenderGlobal.displayList ネイティブ最適化が有効かどうかを返す。
     *
     * <p>
     * システムプロパティが設定されていればそれを優先し、未設定の場合は
     * {@link net.suzumiya.crosstie.CrossTieConfig#enableNativeRenderGlobalDisplayLists}
     * の値を参照する。 config は preInit 後に読み込まれるため、それまではデフォルト false となる。
     *
     * @return 有効なら true
     */
    private boolean isNativeRenderGlobalDisplayListsEnabled() {
        // システムプロパティが設定されていれば常にそれを優先
        String prop = System.getProperty("crosstie.enableNativeRenderGlobalDisplayLists");
        if (prop != null) {
            return Boolean.parseBoolean(prop);
        }
        // システムプロパティ未設定 → config の値を参照（preInit 前に呼ばれた場合はデフォルト false）
        return net.suzumiya.crosstie.CrossTieConfig.enableNativeRenderGlobalDisplayLists;
    }

    private boolean isModPresent(String modName) {
        if (modDetector == null) {
            modDetector = CrossTieCorePlugin.getModDetector();
            if (modDetector == null) {
                // Initialize manually if injectData hasn't run yet, relying on jar location
                // fallback
                modDetector = new ModDetector(null);
            }
        }
        return modDetector.isModPresent(modName);
    }

    private boolean isLegacyWebCtcPresent() {
        if (modDetector == null) {
            modDetector = CrossTieCorePlugin.getModDetector();
            if (modDetector == null) {
                modDetector = new ModDetector(null);
            }
        }
        return modDetector.isLegacyWebCtcPresent();
    }

    public static boolean hasOptiFineLikeEnv() {
        ModDetector detector = CrossTieCorePlugin.getModDetector();
        if (detector == null) {
            detector = new ModDetector(null);
        }
        return (detector.isModPresent("OptiFine") || detector.isModPresent("FastCraft"))
                && !detector.isModPresent("AngelicaGlsm");
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        boolean shouldApply;
        String debugReason = "";

        if (mixinClassName.startsWith("net.suzumiya.crosstie.mixins.lwjgl3ify.")) {
            boolean hasLwjgl3ify = isModPresent("lwjgl3ify");
            if (mixinClassName.endsWith(".GuiSelectModelRenderMixin")) {
                boolean hasRtm = isModPresent("RTM");
                boolean hasAngelicaGlsm = isModPresent("AngelicaGlsm");
                shouldApply = isClient && hasLwjgl3ify && hasRtm && hasAngelicaGlsm;
                debugReason = "isClient=" + isClient + ", lwjgl3ify=" + hasLwjgl3ify
                        + ", RTM=" + hasRtm + ", AngelicaGlsm=" + hasAngelicaGlsm;
            } else if (mixinClassName.endsWith(".RtmLoadSpeedLwjgl3ifyMixin")) {
                boolean hasRtm = isModPresent("RTM");
                shouldApply = hasLwjgl3ify && hasRtm;
                debugReason = "lwjgl3ify=" + hasLwjgl3ify + ", RTM=" + hasRtm;
            } else if (mixinClassName.endsWith(".WhiteChatWindowHandleMixin")) {
                boolean hasWhiteChatIme = isWhiteChatImePresent();
                shouldApply = isClient && hasLwjgl3ify && hasWhiteChatIme;
                debugReason = "isClient=" + isClient + ", lwjgl3ify=" + hasLwjgl3ify
                        + ", White-Chat Japanese IME=" + hasWhiteChatIme;
            } else if (mixinClassName.endsWith(".WhiteChatWheelCompatMixin")) {
                boolean hasWhiteChat = isWhiteChatPresent();
                shouldApply = isClient && hasLwjgl3ify && hasWhiteChat;
                debugReason = "isClient=" + isClient + ", lwjgl3ify=" + hasLwjgl3ify
                        + ", White-Chat=" + hasWhiteChat;
            } else {
                shouldApply = isClient && hasLwjgl3ify;
                debugReason = "isClient=" + isClient + ", lwjgl3ify=" + hasLwjgl3ify;
            }

        } else if (mixinClassName.startsWith("net.suzumiya.crosstie.mixins.gtnhlib.")) {
            boolean hasGtnhLib = isModPresent("GTNHLib");
            if (mixinClassName.endsWith(".ObjectPoolerThreadSafeMixin")) {
                shouldApply = hasGtnhLib;
                debugReason = "GTNHLib=" + hasGtnhLib;
            } else {
                shouldApply = isClient && hasGtnhLib;
                debugReason = "isClient=" + isClient + ", GTNHLib=" + hasGtnhLib;
            }
        } else if (mixinClassName.startsWith("net.suzumiya.crosstie.mixins.kaizpatch.")) {
            boolean hasMcte = isModPresent("MCTE");
            boolean hasAngelicaGlsm = isModPresent("AngelicaGlsm");
            boolean hasKaizPatch = isModPresent("KaizPatch");
            boolean hasNgtScriptUtil = isModPresent("NGTScriptUtil");
            boolean hasRtm = isModPresent("RTM");
            boolean hasRailMapCustom = isModPresent("RailMapCustom");

            if (mixinClassName.endsWith(".McteWorldSetBlockDiffMixin")) {
                shouldApply = hasMcte;
                debugReason = "MCTE=" + hasMcte;
            } else if (mixinClassName.endsWith(".AngelicaScriptTransformCacheMixin")) {
                shouldApply = isClient && hasAngelicaGlsm && hasKaizPatch && hasNgtScriptUtil;
                debugReason = "isClient=" + isClient + ", AngelicaGlsm=" + hasAngelicaGlsm + ", KaizPatch="
                        + hasKaizPatch + ", NGTScriptUtil=" + hasNgtScriptUtil;
            } else if (mixinClassName.endsWith(".ModelPackManagerScriptRedirectMixin")) {
                shouldApply = isClient && hasAngelicaGlsm && hasRtm && hasNgtScriptUtil;
                debugReason = "isClient=" + isClient + ", AngelicaGlsm=" + hasAngelicaGlsm + ", RTM=" + hasRtm
                        + ", NGTScriptUtil=" + hasNgtScriptUtil;
            } else if (mixinClassName.endsWith(".RailMapCustomCacheMixin")) {
                shouldApply = hasRailMapCustom;
                debugReason = "RailMapCustom=" + hasRailMapCustom;
            } else if (mixinClassName.endsWith(".ScriptUtilInvocableCacheMixin")) {
                shouldApply = hasNgtScriptUtil;
                debugReason = "NGTScriptUtil=" + hasNgtScriptUtil;
            } else if (mixinClassName.endsWith(".ModelLoaderKtFallbackMixin")
                    || mixinClassName.endsWith(".CachedModelInternMixin")) {
                shouldApply = isClient && hasKaizPatch;
                debugReason = "isClient=" + isClient + ", KaizPatch=" + hasKaizPatch;
            } else if (mixinClassName.endsWith(".ModelPackManagerPrepareSharedUseMixin")) {
                shouldApply = isClient && hasRtm && hasKaizPatch;
                debugReason = "isClient=" + isClient + ", RTM=" + hasRtm + ", KaizPatch=" + hasKaizPatch;
            } else if (mixinClassName.endsWith(".RailMapSectionOptimizationMixin")) {
                shouldApply = hasRtm && hasKaizPatch;
                debugReason = "RTM=" + hasRtm + ", KaizPatch=" + hasKaizPatch;
            } else {
                shouldApply = hasNgtScriptUtil;
                debugReason = "NGTScriptUtil=" + hasNgtScriptUtil;
            }
        } else if (mixinClassName.startsWith("net.suzumiya.crosstie.mixins.angelica.")) {
            boolean hasAngelicaGlsm = isModPresent("AngelicaGlsm");
            boolean hasAngelica = isModPresent("Angelica");
            boolean hasAnyAngelica = hasAngelica || hasAngelicaGlsm;

            if (mixinClassName.endsWith(".WeatherRendererRainOcclusionMixin")
                    || mixinClassName.endsWith(".WeatherColumnsAccessor")) {
                boolean hasRtm = isModPresent("RTM");
                shouldApply = isClient && hasAnyAngelica && hasRtm;
                debugReason = "isClient=" + isClient + ", Angelica=" + hasAnyAngelica + ", RTM=" + hasRtm;
            } else if (mixinClassName.endsWith(".AngelicaRenderGlobalDisplayListCrashMixin")) {
                boolean nativeEnabled = isNativeRenderGlobalDisplayListsEnabled();
                shouldApply = isClient && hasAngelicaGlsm && nativeEnabled;
                debugReason = "isClient=" + isClient + ", AngelicaGlsm=" + hasAngelicaGlsm
                        + ", nativeLists=" + nativeEnabled;
            } else if (mixinClassName.endsWith(".IrisLoadingCompleteFixMixin")) {
                shouldApply = isClient && hasAnyAngelica;
                debugReason = "isClient=" + isClient + ", Angelica(GLSM)?=" + hasAnyAngelica;
            } else if (mixinClassName.endsWith(".IdMapOrderFixMixin")
                    || mixinClassName.endsWith(".AngelicaBlockMaterialMappingCaseFixMixin")
                    || mixinClassName.endsWith(".AngelicaItemMaterialHelperCaseFixMixin")) {
                shouldApply = isClient && hasAnyAngelica;
                debugReason = "isClient=" + isClient + ", Angelica(GLSM)?=" + hasAnyAngelica;
            } else if (mixinClassName.endsWith(".AngelicaProgramVclCompatMixin")) {
                boolean hasVcl = isClient && isVariableColorLightPresent();
                boolean needsBridge = hasVcl && hasAnyAngelica && isAngelicaProgramVclBridgeNeeded();
                shouldApply = isClient && hasAnyAngelica && hasVcl && needsBridge;
                debugReason = "isClient=" + isClient + ", Angelica(GLSM)?=" + hasAnyAngelica
                        + ", VariableColorLight=" + hasVcl + ", needsBridge=" + needsBridge;
            } else {
                shouldApply = isClient && hasAnyAngelica;
                debugReason = "isClient=" + isClient + ", Angelica(GLSM)?=" + hasAnyAngelica;
            }
        } else if (mixinClassName.startsWith("net.suzumiya.crosstie.mixins.ngtlib.")) {
            boolean hasNgtLib = isModPresent("NGTLib");
            if (mixinClassName.endsWith(".NGTTextScriptRedirectMixin")
                    || mixinClassName.endsWith(".NGTFileLoaderScriptRedirectMixin")) {
                boolean hasAngelicaGlsm = isModPresent("AngelicaGlsm");
                boolean hasLwjgl3ify = isModPresent("lwjgl3ify");
                shouldApply = isClient && hasNgtLib && (hasAngelicaGlsm || hasLwjgl3ify);
                debugReason = "isClient=" + isClient + ", NGTLib=" + hasNgtLib
                        + ", AngelicaGlsm=" + hasAngelicaGlsm + ", lwjgl3ify=" + hasLwjgl3ify;
            } else if (mixinClassName.endsWith(".TextureSetMixin")
                    || mixinClassName.endsWith(".GLHelperCleanupMixin")
                    || mixinClassName.endsWith(".GLHelperNestedCompileGuardMixin")
                    || mixinClassName.endsWith(".NGTTessellatorDrawVertexArrayFixMixin")
                    || mixinClassName.endsWith(".NGTRendererOptimizationMixin")
                    || mixinClassName.endsWith(".TileEntityPlaceableAabbMixin")
                    || mixinClassName.endsWith(".NGTClientProxyDistanceMixin")
                    || mixinClassName.endsWith(".NGTWorldBrightnessMixin")
                    || mixinClassName.endsWith(".NGTObjectTooltipCacheMixin")
                    || mixinClassName.endsWith(".FaceNormalOptimizationMixin")
                    || mixinClassName.endsWith(".GroupObjectNormalOptimizationMixin")
                    || mixinClassName.endsWith(".VertexHashOptimizationMixin")
                    || mixinClassName.endsWith(".MqoModelOptimizationMixin")
                    || mixinClassName.endsWith(".ObjModelOptimizationMixin")
                    || mixinClassName.endsWith(".PolygonModelOptimizationMixin")
                    || mixinClassName.endsWith(".PolygonModelSnapshotOptimizationMixin")
                    || mixinClassName.endsWith(".NGTOModelLightmapMixin")
                    || mixinClassName.endsWith(".NGTZModelPartsLightmapMixin")) {
                shouldApply = isClient && hasNgtLib;
                debugReason = "isClient=" + isClient + ", NGTLib=" + hasNgtLib;
            } else {
                shouldApply = hasNgtLib;
                debugReason = "NGTLib=" + hasNgtLib;
            }
        } else if (mixinClassName.startsWith("net.suzumiya.crosstie.mixins.mcte.")) {
            boolean hasMcte = isModPresent("MCTE");
            if (mixinClassName.endsWith(".RenderMiniatureOptimizationMixin")
                    || mixinClassName.endsWith(".RenderEditorGlStateFixMixin")
                    || mixinClassName.endsWith(".TileEntityMiniatureOptimizationMixin")
                    || mixinClassName.endsWith(".RenderItemMiniatureArmorMixin")) {
                shouldApply = isClient && hasMcte;
                debugReason = "isClient=" + isClient + ", MCTE=" + hasMcte;
            } else {
                shouldApply = hasMcte;
                debugReason = "MCTE=" + hasMcte;
            }
        } else if (mixinClassName.startsWith("net.suzumiya.crosstie.mixins.client.CameraTiltMixin")) {
            boolean hasRtm = isModPresent("RTM");
            shouldApply = isClient && hasRtm;
            debugReason = "isClient=" + isClient + ", RTM=" + hasRtm;
        } else if (mixinClassName.endsWith(".TrainStandingMixin")) {
            // [WIP] 立ち乗り追従機能は無効化
            shouldApply = false;
            debugReason = "disabled: WIP standing feature";
        } else if (mixinClassName.startsWith("net.suzumiya.crosstie.mixins.rtm.")) {
            boolean hasRtm = isModPresent("RTM");
            if (mixinClassName.endsWith(".EntityVehicleBaseModelSetGuardMixin")
                    || mixinClassName.endsWith(".RenderVehicleBaseContextMixin")
                    || mixinClassName.endsWith(".PartsRendererPickPassGuardMixin")
                    || mixinClassName.endsWith(".PartsRendererActionPartsMixin")
                    || mixinClassName.endsWith(".ModelObjectMixin")
                    || mixinClassName.endsWith(".WirePartsRendererLightingMixin")
                    || mixinClassName.endsWith(".MixinSoundAPIEntityTrainBase")
                    || mixinClassName.endsWith(".TrainSoundPreloadMixin")
                    || mixinClassName.endsWith(".GuiTrainControlPanelFormationSyncMixin")
                    || mixinClassName.endsWith(".GuiSelectModelSearchMixin")
                    || mixinClassName.endsWith(".GuiSelectModelDataMapMixin")
                    || mixinClassName.endsWith(".GuiSelectTexturePagingMixin")
                    || mixinClassName.endsWith(".PacketVehicleMovementSyncMixin")
                    || mixinClassName.endsWith(".EntityVehicleBaseSyncInterpMixin")
                    || mixinClassName.endsWith(".EntityTrainBaseOptimizationMixin")
                    || mixinClassName.endsWith(".SoundUpdaterVehicleOptimizationMixin")
                    || mixinClassName.endsWith(".PartsRendererOptimizationMixin")
                    || mixinClassName.endsWith(".RenderVehicleBaseOptimizationMixin")
                    || mixinClassName.endsWith(".RenderSeatOptimizationMixin")
                    || mixinClassName.endsWith(".RenderBogieOptimizationMixin")
                    || mixinClassName.endsWith(".BasicVehiclePartsRendererOptimizationMixin")
                    || mixinClassName.endsWith(".RenderFlagOptimizationMixin")
                    || mixinClassName.endsWith(".RenderItemWithModelCacheMixin")
                    || mixinClassName.endsWith(".ModelObjectPass1BlendMixin")
                    || mixinClassName.endsWith(".TileEntityEWDisplayListCleanupMixin")
                    || mixinClassName.endsWith(".TileEntityMachineBaseAabbMixin")
                    || mixinClassName.endsWith(".TileEntityFlagAabbMixin")
                    || mixinClassName.endsWith(".TileEntityOrnamentAabbMixin")
                    || mixinClassName.endsWith(".TileEntityLargeRailCoreSwitchDisplayListMixin")
                    || mixinClassName.endsWith(".TileEntityPaintDisplayListMixin")
                    || mixinClassName.endsWith(".PartsRendererBindTextureHookMixin")
                    || mixinClassName.endsWith(".RenderContainerCacheMixin")
                    || mixinClassName.endsWith(".RenderArtilleryCacheMixin")
                    || mixinClassName.endsWith(".RenderPipeOptimizationMixin")
                    || mixinClassName.endsWith(".RenderRailroadSignOptimizationMixin")
                    || mixinClassName.endsWith(".EntityBogieClientOptMixin")
                    || mixinClassName.endsWith(".RenderTurntableLightmapMixin")
                    || mixinClassName.endsWith(".RenderMirrorTexEnvMixin")) {
                // クライアント専用パッチ/API: クライアントかつRTM存在時のみ適用
                shouldApply = isClient && hasRtm;
                debugReason = "isClient=" + isClient + ", RTM=" + hasRtm;
            } else if (mixinClassName.endsWith(".ModelObjectScriptInitOptimizationMixin")) {
                boolean hasKaizPatch = isModPresent("KaizPatch");
                shouldApply = isClient && hasRtm && hasKaizPatch;
                debugReason = "isClient=" + isClient + ", RTM=" + hasRtm + ", KaizPatch=" + hasKaizPatch;
            } else {
                shouldApply = hasRtm;
                debugReason = "RTM=" + hasRtm;
            }
        } else if (mixinClassName.startsWith("net.suzumiya.crosstie.mixins.optifine.")) {
            boolean hasOptiFine = isModPresent("OptiFine");
            boolean hasFastCraft = isModPresent("FastCraft");
            boolean hasAngelicaGlsm = isModPresent("AngelicaGlsm");
            // Angelicaがある場合は絶対に適用しない（二重安全網）
            if (mixinClassName.endsWith(".RailBrightnessDisplayListSafeMixin")
                    || mixinClassName.endsWith(".WireShadowPassRenderMixin")
                    || mixinClassName.endsWith(".WireNormalizeShaderFixMixin")
                    || mixinClassName.endsWith(".WireColorShaderFixMixin")) {
                shouldApply = isClient && (hasOptiFine || hasFastCraft) && !hasAngelicaGlsm;
                debugReason = "isClient=" + isClient + ", OptiFine=" + hasOptiFine + ", FastCraft=" + hasFastCraft
                        + ", AngelicaGlsm=" + hasAngelicaGlsm;
            } else {
                shouldApply = isClient && (hasOptiFine || hasFastCraft) && !hasAngelicaGlsm;
                debugReason = "isClient=" + isClient + ", OptiFine=" + hasOptiFine + ", FastCraft=" + hasFastCraft
                        + ", AngelicaGlsm=" + hasAngelicaGlsm;
            }
        } else if (mixinClassName.startsWith("net.suzumiya.crosstie.mixins.minecraft.")) {
            if (mixinClassName.endsWith(".ChatComponentTextNullGuardMixin")
                    || mixinClassName.endsWith(".ChatComponentStyleNullGuardMixin")
                    || mixinClassName.endsWith(".ServerConfigurationManagerLoginMixin")) {
                shouldApply = true;
                debugReason = "always=true";
            } else if (mixinClassName.endsWith(".WorldTileEntityRemovalOptimizationMixin")) {
                boolean hasHodge = isModPresent("Hodgepodge");
                boolean hasArchaic = isModPresent("ArchaicFix");
                shouldApply = !hasHodge && !hasArchaic;
                debugReason = "Hodgepodge=" + hasHodge + ", ArchaicFix=" + hasArchaic;
            } else if (mixinClassName.endsWith(".WorldVehicleIndexMixin")
                    || mixinClassName.endsWith(".TrainEntityInteractionRangeMixin")) {
                boolean hasRtm = isModPresent("RTM");
                shouldApply = hasRtm;
                debugReason = "RTM=" + hasRtm;
            } else if (mixinClassName.endsWith(".EntityRendererRainOcclusionMixin")
                    || mixinClassName.endsWith(".EntityRendererAdaptiveNearClipMixin")
                    || mixinClassName.endsWith(".TileEntityRendererRtmLightingMixin")) {
                boolean hasRtm = isModPresent("RTM");
                shouldApply = isClient && hasRtm;
                debugReason = "isClient=" + isClient + ", RTM=" + hasRtm;
            } else if (mixinClassName.endsWith(".TileEntityRendererDispatcherDistanceMixin")) {
                boolean hasNgtLib = isModPresent("NGTLib");
                shouldApply = isClient && hasNgtLib;
                debugReason = "isClient=" + isClient + ", NGTLib=" + hasNgtLib;
            } else if (mixinClassName.endsWith(".WorldDhReadSetMixin")) {
                boolean hasDh = isModPresent("DistantHorizons");
                shouldApply = isClient && hasDh;
                debugReason = "isClient=" + isClient + ", DistantHorizons=" + hasDh;
            } else if (mixinClassName.endsWith(".SimpleTextureSpngMixin")) {
                boolean hasLwjgl3ify = isModPresent("lwjgl3ify");
                shouldApply = isClient && hasLwjgl3ify;
                debugReason = "isClient=" + isClient + ", lwjgl3ify=" + hasLwjgl3ify;
            } else {
                boolean hasGtnhLib = isModPresent("GTNHLib");
                shouldApply = isClient && hasGtnhLib;
                debugReason = "isClient=" + isClient + ", GTNHLib=" + hasGtnhLib;
            }
        } else if (mixinClassName.startsWith("net.suzumiya.crosstie.mixins.hodgepodge.")) {
            boolean hasHodgepodge = isModPresent("Hodgepodge");
            shouldApply = isClient && hasHodgepodge;
            debugReason = "isClient=" + isClient + ", Hodgepodge=" + hasHodgepodge;
        } else if (mixinClassName.startsWith("net.suzumiya.crosstie.mixins.customnpc.")) {
            boolean hasCustomNpc = isModPresent("CustomNpc");
            shouldApply = hasCustomNpc;
            debugReason = "CustomNpc=" + hasCustomNpc;
        } else if (mixinClassName.startsWith("net.suzumiya.crosstie.mixins.webctc.")) {
            boolean hasLegacyWebCtc = isLegacyWebCtcPresent();
            boolean hasAnyWebCtc = hasLegacyWebCtc || isModPresent("WebCTC");
            boolean hasRtm = isModPresent("RTM");
            shouldApply = hasAnyWebCtc && hasRtm;
            if (shouldApply) {
                net.suzumiya.crosstie.utils.WebCtcDirtyTracker.setEnabled(true);
            }
            debugReason = "WebCTC=" + hasAnyWebCtc + " (Legacy=" + hasLegacyWebCtc + "), RTM=" + hasRtm;
        } else if (mixinClassName.startsWith("net.suzumiya.crosstie.mixins.dimensionalanchors.")) {
            // "dimensionalanchors" is typical FML Mod ID, also check jar file name patterns
            boolean hasDA = isModPresent("DimensionalAnchors") || isModPresent("dimensionalanchors") || isModPresent("dimensional-anchor");
            shouldApply = hasDA;
            debugReason = "DimensionalAnchors=" + hasDA;
        } else if (mixinClassName.startsWith("net.suzumiya.crosstie.mixins.journeymap.")) {
            boolean hasJourneyMap = isModPresent("journeymap");
            shouldApply = isClient && hasJourneyMap;
            debugReason = "isClient=" + isClient + ", JourneyMap=" + hasJourneyMap;
        } else if (mixinClassName.startsWith("net.suzumiya.crosstie.mixins.mimic.")) {
            boolean hasAnyMimic = isModPresent("BambooMod") || isModPresent("h10bm");
            shouldApply = isClient && hasAnyMimic;
            debugReason = "isClient=" + isClient
                    + ", BambooMod=" + isModPresent("BambooMod") + ", h10bm=" + isModPresent("h10bm");
        } else if (mixinClassName.startsWith("net.suzumiya.crosstie.mixins.recipeplus.")) {
            boolean hasRecipePlus = isModPresent("RecipePlusMod");
            boolean hasAnyMimic = isModPresent("BambooMod") || isModPresent("h10bm");
            if (mixinClassName.endsWith(".BlockPaneRecipePlusMixin")) {
                shouldApply = hasRecipePlus;
                debugReason = "RecipePlusMod=" + hasRecipePlus;
            } else if (mixinClassName.endsWith(".RenderBlocksRecipePlusGrassMixin")
                    || mixinClassName.endsWith(".BlockBreakableRecipePlusMixin")) {
                shouldApply = isClient && (hasRecipePlus || hasAnyMimic);
                debugReason = "isClient=" + isClient + ", RecipePlusMod=" + hasRecipePlus
                        + ", mimicMods=" + hasAnyMimic;
            } else {
                shouldApply = isClient && hasRecipePlus;
                debugReason = "isClient=" + isClient + ", RecipePlusMod=" + hasRecipePlus;
            }
        } else if (mixinClassName.endsWith(".MinecraftServerAutoSaveIntervalMixin")) {
            boolean hasHodgepodgeAutoSave = isHodgepodgeAutoSavePresent();
            shouldApply = !hasHodgepodgeAutoSave;
            debugReason = "HodgepodgeAutoSave=" + hasHodgepodgeAutoSave;
        } else {
            shouldApply = true;
            debugReason = "default=true";
        }

        System.out.println("[CrossTieMixin] " + mixinClassName + " -> " + (shouldApply ? "APPLY" : "SKIP") + " ("
                + debugReason + ")");
        return shouldApply;
    }

    private void logDetectedCompatMods() {
        System.out.println("[CrossTieMixin] Detected mods (file-based scan): " + "RTM=" + isModPresent("RTM")
                + ", NGTLib=" + isModPresent("NGTLib") + ", KaizPatch=" + isModPresent("KaizPatch")
                + ", MCTE=" + isModPresent("MCTE") + ", Angelica=" + isModPresent("Angelica")
                + ", AngelicaGLSM=" + isModPresent("AngelicaGlsm") + ", ArchaicFix=" + isModPresent("ArchaicFix")
                + ", CoreTweaks=" + isModPresent("CoreTweaks") + ", GTNHLib=" + isModPresent("GTNHLib")
                + ", Hodgepodge=" + isModPresent("Hodgepodge") + ", UniMixins=" + isModPresent("UniMixins")
                + ", MinFo=" + isModPresent("MinFo") + ", LiteLoader=" + isModPresent("LiteLoader") + ", MacroMod="
                + isModPresent("MacroMod") + ", OptiFine=" + isModPresent("OptiFine") + ", FastCraft="
                + isModPresent("FastCraft") + ", WebCTC=" + isModPresent("WebCTC")
                + ", WebCTC_Legacy(<=1.2.0)=" + isLegacyWebCtcPresent() + ", JourneyMap="
                + isModPresent("journeymap") + ", PanoramaMaker=" + isModPresent("PanoramaMaker")
                + ", RecipePlusMod=" + isModPresent("RecipePlusMod")
                + ", BambooMod=" + isModPresent("BambooMod")
                + ", h10bm=" + isModPresent("h10bm")
                + ", lwjgl3ify=" + isModPresent("lwjgl3ify")
                + ", VariableColorLight=" + isVariableColorLightPresent()
                + ", nativeRenderGlobalDisplayLists=" + isNativeRenderGlobalDisplayListsEnabled());
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        List<String> mixins = new ArrayList<>();

        // Minecraft ChatComponent null guards & login hooks
        mixins.add("minecraft.ChatComponentTextNullGuardMixin");
        mixins.add("minecraft.ChatComponentStyleNullGuardMixin");
        mixins.add("minecraft.ServerConfigurationManagerLoginMixin");

        // サーバー自動保存周期の Config 変更（Hodgepodge に同機能実装済み Ver がある場合はスキップしてそちらを優先）
        if (!isHodgepodgeAutoSavePresent()) {
            mixins.add("minecraft.MinecraftServerAutoSaveIntervalMixin");
        } else {
            System.out.println(
                    "[CrossTieMixin] Hodgepodge AutoSaveInterval detected; skipping CrossTie MinecraftServerAutoSaveIntervalMixin.");
        }

        // Hodgepodge
        if (isClient && isModPresent("Hodgepodge")) {
            mixins.add("hodgepodge.ChatHandlerNullGuardMixin");
            mixins.add("hodgepodge.MinecraftPreloadMixin");
        }

        // GTNHLib - optional; skip entirely when the library is absent
        if (isModPresent("GTNHLib")) {
            mixins.add("gtnhlib.ObjectPoolerThreadSafeMixin");
            if (isClient) {
                mixins.add("gtnhlib.MixinBlockPaneFix");
            }
        }

        // RTM
        if (isModPresent("RTM")) {
            mixins.add("rtm.DataEntryMixin");
            mixins.add("rtm.DataMapMixin");
            mixins.add("rtm.PacketDataMapMixin");
            mixins.add("rtm.CommonProxySoundRangeOptimizationMixin");
            mixins.add("rtm.TileEntityInsulatorOptimizationMixin");
            if (isClient) {
                mixins.add("rtm.TileEntityConnectorWirePosMixin");
            }
            mixins.add("rtm.EntityTrainBaseDataWatcherCacheMixin");
            mixins.add("rtm.EntityBogieChunkCacheMixin");
            mixins.add("rtm.EntityBogieErrorLogNullMixin");
            mixins.add("rtm.FormationManagerConcurrentMapMixin");
            mixins.add("rtm.FormationBoundaryMixin");
            mixins.add("rtm.EntityTrainBaseFormationSafeMixin");
            mixins.add("rtm.ContainerTrainControlPanelFormationSyncMixin");
            mixins.add("rtm.RTMEventHandlerMixin");
            mixins.add("rtm.TileEntityPoleOptimizationMixin");
            mixins.add("rtm.TileEntityOrnamentOptimizationMixin");
            mixins.add("rtm.TileEntityPaintOptimizationMixin");
            mixins.add("rtm.TileEntitySignBoardOptimizationMixin");
            mixins.add("rtm.TileEntitySignalConverterOptimizationMixin");
            mixins.add("rtm.TileEntitySCWirelessOptimizationMixin");
            mixins.add("rtm.TileEntityMachineUpdateOptimizationMixin");
            mixins.add("rtm.TileEntitySignalUpdateOptimizationMixin");
            // TileEntityEWUpdateOptimizationMixin: TileEntityEWThrottleMixin に完全包含されるため廃止
            mixins.add("rtm.WireManagerMixin");
            // F-01: 列車屋根上への立ち乗り追従（サーバー側のみ動作） - 削除済み
            mixins.add("rtm.EntityVehiclePartCollisionNullMixin");
            mixins.add("rtm.BlockElectricalWiringBreakBlockMixin");
            mixins.add("rtm.BlockLargeRailBaseBreakBlockMixin");
            mixins.add("rtm.RailPropertyAutoSplitLegacyMixin");
            mixins.add("rtm.EntityFloorSeatCollisionMixin");
            mixins.add("rtm.EntityVehicleBaseFixRiderPosMixin");
            mixins.add("rtm.TrainMinimalChunkLoaderMixin");
            mixins.add("rtm.VehicleTrackerSyncPhaseMixin");
            mixins.add("rtm.ItemInstalledObjectPipetteMixin");
            mixins.add("rtm.ItemRailroadSignPipetteMixin");

            if (isModPresent("KaizPatch")) {
                mixins.add("kaizpatch.RailTransitionSearchRangeMixin");
            }
        }

        // KaizPatch / NGTScriptUtil
        if (isModPresent("NGTScriptUtil")) {
            mixins.add("kaizpatch.ScriptUtilInvocableCacheMixin");
            if (isClient && isModPresent("AngelicaGlsm")) {
                if (isModPresent("KaizPatch")) {
                    mixins.add("kaizpatch.AngelicaScriptTransformCacheMixin");
                }
                if (isModPresent("RTM")) {
                    mixins.add("kaizpatch.ModelPackManagerScriptRedirectMixin");
                }
            }
        }

        if (isClient && isModPresent("KaizPatch")) {
            mixins.add("kaizpatch.ModelLoaderKtFallbackMixin");
            mixins.add("kaizpatch.CachedModelInternMixin");
            if (isModPresent("RTM")) {
                mixins.add("kaizpatch.ModelPackManagerPrepareSharedUseMixin");
            }
        }
        if (isModPresent("RTM") && isModPresent("KaizPatch")) {
            mixins.add("kaizpatch.RailMapSectionOptimizationMixin");
        }

        if (isModPresent("RailMapCustom")) {
            // CrossTie 内包の CrossTieStampedCache を使用 → GTNHLib・Angelicaの有無を問わず常時適用
            mixins.add("kaizpatch.RailMapCustomCacheMixin");
        }

        mixins.add("kaizpatch.ModelPackLoadSpeedMixin");

        // lwjgl3ify 環境では RTM loadSpeed=3 (Fast/Work-Stealing) が不安定なため 2 に制限する。
        // ModelPackLoadSpeedMixin（最低値保証）と補完関係（こちらは最高値制限）。
        // クライアント・サーバー共通で RTM が存在し lwjgl3ify が検出された場合のみ適用。
        if (isModPresent("lwjgl3ify") && isModPresent("RTM")) {
            mixins.add("lwjgl3ify.RtmLoadSpeedLwjgl3ifyMixin");
        }

        if (isModPresent("MCTE")) {
            mixins.add("kaizpatch.McteWorldSetBlockDiffMixin");
            mixins.add("mcte.EditorSafeQueueMixin");
            mixins.add("mcte.PacketFilterSafeThreadMixin");
            mixins.add("mcte.PacketEditorSafeThreadMixin");
            mixins.add("mcte.PacketMCTEKeySafeThreadMixin");
            mixins.add("mcte.PacketGeneratorSafeThreadMixin");
            mixins.add("mcte.ItemPainterSafeQueueMixin");
            mixins.add("mcte.ItemMiniatureArmorSlotsMixin");
            mixins.add("mcte.PacketNbtSafeThreadMixin");
        }

        // Client-side mixins
        if (isClient) {
            if (isModPresent("lwjgl3ify")) {
                mixins.add("lwjgl3ify.Lwjgl3ifyKeyboardIsKeyDownMixin");
                mixins.add("lwjgl3ify.Lwjgl3ifyKeyboardRedirectMixin");
                mixins.add("lwjgl3ify.Lwjgl3ifyMouseButtonMixin");
                if (isWhiteChatImePresent()) {
                    mixins.add("lwjgl3ify.WhiteChatWindowHandleMixin");
                }
                if (isWhiteChatPresent()) {
                    mixins.add("lwjgl3ify.WhiteChatWheelCompatMixin");
                }
                // GuiSelectModel モデルプレビューを GLStateManager 経由に切り替え
                // lwjgl3ify + Angelica 環境での投影行列 desync / ライティング破壊を修正
                if (isModPresent("RTM") && isModPresent("AngelicaGlsm")) {
                    mixins.add("lwjgl3ify.GuiSelectModelRenderMixin");
                }
            }

            // OptiFine / FastCraft - LargeRail brightness fix (Angelicaがある場合は追加しない)
            if ((isModPresent("OptiFine") || isModPresent("FastCraft")) && !isModPresent("AngelicaGlsm")) {
                mixins.add("optifine.RailBrightnessDisplayListSafeMixin");
                if (isModPresent("RTM")) {
                    mixins.add("optifine.NGTTessellatorOptiFineShaderMixin");
                }
            }

            if (isModPresent("AngelicaGlsm") || isModPresent("Angelica")) {
                // B-01: バックグラウンドでワールドを開いた際のブラックスクリーン修正
                // Angelica の FpsReducer が未レンダリング状態でポーズメニューを開くのを防ぐ
                mixins.add("angelica.FpsReducerMixin");
                mixins.add("angelica.AngelicaGlassPaneCtmPropertiesFixMixin");
                mixins.add("angelica.AngelicaGlassPaneRendererFixMixin");
                mixins.add("angelica.AngelicaCtmTextureGeneratorFixMixin");
                mixins.add("angelica.AngelicaBlockStairsTransparentFixMixin");
                if (isModPresent("RecipePlusMod") || isModPresent("BambooMod") || isModPresent("h10bm")) {
                    mixins.add("angelica.AngelicaCtmRecipePlusGlassMixin");
                    mixins.add("angelica.AngelicaBlockOrientationRecipePlusGlassMixin");
                    mixins.add("angelica.AngelicaBlockStateMatcherRecipePlusGlassMixin");
                }

                if (isModPresent("RTM")) {
                    mixins.add("angelica.WeatherColumnsAccessor");
                    mixins.add("angelica.WeatherRendererRainOcclusionMixin");
                }
            }

            if (isModPresent("AngelicaGlsm")) {
                if (isNativeRenderGlobalDisplayListsEnabled()) {
                    mixins.add("angelica.AngelicaRenderGlobalDisplayListCrashMixin");
                }
                mixins.add("angelica.IrisLoadingCompleteFixMixin");
                mixins.add("angelica.PolygonRendererAngelicaMixin");
                mixins.add("angelica.NGTTessellatorAngelicaMixin");
                // mixins.add("angelica.SimpleWorldRendererMixin"); //
                // 現在のAngelica/Celeritasにはターゲットメソッドが存在しないため、クラッシュ回避のため無効化
            }

            // GTNHLib client icons
            if (isModPresent("GTNHLib")) {
                mixins.add("gtnhlib.MixinBlockPaneIconFallback");
                mixins.add("gtnhlib.MixinBlockIconFallback");
            }

            // RTM client
            if (isModPresent("RTM")) {
                mixins.add("minecraft.EntityRendererRainOcclusionMixin");
                mixins.add("minecraft.EntityRendererAdaptiveNearClipMixin");
                mixins.add("minecraft.TileEntityRendererRtmLightingMixin");
                mixins.add("rtm.RenderElectricalWiringOptimizationMixin");
                mixins.add("rtm.BlockLinePoleConnectionCacheMixin");
                mixins.add("rtm.RenderLargeRailOptimizationMixin");
                mixins.add("rtm.RenderBlockLargeRailCacheMixin");
                // RenderMachine（機械類全般）の距離描画制御（最大距離外スキップ＋シャドウパス距離分離）
                mixins.add("rtm.RenderMachineCullingMixin");
                mixins.add("rtm.RailTessellateOptimizationMixin");
                mixins.add("rtm.RailPartsRendererScriptGuardMixin");
                mixins.add("rtm.RailSwitchHeightOffsetMixin");
                mixins.add("rtm.RenderMarkerBlockBaseMixin");
                // TileEntitySignalNoCullingMixin / TileEntityCrossingGateNoCullingMixin / PartsRendererActionPartsMixin は
                // mixins.crosstie.json の client 配列に静的登録済みのため重複追加しない
                mixins.add("rtm.RenderEntityInstalledObjectCullingMixin");
                mixins.add("rtm.GuiSelectTexturePagingMixin");
                mixins.add("rtm.GuiSelectModelSearchMixin");
                mixins.add("rtm.GuiSelectModelDataMapMixin");
                mixins.add("rtm.GuiTrainControlPanelFormationSyncMixin");
                mixins.add("rtm.RtmPartsMatrixPushMixin");
                mixins.add("rtm.BasicVehiclePartsRendererMixin");
                mixins.add("rtm.BasicVehiclePartsRendererOptimizationMixin");
                mixins.add("rtm.SoundUpdaterVehicleOptimizationMixin");
                mixins.add("rtm.PartsRendererOptimizationMixin");
                mixins.add("rtm.RenderVehicleBaseOptimizationMixin");
                mixins.add("rtm.RenderSeatOptimizationMixin");
                mixins.add("rtm.RenderBogieOptimizationMixin");
                mixins.add("rtm.RenderFlagOptimizationMixin");
                mixins.add("rtm.RenderItemWithModelCacheMixin");
                mixins.add("rtm.ItemWithModelNbtSyncGuardMixin");
                mixins.add("rtm.MixinSoundAPIEntityTrainBase");
                // PartsDoorGhostFixMixin は RtmPartsMatrixPushMixin へ統合済み（HEAD キャンセル時の glPushMatrix リーク防止）
                mixins.add("rtm.NGTRenderHelperDoorFilterMixin");
                mixins.add("rtm.EntityTrainBaseOptimizationMixin");
                // EntityVehicleBasePacketSmoothingMixin handles train and vehicle snapshots
                // on one timeline, including the vehicle currently carrying the player.

                mixins.add("rtm.ModelPackManagerReloadMixin");
                mixins.add("rtm.TextureManagerReloadMixin");
                // ModelObjectRenderMixin は ModelObjectMixin と renderWithTexture の @Overwrite が競合するため廃止（ModelObjectMixin に統合済み）
                mixins.add("rtm.ModelObjectMixin");
                mixins.add("rtm.ModelObjectShadeModelMixin");
                mixins.add("rtm.ModelObjectPass1BlendMixin");
                mixins.add("rtm.PartsShadeModelMixin");
                mixins.add("rtm.PartsRendererShadeModelMixin");
                mixins.add("rtm.PartsRendererBindTextureHookMixin");
                mixins.add("rtm.TileEntityEWDisplayListCleanupMixin");
                mixins.add("rtm.BasicSignalPartsRendererOptimizationMixin");
                mixins.add("rtm.RenderPaintOptimizationMixin");
                mixins.add("rtm.RailPartsRendererMixin");
                mixins.add("rtm.WirePartsRendererLightingMixin");
                mixins.add("rtm.MixinRenderUtil");
                mixins.add("rtm.CameraCopyImageSubDataMixin");
                mixins.add("rtm.PacketVehicleMovementSyncMixin");
                mixins.add("rtm.EntityVehicleBaseSyncInterpMixin");
                mixins.add("rtm.TrainSoundPreloadMixin");
                mixins.add("rtm.TileEntityMachineBaseAabbMixin");
                mixins.add("rtm.TileEntityFlagAabbMixin");
                mixins.add("rtm.TileEntityOrnamentAabbMixin");
                mixins.add("rtm.TileEntityLargeRailCoreSwitchDisplayListMixin");
                mixins.add("rtm.TileEntityPaintDisplayListMixin");
                // A-8: 特殊発光（light テクスチャ）点灯時の乗車・立ち乗りエンティティおよび一人称ハンド発光同期
                mixins.add("minecraft.EntityVehicleLightMixin");
                mixins.add("minecraft.ItemRendererVehicleLightMixin");
                // D-5: RTM 関連 Missing Texture (.png 欠落) 検出
                mixins.add("minecraft.TextureManagerMissingTextureMixin");
                // パフォーマンス改善事業 (Phase 2 クライアント専用描画・台車最適化)
                mixins.add("rtm.RenderContainerCacheMixin");
                mixins.add("rtm.RenderArtilleryCacheMixin");
                mixins.add("rtm.RenderPipeOptimizationMixin");
                mixins.add("rtm.RenderRailroadSignOptimizationMixin");
                mixins.add("rtm.EntityBogieClientOptMixin");
                // 上位5項目パフォーマンス改善 (P3-2 / P2-L4②)
                mixins.add("rtm.RenderTurntableLightmapMixin");
                mixins.add("rtm.RenderMirrorTexEnvMixin");
                if (isModPresent("KaizPatch")) {
                    mixins.add("rtm.ModelObjectScriptInitOptimizationMixin");
                }


                if (isModPresent("NGTLib")) {
                    mixins.add("ngtlib.TextureSetMixin");
                    mixins.add("ngtlib.GLHelperCleanupMixin");
                    mixins.add("ngtlib.GLHelperNestedCompileGuardMixin");
                    mixins.add("ngtlib.NGTTessellatorDrawVertexArrayFixMixin");
                    mixins.add("ngtlib.NGTRendererOptimizationMixin");
                }

                // GL_SELECT (マウスピッキング) 回避パッチ
                //
                // 各Mixin実装のコメントが示す通り、GL_SELECTが正常に機能しない問題は
                // Angelica(GLSMによるGL_SELECT系APIのスタブ化)だけでなく、
                // OptiFine/FastCraft(シェーダー・高速化パイプラインがGL_SELECTパスを無視/破壊する)
                // でも同様に発生する。
                // 従来はAngelicaGlsm限定で適用されており、OptiFine単体環境では
                // 1.12.2マーカーのアンカー線やbasicwireのピッキング判定描画が
                // 崩れる問題が修正されないまま残っていたため、適用条件を拡張する。
                boolean hasAngelicaGlsmForPicking = isModPresent("AngelicaGlsm");
                boolean hasOptiFineForPicking = (isModPresent("OptiFine") || isModPresent("FastCraft"))
                        && !hasAngelicaGlsmForPicking;

                if (hasAngelicaGlsmForPicking || hasOptiFineForPicking) {
                    mixins.add("ngtlib.InternalButtonAccessor");
                    mixins.add("ngtlib.InternalGUIMathPickingMixin");
                    mixins.add("ngtlib.NGTTessellatorSelectModeFixMixin");
                    mixins.add("ngtlib.RenderMarkerBlock1122MathPickingMixin");

                    // GLHelperSelectBypassMixin / ActionPartsLoadNameMixin は
                    // Angelica(GLSM)がglRenderMode/glLoadNameをバイトコード置換で
                    // スタブ化していることへの回避策であり、TrueGL経由でリフレクション
                    // 呼び出しに切り替える。OptiFine単体ではこれらのAPIはスタブ化
                    // されておらず素通りするだけなので、常に併用しても副作用はない。
                    // 加えて、TrueGL.glRenderMode() を通すことで
                    // NGTTessellatorSelectModeFixMixin/RenderMarkerBlock1122MathPickingMixin
                    // が判定に用いる TrueGL.isSelectMode() フラグが両環境で正しく
                    // 更新されるようになる（Angelica限定適用のままだとOptiFine単体では
                    // このフラグが常にfalseのままになり、上記2つのMathPicking系Mixinが
                    // 事実上無効化されてしまう）。
                    mixins.add("ngtlib.GLHelperSelectBypassMixin");
                    mixins.add("ngtlib.ActionPartsLoadNameMixin");
                }
            }

            // NGTLib client (MCTE 単体環境でも動作するよう RTM ブロック外で登録)
            if (isModPresent("NGTLib")) {
                mixins.add("ngtlib.TileEntityPlaceableAabbMixin");
                mixins.add("ngtlib.NGTClientProxyDistanceMixin");
                mixins.add("ngtlib.NGTWorldBrightnessMixin");
                mixins.add("ngtlib.GuiTextFieldCustomImeMixin");
                mixins.add("ngtlib.GuiScreenCustomImeMixin");
                mixins.add("ngtlib.NGTFileLoaderDialogFixMixin");
                mixins.add("ngtlib.NGTObjectTooltipCacheMixin");
                // パフォーマンス改善事業 (Phase 2 NGTLib クライアント専用 3Dモデルロード・パース・法線最適化)
                mixins.add("ngtlib.FaceNormalOptimizationMixin");
                mixins.add("ngtlib.GroupObjectNormalOptimizationMixin");
                mixins.add("ngtlib.VertexHashOptimizationMixin");
                mixins.add("ngtlib.MqoModelOptimizationMixin");
                mixins.add("ngtlib.ObjModelOptimizationMixin");
                mixins.add("ngtlib.PolygonModelOptimizationMixin");
                mixins.add("ngtlib.PolygonModelSnapshotOptimizationMixin");
                // 上位5項目パフォーマンス改善 (P3-2)
                mixins.add("ngtlib.NGTOModelLightmapMixin");
                mixins.add("ngtlib.NGTZModelPartsLightmapMixin");
                mixins.add("minecraft.TileEntityRendererDispatcherDistanceMixin");
                if (isModPresent("AngelicaGlsm") || isModPresent("lwjgl3ify")) {
                    mixins.add("ngtlib.NGTTextScriptRedirectMixin");
                    mixins.add("ngtlib.NGTFileLoaderScriptRedirectMixin");
                }
            }
            if (isModPresent("DistantHorizons")) {
                mixins.add("minecraft.WorldDhReadSetMixin");
            }
            if (isModPresent("lwjgl3ify")) {
                mixins.add("minecraft.SimpleTextureSpngMixin");
            }

            // MCTE client
            if (isModPresent("MCTE")) {
                mixins.add("mcte.TileEntityMiniatureOptimizationMixin");
                mixins.add("mcte.RenderMiniatureOptimizationMixin");
                mixins.add("mcte.RenderEditorGlStateFixMixin");
                mixins.add("mcte.RenderItemMiniatureArmorMixin");
                mixins.add("mcte.GuiEditorExportImportFixMixin");
            }
        }

        // RTM サーバー側 Mixin（クライアント・サーバー共通）
        // ※ ElectricalWiringDecorativeMixin / TileEntityEWConnectionMixin をここに集約。
        // 上部 RTM ブロック（L276）での誤二重登録は廃止済み。
        if (isModPresent("RTM")) {
            mixins.add("minecraft.TrainEntityInteractionRangeMixin");
            mixins.add("minecraft.WorldVehicleIndexMixin");
            mixins.add("rtm.TileEntityElectricalWiringInvalidateMixin");
            mixins.add("rtm.RailMapChunkLoadMixin");
            mixins.add("rtm.RailMapCustomScriptNameMixin");
            mixins.add("rtm.ModelPackManagerScriptErrorMixin");
            // D-5: 非 JS モデルパッククラッシュ（JSON 構文・3D モデル欠落/書式異常・ModelPackException）診断
            mixins.add("rtm.CrashableFutureTaskErrorMixin");
            mixins.add("rtm.ModelPackLoadThreadErrorMixin");
            mixins.add("rtm.TileEntityLargeRailCoreInvalidateMixin");
            mixins.add("rtm.TileEntityLargeRailBaseOptimizationMixin");
            mixins.add("rtm.TileEntityLargeRailCoreOptimizationMixin");
            mixins.add("rtm.RailMapCreateListOptimizationMixin");
            mixins.add("rtm.SwitchTypeOptimizationMixin");
            mixins.add("rtm.ElectricalWiringDecorativeMixin");
            mixins.add("rtm.EntityTrainDetectorThrottleMixin");
            // DataEntryMixin / DataMapMixin は上部 RTM ブロックで登録済みのため重複追加を廃止
            mixins.add("rtm.TileEntityEWThrottleMixin");
            // P-03: EntityBogie/VehiclePart の UUID 線形スキャンを O(1) ルックアップに最適化
            mixins.add("rtm.EntityBogieUUIDLookupMixin");
            mixins.add("rtm.EntityVehiclePartUUIDLookupMixin");
            // P-06: EntityVehiclePart.checkEntityOrder の O(N)×3 スキャンを抑制
            mixins.add("rtm.EntityVehiclePartOrderOptimizationMixin");
            // Phase 4: 車両パーツ静止最適化・列車Tick最適化・MovingMachine最適化
            mixins.add("rtm.EntityVehiclePartOptimizationMixin");
            mixins.add("rtm.EntityTrainBaseTickOptimizationMixin");
            mixins.add("rtm.TileEntityMovingMachineOptimizationMixin");
            // P-07: TileEntityMarker の sendToAll を sendToAllAround に変更
            mixins.add("rtm.TileEntityMarkerBroadcastOptimizationMixin");
            // P-09: TileEntityElectricalWiring の sendToAll を sendToAllAround に変更
            mixins.add("rtm.TileEntityEWBroadcastOptimizationMixin");
            // P-10: Point#checkRSInput() の毎 tick・毎フレーム二重呼び出しを解消
            // onUpdate() の先頭で1回だけ checkRSInput() を呼びキャッシュし、
            // 同 tick 内の onUpdate() 本体と getActiveRailMap() からはキャッシュを参照する。
            // 分岐レールが通常レールより4倍重い(~11.4% vs ~3.02%)原因の主要部を削減。
            mixins.add("rtm.PointRSCacheMixin");
            // パフォーマンス改善事業 (Phase 2 共通/サーバー最適化)
            mixins.add("rtm.ModelPackLoadThreadSingleScanMixin");
            mixins.add("rtm.RailTransitionResolverOptimizationMixin");
            mixins.add("rtm.BogieControllerOptimizationMixin");
            mixins.add("rtm.EntityVehicleBaseModelSetCacheMixin");
            mixins.add("rtm.RailMapBreakOptimizationMixin");
            mixins.add("rtm.FormationOptimizationMixin");
            // 上位5項目パフォーマンス改善 (P2-T1 共通/サーバー)
            mixins.add("rtm.RailMapBasicFastPosMixin");
            mixins.add("rtm.EntityBogiePosOptimizationMixin");
        }

        if (isModPresent("NGTLib")) {
            mixins.add("ngtlib.PacketNBTPlayerItemGuardMixin");
            mixins.add("ngtlib.PacketNBTRangeBroadcastMixin");
            mixins.add("ngtlib.NGTMathOptimizationMixin");
            mixins.add("ngtlib.BezierCurveOptimizationMixin");
            mixins.add("ngtlib.StraightLineOptimizationMixin");
            // D-5: NGTJson.readFromJson のファイル・生 JSON コンテキスト保持
            mixins.add("ngtlib.NGTJsonContextMixin");
            // パフォーマンス改善事業 (Phase 2/3 NGTLib 共通ロード最適化)
            mixins.add("ngtlib.NGTObjectReadOptimizationMixin");
            mixins.add("ngtlib.NGTFileLoaderArchiveCacheMixin");
        }

        // P3-6: Hodgepodge / ArchaicFix 非導入環境向け World.updateEntities 大量 TE 削除 O(N^2)->O(N) 補完
        if (!isModPresent("Hodgepodge") && !isModPresent("ArchaicFix")) {
            mixins.add("minecraft.WorldTileEntityRemovalOptimizationMixin");
        }

        // WebCTC (RTM-side hooks are registered here; WebCTC-target mixins are registered in CrossTieLateMixinLoader)
        // Legacy (<=1.2.0) および 1.2.1+ の双方で WebCtcDirtyTracker フックを共用する
        if ((isLegacyWebCtcPresent() || isModPresent("WebCTC")) && isModPresent("RTM")) {
            net.suzumiya.crosstie.utils.WebCtcDirtyTracker.setEnabled(true);
            mixins.add("webctc.TileEntityLargeRailCoreWebCtcHookMixin");
            mixins.add("webctc.TileEntitySignalWebCtcHookMixin");
        }

        // ATSAssistMod (Target-side mixins like IFTTTUtilMixin and GUIIFTTTMaterialPlaySoundFixMixin are registered in CrossTieLateMixinLoader)

        // Dimensional Anchors
        if (isModPresent("DimensionalAnchors") || isModPresent("dimensionalanchors") || isModPresent("dimensional-anchor")) {
            mixins.add("dimensionalanchors.ChunkLoadInterface132AddChunkMixin");
        }

        // JourneyMap
        if (isClient && isModPresent("journeymap")) {
            mixins.add("journeymap.WaypointBeaconRendererMixin");
            mixins.add("journeymap.WaypointDecorationRendererMixin");
            // ScreenEventHandler.onScreenMousePressedEvent NPE修正:
            // RenderBackends.get() が null のまま呼ばれると NPE になるため早期 return を挿入
            mixins.add("journeymap.ScreenEventHandlerMixin");
        }

        // RecipePlusMod / 擬態ブロック系 (BambooMod / Ha10gen's BuildingMaterialMod)
        // Block / BlockBreakable / BlockPane / RenderBlocks hooks are registered here; RecipePlusMod target mixins are registered in CrossTieLateMixinLoader
        boolean hasRecipePlus = isModPresent("RecipePlusMod");
        boolean hasAnyMimicMod = isModPresent("BambooMod") || isModPresent("h10bm");
        if (hasRecipePlus) {
            mixins.add("recipeplus.BlockPaneRecipePlusMixin");
        }
        if (isClient && hasAnyMimicMod) {
            mixins.add("mimic.BlockMimicRenderPassMixin");
        }
        if (isClient && (hasRecipePlus || hasAnyMimicMod)) {
            mixins.add("recipeplus.BlockBreakableRecipePlusMixin");
            mixins.add("recipeplus.RenderBlocksRecipePlusGrassMixin");
        }

        System.out.println(
                "[CrossTieMixin] Dynamic mixin count: " + mixins.size() + " / " + (isClient ? "CLIENT" : "SERVER"));
        return mixins;
    }

    private boolean isHodgepodgeAutoSavePresent() {
        if (!isModPresent("Hodgepodge")) {
            return false;
        }
        try {
            net.minecraft.launchwrapper.LaunchClassLoader loader = net.minecraft.launchwrapper.Launch.classLoader;
            if (loader == null) {
                return true;
            }
            return loader.getResource(
                    "com/mitchej123/hodgepodge/mixins/early/minecraft/server/MixinMinecraftServer_AutoSaveInterval.class") != null;
        } catch (Throwable ignored) {
            return true;
        }
    }

    private boolean isWhiteChatImePresent() {
        try {
            net.minecraft.launchwrapper.LaunchClassLoader loader = net.minecraft.launchwrapper.Launch.classLoader;
            return loader != null && loader.getResource("dev/whitejpn/chatime/WindowIme.class") != null;
        } catch (Throwable ignored) {
            // White-Chat is optional; failed detection must leave its compatibility mixin disabled.
            return false;
        }
    }

    private boolean isWhiteChatPresent() {
        try {
            net.minecraft.launchwrapper.LaunchClassLoader loader = net.minecraft.launchwrapper.Launch.classLoader;
            return loader != null && loader.getResource("dev/whitejpn/wechat/ChatBridge.class") != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean isVariableColorLightPresent() {
        if (isModPresent("variablecolorlight")) {
            return true;
        }
        try {
            net.minecraft.launchwrapper.LaunchClassLoader loader = net.minecraft.launchwrapper.Launch.classLoader;
            return loader != null
                    && loader.getResource("jp/example/variablecolorlight/ShaderLightRegistry.class") != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Angelica の {@code Program#use()} が直接 {@code GLStateManager.glUseProgram(I)V} を
     * 呼んでいない場合（例: Angelica 2.2.30 / 2.2.61+ の {@code bindManaged(int)} 経由）に
     * {@code true} を返す。
     *
     * <p>旧 Angelica では VariableColorLight 自身の {@code ShaderBindTransformer} がフックに
     * 成功するため、重複アップロードを防ぐ目的で {@code false} を返す。
     * クラスバイトコードを参照できない場合は安全側（{@code true}）に倒す。
     */
    private boolean isAngelicaProgramVclBridgeNeeded() {
        if (!isClient) {
            return false;
        }
        try {
            net.minecraft.launchwrapper.LaunchClassLoader loader = net.minecraft.launchwrapper.Launch.classLoader;
            if (loader == null) {
                return true;
            }
            try (java.io.InputStream is = loader.getResourceAsStream("net/coderbot/iris/gl/program/Program.class")) {
                if (is == null) {
                    return true;
                }
                final boolean[] hasDirectGlsmUseProgram = { false };
                org.spongepowered.asm.lib.ClassReader cr = new org.spongepowered.asm.lib.ClassReader(is);
                cr.accept(new org.spongepowered.asm.lib.ClassVisitor(org.spongepowered.asm.lib.Opcodes.ASM5) {
                    @Override
                    public org.spongepowered.asm.lib.MethodVisitor visitMethod(
                            int access, String name, String desc, String signature, String[] exceptions) {
                        if (!"use".equals(name) || !"()V".equals(desc)) {
                            return null;
                        }
                        return new org.spongepowered.asm.lib.MethodVisitor(org.spongepowered.asm.lib.Opcodes.ASM5) {
                            @Override
                            public void visitMethodInsn(int opcode, String owner, String mName, String mDesc, boolean itf) {
                                if (opcode == org.spongepowered.asm.lib.Opcodes.INVOKESTATIC
                                        && "com/gtnewhorizons/angelica/glsm/GLStateManager".equals(owner)
                                        && "glUseProgram".equals(mName)
                                        && "(I)V".equals(mDesc)) {
                                    hasDirectGlsmUseProgram[0] = true;
                                }
                            }
                        };
                    }
                }, org.spongepowered.asm.lib.ClassReader.SKIP_DEBUG | org.spongepowered.asm.lib.ClassReader.SKIP_FRAMES);
                return !hasDirectGlsmUseProgram[0];
            }
        } catch (Throwable ignored) {
            return true;
        }
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
