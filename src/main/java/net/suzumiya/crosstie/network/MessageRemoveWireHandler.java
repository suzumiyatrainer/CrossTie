package net.suzumiya.crosstie.network;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import jp.ngt.rtm.electric.Connection;
import jp.ngt.rtm.electric.Connection.ConnectionType;
import jp.ngt.rtm.electric.TileEntityElectricalWiring;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.world.World;
import net.suzumiya.crosstie.CrossTieConfig;

public class MessageRemoveWireHandler implements IMessageHandler<MessageRemoveWire, IMessage> {

    private static void sendFeedback(EntityPlayerMP player, EnumChatFormatting color, String langKey, Object... args) {
        ChatComponentText root = new ChatComponentText("[CrossTie] ");
        root.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.DARK_AQUA));
        ChatComponentTranslation body = new ChatComponentTranslation(langKey, args);
        body.setChatStyle(new ChatStyle().setColor(color));
        root.appendSibling(body);
        player.addChatMessage(root);
    }

    @Override
    public IMessage onMessage(MessageRemoveWire message, MessageContext ctx) {
        EntityPlayerMP player = ctx.getServerHandler().playerEntity;
        World world = player.worldObj;

        if (!CrossTieConfig.enableWireFastRemove) {
            sendFeedback(player, EnumChatFormatting.RED, "crosstie.wire.disabled");
            return null;
        }

        // Anti-cheat / distance check
        if (player.getDistanceSq(message.x2 + 0.5D, message.y2 + 0.5D, message.z2 + 0.5D) > 64.0D) {
            sendFeedback(player, EnumChatFormatting.RED, "crosstie.wire.too_far");
            return null;
        }

        TileEntity te = world.getTileEntity(message.x1, message.y1, message.z1);
        if (te instanceof TileEntityElectricalWiring) {
            TileEntityElectricalWiring teew = (TileEntityElectricalWiring) te;

            Connection targetConnection = teew.getConnectionList().stream()
                    .filter(c -> c.x == message.x2 && c.y == message.y2 && c.z == message.z2).findFirst().orElse(null);

            if (targetConnection != null) {
                teew.setConnectionTo(message.x2, message.y2, message.z2, ConnectionType.NONE, "");
                sendFeedback(player, EnumChatFormatting.GREEN, "crosstie.wire.removed",
                        message.x1, message.y1, message.z1, message.x2, message.y2, message.z2);
                return null;
            }
        }

        sendFeedback(player, EnumChatFormatting.YELLOW, "crosstie.wire.not_found");
        return null;
    }
}
