package net.suzumiya.crosstie.network;

import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.relauncher.Side;
import net.suzumiya.crosstie.Tags;
import net.suzumiya.crosstie.network.dh.MessageDhEntityClientCaps;
import net.suzumiya.crosstie.network.dh.MessageFarEntityDelta;
import net.suzumiya.crosstie.network.dh.MessageFarEntityDeltaHandler;
import net.suzumiya.crosstie.network.dh.MessageFarEntitySync;
import net.suzumiya.crosstie.network.dh.MessageFarEntitySyncHandler;
import net.suzumiya.crosstie.network.dh.MessageFarTeStateDelta;
import net.suzumiya.crosstie.network.dh.MessageFarTeSync;
import net.suzumiya.crosstie.network.dh.MessageFarTeSyncHandler;
import net.suzumiya.crosstie.network.dh.MessageRegisterReadSet;

public class CrossTiePacketHandler {

    public static final SimpleNetworkWrapper INSTANCE = NetworkRegistry.INSTANCE.newSimpleChannel(Tags.MODID);

    private static int packetId = 0;

    public static void init() {
        INSTANCE.registerMessage(MessageRemoveWireHandler.class, MessageRemoveWire.class, packetId++, Side.SERVER);
        
        INSTANCE.registerMessage(MessagePlayTrainSoundHandler.class, MessagePlayTrainSound.class, packetId++, Side.CLIENT);
        INSTANCE.registerMessage(MessagePlayStationSoundHandler.class, MessagePlayStationSound.class, packetId++, Side.CLIENT);
        INSTANCE.registerMessage(MessageStopSoundHandler.class, MessageStopSound.class, packetId++, Side.CLIENT);
        INSTANCE.registerMessage(MessageMcteLightSyncHandler.class, MessageMcteLightSync.class, packetId++, Side.CLIENT);
        INSTANCE.registerMessage(MessageFarTeSyncHandler.class, MessageFarTeSync.class, packetId++, Side.CLIENT);
        INSTANCE.registerMessage(MessageFarTeStateDelta.Handler.class, MessageFarTeStateDelta.class, packetId++, Side.CLIENT);
        INSTANCE.registerMessage(MessageRegisterReadSet.Handler.class, MessageRegisterReadSet.class, packetId++, Side.SERVER);
        INSTANCE.registerMessage(MessageRequestImagePreview.Handler.class, MessageRequestImagePreview.class, packetId++, Side.SERVER);
        INSTANCE.registerMessage(MessageOpenImagePreview.Handler.class, MessageOpenImagePreview.class, packetId++, Side.CLIENT);
        INSTANCE.registerMessage(MessageDhEntityClientCaps.Handler.class, MessageDhEntityClientCaps.class, packetId++, Side.SERVER);
        INSTANCE.registerMessage(MessageFarEntitySyncHandler.class, MessageFarEntitySync.class, packetId++, Side.CLIENT);
        INSTANCE.registerMessage(MessageFarEntityDeltaHandler.class, MessageFarEntityDelta.class, packetId++, Side.CLIENT);
        INSTANCE.registerMessage(MessageBatchWireHandler.class, MessageBatchWire.class, packetId++, Side.SERVER);
        INSTANCE.registerMessage(MessageScriptCrashReport.Handler.class, MessageScriptCrashReport.class, packetId++, Side.CLIENT);
        INSTANCE.registerMessage(MessageMaterialOverrideDelta.Handler.class, MessageMaterialOverrideDelta.class, packetId++, Side.CLIENT);
        INSTANCE.registerMessage(MessageMaterialOverrideSync.Handler.class, MessageMaterialOverrideSync.class, packetId++, Side.CLIENT);
        INSTANCE.registerMessage(MessageQueryWirelessLinks.Handler.class, MessageQueryWirelessLinks.class, packetId++, Side.SERVER);
        INSTANCE.registerMessage(MessageWirelessLinksResult.Handler.class, MessageWirelessLinksResult.class, packetId++, Side.CLIENT);
        INSTANCE.registerMessage(MessagePipetteRequest.Handler.class, MessagePipetteRequest.class, packetId++, Side.SERVER);
        INSTANCE.registerMessage(MessagePipetteFeedback.Handler.class, MessagePipetteFeedback.class, packetId++, Side.CLIENT);
        INSTANCE.registerMessage(MessageSelectItemTexture.Handler.class, MessageSelectItemTexture.class, packetId++, Side.SERVER);
        INSTANCE.registerMessage(MessageOpenPackManager.Handler.class, MessageOpenPackManager.class, packetId++, Side.CLIENT);
        INSTANCE.registerMessage(MessagePackListRequest.Handler.class, MessagePackListRequest.class, packetId++, Side.SERVER);
        INSTANCE.registerMessage(MessagePackListResponse.Handler.class, MessagePackListResponse.class, packetId++, Side.CLIENT);
    }
}
