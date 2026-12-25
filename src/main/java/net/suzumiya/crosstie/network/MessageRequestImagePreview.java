package net.suzumiya.crosstie.network;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.EnumChatFormatting;
import net.suzumiya.crosstie.discord.DiscordImageLinkRegistry;

/**
 * クライアントからサーバーへ短縮画像 ID の解決を要求するパケット。
 */
public class MessageRequestImagePreview implements IMessage {

    public String linkId;

    public MessageRequestImagePreview() {
    }

    public MessageRequestImagePreview(String linkId) {
        this.linkId = linkId != null ? linkId : "";
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        this.linkId = ByteBufUtils.readUTF8String(buf);
    }

    @Override
    public void toBytes(ByteBuf buf) {
        ByteBufUtils.writeUTF8String(buf, this.linkId != null ? this.linkId : "");
    }

    public static class Handler implements IMessageHandler<MessageRequestImagePreview, IMessage> {
        @Override
        public IMessage onMessage(MessageRequestImagePreview message, MessageContext ctx) {
            EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            DiscordImageLinkRegistry.ImageLinkEntry entry = DiscordImageLinkRegistry.resolve(message.linkId);
            if (entry == null || entry.url == null || entry.url.isEmpty()) {
                ChatComponentText root = new ChatComponentText("[CrossTie] ");
                root.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.DARK_AQUA));
                ChatComponentTranslation body = new ChatComponentTranslation("crosstie.discord.link_expired");
                body.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.YELLOW));
                root.appendSibling(body);
                player.addChatMessage(root);
                return null;
            }
            return new MessageOpenImagePreview(entry.url, entry.filename);
        }
    }
}
