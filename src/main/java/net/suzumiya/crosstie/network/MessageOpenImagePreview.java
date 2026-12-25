package net.suzumiya.crosstie.network;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.suzumiya.crosstie.client.gui.GuiImagePreview;

/**
 * サーバーからクライアントへ画像プレビュー画面の起動を指示するパケット。
 */
public class MessageOpenImagePreview implements IMessage {

    public String url;
    public String filename;

    public MessageOpenImagePreview() {
    }

    public MessageOpenImagePreview(String url, String filename) {
        this.url = url != null ? url : "";
        this.filename = filename != null ? filename : "image.png";
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        this.url = ByteBufUtils.readUTF8String(buf);
        this.filename = ByteBufUtils.readUTF8String(buf);
    }

    @Override
    public void toBytes(ByteBuf buf) {
        ByteBufUtils.writeUTF8String(buf, this.url != null ? this.url : "");
        ByteBufUtils.writeUTF8String(buf, this.filename != null ? this.filename : "image.png");
    }

    public static class Handler implements IMessageHandler<MessageOpenImagePreview, IMessage> {
        @Override
        public IMessage onMessage(MessageOpenImagePreview message, MessageContext ctx) {
            if (FMLCommonHandler.instance().getSide().isClient()) {
                openClientPreview(message.url, message.filename);
            }
            return null;
        }

        @SideOnly(Side.CLIENT)
        private static void openClientPreview(final String url, final String filename) {
            Minecraft.getMinecraft().func_152344_a(() -> {
                Minecraft.getMinecraft().displayGuiScreen(new GuiImagePreview(url, filename));
            });
        }
    }
}
