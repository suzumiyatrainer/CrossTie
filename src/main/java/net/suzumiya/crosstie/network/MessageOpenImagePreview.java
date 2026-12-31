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
        @SideOnly(Side.CLIENT)
        public IMessage onMessage(final MessageOpenImagePreview message, MessageContext ctx) {
            if (message != null && FMLCommonHandler.instance().getSide().isClient()) {
                openClientPreview(message.url, message.filename);
            }
            return null;
        }

        @SideOnly(Side.CLIENT)
        private static void openClientPreview(final String url, final String filename) {
            // ラムダ式は @SideOnly(Side.CLIENT) が引き継がれない合成メソッドを同クラスに生成し、
            // 専用サーバーでのクラス検証時に GuiScreen の NoClassDefFoundError を引き起こすため匿名クラスを使用する。
            Minecraft.getMinecraft().func_152344_a(new Runnable() {
                @Override
                public void run() {
                    Minecraft.getMinecraft().displayGuiScreen(new GuiImagePreview(url, filename));
                }
            });
        }
    }
}
