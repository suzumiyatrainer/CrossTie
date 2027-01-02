package net.suzumiya.crosstie.network;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import jp.ngt.rtm.item.ItemInstalledObject;
import jp.ngt.rtm.item.ItemRailroadSign;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.suzumiya.crosstie.server.PipetteServerHelper;

/**
 * B-6: 看板・旗・停止位置目標（RRS）の空中右クリック選択テクスチャを手持ちアイテムへ反映するパケット。
 * サーバー側で所持アイテムの種別を厳密検証する。
 */
public class MessageSelectItemTexture implements IMessage {

    public String textureName = "";

    public MessageSelectItemTexture() {
    }

    public MessageSelectItemTexture(String textureName) {
        this.textureName = textureName != null ? textureName : "";
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        this.textureName = ByteBufUtils.readUTF8String(buf);
    }

    @Override
    public void toBytes(ByteBuf buf) {
        ByteBufUtils.writeUTF8String(buf, this.textureName);
    }

    public static class Handler implements IMessageHandler<MessageSelectItemTexture, IMessage> {

        @Override
        public IMessage onMessage(MessageSelectItemTexture message, MessageContext ctx) {
            if (message == null || ctx == null || ctx.getServerHandler() == null) {
                return null;
            }
            if (message.textureName == null || message.textureName.isEmpty() || message.textureName.length() > 256) {
                return null;
            }
            EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            if (player == null) {
                return null;
            }
            ItemStack held = player.getCurrentEquippedItem();
            if (!isTextureSelectableItem(held)) {
                return null;
            }
            if (!held.hasTagCompound()) {
                held.setTagCompound(new NBTTagCompound());
            }
            held.getTagCompound().setString(PipetteServerHelper.NBT_TEXTURE, message.textureName);
            player.inventory.markDirty();
            player.openContainer.detectAndSendChanges();
            return null;
        }

        private static boolean isTextureSelectableItem(ItemStack stack) {
            if (stack == null || stack.getItem() == null) {
                return false;
            }
            if (stack.getItem() instanceof ItemRailroadSign) {
                return true;
            }
            if (stack.getItem() instanceof ItemInstalledObject) {
                int dmg = stack.getItemDamage();
                return dmg == ItemInstalledObject.IstlObjType.SIGNBOARD.id
                        || dmg == ItemInstalledObject.IstlObjType.FLAG.id;
            }
            return false;
        }
    }
}
