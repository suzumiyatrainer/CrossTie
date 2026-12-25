package net.suzumiya.crosstie.server;

import jp.ngt.mcte.editor.Editor;
import jp.ngt.mcte.editor.EditorManager;
import jp.ngt.mcte.editor.WorldSnapshot;
import jp.ngt.ngtlib.block.BlockSet;
import net.minecraft.block.BlockLeavesBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.world.World;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * エディタをクリア（破棄）した後でも直前 1 操作分の Undo を可能にする履歴保持マネージャ。
 */
public final class McteLastUndoManager {

    private static final class SavedUndoEntry {
        final WeakReference<World> worldRef;
        final int dimensionId;
        final WorldSnapshot snapshot;

        SavedUndoEntry(World world, WorldSnapshot snapshot) {
            this.worldRef = new WeakReference<World>(world);
            this.dimensionId = world.provider.dimensionId;
            this.snapshot = snapshot;
        }
    }

    private static final ConcurrentHashMap<String, SavedUndoEntry> LAST_UNDO_MAP = new ConcurrentHashMap<String, SavedUndoEntry>();

    private static final ThreadLocal<Boolean> UNDO_RESTORING = new ThreadLocal<Boolean>();

    private McteLastUndoManager() {
    }

    public static boolean isUndoRestoring() {
        return Boolean.TRUE.equals(UNDO_RESTORING.get());
    }

    public static void beginUndoRestore() {
        UNDO_RESTORING.set(Boolean.TRUE);
    }

    public static void endUndoRestore() {
        UNDO_RESTORING.remove();
    }

    /**
     * プレイヤーの直前操作スナップショットを保存する。
     */
    public static void saveSnapshot(Editor editor, WorldSnapshot snapshot) {
        if (editor == null || snapshot == null || editor.getEntity() == null) {
            return;
        }
        EntityPlayer player = editor.getEntity().getPlayer();
        World world = editor.getWorld();
        if (player == null || world == null || world.isRemote) {
            return;
        }
        String playerName = player.getCommandSenderName();
        if (playerName != null && !playerName.isEmpty()) {
            LAST_UNDO_MAP.put(playerName, new SavedUndoEntry(world, snapshot));
        }
    }

    /**
     * プレイヤーの保存済みスナップショットを更新または削除する（通常 Undo 時に呼び出し）。
     */
    public static void updateOrRemoveAfterNormalUndo(Editor editor, WorldSnapshot nextTopSnapshot) {
        if (editor == null || editor.getEntity() == null) {
            return;
        }
        EntityPlayer player = editor.getEntity().getPlayer();
        World world = editor.getWorld();
        if (player == null || world == null) {
            return;
        }
        String playerName = player.getCommandSenderName();
        if (playerName == null || playerName.isEmpty()) {
            return;
        }
        if (nextTopSnapshot != null) {
            LAST_UNDO_MAP.put(playerName, new SavedUndoEntry(world, nextTopSnapshot));
        } else {
            LAST_UNDO_MAP.remove(playerName);
        }
    }

    /**
     * エディタがクリアされた後（または新規エディタで履歴が空のとき）に、 保存されている直前 1 操作を復元する。
     *
     * @return 復元を実行した場合 true
     */
    public static boolean undoLastForPlayer(EntityPlayer player) {
        if (player == null || player.worldObj == null || player.worldObj.isRemote) {
            return false;
        }
        String playerName = player.getCommandSenderName();
        if (playerName == null || playerName.isEmpty()) {
            return false;
        }
        SavedUndoEntry entry = LAST_UNDO_MAP.remove(playerName);
        if (entry == null || entry.snapshot == null) {
            return false;
        }
        World savedWorld = entry.worldRef.get();
        if (savedWorld == null || savedWorld != player.worldObj
                || entry.dimensionId != player.worldObj.provider.dimensionId) {
            return false;
        }

        List<BlockSet> blocks = entry.snapshot.getBlocks();
        if (blocks == null || blocks.isEmpty()) {
            return false;
        }

        beginUndoRestore();
        try {
            for (int i = 0, len = blocks.size(); i < len; i++) {
                BlockSet blockSet = blocks.get(i);
                if (blockSet == null || blockSet.block == null) {
                    continue;
                }
                int meta = blockSet.metadata;
                if (blockSet.block instanceof BlockLeavesBase && (meta < 4 || meta > 7)) {
                    meta = (meta & 3) + 4;
                }
                boolean updateLight = true;
                SafeMcteQueue.INSTANCE.submitForUndo(savedWorld, blockSet.x, blockSet.y, blockSet.z, blockSet.block,
                        meta, blockSet.nbt, updateLight);
            }
        } finally {
            endUndoRestore();
        }
        ChatComponentText root = new ChatComponentText("[CrossTie-MCTE] ");
        root.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.DARK_AQUA));
        ChatComponentTranslation body = new ChatComponentTranslation("crosstie.mcte.undo_done");
        body.setChatStyle(new ChatStyle().setColor(EnumChatFormatting.GREEN));
        root.appendSibling(body);
        player.addChatMessage(root);
        return true;
    }

    /**
     * {@code /crosstie undo} コマンドから呼ばれる直前操作の Undo 実行。
     * アクティブな Editor があれば {@link Editor#undo()}、無ければ保存済み直前スナップショットを復元する。
     */
    public static boolean undoCommand(EntityPlayer player) {
        if (player == null || player.worldObj == null || player.worldObj.isRemote) {
            return false;
        }
        Editor editor = EditorManager.INSTANCE.getEditor(player);
        if (editor != null) {
            String playerName = player.getCommandSenderName();
            boolean hasSaved = (playerName != null && LAST_UNDO_MAP.containsKey(playerName));
            if (!hasSaved) {
                return false;
            }
            editor.undo();
            return true;
        }
        return undoLastForPlayer(player);
    }

    public static void clear() {
        LAST_UNDO_MAP.clear();
    }
}
