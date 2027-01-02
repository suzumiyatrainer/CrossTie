package net.suzumiya.crosstie.proxy;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.rtm.entity.train.EntityTrainBase;
import net.minecraft.entity.Entity;
import net.minecraftforge.client.ClientCommandHandler;
import net.minecraftforge.common.MinecraftForge;
import net.suzumiya.crosstie.client.ConnectedTrainSyncHandler;
import net.suzumiya.crosstie.client.CrossTieDiagnosticsTicker;
import net.suzumiya.crosstie.client.CrossTieKeyBindings;
import net.suzumiya.crosstie.client.CrossTieModUpdateNotifier;
import net.suzumiya.crosstie.client.CrossTieRenderFrameTracker;
import net.suzumiya.crosstie.client.CrossTieWireUtils;
import net.suzumiya.crosstie.client.GLHelperCleanupHandler;
import net.suzumiya.crosstie.client.McteEditorWorldLastRenderer;
import net.suzumiya.crosstie.client.PipetteClientHandler;
import net.suzumiya.crosstie.client.TrainStandingClientHandler;
import net.suzumiya.crosstie.client.datamap.CrossTieDataMapSession;
import net.suzumiya.crosstie.client.dh.DhDebugOverlayRenderer;
import net.suzumiya.crosstie.client.dh.DhFarEntityManager;
import net.suzumiya.crosstie.client.dh.DhRtmEntityProxyRenderer;
import net.suzumiya.crosstie.client.dh.DhRtmProxyRenderer;
import net.suzumiya.crosstie.client.dh.DistantHorizonsCompat;
import net.suzumiya.crosstie.client.gui.CommandOpenScriptReport;
import net.suzumiya.crosstie.client.gui.CommandViewImage;
import net.suzumiya.crosstie.client.hud.RailInfoHudRenderer;
import net.suzumiya.crosstie.client.packmanager.CommandOpenPackManager;
import net.suzumiya.crosstie.client.packmanager.PackUpdateJoinNotifier;
import net.suzumiya.crosstie.client.reload.PackFingerprintIndex;
import net.suzumiya.crosstie.client.reload.SingleModelHotReloader;
import net.suzumiya.crosstie.client.sound.SoundPreloadManager;
import net.suzumiya.crosstie.client.wiring.WiringOverlayRenderer;
import net.suzumiya.crosstie.compat.AngelicaDynamicBoundsCompat;
import net.suzumiya.crosstie.gui.CrossTieGuiEventHandler;
import net.suzumiya.crosstie.network.MessageMcteLightSyncHandler;

import java.util.List;

/**
 * クライアント専用 Proxy。
 *
 * <p>
 * Forge の {@code @SidedProxy} によりクライアント環境でのみインスタンス化され、
 * 専用サーバーでは一切クラスロードされない。
 * </p>
 */
@SideOnly(Side.CLIENT)
public class ClientProxy extends CommonProxy {

    @Override
    public void init(FMLInitializationEvent event) {
        CrossTieKeyBindings.init();
        ClientCommandHandler.instance.registerCommand(new CommandViewImage());
        ClientCommandHandler.instance.registerCommand(new CommandOpenScriptReport());
        ClientCommandHandler.instance.registerCommand(new CommandOpenPackManager());

        CrossTieGuiEventHandler guiEventHandler = new CrossTieGuiEventHandler();
        MinecraftForge.EVENT_BUS.register(guiEventHandler);
        FMLCommonHandler.instance().bus().register(guiEventHandler);

        MinecraftForge.EVENT_BUS.register(new CrossTieWireUtils());
        MinecraftForge.EVENT_BUS.register(new SoundPreloadManager.SoundPreloadEventHandler());
        FMLCommonHandler.instance().bus().register(new CrossTieDiagnosticsTicker());
        FMLCommonHandler.instance().bus().register(new CrossTieRenderFrameTracker());

        GLHelperCleanupHandler glCleanupHandler = new GLHelperCleanupHandler();
        FMLCommonHandler.instance().bus().register(glCleanupHandler);
        MinecraftForge.EVENT_BUS.register(glCleanupHandler);

        AngelicaDynamicBoundsCompat.registerDynamicTileEntities();
        FMLCommonHandler.instance().bus().register(new ConnectedTrainSyncHandler());

        MinecraftForge.EVENT_BUS.register(DhRtmProxyRenderer.INSTANCE);
        FMLCommonHandler.instance().bus().register(DhFarEntityManager.INSTANCE);
        MinecraftForge.EVENT_BUS.register(DhFarEntityManager.INSTANCE);
        MinecraftForge.EVENT_BUS.register(DhRtmEntityProxyRenderer.INSTANCE);
        MinecraftForge.EVENT_BUS.register(DhDebugOverlayRenderer.INSTANCE);

        MinecraftForge.EVENT_BUS.register(RailInfoHudRenderer.INSTANCE);
        FMLCommonHandler.instance().bus().register(RailInfoHudRenderer.INSTANCE);

        FMLCommonHandler.instance().bus().register(MessageMcteLightSyncHandler.ClientSyncTicker.INSTANCE);
        FMLCommonHandler.instance().bus().register(CrossTieModUpdateNotifier.INSTANCE);
        FMLCommonHandler.instance().bus().register(PackUpdateJoinNotifier.INSTANCE);

        if (Loader.isModLoaded("RTM")) {
            FMLCommonHandler.instance().bus().register(CrossTieDataMapSession.INSTANCE);
            MinecraftForge.EVENT_BUS.register(CrossTieDataMapSession.INSTANCE);
            FMLCommonHandler.instance().bus().register(WiringOverlayRenderer.INSTANCE);
            MinecraftForge.EVENT_BUS.register(WiringOverlayRenderer.INSTANCE);
            MinecraftForge.EVENT_BUS.register(PipetteClientHandler.INSTANCE);
            FMLCommonHandler.instance().bus().register(SingleModelHotReloader.INSTANCE);
        }
        if (Loader.isModLoaded("MCTE")) {
            MinecraftForge.EVENT_BUS.register(McteEditorWorldLastRenderer.INSTANCE);
        }
    }

    @Override
    public void postInit(FMLPostInitializationEvent event) {
        DistantHorizonsCompat.registerIgnoredRtmBlocks();
        if (Loader.isModLoaded("RTM")) {
            PackFingerprintIndex.captureBaseline();
        }
        net.suzumiya.crosstie.packmanager.PackUpdateService.INSTANCE.refreshAsync(false, false, null);
    }

    @Override
    public EntityTrainBase getClientStandingTrain() {
        return TrainStandingClientHandler.getClientStandingTrain();
    }

    @Override
    public void clearClientStandingTrain(EntityTrainBase train) {
        TrainStandingClientHandler.clearClientStandingTrain(train);
    }

    @Override
    public void onTrainStandingUpdateClient(EntityTrainBase train, List<Entity> nearby, float dYaw,
            double halfLength, double halfWidth, double speed) {
        TrainStandingClientHandler.onTrainUpdateClient(train, nearby, dYaw, halfLength, halfWidth, speed);
    }
}
