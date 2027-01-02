package net.suzumiya.crosstie.network;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import jp.ngt.rtm.electric.Connection;
import jp.ngt.rtm.electric.Connection.ConnectionType;
import jp.ngt.rtm.electric.TileEntityElectricalWiring;
import jp.ngt.rtm.modelpack.ModelPackManager;
import jp.ngt.rtm.modelpack.modelset.ModelSetBase;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.world.World;
import net.suzumiya.crosstie.CrossTieConfig;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MessageBatchWireHandler implements IMessageHandler<MessageBatchWire, IMessage> {

    private static void sendFeedback(EntityPlayerMP player, EnumChatFormatting color, String langKey, Object... args) {
        ChatComponentText root = new ChatComponentText("[CrossTie] ");
        root.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.DARK_AQUA));
        ChatComponentTranslation body = new ChatComponentTranslation(langKey, args);
        body.setChatStyle(new ChatStyle().setColor(color));
        root.appendSibling(body);
        player.addChatMessage(root);
    }

    @Override
    public IMessage onMessage(MessageBatchWire message, MessageContext ctx) {
        EntityPlayerMP player = ctx.getServerHandler().playerEntity;
        World world = player.worldObj;

        if (!CrossTieConfig.enableWireFastRemove) {
            sendFeedback(player, EnumChatFormatting.RED, "crosstie.wire.disabled");
            return null;
        }

        if (message == null || message.pairCount <= 0 || message.pairCount > MessageBatchWire.MAX_PAIRS
                || message.coords == null || message.coords.length < message.pairCount * 6) {
            sendFeedback(player, EnumChatFormatting.RED, "crosstie.wire.invalid_request");
            return null;
        }

        byte mode = message.mode;
        String targetModel = message.wireModelName != null ? message.wireModelName.trim() : "";

        if (mode == MessageBatchWire.MODE_REPLACE_OR_CONNECT) {
            if (targetModel.isEmpty() || targetModel.length() > MessageBatchWire.MAX_MODEL_NAME_LENGTH) {
                sendFeedback(player, EnumChatFormatting.RED, "crosstie.wire.invalid_model", targetModel);
                return null;
            }
            ModelSetBase modelSet = ModelPackManager.INSTANCE.getModelSet("ModelWire", targetModel);
            if (modelSet == null || modelSet.isDummy()) {
                sendFeedback(player, EnumChatFormatting.RED, "crosstie.wire.invalid_model", targetModel);
                return null;
            }
        } else if (mode != MessageBatchWire.MODE_DELETE) {
            sendFeedback(player, EnumChatFormatting.RED, "crosstie.wire.invalid_request");
            return null;
        }

        double maxDist = Math.max(8, CrossTieConfig.wireUtilsMaxDistance);
        double maxDistSq = maxDist * maxDist;

        Set<String> successInsulators = new HashSet<String>();
        Set<String> skippedInsulators = new HashSet<String>();
        Set<String> failedInsulators = new HashSet<String>();

        for (int i = 0; i < message.pairCount; i++) {
            int base = i * 6;
            int x1 = message.coords[base];
            int y1 = message.coords[base + 1];
            int z1 = message.coords[base + 2];
            int x2 = message.coords[base + 3];
            int y2 = message.coords[base + 4];
            int z2 = message.coords[base + 5];
            String key1 = posKey(x1, y1, z1);
            String key2 = posKey(x2, y2, z2);

            if (x1 == x2 && y1 == y2 && z1 == z2) {
                skippedInsulators.add(key1);
                continue;
            }

            if (player.getDistanceSq(x1 + 0.5D, y1 + 0.5D, z1 + 0.5D) > maxDistSq
                    || player.getDistanceSq(x2 + 0.5D, y2 + 0.5D, z2 + 0.5D) > maxDistSq) {
                failedInsulators.add(key1);
                failedInsulators.add(key2);
                continue;
            }

            if (!world.blockExists(x1, y1, z1) || !world.blockExists(x2, y2, z2)) {
                failedInsulators.add(key1);
                failedInsulators.add(key2);
                continue;
            }

            TileEntity te1Obj = world.getTileEntity(x1, y1, z1);
            TileEntity te2Obj = world.getTileEntity(x2, y2, z2);
            if (!(te1Obj instanceof TileEntityElectricalWiring) || !(te2Obj instanceof TileEntityElectricalWiring)) {
                failedInsulators.add(key1);
                failedInsulators.add(key2);
                continue;
            }

            TileEntityElectricalWiring te1 = (TileEntityElectricalWiring) te1Obj;
            TileEntityElectricalWiring te2 = (TileEntityElectricalWiring) te2Obj;

            Connection c12 = findWireConnection(te1, x2, y2, z2);
            Connection c21 = findWireConnection(te2, x1, y1, z1);

            if (mode == MessageBatchWire.MODE_DELETE) {
                boolean removed = false;
                if (c12 != null) {
                    removed = te1.setConnectionTo(x2, y2, z2, ConnectionType.NONE, "");
                } else if (c21 != null) {
                    removed = te2.setConnectionTo(x1, y1, z1, ConnectionType.NONE, "");
                }
                if (removed) {
                    successInsulators.add(key1);
                    successInsulators.add(key2);
                } else {
                    skippedInsulators.add(key1);
                    skippedInsulators.add(key2);
                }
            } else {
                // MODE_REPLACE_OR_CONNECT
                Connection existing = c12 != null ? c12 : c21;
                if (existing != null && targetModel.equals(existing.wireName)) {
                    skippedInsulators.add(key1);
                    skippedInsulators.add(key2);
                    continue;
                }
                if (existing != null) {
                    if (c12 != null) {
                        te1.setConnectionTo(x2, y2, z2, ConnectionType.NONE, "");
                    } else {
                        te2.setConnectionTo(x1, y1, z1, ConnectionType.NONE, "");
                    }
                }
                boolean connected = te1.setConnectionTo(x2, y2, z2, ConnectionType.WIRE, targetModel);
                if (connected) {
                    successInsulators.add(key1);
                    successInsulators.add(key2);
                } else {
                    failedInsulators.add(key1);
                    failedInsulators.add(key2);
                }
            }
        }

        // 接続総碍子数で重複カウントしないよう優先順位付け（成功 > 失敗 > スキップ）
        failedInsulators.removeAll(successInsulators);
        skippedInsulators.removeAll(successInsulators);
        skippedInsulators.removeAll(failedInsulators);

        int success = successInsulators.size();
        int skipped = skippedInsulators.size();
        int failed = failedInsulators.size();

        if (mode == MessageBatchWire.MODE_DELETE) {
            sendFeedback(player,
                    success > 0 ? EnumChatFormatting.GREEN : EnumChatFormatting.YELLOW,
                    "crosstie.wire.batch_deleted", success, skipped, failed);
        } else {
            sendFeedback(player,
                    success > 0 ? EnumChatFormatting.GREEN : EnumChatFormatting.YELLOW,
                    "crosstie.wire.batch_applied", targetModel, success, skipped, failed);
        }
        return null;
    }

    private static String posKey(int x, int y, int z) {
        return x + "," + y + "," + z;
    }

    private static Connection findWireConnection(TileEntityElectricalWiring te, int tx, int ty, int tz) {
        List<Connection> list = te.getConnectionList();
        if (list == null) {
            return null;
        }
        for (int i = 0; i < list.size(); i++) {
            Connection c = list.get(i);
            if (c != null && c.type == ConnectionType.WIRE && c.x == tx && c.y == ty && c.z == tz) {
                return c;
            }
        }
        return null;
    }
}
