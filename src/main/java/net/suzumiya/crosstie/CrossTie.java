package net.suzumiya.crosstie;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.SidedProxy;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import net.suzumiya.crosstie.proxy.CommonProxy;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

@Mod(modid = Tags.MODID, name = Tags.MODNAME, version = Tags.VERSION, dependencies = "required-after:unimixins", guiFactory = "net.suzumiya.crosstie.gui.CrossTieGuiFactory")
public class CrossTie {

    public static final Logger LOGGER = LogManager.getLogger("CrossTie");

    @Mod.Instance(Tags.MODID)
    public static CrossTie instance;

    @SidedProxy(clientSide = "net.suzumiya.crosstie.proxy.ClientProxy", serverSide = "net.suzumiya.crosstie.proxy.CommonProxy")
    public static CommonProxy proxy;

    /**
     * Pre-Initialization イベントハンドラ。
     *
     * <p>
     * Forge の {@link cpw.mods.fml.common.config.Configuration Configuration} を使い
     * {@code config/crosstie.cfg} を自動生成する。 初回起動時はデフォルト値でファイルが作成される。
     *
     * @param event FMLPreInitializationEvent
     */
    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        // Configuration を初期化し config/crosstie.cfg を生成/ロード
        CrossTieConfig.init(event);

        // ネットワーク初期化
        net.suzumiya.crosstie.network.CrossTiePacketHandler.init();

        // システムプロパティによるオーバーライドを適用
        CrossTieConfig.applySystemPropertyOverrides();

        // RTM列車用最小限チャンクローダーコールバックおよびイベント登録
        net.minecraftforge.common.ForgeChunkManager.setForcedChunkLoadingCallback(this,
                net.suzumiya.crosstie.world.TrainChunkLoaderManager.INSTANCE);
        net.minecraftforge.common.MinecraftForge.EVENT_BUS
                .register(net.suzumiya.crosstie.world.TrainChunkLoaderManager.INSTANCE);
        net.minecraftforge.common.MinecraftForge.EVENT_BUS
                .register(net.suzumiya.crosstie.cache.VehicleUUIDIndex.INSTANCE);

        // サーバー側メモリ最適化マネージャー初期化
        net.suzumiya.crosstie.server.ServerMemoryManager.INSTANCE.init();

        // MCTE スレッドセーフ・Tick分割ブロック適用キュー登録
        cpw.mods.fml.common.FMLCommonHandler.instance().bus()
                .register(net.suzumiya.crosstie.server.SafeMcteQueue.INSTANCE);

        // Distant Horizons チャンク変更同期マネージャ登録（DH 導入時のみ動作）
        cpw.mods.fml.common.FMLCommonHandler.instance().bus()
                .register(net.suzumiya.crosstie.server.dh.DistantHorizonsChunkSync.INSTANCE);
        net.minecraftforge.common.MinecraftForge.EVENT_BUS
                .register(net.suzumiya.crosstie.server.dh.DistantHorizonsChunkSync.INSTANCE);

        // Distant Horizons 遠景 RTM TE インデックス・差分送信マネージャ登録
        cpw.mods.fml.common.FMLCommonHandler.instance().bus()
                .register(net.suzumiya.crosstie.server.dh.FarTeIndex.INSTANCE);
        net.minecraftforge.common.MinecraftForge.EVENT_BUS
                .register(net.suzumiya.crosstie.server.dh.FarTeIndex.INSTANCE);

        // Distant Horizons 遠景 RTM エンティティ追跡・同期マネージャ登録（DH 非依存）
        cpw.mods.fml.common.FMLCommonHandler.instance().bus()
                .register(net.suzumiya.crosstie.server.dh.DhFarEntityTracker.INSTANCE);
        net.minecraftforge.common.MinecraftForge.EVENT_BUS
                .register(net.suzumiya.crosstie.server.dh.DhFarEntityTracker.INSTANCE);

        // 材質上書き API ネットワーク同期・永続化ハンドラ登録
        cpw.mods.fml.common.FMLCommonHandler.instance().bus()
                .register(net.suzumiya.crosstie.server.MaterialOverrideSyncEventHandler.INSTANCE);
        net.minecraftforge.common.MinecraftForge.EVENT_BUS
                .register(net.suzumiya.crosstie.server.MaterialOverrideSyncEventHandler.INSTANCE);

        // B-6: 信号変換器スポイト設置時パラメータ復元ハンドラ
        if (cpw.mods.fml.common.Loader.isModLoaded("RTM")) {
            net.minecraftforge.common.MinecraftForge.EVENT_BUS
                    .register(net.suzumiya.crosstie.server.SignalConverterPlaceHandler.INSTANCE);
        }

        // D-7: RTM 描画・スクリプト負荷プロファイラ（自動停止 Tick 監視）
        cpw.mods.fml.common.FMLCommonHandler.instance().bus()
                .register(net.suzumiya.crosstie.diagnostics.RtmPerformanceProfiler.INSTANCE);

        // D-9: モデルパック管理・サーバー定期更新チェック
        cpw.mods.fml.common.FMLCommonHandler.instance().bus()
                .register(net.suzumiya.crosstie.packmanager.PackUpdateService.INSTANCE);

        LOGGER.info("CrossTie preInit completed. Config file: {}",
                event.getSuggestedConfigurationFile().getAbsolutePath());
    }

    @Mod.EventHandler
    public void init(cpw.mods.fml.common.event.FMLInitializationEvent event) {
        if (proxy != null) {
            proxy.init(event);
        }
    }

    @Mod.EventHandler
    public void postInit(cpw.mods.fml.common.event.FMLPostInitializationEvent event) {
        if (proxy != null) {
            proxy.postInit(event);
        }
        // 番外編: CrossTie 本体 GitHub Releases 更新チェック（非同期）
        net.suzumiya.crosstie.version.CrossTieModUpdateChecker.checkAsync();

        // P3-7: ArchaicFix の optimizeEntityTicking による RTM 運転士 (EntityMotorman) 停止防止
        protectMotormanFromArchaicFix();
    }

    /**
     * ArchaicFix 導入時、{@code optimizeEntityTicking=true} により 64m 圏外の
     * {@code EntityMotorman}（運転士 NPC）の Tick が停止して自動運転列車が止まるのを防ぐため、
     * {@code ArchaicConfig.optimizeEntityTickingIgnoreList} へ自動登録する（専用サーバー対応）。
     */
    private static void protectMotormanFromArchaicFix() {
        if (!cpw.mods.fml.common.Loader.isModLoaded("RTM")
                || !cpw.mods.fml.common.Loader.isModLoaded("archaicfix")) {
            return;
        }
        try {
            Class<?> motormanCls = Class.forName("jp.ngt.rtm.entity.npc.EntityMotorman");
            Object regNameObj = net.minecraft.entity.EntityList.classToStringMapping.get(motormanCls);
            String motormanName = (regNameObj instanceof String && !((String) regNameObj).isEmpty())
                    ? (String) regNameObj
                    : "RTM.E.Motorman";

            Class<?> archaicCfgCls = Class.forName("org.embeddedt.archaicfix.ArchaicConfig");
            java.lang.reflect.Field listField = archaicCfgCls.getField("optimizeEntityTickingIgnoreList");
            Object curObj = listField.get(null);
            if (curObj instanceof String[]) {
                String[] cur = (String[]) curObj;
                for (int i = 0; i < cur.length; i++) {
                    if (motormanName.equals(cur[i])) {
                        return;
                    }
                }
                String[] updated = java.util.Arrays.copyOf(cur, cur.length + 1);
                updated[cur.length] = motormanName;
                listField.set(null, updated);
                LOGGER.info("[CrossTie] Registered {} to ArchaicFix optimizeEntityTickingIgnoreList to prevent distant auto-drive train stall.",
                        motormanName);
            }
        } catch (Throwable t) {
            LOGGER.debug("[CrossTie] Skipped ArchaicFix EntityMotorman protection: {}", t.toString());
        }
    }

    @Mod.EventHandler
    public void serverAboutToStart(cpw.mods.fml.common.event.FMLServerAboutToStartEvent event) {
        net.suzumiya.crosstie.server.SafeMcteQueue.INSTANCE.bindServerThread(Thread.currentThread());
    }

    /**
     * Server Starting イベントハンドラ。
     *
     * <p>
     * {@code /crosstie} コマンドをサーバーに登録する。
     *
     * @param event FMLServerStartingEvent
     */
    @Mod.EventHandler
    public void serverStarting(FMLServerStartingEvent event) {
        event.registerServerCommand(new net.suzumiya.crosstie.command.CommandCrossTie());
        event.registerServerCommand(new net.suzumiya.crosstie.command.CommandViewImageFallback());
        LOGGER.info("Registered /crosstie and /crosstieview commands");

        // Discord 連携初期化 (Dedicated Server かつ enabled=true 時のみ動作)
        net.suzumiya.crosstie.discord.DiscordManager.onServerStarting(event);

        // D-9: サーバー起動時モデルパックスキャン＆更新チェック（非同期）
        net.suzumiya.crosstie.packmanager.PackUpdateService.INSTANCE.refreshAsync(false, true, null);
    }

    @Mod.EventHandler
    public void serverStopping(cpw.mods.fml.common.event.FMLServerStoppingEvent event) {
        net.suzumiya.crosstie.world.TrainChunkLoaderManager.INSTANCE.clearAll();
        net.suzumiya.crosstie.server.ServerMemoryManager.INSTANCE.onServerStopping();
        net.suzumiya.crosstie.server.SafeMcteQueue.INSTANCE.clear();
        net.suzumiya.crosstie.server.dh.DistantHorizonsChunkSync.INSTANCE.clear();
        net.suzumiya.crosstie.server.dh.FarTeIndex.INSTANCE.clear();
        net.suzumiya.crosstie.server.dh.DhFarEntityTracker.INSTANCE.clear();
        net.suzumiya.crosstie.server.MaterialOverrideSyncStore.clearAll();
        if (cpw.mods.fml.common.Loader.isModLoaded("MCTE")) {
            net.suzumiya.crosstie.server.McteLastUndoManager.clear();
        }
        net.suzumiya.crosstie.discord.DiscordManager.onServerStopping(event);
        net.suzumiya.crosstie.discord.DiscordImageLinkRegistry.clear();
        net.suzumiya.crosstie.discord.DiscordPackUpdateWebhook.clearSessionHistory();
        net.suzumiya.crosstie.network.MessagePackListRequest.clearCooldowns();
        net.suzumiya.crosstie.diagnostics.RtmPerformanceProfiler.INSTANCE.clear();
        if (cpw.mods.fml.common.Loader.isModLoaded("RTM")) {
            net.suzumiya.crosstie.utils.CrossTieTascUtils.clearSessionCaches();
            net.suzumiya.crosstie.utils.js.CrossTieConductorUtils.clearSessionCaches();
        }
    }

    @cpw.mods.fml.common.network.NetworkCheckHandler
    public boolean checkModLists(java.util.Map<String, String> modList, cpw.mods.fml.relauncher.Side side) {
        return true;
    }
}
