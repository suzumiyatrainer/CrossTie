package net.suzumiya.crosstie.client;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.rtm.electric.Connection;
import jp.ngt.rtm.electric.Connection.ConnectionType;
import jp.ngt.rtm.electric.TileEntityElectricalWiring;
import jp.ngt.rtm.gui.GuiSelectModel;
import jp.ngt.rtm.item.ItemWire;
import jp.ngt.rtm.item.ItemWithModel;
import jp.ngt.rtm.modelpack.ModelPackManager;
import jp.ngt.rtm.modelpack.modelset.ModelSetBase;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.resources.I18n;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.world.World;
import net.minecraftforge.client.event.GuiOpenEvent;
import net.minecraftforge.client.event.MouseEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.suzumiya.crosstie.CrossTieConfig;
import net.suzumiya.crosstie.network.CrossTiePacketHandler;
import net.suzumiya.crosstie.network.MessageBatchWire;
import net.suzumiya.crosstie.utils.MarkerRenderState;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 複数点の碍子・コネクタを対象としたワイヤ一括削除・置換・接続ツール（旧 WireFastRemoveTracker 拡張）。
 *
 * <ul>
 * <li>ホットキー + 右クリック: 対象碍子の選択（素手 = 削除 / ItemWire 所持 = モデル選択 GUI を開かずカスタムモデル名記録）</li>
 * <li>ホットキー + 左クリック: 選択済み連続チェーンの一括処理を実行</li>
 * </ul>
 */
@SideOnly(Side.CLIENT)
public class CrossTieWireUtils {

    private static final int CHAT_LINE_ID = 777123;
    private static final long GUI_SUPPRESS_WINDOW_MS = 350L;
    private static final long EXECUTE_DEBOUNCE_MS = 120L;
    private static final double OUTLINE_EXPAND = 0.004D;

    private enum WireBatchMode {
        NONE,
        DELETE,
        REPLACE_OR_CONNECT
    }

    private static final class BlockPosKey {
        final int x;
        final int y;
        final int z;

        BlockPosKey(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof BlockPosKey)) {
                return false;
            }
            BlockPosKey that = (BlockPosKey) o;
            return this.x == that.x && this.y == that.y && this.z == that.z;
        }

        @Override
        public int hashCode() {
            int result = this.x;
            result = 31 * result + this.y;
            result = 31 * result + this.z;
            return result;
        }
    }

    private static final class WireSelectionChain {
        final List<BlockPosKey> nodes = new ArrayList<>();
    }

    private static WireBatchMode mode = WireBatchMode.NONE;
    private static String recordedWireModel = "";
    private static final List<WireSelectionChain> chains = new ArrayList<>();
    private static int activeChainIndex = -1;
    private static long suppressGuiUntilMs = 0L;
    private static long lastExecuteMs = 0L;

    private static void clearSelection() {
        mode = WireBatchMode.NONE;
        recordedWireModel = "";
        chains.clear();
        activeChainIndex = -1;
    }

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

    private static boolean isWireUtilsKeyPressed() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.currentScreen != null || CrossTieKeyBindings.wireUtilsKey == null) {
            return false;
        }
        int keyCode = CrossTieKeyBindings.wireUtilsKey.getKeyCode();
        int useKeyCode = mc.gameSettings.keyBindUseItem.getKeyCode();
        int attackKeyCode = mc.gameSettings.keyBindAttack.getKeyCode();
        if (keyCode == Keyboard.KEY_NONE || keyCode == useKeyCode || keyCode == attackKeyCode) {
            return false;
        }
        if (keyCode < 0) {
            int button = keyCode + 100;
            return button >= 0 && button < Mouse.getButtonCount() && Mouse.isButtonDown(button);
        }
        return Keyboard.isKeyDown(keyCode);
    }

    private static boolean isHoldingWire(ItemStack stack) {
        return stack != null && stack.getItem() instanceof ItemWire;
    }

    private static String extractWireModelName(ItemStack stack) {
        if (!isHoldingWire(stack)) {
            return "";
        }
        ItemWithModel item = (ItemWithModel) stack.getItem();
        String name = item.getModelName(stack);
        if (name == null || name.trim().isEmpty()) {
            name = "BasicWireBlack";
        } else {
            name = name.trim();
        }
        ModelSetBase set = ModelPackManager.INSTANCE.getModelSet("ModelWire", name);
        if (set == null || set.isDummy()) {
            return name;
        }
        return name;
    }

    @SubscribeEvent
    public void onWorldUnload(WorldEvent.Unload event) {
        if (event.world != null && event.world.isRemote) {
            clearSelection();
            suppressGuiUntilMs = 0L;
        }
    }

    @SubscribeEvent
    public void onGuiOpen(GuiOpenEvent event) {
        if (event.gui instanceof GuiSelectModel) {
            long now = System.currentTimeMillis();
            Minecraft mc = Minecraft.getMinecraft();
            boolean holdingWire = mc != null && mc.thePlayer != null && isHoldingWire(mc.thePlayer.getHeldItem());
            if (now < suppressGuiUntilMs || (holdingWire && isWireUtilsKeyPressed())) {
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent
    public void onMouseEvent(MouseEvent event) {
        if (!CrossTieConfig.enableWireFastRemove) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.theWorld == null || mc.thePlayer == null || mc.currentScreen != null) {
            return;
        }
        if (!isWireUtilsKeyPressed()) {
            return;
        }
        // 右クリック（空中含む）時の ItemWire GUI オープンを事前抑止
        if (event.button == 1 && event.buttonstate && isHoldingWire(mc.thePlayer.getHeldItem())) {
            suppressGuiUntilMs = System.currentTimeMillis() + GUI_SUPPRESS_WINDOW_MS;
        }
        // 左クリック（空中・ブロック問わず）で一括実行
        if (event.button == 0 && event.buttonstate && !chains.isEmpty()) {
            event.setCanceled(true);
            executeBatch(mc.theWorld);
        }
    }

    @SubscribeEvent
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (!event.world.isRemote || !CrossTieConfig.enableWireFastRemove) {
            return;
        }
        if (!isWireUtilsKeyPressed()) {
            return;
        }

        if (event.action == PlayerInteractEvent.Action.LEFT_CLICK_BLOCK) {
            if (!chains.isEmpty()) {
                event.setCanceled(true);
                executeBatch(event.world);
            }
            return;
        }

        ItemStack held = event.entityPlayer.getHeldItem();

        if (event.action == PlayerInteractEvent.Action.RIGHT_CLICK_AIR) {
            if (isHoldingWire(held)) {
                event.setCanceled(true);
                suppressGuiUntilMs = System.currentTimeMillis() + GUI_SUPPRESS_WINDOW_MS;
            }
            return;
        }

        if (event.action != PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK) {
            return;
        }

        if (isHoldingWire(held)) {
            // 対象ブロックの種類に関わらずホットキー押下中の ItemWire GUI オープンを抑止
            suppressGuiUntilMs = System.currentTimeMillis() + GUI_SUPPRESS_WINDOW_MS;
            event.setCanceled(true);
        }

        TileEntity te = event.world.getTileEntity(event.x, event.y, event.z);
        if (!(te instanceof TileEntityElectricalWiring)) {
            return;
        }

        event.setCanceled(true);

        WireBatchMode triggerMode;
        String triggeredModel = "";
        if (held == null) {
            triggerMode = WireBatchMode.DELETE;
        } else if (isHoldingWire(held)) {
            triggerMode = WireBatchMode.REPLACE_OR_CONNECT;
            triggeredModel = extractWireModelName(held);
        } else {
            showStatusMessage(EnumChatFormatting.RED, "crosstie.wire.hand_or_wire_only");
            return;
        }

        // 削除 ⇔ 置換・接続 のモード切替時は安全のため既存選択をリセット
        if (mode != WireBatchMode.NONE && mode != triggerMode) {
            clearSelection();
        }
        mode = triggerMode;
        if (triggerMode == WireBatchMode.REPLACE_OR_CONNECT) {
            recordedWireModel = triggeredModel;
        }

        BlockPosKey pos = new BlockPosKey(event.x, event.y, event.z);
        boolean forceNewChain = event.entityPlayer != null && event.entityPlayer.isSneaking();
        handleNodeSelect(event.world, pos, forceNewChain);
        showSelectionSummary();
    }

    private static void handleNodeSelect(World world, BlockPosKey pos, boolean forceNewChain) {
        // 既に選択済みならトグル解除（中間ノード解除時はチェーンを分割）
        for (int ci = 0; ci < chains.size(); ci++) {
            WireSelectionChain chain = chains.get(ci);
            int idx = chain.nodes.indexOf(pos);
            if (idx >= 0) {
                if (idx == 0 || idx == chain.nodes.size() - 1) {
                    chain.nodes.remove(idx);
                    if (chain.nodes.isEmpty()) {
                        chains.remove(ci);
                        if (activeChainIndex >= chains.size()) {
                            activeChainIndex = chains.size() - 1;
                        }
                    }
                } else {
                    WireSelectionChain tail = new WireSelectionChain();
                    for (int j = idx + 1; j < chain.nodes.size(); j++) {
                        tail.nodes.add(chain.nodes.get(j));
                    }
                    while (chain.nodes.size() > idx) {
                        chain.nodes.remove(chain.nodes.size() - 1);
                    }
                    if (!tail.nodes.isEmpty()) {
                        chains.add(ci + 1, tail);
                        activeChainIndex = ci + 1;
                    }
                }
                if (chains.isEmpty()) {
                    mode = WireBatchMode.NONE;
                    recordedWireModel = "";
                    activeChainIndex = -1;
                }
                return;
            }
        }

        if (chains.isEmpty()) {
            WireSelectionChain first = new WireSelectionChain();
            first.nodes.add(pos);
            chains.add(first);
            activeChainIndex = 0;
            return;
        }

        // DELETE モードは既存ワイヤで接続されている場合のみ連続チェーンに追記。
        // REPLACE_OR_CONNECT モードは未接続の碍子同士も一括新規設置できるよう、
        // Shift 押下時を除いてアクティブチェーンへ連続追記する。
        if (!forceNewChain && activeChainIndex >= 0 && activeChainIndex < chains.size()) {
            WireSelectionChain active = chains.get(activeChainIndex);
            if (!active.nodes.isEmpty()) {
                BlockPosKey last = active.nodes.get(active.nodes.size() - 1);
                if (mode == WireBatchMode.REPLACE_OR_CONNECT || areWireConnected(world, last, pos)) {
                    active.nodes.add(pos);
                    return;
                }
            }
        }

        // 新規チェーンを開始
        WireSelectionChain newChain = new WireSelectionChain();
        newChain.nodes.add(pos);
        chains.add(newChain);
        activeChainIndex = chains.size() - 1;
    }

    private static boolean areWireConnected(World world, BlockPosKey a, BlockPosKey b) {
        return findWireConnection(world, a, b) != null || findWireConnection(world, b, a) != null;
    }

    private static Connection findWireConnection(World world, BlockPosKey from, BlockPosKey to) {
        TileEntity te = world.getTileEntity(from.x, from.y, from.z);
        if (!(te instanceof TileEntityElectricalWiring)) {
            return null;
        }
        List<Connection> list = ((TileEntityElectricalWiring) te).getConnectionList();
        if (list == null) {
            return null;
        }
        for (int i = 0; i < list.size(); i++) {
            Connection c = list.get(i);
            if (c != null && c.type == ConnectionType.WIRE && c.x == to.x && c.y == to.y && c.z == to.z) {
                return c;
            }
        }
        return null;
    }

    private static int countSelectedNodes() {
        int total = 0;
        for (int i = 0; i < chains.size(); i++) {
            total += chains.get(i).nodes.size();
        }
        return total;
    }

    private static List<int[]> collectTargetPairs(World world) {
        List<int[]> pairs = new ArrayList<>();
        for (int ci = 0; ci < chains.size(); ci++) {
            List<BlockPosKey> nodes = chains.get(ci).nodes;
            for (int i = 0; i + 1 < nodes.size(); i++) {
                BlockPosKey a = nodes.get(i);
                BlockPosKey b = nodes.get(i + 1);
                if (mode == WireBatchMode.DELETE) {
                    if (areWireConnected(world, a, b)) {
                        pairs.add(new int[] { a.x, a.y, a.z, b.x, b.y, b.z });
                    }
                } else if (mode == WireBatchMode.REPLACE_OR_CONNECT) {
                    Connection existing = findWireConnection(world, a, b);
                    if (existing == null) {
                        existing = findWireConnection(world, b, a);
                    }
                    if (existing != null && recordedWireModel.equals(existing.wireName)) {
                        continue;
                    }
                    pairs.add(new int[] { a.x, a.y, a.z, b.x, b.y, b.z });
                }
            }
        }
        return pairs;
    }

    private static int countUniqueInsulators(List<int[]> pairs) {
        Set<BlockPosKey> unique = new HashSet<BlockPosKey>();
        for (int i = 0; i < pairs.size(); i++) {
            int[] p = pairs.get(i);
            unique.add(new BlockPosKey(p[0], p[1], p[2]));
            unique.add(new BlockPosKey(p[3], p[4], p[5]));
        }
        return unique.size();
    }

    private static void showSelectionSummary() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.theWorld == null) {
            return;
        }
        if (chains.isEmpty()) {
            showStatusMessage(EnumChatFormatting.YELLOW, "crosstie.wire.cancelled");
            return;
        }
        int nodeCount = countSelectedNodes();
        int chainCount = chains.size();
        if (mode == WireBatchMode.DELETE) {
            showStatusMessage(EnumChatFormatting.RED, "crosstie.wire.status_delete", chainCount, nodeCount);
        } else {
            showStatusMessage(EnumChatFormatting.GREEN, "crosstie.wire.status_replace", recordedWireModel, chainCount,
                    nodeCount);
        }
    }

    private static void executeBatch(World world) {
        long now = System.currentTimeMillis();
        if (now - lastExecuteMs < EXECUTE_DEBOUNCE_MS) {
            return;
        }
        lastExecuteMs = now;

        List<int[]> pairs = collectTargetPairs(world);
        if (pairs.isEmpty()) {
            showStatusMessage(EnumChatFormatting.YELLOW, "crosstie.wire.no_target_pairs");
            return;
        }

        int totalInsulators = countUniqueInsulators(pairs);
        byte packetMode = (mode == WireBatchMode.DELETE)
                ? MessageBatchWire.MODE_DELETE
                : MessageBatchWire.MODE_REPLACE_OR_CONNECT;
        String modelName = (packetMode == MessageBatchWire.MODE_REPLACE_OR_CONNECT) ? recordedWireModel : "";

        int offset = 0;
        while (offset < pairs.size()) {
            int batchCount = Math.min(MessageBatchWire.MAX_PAIRS, pairs.size() - offset);
            int[] coords = new int[batchCount * 6];
            for (int i = 0; i < batchCount; i++) {
                int[] p = pairs.get(offset + i);
                int base = i * 6;
                coords[base] = p[0];
                coords[base + 1] = p[1];
                coords[base + 2] = p[2];
                coords[base + 3] = p[3];
                coords[base + 4] = p[4];
                coords[base + 5] = p[5];
            }
            CrossTiePacketHandler.INSTANCE.sendToServer(new MessageBatchWire(packetMode, modelName, coords, batchCount));
            offset += batchCount;
        }

        clearSelection();
        showStatusMessage(EnumChatFormatting.GRAY, "crosstie.wire.batch_sent", totalInsulators);
    }

    @SubscribeEvent
    public void onRenderWorldLast(RenderWorldLastEvent event) {
        if (chains.isEmpty() || !CrossTieConfig.enableWireFastRemove) {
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

        int prevTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_LINE_BIT | GL11.GL_COLOR_BUFFER_BIT);
        GL11.glPushMatrix();
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, MarkerRenderState.getWhiteTexture());
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        // 太くも細くもない標準的な赤い枠線（塗りつぶしなし）
        GL11.glLineWidth(2.2F);
        GL11.glColor4f(1.0F, 0.15F, 0.15F, 0.95F);
        try {
            World world = mc.theWorld;
            for (int ci = 0; ci < chains.size(); ci++) {
                List<BlockPosKey> nodes = chains.get(ci).nodes;
                for (int i = 0; i < nodes.size(); i++) {
                    BlockPosKey node = nodes.get(i);
                    AxisAlignedBB box = getActualBlockBoundingBox(world, node.x, node.y, node.z);
                    box = box.expand(OUTLINE_EXPAND, OUTLINE_EXPAND, OUTLINE_EXPAND)
                            .getOffsetBoundingBox(-camX, -camY, -camZ);
                    RenderGlobal.drawOutlinedBoundingBox(box, -1);
                }
            }
        } finally {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTexture);
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }

    /**
     * 対象ブロックの実際の当たり判定ボックスを取得する。
     */
    private static AxisAlignedBB getActualBlockBoundingBox(World world, int x, int y, int z) {
        if (world.blockExists(x, y, z)) {
            Block block = world.getBlock(x, y, z);
            if (block != null) {
                block.setBlockBoundsBasedOnState(world, x, y, z);
                AxisAlignedBB selected = block.getSelectedBoundingBoxFromPool(world, x, y, z);
                if (selected != null) {
                    return selected;
                }
                AxisAlignedBB collision = block.getCollisionBoundingBoxFromPool(world, x, y, z);
                if (collision != null) {
                    return collision;
                }
            }
        }
        return AxisAlignedBB.getBoundingBox(x, y, z, x + 1.0D, y + 1.0D, z + 1.0D);
    }
}
