package net.suzumiya.crosstie.client.datamap;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import jp.ngt.rtm.entity.train.EntityTrainBase;
import jp.ngt.rtm.entity.train.util.Formation;
import jp.ngt.rtm.entity.train.util.FormationEntry;
import jp.ngt.rtm.gui.GuiSelectModel;
import jp.ngt.rtm.modelpack.IModelSelector;
import jp.ngt.rtm.modelpack.modelset.ModelSetBase;
import jp.ngt.rtm.modelpack.state.DataEntry;
import jp.ngt.rtm.modelpack.state.DataFormatter;
import jp.ngt.rtm.modelpack.state.DataMap;
import jp.ngt.rtm.modelpack.state.IDataFilter;
import jp.ngt.rtm.modelpack.state.ResourceState;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.event.world.WorldEvent;
import net.suzumiya.crosstie.CrossTie;
import net.suzumiya.crosstie.CrossTieConfig;

import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 複数の {@link CrossTieDataMapWindow} と MC Client Thread 間のデータ同期・操作キュー消化を管理するマネージャ。
 *
 * <p>
 * 読み取り（定期スナップショット生成）および書き込み（{@code DataMap#set} / {@code remove} による
 * {@code PacketDataMap} 送信）をすべて MC Client Thread 上で実行し、Swing EDT とのスレッド安全性を保証する。
 * </p>
 */
@SideOnly(Side.CLIENT)
public final class CrossTieDataMapSession {

    public static final CrossTieDataMapSession INSTANCE = new CrossTieDataMapSession();

    private final CopyOnWriteArrayList<WindowBinding> bindings = new CopyOnWriteArrayList<WindowBinding>();
    private int tickCounter = 0;

    private CrossTieDataMapSession() {
    }

    public static final class FormationCarInfo {
        public final int index;
        public final String label;
        public final EntityTrainBase train;

        public FormationCarInfo(int index, String label, EntityTrainBase train) {
            this.index = index;
            this.label = label;
            this.train = train;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public static final class WindowSnapshot {
        public final String targetTitle;
        public final boolean alive;
        public final List<DataMapRowSnapshot> rows;
        public final List<FormationCarInfo> formationCars;
        public final int selectedCarIndex;
        public final String fullArgString;

        public WindowSnapshot(String targetTitle, boolean alive, List<DataMapRowSnapshot> rows,
                List<FormationCarInfo> formationCars, int selectedCarIndex, String fullArgString) {
            this.targetTitle = targetTitle;
            this.alive = alive;
            this.rows = rows;
            this.formationCars = formationCars;
            this.selectedCarIndex = selectedCarIndex;
            this.fullArgString = fullArgString;
        }
    }

    final class WindowBinding {
        volatile IModelSelector selector;
        final WeakReference<GuiSelectModel> parentGuiRef;
        final ConcurrentLinkedQueue<Runnable> pendingActions = new ConcurrentLinkedQueue<Runnable>();
        volatile CrossTieDataMapWindow window;
        volatile boolean disposed = false;

        WindowBinding(IModelSelector selector, GuiSelectModel parentGui) {
            this.selector = selector;
            this.parentGuiRef = new WeakReference<GuiSelectModel>(parentGui);
        }

        void enqueueAction(Runnable r) {
            if (!disposed && r != null) {
                pendingActions.offer(r);
            }
        }

        void markDisposed() {
            disposed = true;
            pendingActions.clear();
            bindings.remove(this);
        }
    }

    /**
     * {@code GuiSelectModel#openDataMapEditor()} から呼ばれる入口。
     * {@code GuiSelectModel} は閉じずそのまま維持し、独立した最前面固定ウィンドウを開く。
     * 異なる対象であれば複数ウィンドウを同時に開け、同一対象なら既存ウィンドウを前面にフォーカスする。
     */
    public boolean openFromGuiSelectModel(GuiSelectModel gui) {
        if (gui == null || gui.selector == null) {
            return false;
        }
        if (GraphicsEnvironment.isHeadless()) {
            return false;
        }
        final IModelSelector selector = gui.selector;

        // 同一対象が既に開いている場合は前面へフォーカス
        for (WindowBinding b : bindings) {
            if (!b.disposed && b.selector == selector && b.window != null) {
                final CrossTieDataMapWindow existing = b.window;
                SwingUtilities.invokeLater(new Runnable() {
                    @Override
                    public void run() {
                        existing.bringToFront();
                    }
                });
                return true;
            }
        }

        final WindowBinding binding = new WindowBinding(selector, gui);
        final WindowSnapshot initialSnapshot = captureSnapshot(binding);
        final int cascadeIndex = bindings.size();
        bindings.add(binding);

        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                try {
                    CrossTieDataMapWindow win = new CrossTieDataMapWindow(binding, initialSnapshot, cascadeIndex);
                    binding.window = win;
                    win.setVisible(true);
                } catch (Throwable t) {
                    binding.markDisposed();
                    CrossTie.LOGGER.warn("Failed to open CrossTieDataMapWindow", t);
                }
            }
        });
        return true;
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || bindings.isEmpty()) {
            return;
        }

        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.theWorld == null) {
            closeAllWindows();
            return;
        }

        // 1. 毎 tick 操作キューを即時消化（レイテンシ最小化）
        for (WindowBinding binding : bindings) {
            if (binding.disposed) {
                bindings.remove(binding);
                continue;
            }
            Runnable action;
            while ((action = binding.pendingActions.poll()) != null) {
                try {
                    action.run();
                } catch (Throwable t) {
                    CrossTie.LOGGER.warn("DataMap UI action failed", t);
                }
            }
        }

        // 2. 指定 tick 間隔でリアルタイムスナップショット配信
        int interval = Math.max(1, Math.min(40, CrossTieConfig.dataMapRefreshIntervalTicks));
        tickCounter++;
        if (tickCounter % interval != 0) {
            return;
        }

        for (final WindowBinding binding : bindings) {
            if (binding.disposed || binding.window == null) {
                continue;
            }
            final WindowSnapshot snapshot = captureSnapshot(binding);
            final CrossTieDataMapWindow win = binding.window;
            SwingUtilities.invokeLater(new Runnable() {
                @Override
                public void run() {
                    if (!binding.disposed) {
                        win.applySnapshot(snapshot);
                    }
                }
            });
        }
    }

    @SubscribeEvent
    public void onWorldUnload(WorldEvent.Unload event) {
        if (event.world != null && event.world.isRemote) {
            closeAllWindows();
        }
    }

    public void closeAllWindows() {
        if (bindings.isEmpty()) {
            return;
        }
        List<WindowBinding> copy = new ArrayList<WindowBinding>(bindings);
        bindings.clear();
        for (final WindowBinding b : copy) {
            b.disposed = true;
            b.pendingActions.clear();
            final CrossTieDataMapWindow win = b.window;
            if (win != null) {
                SwingUtilities.invokeLater(new Runnable() {
                    @Override
                    public void run() {
                        win.disposeSilently();
                    }
                });
            }
        }
    }

    // ---- MC Client Thread 上で実行される操作 ---- //

    void applySetValueOnMcThread(WindowBinding binding, String key, String typeKey, String rawValue,
            boolean applyToFormation) {
        IModelSelector selector = binding.selector;
        if (!isSelectorAlive(selector)) {
            return;
        }
        String formatted = "(" + typeKey + ")" + rawValue;
        List<IModelSelector> targets = collectTargets(selector, applyToFormation);
        for (int i = 0; i < targets.size(); i++) {
            IModelSelector t = targets.get(i);
            try {
                ResourceState state = t.getResourceState();
                if (state == null || state.dataMap == null) {
                    continue;
                }
                ModelSetBase modelSet = t.getModelSet();
                if (modelSet != null && modelSet.dataFormatter != null) {
                    IDataFilter filter = modelSet.dataFormatter.getFilter(key);
                    if (filter != null && !filter.check(rawValue)) {
                        continue;
                    }
                }
                state.dataMap.set(key, formatted, DataMap.SYNC_FLAG | DataMap.SAVE_FLAG);
            } catch (Throwable ex) {
                CrossTie.LOGGER.warn("Failed to set DataMap key={} val={}", key, formatted, ex);
            }
        }
        syncParentGuiArgField(binding, selector);
        pushImmediateSnapshot(binding);
    }

    void applyRemoveKeyOnMcThread(WindowBinding binding, String key, boolean applyToFormation) {
        IModelSelector selector = binding.selector;
        if (!isSelectorAlive(selector)) {
            return;
        }
        List<IModelSelector> targets = collectTargets(selector, applyToFormation);
        for (int i = 0; i < targets.size(); i++) {
            IModelSelector t = targets.get(i);
            try {
                ResourceState state = t.getResourceState();
                if (state != null && state.dataMap != null) {
                    state.dataMap.remove(key, DataMap.SYNC_FLAG | DataMap.SAVE_FLAG);
                }
            } catch (Throwable ex) {
                CrossTie.LOGGER.warn("Failed to remove DataMap key={}", key, ex);
            }
        }
        syncParentGuiArgField(binding, selector);
        pushImmediateSnapshot(binding);
    }

    void switchFormationCarOnMcThread(WindowBinding binding, EntityTrainBase targetTrain) {
        if (targetTrain != null && !targetTrain.isDead) {
            binding.selector = targetTrain;
            pushImmediateSnapshot(binding);
        }
    }

    private void pushImmediateSnapshot(final WindowBinding binding) {
        if (binding.disposed || binding.window == null) {
            return;
        }
        final WindowSnapshot snap = captureSnapshot(binding);
        final CrossTieDataMapWindow win = binding.window;
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                if (!binding.disposed) {
                    win.applySnapshot(snap);
                }
            }
        });
    }

    private static java.lang.reflect.Field argFieldCache;
    private static boolean argFieldLookupDone = false;

    private static void syncParentGuiArgField(WindowBinding binding, IModelSelector selector) {
        GuiSelectModel parent = binding.parentGuiRef.get();
        if (parent == null || parent.selector != selector) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.currentScreen != parent) {
            return;
        }
        ResourceState state = selector.getResourceState();
        if (state == null) {
            return;
        }
        try {
            if (!argFieldLookupDone) {
                argFieldLookupDone = true;
                argFieldCache = GuiSelectModel.class.getDeclaredField("argField");
                argFieldCache.setAccessible(true);
            }
            if (argFieldCache != null) {
                Object fieldObj = argFieldCache.get(parent);
                if (fieldObj instanceof net.minecraft.client.gui.GuiTextField) {
                    ((net.minecraft.client.gui.GuiTextField) fieldObj).setText(state.getArg());
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static List<IModelSelector> collectTargets(IModelSelector primary, boolean applyToFormation) {
        List<IModelSelector> list = new ArrayList<IModelSelector>();
        if (applyToFormation && primary instanceof EntityTrainBase) {
            EntityTrainBase train = (EntityTrainBase) primary;
            Formation formation = train.getFormation();
            if (formation != null && formation.entries != null) {
                for (int i = 0; i < formation.entries.length; i++) {
                    FormationEntry entry = formation.entries[i];
                    if (entry != null && entry.train != null && !entry.train.isDead) {
                        list.add(entry.train);
                    }
                }
            }
        }
        if (list.isEmpty()) {
            list.add(primary);
        }
        return list;
    }

    private static boolean isSelectorAlive(IModelSelector selector) {
        if (selector == null) {
            return false;
        }
        if (selector instanceof Entity) {
            return !((Entity) selector).isDead;
        }
        if (selector instanceof TileEntity) {
            return !((TileEntity) selector).isInvalid();
        }
        return true;
    }

    private static WindowSnapshot captureSnapshot(WindowBinding binding) {
        IModelSelector selector = binding.selector;
        boolean alive = isSelectorAlive(selector);
        String title = buildTargetTitle(selector);
        List<DataMapRowSnapshot> rows = new ArrayList<DataMapRowSnapshot>();
        List<FormationCarInfo> formationCars = new ArrayList<FormationCarInfo>();
        int selectedCarIdx = -1;
        String fullArg = "";

        if (alive && selector != null) {
            try {
                ResourceState state = selector.getResourceState();
                ModelSetBase modelSet = selector.getModelSet();
                DataFormatter formatter = (modelSet != null) ? modelSet.dataFormatter : null;
                if (state != null && state.dataMap != null) {
                    fullArg = state.getArg();
                    Map<String, DataEntry> sorted = new TreeMap<String, DataEntry>(state.dataMap.getEntries());
                    Iterator<Map.Entry<String, DataEntry>> it = sorted.entrySet().iterator();
                    while (it.hasNext()) {
                        Map.Entry<String, DataEntry> entry = it.next();
                        String key = entry.getKey();
                        DataEntry<?> val = entry.getValue();
                        String typeKey = (val != null && val.getType() != null) ? val.getType().key : "String";
                        String valStr = (val != null) ? val.toString() : "";
                        String[] suggestions = (formatter != null) ? formatter.getSuggestions(key) : null;
                        rows.add(new DataMapRowSnapshot(key, typeKey, valStr, suggestions));
                    }
                }

                if (selector instanceof EntityTrainBase) {
                    EntityTrainBase train = (EntityTrainBase) selector;
                    Formation formation = train.getFormation();
                    if (formation != null && formation.entries != null) {
                        int carNo = 1;
                        for (int i = 0; i < formation.entries.length; i++) {
                            FormationEntry fe = formation.entries[i];
                            if (fe != null && fe.train != null && !fe.train.isDead) {
                                String modelName = fe.train.getModelName();
                                String label = carNo + "号車: " + (modelName != null ? modelName : "Train");
                                if (fe.train == train) {
                                    selectedCarIdx = formationCars.size();
                                }
                                formationCars.add(new FormationCarInfo(carNo - 1, label, fe.train));
                                carNo++;
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        return new WindowSnapshot(title, alive, rows, formationCars, selectedCarIdx, fullArg);
    }

    private static String buildTargetTitle(IModelSelector selector) {
        if (selector == null) {
            return "Unknown";
        }
        String modelName = "";
        try {
            modelName = selector.getModelName();
        } catch (Throwable ignored) {
        }
        if (modelName == null || modelName.isEmpty()) {
            modelName = selector.getClass().getSimpleName();
        }
        if (selector instanceof Entity) {
            return modelName + " (Entity #" + ((Entity) selector).getEntityId() + ")";
        }
        if (selector instanceof TileEntity) {
            TileEntity te = (TileEntity) selector;
            return modelName + " (" + te.xCoord + ", " + te.yCoord + ", " + te.zCoord + ")";
        }
        return modelName;
    }
}
