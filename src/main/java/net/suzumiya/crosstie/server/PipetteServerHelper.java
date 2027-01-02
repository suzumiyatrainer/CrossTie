package net.suzumiya.crosstie.server;

import jp.ngt.ngtlib.block.TileEntityPlaceable;
import jp.ngt.rtm.RTMBlock;
import jp.ngt.rtm.RTMItem;
import jp.ngt.rtm.block.tileentity.TileEntityFlag;
import jp.ngt.rtm.block.tileentity.TileEntityMachineBase;
import jp.ngt.rtm.block.tileentity.TileEntityOrnament;
import jp.ngt.rtm.block.tileentity.TileEntityRailroadSign;
import jp.ngt.rtm.block.tileentity.TileEntitySignBoard;
import jp.ngt.rtm.electric.SignalConverterType;
import jp.ngt.rtm.electric.TileEntityConnectorBase;
import jp.ngt.rtm.electric.TileEntitySignal;
import jp.ngt.rtm.electric.TileEntitySignalConverter;
import jp.ngt.rtm.entity.EntityATC;
import jp.ngt.rtm.entity.EntityBumpingPost;
import jp.ngt.rtm.entity.EntityInstalledObject;
import jp.ngt.rtm.entity.EntityTrainDetector;
import jp.ngt.rtm.entity.EntityTransponder;
import jp.ngt.rtm.entity.npc.EntityMotorman;
import jp.ngt.rtm.entity.npc.EntityNPC;
import jp.ngt.rtm.entity.train.EntityFreightCar;
import jp.ngt.rtm.entity.train.EntityTanker;
import jp.ngt.rtm.entity.train.EntityTrainBase;
import jp.ngt.rtm.entity.train.parts.EntityArtillery;
import jp.ngt.rtm.entity.train.parts.EntityCargoWithModel;
import jp.ngt.rtm.entity.train.parts.EntityContainer;
import jp.ngt.rtm.entity.vehicle.EntityPlane;
import jp.ngt.rtm.entity.vehicle.EntityShip;
import jp.ngt.rtm.entity.vehicle.EntityVehicle;
import jp.ngt.rtm.item.ItemInstalledObject;
import jp.ngt.rtm.item.ItemWithModel;
import jp.ngt.rtm.modelpack.state.ResourceState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.play.server.S09PacketHeldItemChange;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.suzumiya.crosstie.CrossTieConfig;

import java.util.ArrayList;
import java.util.List;

/**
 * B-6: RTM 全モデル／テクスチャ分岐対応スポイトのサーバー権威処理ヘルパー。
 *
 * <p>
 * 専用サーバー完全対応（クライアント専用クラス参照ゼロ）。 クリエイティブ時は真の TileEntity / Entity から新規
 * {@link ItemStack} を構築して付与し、 サバイバル時は同種手持ちアイテムへの設定転写のみ許可する（アイテム増殖・NBT 改ざん防止）。
 * </p>
 */
public final class PipetteServerHelper {

    public static final String NBT_TEXTURE = "crosstie_texture";
    public static final String NBT_SC_COMP = "crosstie_sc_comp";
    public static final String NBT_SC_S0 = "crosstie_sc_s0";
    public static final String NBT_SC_S1 = "crosstie_sc_s1";

    private static final double MAX_DIST_SQ = 20.0D * 20.0D;

    public static final class PipetteResult {
        public final boolean success;
        public final String summary;

        public PipetteResult(boolean success, String summary) {
            this.success = success;
            this.summary = summary != null ? summary : "";
        }
    }

    private PipetteServerHelper() {
    }

    public static PipetteResult handleBlockPipette(EntityPlayerMP player, int x, int y, int z, boolean includeOffset) {
        if (!CrossTieConfig.enableObjectPipette || player == null || player.worldObj == null) {
            return null;
        }
        World world = player.worldObj;
        double dx = (x + 0.5D) - player.posX;
        double dy = (y + 0.5D) - (player.posY + player.getEyeHeight());
        double dz = (z + 0.5D) - player.posZ;
        if ((dx * dx + dy * dy + dz * dz) > MAX_DIST_SQ || !world.blockExists(x, y, z)) {
            return null;
        }

        TileEntity te = world.getTileEntity(x, y, z);
        if (te == null) {
            return null;
        }

        BuiltStack built = buildFromTileEntity(world, te, includeOffset);
        if (built == null) {
            return null;
        }
        return applyToPlayer(player, built.stack, built.label, built.tags);
    }

    public static PipetteResult handleEntityPipette(EntityPlayerMP player, int entityId, boolean includeOffset) {
        if (!CrossTieConfig.enableObjectPipette || player == null || player.worldObj == null) {
            return null;
        }
        World world = player.worldObj;
        Entity entity = world.getEntityByID(entityId);
        if (entity == null || entity.isDead) {
            return null;
        }
        if (player.getDistanceSqToEntity(entity) > MAX_DIST_SQ) {
            return null;
        }

        BuiltStack built = buildFromEntity(entity);
        if (built == null) {
            return null;
        }
        return applyToPlayer(player, built.stack, built.label, built.tags);
    }

    private static BuiltStack buildFromTileEntity(World world, TileEntity te, boolean includeOffset) {
        List<String> tags = new ArrayList<>();

        // 1. 看板 (TileEntitySignBoard)
        if (te instanceof TileEntitySignBoard) {
            TileEntitySignBoard sb = (TileEntitySignBoard) te;
            ItemStack stack = new ItemStack(RTMItem.installedObject, 1, ItemInstalledObject.IstlObjType.SIGNBOARD.id);
            String tex = readTextureFromTileNbt(sb, "name");
            if (tex != null && !tex.isEmpty()) {
                ensureTag(stack).setString(NBT_TEXTURE, tex);
                tags.add("+Texture");
            }
            if (includeOffset) {
                copyOffset(sb, stack, tags);
            }
            return new BuiltStack(stack, "SignBoard (" + shortName(tex) + ")", tags);
        }

        // 2. 旗 (TileEntityFlag)
        if (te instanceof TileEntityFlag) {
            TileEntityFlag flag = (TileEntityFlag) te;
            ItemStack stack = new ItemStack(RTMItem.installedObject, 1, ItemInstalledObject.IstlObjType.FLAG.id);
            String tex = readTextureFromTileNbt(flag, "TextureName");
            if (tex != null && !tex.isEmpty()) {
                ensureTag(stack).setString(NBT_TEXTURE, tex);
                tags.add("+Texture");
            }
            if (includeOffset) {
                copyOffset(flag, stack, tags);
            }
            return new BuiltStack(stack, "Flag (" + shortName(tex) + ")", tags);
        }

        // 3. 停止位置目標・線路標識 (TileEntityRailroadSign)
        if (te instanceof TileEntityRailroadSign) {
            TileEntityRailroadSign rrs = (TileEntityRailroadSign) te;
            ItemStack stack = new ItemStack(RTMItem.itemRailroadSign, 1, 0);
            String tex = readTextureFromTileNbt(rrs, "textureName");
            if (tex != null && !tex.isEmpty()) {
                ensureTag(stack).setString(NBT_TEXTURE, tex);
                tags.add("+Texture");
            }
            if (includeOffset) {
                copyOffset(rrs, stack, tags);
            }
            return new BuiltStack(stack, "RailroadSign (" + shortName(tex) + ")", tags);
        }

        // 4. 信号変換器 (TileEntitySignalConverter: RSIn/RSOut/Inc/Dec/Wireless)
        if (te instanceof TileEntitySignalConverter) {
            TileEntitySignalConverter sc = (TileEntitySignalConverter) te;
            int meta = world.getBlockMetadata(te.xCoord, te.yCoord, te.zCoord);
            ItemStack stack = new ItemStack(RTMBlock.signalConverter, 1, meta);
            NBTTagCompound tag = ensureTag(stack);
            int[] levels = sc.getSignalLevel();
            tag.setInteger(NBT_SC_COMP, sc.getComparator().id);
            tag.setInteger(NBT_SC_S0, levels[0]);
            tag.setInteger(NBT_SC_S1, levels[1]);
            tags.add("+SC");
            SignalConverterType type = SignalConverterType.getType(meta);
            String label;
            if (type == SignalConverterType.Wireless) {
                label = "SC_Wireless [ch:" + levels[0] + ", range:" + levels[1] + "]";
            } else {
                label = "SC_" + type.name() + " [" + sc.getComparator().operator + " " + levels[0] + "]";
            }
            return new BuiltStack(stack, label, tags);
        }

        // 5. 信号機 (TileEntitySignal)
        if (te instanceof TileEntitySignal) {
            TileEntitySignal sig = (TileEntitySignal) te;
            ItemStack stack = new ItemStack(RTMItem.itemSignal, 1, 0);
            String modelName = sig.getModelName();
            copyModelAndState(stack, modelName, sig.getResourceState(), tags);
            if (includeOffset) {
                copyOffset(sig, stack, tags);
            }
            return new BuiltStack(stack, "Signal (" + modelName + ")", tags);
        }

        // 6. 機械類 (TileEntityMachineBase)
        if (te instanceof TileEntityMachineBase) {
            TileEntityMachineBase machine = (TileEntityMachineBase) te;
            ItemInstalledObject.IstlObjType objType = ItemInstalledObject.IstlObjType.getType(machine.getMachineType());
            if (objType == ItemInstalledObject.IstlObjType.NONE) {
                return null;
            }
            ItemStack stack = new ItemStack(RTMItem.installedObject, 1, objType.id);
            String modelName = machine.getModelName();
            copyModelAndState(stack, modelName, machine.getResourceState(), tags);
            if (includeOffset) {
                copyOffset(machine, stack, tags);
            }
            return new BuiltStack(stack, machine.getMachineType().name() + " (" + modelName + ")", tags);
        }

        // 7. 装飾・架線柱・パイプ・足場・蛍光灯 (TileEntityOrnament)
        if (te instanceof TileEntityOrnament) {
            TileEntityOrnament orn = (TileEntityOrnament) te;
            ItemInstalledObject.IstlObjType objType = ItemInstalledObject.IstlObjType.getType(orn.getOrnamentType());
            if (objType == ItemInstalledObject.IstlObjType.NONE) {
                return null;
            }
            ItemStack stack = new ItemStack(RTMItem.installedObject, 1, objType.id);
            String modelName = orn.getModelName();
            copyModelAndState(stack, modelName, orn.getResourceState(), tags);
            if (includeOffset) {
                copyOffset(orn, stack, tags);
            }
            return new BuiltStack(stack, orn.getOrnamentType().name() + " (" + modelName + ")", tags);
        }

        // 8. 碍子・コネクタ (TileEntityConnectorBase)
        if (te instanceof TileEntityConnectorBase) {
            TileEntityConnectorBase conn = (TileEntityConnectorBase) te;
            String sub = conn.getSubType();
            int dmg = ItemInstalledObject.IstlObjType.INSULATOR.id;
            if ("Input".equalsIgnoreCase(sub)) {
                dmg = ItemInstalledObject.IstlObjType.CONNECTOR_IN.id;
            } else if ("Output".equalsIgnoreCase(sub)) {
                dmg = ItemInstalledObject.IstlObjType.CONNECTOR_OUT.id;
            }
            ItemStack stack = new ItemStack(RTMItem.installedObject, 1, dmg);
            String modelName = conn.getModelName();
            copyModelAndState(stack, modelName, conn.getResourceState(), tags);
            if (includeOffset) {
                copyOffset(conn, stack, tags);
            }
            return new BuiltStack(stack, "Connector:" + sub + " (" + modelName + ")", tags);
        }

        return null;
    }

    private static BuiltStack buildFromEntity(Entity entity) {
        List<String> tags = new ArrayList<>();

        // 1. 列車 (EntityTrainBase)
        if (entity instanceof EntityTrainBase) {
            EntityTrainBase train = (EntityTrainBase) entity;
            int dmg = 0;
            if (entity instanceof EntityFreightCar) {
                dmg = 2;
            } else if (entity instanceof EntityTanker) {
                dmg = 3;
            }
            ItemStack stack = new ItemStack(RTMItem.itemtrain, 1, dmg);
            String modelName = train.getModelName();
            copyModelAndState(stack, modelName, train.getResourceState(), tags);
            return new BuiltStack(stack, "Train (" + modelName + ")", tags);
        }

        // 2. 自動車・船・飛行機 (EntityVehicle)
        if (entity instanceof EntityVehicle) {
            EntityVehicle vehicle = (EntityVehicle) entity;
            int dmg = 0;
            if (entity instanceof EntityShip) {
                dmg = 1;
            } else if (entity instanceof EntityPlane) {
                dmg = 2;
            }
            ItemStack stack = new ItemStack(RTMItem.itemVehicle, 1, dmg);
            String modelName = vehicle.getModelName();
            copyModelAndState(stack, modelName, vehicle.getResourceState(), tags);
            return new BuiltStack(stack, "Vehicle (" + modelName + ")", tags);
        }

        // 3. 設置物エンティティ (ATC / TrainDetector / Transponder / BumpingPost)
        if (entity instanceof EntityInstalledObject) {
            int dmg = -1;
            if (entity instanceof EntityATC) {
                dmg = ItemInstalledObject.IstlObjType.ATC.id;
            } else if (entity instanceof EntityTrainDetector) {
                dmg = ItemInstalledObject.IstlObjType.TRAIN_DETECTOR.id;
            } else if (entity instanceof EntityTransponder) {
                dmg = ItemInstalledObject.IstlObjType.TRANSPONDER.id;
            } else if (entity instanceof EntityBumpingPost) {
                dmg = ItemInstalledObject.IstlObjType.BUMPING_POST.id;
            }
            if (dmg >= 0) {
                EntityInstalledObject io = (EntityInstalledObject) entity;
                ItemStack stack = new ItemStack(RTMItem.installedObject, 1, dmg);
                String modelName = io.getModelName();
                copyModelAndState(stack, modelName, io.getResourceState(), tags);
                return new BuiltStack(stack,
                        io.getClass().getSimpleName().replace("Entity", "") + " (" + modelName + ")", tags);
            }
        }

        // 4. 貨物・砲 (EntityCargoWithModel)
        if (entity instanceof EntityCargoWithModel) {
            int dmg = (entity instanceof EntityArtillery) ? 1 : 0;
            if (!(entity instanceof EntityContainer) && !(entity instanceof EntityArtillery)) {
                return null;
            }
            EntityCargoWithModel<?> cargo = (EntityCargoWithModel<?>) entity;
            ItemStack stack = new ItemStack(RTMItem.itemCargo, 1, dmg);
            String modelName = cargo.getModelName();
            copyModelAndState(stack, modelName, cargo.getResourceState(), tags);
            return new BuiltStack(stack,
                    cargo.getClass().getSimpleName().replace("Entity", "") + " (" + modelName + ")", tags);
        }

        // 5. NPC (EntityNPC / EntityMotorman)
        if (entity instanceof EntityNPC) {
            EntityNPC npc = (EntityNPC) entity;
            int dmg = (entity instanceof EntityMotorman) ? 0 : 1;
            ItemStack stack = new ItemStack(RTMItem.itemMotorman, 1, dmg);
            String modelName = npc.getModelName();
            copyModelAndState(stack, modelName, npc.getResourceState(), tags);
            return new BuiltStack(stack, (dmg == 0 ? "Motorman" : "NPC") + " (" + modelName + ")", tags);
        }

        return null;
    }

    private static PipetteResult applyToPlayer(EntityPlayerMP player, ItemStack copied, String label,
            List<String> tags) {
        String tagStr = tags.isEmpty() ? "" : " [" + String.join(", ", tags) + "]";

        if (player.capabilities.isCreativeMode) {
            int existingSlot = findMatchingHotbarSlot(player, copied);
            int targetSlot;
            if (existingSlot >= 0) {
                targetSlot = existingSlot;
            } else {
                int emptySlot = findEmptyHotbarSlot(player);
                targetSlot = (emptySlot >= 0) ? emptySlot : player.inventory.currentItem;
            }
            player.inventory.setInventorySlotContents(targetSlot, copied);
            player.inventory.currentItem = targetSlot;
            player.inventory.markDirty();
            player.openContainer.detectAndSendChanges();
            if (player.playerNetServerHandler != null) {
                player.playerNetServerHandler.sendPacket(new S09PacketHeldItemChange(targetSlot));
            }
            return new PipetteResult(true, label + tagStr);
        }

        if (!CrossTieConfig.pipetteAllowSurvivalCopyToHeld) {
            return new PipetteResult(false, "Creative only");
        }

        ItemStack held = player.getCurrentEquippedItem();
        if (held != null && held.getItem() == copied.getItem() && held.getItemDamage() == copied.getItemDamage()) {
            if (copied.hasTagCompound()) {
                held.setTagCompound((NBTTagCompound) copied.getTagCompound().copy());
            }
            player.inventory.markDirty();
            player.openContainer.detectAndSendChanges();
            return new PipetteResult(true, label + tagStr);
        }
        return new PipetteResult(false, "Hold matching item: " + label);
    }

    private static int findMatchingHotbarSlot(EntityPlayerMP player, ItemStack target) {
        Item item = target.getItem();
        int dmg = target.getItemDamage();
        for (int i = 0; i < 9; i++) {
            ItemStack s = player.inventory.mainInventory[i];
            if (s != null && s.getItem() == item && s.getItemDamage() == dmg) {
                return i;
            }
        }
        return -1;
    }

    private static int findEmptyHotbarSlot(EntityPlayerMP player) {
        for (int i = 0; i < 9; i++) {
            if (player.inventory.mainInventory[i] == null) {
                return i;
            }
        }
        return -1;
    }

    private static void copyModelAndState(ItemStack stack, String modelName, ResourceState state, List<String> tags) {
        NBTTagCompound tag = ensureTag(stack);
        if (modelName != null && !modelName.isEmpty()) {
            tag.setString("ModelName", modelName);
        }
        if (state != null) {
            NBTTagCompound stateNbt = state.writeToNBT();
            tag.setTag("State", stateNbt);
            if (!state.getDataMap().getEntries().isEmpty()) {
                tags.add("+DataMap");
            }
        }
    }

    private static void copyOffset(TileEntityPlaceable te, ItemStack stack, List<String> tags) {
        ItemWithModel.copyOffsetToItemStack(te, stack);
        if (te.getOffsetX() != 0.0F || te.getOffsetY() != 0.0F || te.getOffsetZ() != 0.0F || te.getRotationYaw() != 0.0F
                || te.getRotationPitch() != 0.0F || te.getRotationRoll() != 0.0F
                || Math.abs(te.getScale() - 1.0F) > 0.0001F) {
            tags.add("+Offset");
        }
    }

    private static String readTextureFromTileNbt(TileEntity te, String key) {
        try {
            NBTTagCompound nbt = new NBTTagCompound();
            te.writeToNBT(nbt);
            return nbt.getString(key);
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static NBTTagCompound ensureTag(ItemStack stack) {
        if (!stack.hasTagCompound()) {
            stack.setTagCompound(new NBTTagCompound());
        }
        return stack.getTagCompound();
    }

    public static String shortName(String path) {
        if (path == null || path.isEmpty()) {
            return "default";
        }
        int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        String s = slash >= 0 ? path.substring(slash + 1) : path;
        int dot = s.lastIndexOf('.');
        if (dot > 0) {
            s = s.substring(0, dot);
        }
        return s;
    }

    private static final class BuiltStack {
        final ItemStack stack;
        final String label;
        final List<String> tags;

        BuiltStack(ItemStack stack, String label, List<String> tags) {
            this.stack = stack;
            this.label = label;
            this.tags = tags;
        }
    }
}
