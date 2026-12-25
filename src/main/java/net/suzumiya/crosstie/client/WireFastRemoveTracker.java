package net.suzumiya.crosstie.client;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import jp.ngt.rtm.electric.TileEntityElectricalWiring;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.resources.I18n;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.network.CrossTiePacketHandler;
import net.suzumiya.crosstie.network.MessageRemoveWire;
import org.lwjgl.opengl.GL11;

public class WireFastRemoveTracker {

    private static final int CHAT_LINE_ID = 777123;

    private static int startX = 0;
    private static int startY = -1;
    private static int startZ = 0;
    private static boolean hasStart = false;

    private static void showStatusMessage(EnumChatFormatting color, String langKey, Object... args) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.ingameGUI == null || mc.ingameGUI.getChatGUI() == null) {
            return;
        }
        String prefix = EnumChatFormatting.DARK_AQUA + "[CrossTie] " + EnumChatFormatting.RESET;
        String text = I18n.format(langKey, args);
        mc.ingameGUI.getChatGUI().printChatMessageWithOptionalDeletion(
                new ChatComponentText(prefix + color + text + EnumChatFormatting.RESET),
                CHAT_LINE_ID);
    }

    @SubscribeEvent
    public void onWorldUnload(WorldEvent.Unload event) {
        if (event.world != null && event.world.isRemote) {
            hasStart = false;
        }
    }

    @SubscribeEvent
    public void onRenderWorldLast(RenderWorldLastEvent event) {
        if (!hasStart || !CrossTieConfig.enableWireFastRemove) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.theWorld == null || mc.renderViewEntity == null) {
            return;
        }

        EntityLivingBase view = mc.renderViewEntity;
        float pt = event.partialTicks;
        double camX = view.lastTickPosX + (view.posX - view.lastTickPosX) * pt;
        double camY = view.lastTickPosY + (view.posY - view.lastTickPosY) * pt;
        double camZ = view.lastTickPosZ + (view.posZ - view.lastTickPosZ) * pt;

        double expand = 0.02D;
        AxisAlignedBB box = AxisAlignedBB.getBoundingBox(
                startX - expand, startY - expand, startZ - expand,
                startX + 1.0D + expand, startY + 1.0D + expand, startZ + 1.0D + expand)
                .getOffsetBoundingBox(-camX, -camY, -camZ);

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_LINE_BIT | GL11.GL_COLOR_BUFFER_BIT);
        GL11.glPushMatrix();
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glLineWidth(2.5F);
        GL11.glColor4f(0.25F, 0.88F, 1.0F, 0.9F);
        try {
            RenderGlobal.drawOutlinedBoundingBox(box, -1);
        } finally {
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }

    @SubscribeEvent
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (event.world.isRemote && event.action == PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK) {
            if (!CrossTieConfig.enableWireFastRemove) {
                return;
            }

            int keyCode = CrossTieKeyBindings.removeWireKey.getKeyCode();
            int useKeyCode = Minecraft.getMinecraft().gameSettings.keyBindUseItem.getKeyCode();

            // ワイヤー削除キーが未設定、または右クリック（アイテム使用）と同じに設定されている場合は無効化
            if (keyCode == 0 || keyCode == useKeyCode) {
                return;
            }

            // MC標準の操作設定で割り当てられたキーが厳密に押されているか
            boolean isPressed = false;
            if (keyCode < 0) {
                isPressed = org.lwjgl.input.Mouse.isButtonDown(keyCode + 100);
            } else if (keyCode > 0) {
                isPressed = org.lwjgl.input.Keyboard.isKeyDown(keyCode);
            }

            if (isPressed) {
                TileEntity te = event.world.getTileEntity(event.x, event.y, event.z);

                if (te instanceof TileEntityElectricalWiring) {
                    // キーが押されている場合、RTM本体の処理（ワイヤーアイテムによる切断等）やブロック設置を無効化する
                    event.setCanceled(true);

                    // 素手でのみ機能する
                    if (event.entityPlayer.getHeldItem() != null) {
                        if (!hasStart) {
                            showStatusMessage(EnumChatFormatting.RED, "crosstie.wire.hand_only");
                        } else {
                            hasStart = false;
                            showStatusMessage(EnumChatFormatting.RED, "crosstie.wire.cancelled_item");
                        }
                        return;
                    }

                    if (!hasStart) {
                        startX = event.x;
                        startY = event.y;
                        startZ = event.z;
                        hasStart = true;
                        showStatusMessage(EnumChatFormatting.GREEN, "crosstie.wire.first_selected",
                                startX, startY, startZ);
                    } else {
                        // 同一ブロックならキャンセル
                        if (startX == event.x && startY == event.y && startZ == event.z) {
                            hasStart = false;
                            showStatusMessage(EnumChatFormatting.YELLOW, "crosstie.wire.cancelled");
                        } else {
                            // 2点目が選択された
                            CrossTiePacketHandler.INSTANCE.sendToServer(
                                    new MessageRemoveWire(startX, startY, startZ, event.x, event.y, event.z));
                            hasStart = false;
                            showStatusMessage(EnumChatFormatting.GRAY, "crosstie.wire.request_sent");
                        }
                    }
                }
            }
        }
    }
}
