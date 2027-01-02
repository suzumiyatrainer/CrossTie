package net.suzumiya.crosstie.client;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.rtm.block.tileentity.TileEntityFlag;
import jp.ngt.rtm.block.tileentity.TileEntityMachineBase;
import jp.ngt.rtm.block.tileentity.TileEntityOrnament;
import jp.ngt.rtm.block.tileentity.TileEntityRailroadSign;
import jp.ngt.rtm.block.tileentity.TileEntitySignBoard;
import jp.ngt.rtm.electric.TileEntityConnectorBase;
import jp.ngt.rtm.electric.TileEntitySignal;
import jp.ngt.rtm.electric.TileEntitySignalConverter;
import jp.ngt.rtm.entity.EntityATC;
import jp.ngt.rtm.entity.EntityBumpingPost;
import jp.ngt.rtm.entity.EntityTrainDetector;
import jp.ngt.rtm.entity.EntityTransponder;
import jp.ngt.rtm.entity.npc.EntityNPC;
import jp.ngt.rtm.entity.train.EntityTrainBase;
import jp.ngt.rtm.entity.train.parts.EntityArtillery;
import jp.ngt.rtm.entity.train.parts.EntityContainer;
import jp.ngt.rtm.entity.vehicle.EntityVehicle;
import jp.ngt.rtm.gui.GuiSelectTexture;
import jp.ngt.rtm.item.ItemInstalledObject;
import jp.ngt.rtm.item.ItemRailroadSign;
import jp.ngt.rtm.item.ItemWithModel;
import jp.ngt.rtm.modelpack.texture.TextureManager.TexturePropertyType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.PositionedSoundRecord;
import net.minecraft.client.resources.I18n;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import net.minecraftforge.client.event.MouseEvent;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.client.gui.HeldItemTextureHolder;
import net.suzumiya.crosstie.network.CrossTiePacketHandler;
import net.suzumiya.crosstie.network.MessagePipetteRequest;
import net.suzumiya.crosstie.server.PipetteServerHelper;
import org.lwjgl.input.Keyboard;

import java.util.List;
import java.util.Locale;

/**
 * B-6: マウスホイールクリック（中クリック）ハードコードの RTM 全モデル分岐スポイト、
 * および看板・旗・停止位置目標（RRS）の空中右クリック選択のクライアント側ハンドラ。
 */
@SideOnly(Side.CLIENT)
public final class PipetteClientHandler {

    public static final PipetteClientHandler INSTANCE = new PipetteClientHandler();

    private static final int CHAT_LINE_ID = 777206;
    private static final double RAYCAST_RANGE = 16.0D;
    private static final ResourceLocation CLICK_SOUND = new ResourceLocation("gui.button.press");

    private PipetteClientHandler() {
    }

    @SubscribeEvent
    public void onMouseInput(MouseEvent event) {
        if (!CrossTieConfig.enableObjectPipette || event == null) {
            return;
        }
        // ホイールクリック（中クリック: button == 2）押し下げにハードコード
        if (event.button != 2 || !event.buttonstate) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.theWorld == null || mc.thePlayer == null || mc.renderViewEntity == null
                || mc.currentScreen != null) {
            return;
        }

        boolean includeOffset = isCtrlDown();
        MessagePipetteRequest req = raycastPipetteTarget(mc.theWorld, mc.renderViewEntity, includeOffset);
        if (req == null) {
            return; // RTM 対象外はバニラ / 他 Mod の標準ピックブロックへ委譲
        }

        CrossTiePacketHandler.INSTANCE.sendToServer(req);
        event.setCanceled(true);
    }

    @SuppressWarnings("null")
    @SubscribeEvent
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (!CrossTieConfig.enableTextureItemAirSelect || event == null) {
            return;
        }
        if (event.world == null || !event.world.isRemote
                || event.action != PlayerInteractEvent.Action.RIGHT_CLICK_AIR) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.thePlayer == null || mc.currentScreen != null) {
            return;
        }
        ItemStack held = event.entityPlayer != null ? event.entityPlayer.getCurrentEquippedItem() : null;
        TexturePropertyType type = getSelectableTextureType(held);
        if (type == null) {
            return;
        }
        String currentTex = "";
        if (held.hasTagCompound()) {
            currentTex = held.getTagCompound().getString(PipetteServerHelper.NBT_TEXTURE);
        }
        mc.displayGuiScreen(new GuiSelectTexture(new HeldItemTextureHolder(type, currentTex)));
        event.setCanceled(true);
    }

    @SubscribeEvent
    @SuppressWarnings("unchecked")
    public void onItemTooltip(ItemTooltipEvent event) {
        if (event == null || event.itemStack == null) {
            return;
        }
        List<String> list = event.toolTip;

        // 看板・旗は ItemWithModel 継承だが ModelName が空のため、
        // タイトル行の不要な " ()" と addInformation の空行を整形する
        if (event.itemStack.getItem() instanceof ItemInstalledObject) {
            int dmg = event.itemStack.getItemDamage();
            if (dmg == ItemInstalledObject.IstlObjType.SIGNBOARD.id || dmg == ItemInstalledObject.IstlObjType.FLAG.id) {
                if (!list.isEmpty()) {
                    String title = list.get(0);
                    if (title != null && title.contains(" ()")) {
                        list.set(0, title.replace(" ()", ""));
                    }
                }
                for (int i = list.size() - 1; i >= 1; i--) {
                    String stripped = EnumChatFormatting.getTextWithoutFormattingCodes(list.get(i));
                    if (stripped == null || stripped.trim().isEmpty()) {
                        list.remove(i);
                    }
                }
            }
        }

        if (!event.itemStack.hasTagCompound()) {
            return;
        }
        NBTTagCompound tag = event.itemStack.getTagCompound();

        if (tag.hasKey(PipetteServerHelper.NBT_TEXTURE)) {
            String tex = tag.getString(PipetteServerHelper.NBT_TEXTURE);
            if (tex != null && !tex.isEmpty()) {
                list.add(EnumChatFormatting.AQUA
                        + I18n.format("crosstie.tooltip.pipette.texture", PipetteServerHelper.shortName(tex)));
            }
        }

        if (ItemWithModel.hasOffset(event.itemStack)) {
            float ox = tag.getFloat("offsetX");
            float oy = tag.getFloat("offsetY");
            float oz = tag.getFloat("offsetZ");
            float yaw = tag.getFloat("yaw");
            float pitch = tag.getFloat("pitch");
            float roll = tag.getFloat("roll");
            list.add(EnumChatFormatting.GRAY + I18n.format("crosstie.tooltip.pipette.offset", fmt(ox), fmt(oy), fmt(oz),
                    fmt(yaw), fmt(pitch), fmt(roll)));
        }

        if (tag.hasKey(PipetteServerHelper.NBT_SC_S0)) {
            int s0 = tag.getInteger(PipetteServerHelper.NBT_SC_S0);
            int s1 = tag.hasKey(PipetteServerHelper.NBT_SC_S1) ? tag.getInteger(PipetteServerHelper.NBT_SC_S1) : 0;
            list.add(EnumChatFormatting.DARK_AQUA + I18n.format("crosstie.tooltip.pipette.sc", s0, s1));
        }
    }

    public static void showFeedback(boolean success, String summary) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null) {
            return;
        }
        if (success && mc.getSoundHandler() != null) {
            try {
                mc.getSoundHandler().playSound(PositionedSoundRecord.func_147674_a(CLICK_SOUND, 1.1F));
            } catch (Throwable ignored) {
            }
        }
        if (mc.ingameGUI != null && mc.ingameGUI.getChatGUI() != null) {
            EnumChatFormatting color = success ? EnumChatFormatting.AQUA : EnumChatFormatting.YELLOW;
            String label = I18n.format(success ? "crosstie.pipette.copied" : "crosstie.pipette.hint");
            String text = EnumChatFormatting.DARK_AQUA + "[CrossTie] " + color + label + ": " + EnumChatFormatting.WHITE
                    + summary;
            mc.ingameGUI.getChatGUI().printChatMessageWithOptionalDeletion(new ChatComponentText(text), CHAT_LINE_ID);
        }
    }

    private static TexturePropertyType getSelectableTextureType(ItemStack stack) {
        if (stack == null || stack.getItem() == null) {
            return null;
        }
        if (stack.getItem() instanceof ItemRailroadSign) {
            return TexturePropertyType.RRS;
        }
        if (stack.getItem() instanceof ItemInstalledObject) {
            int dmg = stack.getItemDamage();
            if (dmg == ItemInstalledObject.IstlObjType.SIGNBOARD.id) {
                return TexturePropertyType.SignBoard;
            }
            if (dmg == ItemInstalledObject.IstlObjType.FLAG.id) {
                return TexturePropertyType.Flag;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static MessagePipetteRequest raycastPipetteTarget(World world, EntityLivingBase viewer,
            boolean includeOffset) {
        Vec3 eye = viewer.getPosition(1.0F);
        Vec3 look = viewer.getLook(1.0F);
        Vec3 end = eye.addVector(look.xCoord * RAYCAST_RANGE, look.yCoord * RAYCAST_RANGE, look.zCoord * RAYCAST_RANGE);

        MovingObjectPosition blockHit = world.rayTraceBlocks(
                Vec3.createVectorHelper(eye.xCoord, eye.yCoord, eye.zCoord),
                Vec3.createVectorHelper(end.xCoord, end.yCoord, end.zCoord), false);
        double bestDistSq = RAYCAST_RANGE * RAYCAST_RANGE;
        if (blockHit != null && blockHit.hitVec != null) {
            bestDistSq = eye.squareDistanceTo(blockHit.hitVec);
        }

        Entity bestEntity = null;
        AxisAlignedBB searchBox = viewer.boundingBox
                .addCoord(look.xCoord * RAYCAST_RANGE, look.yCoord * RAYCAST_RANGE, look.zCoord * RAYCAST_RANGE)
                .expand(1.0D, 1.0D, 1.0D);
        List<Entity> entities = world.getEntitiesWithinAABBExcludingEntity(viewer, searchBox);
        for (int i = 0; i < entities.size(); i++) {
            Entity e = entities.get(i);
            if (!isSupportedEntity(e) || e.isDead || e.boundingBox == null) {
                continue;
            }
            AxisAlignedBB bb = e.boundingBox.expand(0.2D, 0.2D, 0.2D);
            MovingObjectPosition mop = bb.calculateIntercept(eye, end);
            if (mop != null && mop.hitVec != null) {
                double dSq = eye.squareDistanceTo(mop.hitVec);
                if (dSq < bestDistSq) {
                    bestDistSq = dSq;
                    bestEntity = e;
                }
            }
        }

        if (bestEntity != null) {
            return MessagePipetteRequest.forEntity(bestEntity.getEntityId(), includeOffset);
        }
        if (blockHit != null && blockHit.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK) {
            TileEntity te = world.getTileEntity(blockHit.blockX, blockHit.blockY, blockHit.blockZ);
            if (isSupportedTileEntity(te)) {
                return MessagePipetteRequest.forBlock(blockHit.blockX, blockHit.blockY, blockHit.blockZ, includeOffset);
            }
        }
        return null;
    }

    private static boolean isSupportedEntity(Entity e) {
        return e instanceof EntityTrainBase || e instanceof EntityVehicle || e instanceof EntityATC
                || e instanceof EntityTrainDetector || e instanceof EntityTransponder || e instanceof EntityBumpingPost
                || e instanceof EntityContainer || e instanceof EntityArtillery || e instanceof EntityNPC;
    }

    private static boolean isSupportedTileEntity(TileEntity te) {
        return te instanceof TileEntitySignBoard || te instanceof TileEntityFlag || te instanceof TileEntityRailroadSign
                || te instanceof TileEntitySignalConverter || te instanceof TileEntitySignal
                || te instanceof TileEntityMachineBase || te instanceof TileEntityOrnament
                || te instanceof TileEntityConnectorBase;
    }

    private static boolean isCtrlDown() {
        try {
            return Keyboard.isKeyDown(Keyboard.KEY_LCONTROL) || Keyboard.isKeyDown(Keyboard.KEY_RCONTROL);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String fmt(float v) {
        String s = String.format(Locale.ROOT, "%.2f", v);
        int end = s.length();
        while (end > 0 && s.charAt(end - 1) == '0') {
            end--;
        }
        if (end > 0 && s.charAt(end - 1) == '.') {
            end--;
        }
        return end > 0 ? s.substring(0, end) : "0";
    }
}
