package net.suzumiya.crosstie;

import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.common.config.Property;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.File;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * CrossTie の設定管理クラス。
 *
 * <p>
 * Forge の {@link Configuration} を用いて {@code config/CrossTie/CrossTie.cfg}
 * を自動生成する。 設定値は static フィールドとして公開され、Mod 内の各コンポーネントから参照できる。
 * 将来別の設定ファイルを追加する場合は、このクラスにカテゴリや新しい設定項目を追加するか、 同ディレクトリに別の Configuration
 * インスタンスを作成すること。
 *
 * <p>
 * 本クラスの初期化は {@link CrossTie#preInit(FMLPreInitializationEvent)} で行われる。
 */
public final class CrossTieConfig {

        /** Set true to allow diagnostic and debug logging configured below. */
        private static final boolean DIAGNOSTIC_LOGGING_ENABLED = false;

        private static final Logger LOGGER = LogManager.getLogger("CrossTie-Config");

        /**
         * CrossTie の設定ディレクトリ名。 config/CrossTie/ 以下に各種設定ファイルが配置される。
         */
        private static final String CONFIG_DIR_NAME = "CrossTie";

        /**
         * メイン設定ファイル名。
         */
        private static final String CONFIG_FILE_NAME = "CrossTie.cfg";

        /**
         * Config ファイルフォーマットのバージョン。 Mod のアップデートにより設定項目が追加/削除された場合にインクリメントする。 この値が config
         * ファイル内の値と異なる場合、不要になった設定項目が自動削除される。
         */
        private static final int CONFIG_VERSION = 3;

        /**
         * コード上で定義された全設定キーの一覧。 この Set に含まれないキーが config ファイル上に存在する場合、 バージョン不一致時に自動削除される。
         */
        private static final Set<String> KNOWN_KEYS = new HashSet<>(Arrays.asList(
                        // General
                        "enableNativeRenderGlobalDisplayLists", "enableDiagnostics", "enableSoundDebug",
                        "config_version",
                        // Performance
                        "trainDistantCullingEnabled", "railTesrThrottleEnabled",
                        "connectionCacheEnabled", "signboardGuiPagingEnabled", "installedObjectCullingEnabled",
                        "machineTesrCullingEnabled", "machineSimplifiedLodChunks", "railLodEnabled",
                        "railLodDistanceChunks", "railLodHysteresisBlocks", "railLodScriptBlacklist",
                        "decorativeWireOptimizationEnabled", "detectorThrottlingEnabled", "detectorThrottleInterval",
                        // Fixes
                        "fixAngelicaCloudRendering", "fixAngelicaRebuildSync", "fixAngelicaWaterRenderDistance",
                        "disableSignalCulling", "fixOptiFineRailBrightness", "fixOptiFineWireNormalize",
                        "fixOptiFineWireShadowPass", "fixConnectedTrainClipping", "fixRtmOccludedLighting",
                        // Features
                        "enableWireFastRemove", "standingRoomEnabled", "enableCustomTitleScreen",
                        "preventRainInVehicle", "enableVehicleRollFollow", "enableTrainMinimalChunkLoader",
                        "enableSoundPreload", "enableGlassConnectedTextures",
                        // Server Memory Optimization
                        "enableServerMemoryOptimizer", "dormantChunkCacheLimit",
                        // Distant Horizons Far Proxy
                        "farProxyEnabled", "farProxyRangeChunks", "farProxyDebugLogging", "farProxyRenderRails",
                        "farProxyDebugOverlay", "isDHTrainRendererActivated"));

        /** config_version プロパティの名前 */
        private static final String PROP_CONFIG_VERSION = "config_version";

        /** config ファイルパス（{@link #reload()} で使用） */
        private static File configFile;

        private static Configuration config;

        // ---- カテゴリ名 ---- //

        /** パフォーマンス最適化カテゴリ */
        private static final String CAT_PERFORMANCE = "performance";
        private static final String SUB_PERF_DH = CAT_PERFORMANCE + ".distant_horizons";
        private static final String SUB_PERF_RAIL = CAT_PERFORMANCE + ".rail";
        private static final String SUB_PERF_MACHINE = CAT_PERFORMANCE + ".machine_object";
        private static final String SUB_PERF_TRAIN = CAT_PERFORMANCE + ".train_signal";
        private static final String SUB_PERF_MEMORY = CAT_PERFORMANCE + ".server_memory";

        /** 互換性修正カテゴリ */
        private static final String CAT_FIXES = "fixes";
        private static final String SUB_FIX_ANGELICA = CAT_FIXES + ".angelica";
        private static final String SUB_FIX_OPTIFINE = CAT_FIXES + ".optifine";
        private static final String SUB_FIX_RTM = CAT_FIXES + ".rtm";

        /** 追加機能カテゴリ */
        private static final String CAT_FEATURES = "features";
        private static final String SUB_FEAT_VEHICLE = CAT_FEATURES + ".vehicle";
        private static final String SUB_FEAT_BUILDING = CAT_FEATURES + ".building_ui";

        // ---- 再起動必須設定項目 ---- //

        /**
         * 再起動が必要な設定項目が変更されたかどうか。 {@link #reload()} 実行後に true の場合、Minecraft の再起動が必要。
         */
        public static boolean requiresRestart = false;

        // ---- 設定項目 (General) ---- //

        /** ネイティブな RenderGlobal.displayList 最適化を有効にするかどうか。再起動必須。 */
        public static boolean enableNativeRenderGlobalDisplayLists;

        /** 診断ログ (CrossTieDiagnostics) を有効にするかどうか。 */
        public static boolean enableDiagnostics;

        /** サウンド系のデバッグログ出力を有効にするかどうか。 */
        public static boolean enableSoundDebug;

        /** Rキー＋右クリックでのワイヤー物理削除機能を有効にするかどうか。 */
        public static boolean enableWireFastRemove;

        /** 列車屋根上への立ち乗り追従機能を有効にするかどうか。 */
        public static boolean standingRoomEnabled;

        /** カスタムタイトル画面(ランダムパノラマ)機能を有効にするかどうか。 */
        public static boolean enableCustomTitleScreen;

        /** 車両（Train/Vehicle）のモデル面が存在する箇所への雨・雪・パーティクルの侵入を防止するかどうか。 */
        public static boolean preventRainInVehicle;

        /** 車両のロール（カント・傾き）に視点を追従させるかどうか。クライアント側でのみ機能します。 */
        public static boolean enableVehicleRollFollow;

        /**
         * RTM列車の極軽量・最小限チャンクローダー（車両周囲+3ブロックのみロードし、8両以上での台車消失やドア/チャイム遅延を防止）を有効にするかどうか。
         */
        public static boolean enableTrainMinimalChunkLoader;

        /** 列車のドア開閉音・チャイム等の初回再生遅延（未ロードラグ）を解消する事前キャッシュ（プリロード）機能を有効にするかどうか。 */
        public static boolean enableSoundPreload;

        /**
         * ガラス系ブロック（通常ガラス・板ガラス・色付きガラス・色付き板ガラス・遮光ガラス）の隣接結合テクスチャ (Connected Textures /
         * CTM) を有効にするかどうか。
         */
        public static boolean enableGlassConnectedTextures = true;

        // ---- 設定項目 (Performance) ---- //

        /** 256m以上離れたTrainの更新頻度低減 */
        public static boolean trainDistantCullingEnabled;

        /** LargeRail TESRの距離別スロットル */
        public static boolean railTesrThrottleEnabled;

        /** 配線/支柱の接続キャッシュ */
        public static boolean connectionCacheEnabled;

        /** 設置物エンティティ（車止め）のカリング有効化 */
        public static boolean installedObjectCullingEnabled;

        /** RenderMachine（機械類全般）の距離描画制御の有効化 */
        public static boolean machineTesrCullingEnabled;

        /** RenderMachine の遠距離簡略描画（DistantMachineSimpleRenderer）切替距離（チャンク単位）。デフォルト10。 */
        public static int machineSimplifiedLodChunks = 10;

        /** 遠距離帯（既定10チャンク以遠）のカスタムレール renderRailDynamic 動的出力リプレイキャッシュを有効にするかどうか。 */
        public static boolean railLodEnabled = true;

        /** レール動的リプレイキャッシュ（LOD）の切替境界距離（チャンク単位）。デフォルト10。 */
        public static int railLodDistanceChunks = 10;

        /** レール LOD 境界のヒステリシス片幅（ブロック単位）。デフォルト4（例: 160m基準で164mでFAR化、156mでNEAR復帰）。 */
        public static int railLodHysteresisBlocks = 4;

        /** レール動的リプレイキャッシュから除外するモデル名/スクリプト名の部分一致ブラックリスト。 */
        public static String[] railLodScriptBlacklist = new String[0];

        /** お飾り架線（電力供給に関与しない架線）の信号伝播除外 */
        public static boolean decorativeWireOptimizationEnabled;

        /** EntityTrainDetector の更新スロットリング有効化 */
        public static boolean detectorThrottlingEnabled;

        /** EntityTrainDetector のスロットリング間隔（tick毎）。デフォルト4。 */
        public static int detectorThrottleInterval;

        /**
         * サインボード選択 GUI の仮想スクロールを有効にするかどうか。 有効時は画面に表示される行数分のボタンのみ生成するため、 テクスチャ数が多い環境での
         * GUI 開き遅延を大幅に改善する。
         */
        public static boolean signboardGuiPagingEnabled;

        /** サーバー実行時の休眠チャンクキャッシュ(dormantChunkCache)制限・定期クリーンアップによるメモリ最適化 */
        public static boolean enableServerMemoryOptimizer;

        /** Forge休眠チャンクキャッシュ(dormantChunkCache)の最大保持上限数。デフォルト32。0で完全無効化。 */
        public static int dormantChunkCacheLimit;

        /** Distant Horizons 有効時の遠景 RTM TE/車両プロキシ描画を有効にするかどうか。 */
        public static boolean farProxyEnabled = true;

        /**
         * Distant Horizons 有効時の遠景 RTM プロキシ描画の最大距離（チャンク単位、既定 128 = DH 既定 256c の半分）。
         * 実効距離は DH 描画距離の半分と自動連動します。
         */
        public static int farProxyRangeChunks = 128;

        /**
         * Distant Horizons 遠景プロキシ描画の診断ログ ([CrossTie-DH-Proxy]) を出力するかどうか（既定: false）。
         */
        public static boolean farProxyDebugLogging = false;

    /** DH 遠景デバッグオーバーレイ（MC/DH境界の赤線リング＋ホットバー上に描画距離とターゲット実距離を表示、再起動不要） */
    public static boolean farProxyDebugOverlay = false;

        /** DH 遠景プロキシで大型レールも描画するかどうか（原因切り分け用、既定: false）。 */
        public static boolean farProxyRenderRails = true;

        /** [WIP] Distant Horizons 遠景で RTM の列車・車両・設置物エンティティを描画するかどうか（既定: false）。 */
        public static boolean isDHTrainRendererActivated = false;

        // ---- 設定項目 (Fixes) ---- //

        /** Angelicaの雲描画問題修正 */
        public static boolean fixAngelicaCloudRendering;

        /** Angelica+RTMのリビルド同期修正 */
        public static boolean fixAngelicaRebuildSync;

        /** Angelicaの水描画距離問題修正 */
        public static boolean fixAngelicaWaterRenderDistance;

        /** シグナル/踏切のカリング無効化 */
        public static boolean disableSignalCulling;

        /**
         * OptiFine/FastCraft 環境で OpenGlHelper.lightmapTexUnit が 0 になることによる LargeRail の
         * UV 座標破壊（緑の縦線）を修正する。 Angelica が存在する場合はMixin自体が適用されないため、実質的にAngelica専用修正と完全分離。
         */
        public static boolean fixOptiFineRailBrightness;

        /**
         * RTMのワイヤー描画の非均等スケールで法線が歪み、シェーダー環境で完全に透明になる問題を修正する。 描画時に {@code GL_NORMALIZE}
         * を有効化する。
         */
        public static boolean fixOptiFineWireNormalize;

        /**
         * OptiFine/FastCraft + shadersmod 環境で、shadow pass 中に
         * {@code MinecraftForgeClient.getRenderPass()} が {@code -1} を返すことで ワイヤー（電線）が
         * shadow map に描画されず画面上で消えてしまう問題を修正する。 Angelica が存在する場合はMixin自体が適用されないため自動的に無効。
         */
        public static boolean fixOptiFineWireShadowPass;

        /**
         * KaizPatchX/RTM 環境で連結車両の前後車両同士がめり込む、または離れてしまう不具合を修正する。
         * 編成内の位置同期パケット送信位相の統一、クライアント側での編成単位バリア同期・車間距離補正、およびパケット遅延時の外挿ガードを有効化する。
         */
        public static boolean fixConnectedTrainClipping = true;

        /**
         * RTM の架線柱・腕金・碍子・ストラクチャー・信号機・機械類が周辺ブロックに埋まっている／塞がっている場合に
         * 光源値が極端に暗くなる問題を改善する（透過ブロックも考慮した上方向光源スキャン）。
         */
        public static boolean fixRtmOccludedLighting = true;

        // ---- 初期化 ---- //

        private CrossTieConfig() {
        }

        /**
         * 設定を初期化し、config ファイルをロード/生成する。
         *
         * <p>
         * 初回起動時にはデフォルト値で {@code config/CrossTie/CrossTie.cfg} が自動生成される。
         * 既存のファイルがある場合は既存の値を保持しつつ、コード上の既知キーに含まれない 不要な設定項目は自動削除される。
         *
         * @param event FMLPreInitializationEvent
         */
        public static void init(FMLPreInitializationEvent event) {
                File configDir = new File(event.getModConfigurationDirectory(), CONFIG_DIR_NAME);
                configFile = new File(configDir, CONFIG_FILE_NAME);
                config = new Configuration(configFile);

                try {
                        config.load();

                        // ---- 旧フラットカテゴリからサブカテゴリへ値を確実に引き継ぐ ---- //
                        migrateFlatCategoriesToSubcategories();

                        // ---- 不要項目の自動削除（KNOWN_KEYSに含まれないキーを掃除） ---- //
                        removeUnknownKeys();

                        // ---- Config バージョンチェック ---- //
                        Property versionProp = config.get(Configuration.CATEGORY_GENERAL, PROP_CONFIG_VERSION, 0);
                        versionProp.setShowInGui(false);
                        int storedVersion = versionProp.getInt();
                        if (storedVersion < 3) {
                                // v3: fixConnectedTrainClipping の本機能化に伴い、旧環境の false を一度だけ true へ自動移行
                                net.minecraftforge.common.config.ConfigCategory rtmFixCat = config.getCategory(SUB_FIX_RTM);
                                if (rtmFixCat.containsKey("fixConnectedTrainClipping")) {
                                        Property clipProp = rtmFixCat.get("fixConnectedTrainClipping");
                                        if (clipProp != null && !clipProp.getBoolean(true)) {
                                                clipProp.set(true);
                                                LOGGER.info("Migrated fixConnectedTrainClipping: false -> true (v3)");
                                        }
                                }
                        }
                        if (storedVersion != CONFIG_VERSION) {
                                Property updatedVersionProp = config.get(Configuration.CATEGORY_GENERAL,
                                                PROP_CONFIG_VERSION, CONFIG_VERSION);
                                updatedVersionProp.set(CONFIG_VERSION);
                                updatedVersionProp.setShowInGui(false);
                                LOGGER.info("Config version updated: {} -> {}", storedVersion, CONFIG_VERSION);
                        }

                        loadValues();

                } catch (Exception e) {
                        LOGGER.error("Failed to load CrossTie configuration. Using defaults.", e);
                        setDefaults();
                } finally {
                        if (config.hasChanged()) {
                                config.save();
                        }
                }

                LOGGER.info("Configuration loaded from {}", configFile.getAbsolutePath());

                // ---- Discord 設定 (config/CrossTie/discord.cfg) ---- //
                net.suzumiya.crosstie.discord.DiscordConfig.init(configDir, config);

                // ---- MCTE 設置ブラックリスト (config/CrossTieMCTEPlaceBlackList.json) ---- //
                net.suzumiya.crosstie.server.MctePlaceBlacklistManager.init(event.getModConfigurationDirectory());
        }

        /**
         * config ファイルを再読み込みし、全設定値をディスク上の値で更新する。
         *
         * <p>
         * 再起動が必要な設定項目が変更された場合は {@link #requiresRestart} が true になる。 このメソッドはゲーム内コマンド
         * {@code /crosstie cfgr} から呼ばれる。
         */
        public static void reload() {
                if (config == null) {
                        LOGGER.warn("Cannot reload config: not initialized");
                        return;
                }

                // 現在の値をスナップショット（再起動必須項目のみ）
                boolean oldNativeRender = enableNativeRenderGlobalDisplayLists;

                config.load();

                // 旧フラットカテゴリからの移行
                migrateFlatCategoriesToSubcategories();

                // 未知キーの削除
                removeUnknownKeys();

                // 再読み込み
                try {
                        loadValues();
                } catch (Exception e) {
                        LOGGER.error("Failed to reload CrossTie configuration.", e);
                }

                // 再起動必須項目の変更検出
                requiresRestart = (oldNativeRender != enableNativeRenderGlobalDisplayLists);

                if (config.hasChanged()) {
                        config.save();
                }

                // Discord 設定も同時にリロード
                net.suzumiya.crosstie.discord.DiscordConfig.reload();

                // MCTE 設置ブラックリストも同時にリロード
                net.suzumiya.crosstie.server.MctePlaceBlacklistManager.reload();

                LOGGER.info("Configuration reloaded. requiresRestart={}", requiresRestart);
        }

        /**
         * GUI 等で変更されたメモリ上の設定をディスクに確実に保存し、 各 static フィールドに即座に同期する。 ※ config.load()
         * を呼ばないため、メモリ上の変更がディスクの古い値で巻き戻るのを防止する。
         */
        public static void saveAndSync() {
                if (config == null) {
                        return;
                }
                try {
                        config.save();
                        loadValues();
                        LOGGER.info("Configuration saved and synced. enableGlassConnectedTextures={}",
                                        enableGlassConnectedTextures);
                } catch (Exception e) {
                        LOGGER.error("Failed to save and sync CrossTie configuration.", e);
                }
        }

        private static boolean getBool(String category, String name, boolean defaultValue, String comment) {
                Property prop = config.get(category, name, defaultValue);
                prop.comment = comment;
                prop.setLanguageKey("crosstie.config." + name);
                return prop.getBoolean(defaultValue);
        }

        private static int getInt(String category, String name, int defaultValue, int min, int max, String comment) {
                Property prop = config.get(category, name, defaultValue);
                prop.comment = comment;
                prop.setLanguageKey("crosstie.config." + name);
                prop.setMinValue(min);
                prop.setMaxValue(max);
                int val = prop.getInt(defaultValue);
                return Math.max(min, Math.min(max, val));
        }

        private static String[] getStrList(String category, String name, String[] defaultValue, String comment) {
                Property prop = config.get(category, name, defaultValue);
                prop.comment = comment;
                prop.setLanguageKey("crosstie.config." + name);
                return prop.getStringList();
        }

        /**
         * config ファイルから全設定値を読み込み、static フィールドに反映する。
         */
        @SuppressWarnings("unused")
        private static void loadValues() {
                config.getCategory(Configuration.CATEGORY_GENERAL).setLanguageKey("crosstie.config.category.general");
                config.getCategory(CAT_FEATURES).setLanguageKey("crosstie.config.category.features");
                config.getCategory(SUB_FEAT_VEHICLE).setLanguageKey("crosstie.config.category.features.vehicle");
                config.getCategory(SUB_FEAT_BUILDING).setLanguageKey("crosstie.config.category.features.building_ui");
                config.getCategory(CAT_PERFORMANCE).setLanguageKey("crosstie.config.category.performance");
                config.getCategory(SUB_PERF_DH).setLanguageKey("crosstie.config.category.performance.distant_horizons");
                config.getCategory(SUB_PERF_RAIL).setLanguageKey("crosstie.config.category.performance.rail");
                config.getCategory(SUB_PERF_MACHINE)
                                .setLanguageKey("crosstie.config.category.performance.machine_object");
                config.getCategory(SUB_PERF_TRAIN).setLanguageKey("crosstie.config.category.performance.train_signal");
                config.getCategory(SUB_PERF_MEMORY)
                                .setLanguageKey("crosstie.config.category.performance.server_memory");
                config.getCategory(CAT_FIXES).setLanguageKey("crosstie.config.category.fixes");
                config.getCategory(SUB_FIX_ANGELICA).setLanguageKey("crosstie.config.category.fixes.angelica");
                config.getCategory(SUB_FIX_OPTIFINE).setLanguageKey("crosstie.config.category.fixes.optifine");
                config.getCategory(SUB_FIX_RTM).setLanguageKey("crosstie.config.category.fixes.rtm");

                // ---- 1. General カテゴリ ---- //
                Property versionProp = config.get(Configuration.CATEGORY_GENERAL, PROP_CONFIG_VERSION, CONFIG_VERSION);
                versionProp.setShowInGui(false);

                Property prop = config.get(Configuration.CATEGORY_GENERAL, "enableNativeRenderGlobalDisplayLists",
                                false);
                prop.comment = "RenderGlobal.displayList のネイティブ最適化を有効にします。[再起動必須]";
                prop.setLanguageKey("crosstie.config.enableNativeRenderGlobalDisplayLists");
                prop.setRequiresMcRestart(true);
                enableNativeRenderGlobalDisplayLists = prop.getBoolean(false);

                enableDiagnostics = DIAGNOSTIC_LOGGING_ENABLED && getBool(Configuration.CATEGORY_GENERAL,
                                "enableDiagnostics", false, "診断ログ (CrossTieDiagnostics) を有効にします。");

                enableSoundDebug = DIAGNOSTIC_LOGGING_ENABLED && getBool(Configuration.CATEGORY_GENERAL,
                                "enableSoundDebug", false, "サウンド系API（車内放送等）のデバッグログ出力を有効にします。");

                // ---- 1.5. Features カテゴリ（サブカテゴリ分割） ---- //
                enableWireFastRemove = getBool(SUB_FEAT_BUILDING, "enableWireFastRemove", true,
                                "Rキー＋右クリックでのワイヤー物理削除機能を有効にします。");

                standingRoomEnabled = getBool(SUB_FEAT_VEHICLE, "standingRoomEnabled", false,
                                "[WIP・未実装] 列車屋根上への立ち乗り追従機能（現在は未実装のため有効化しても機能しません）。");

                enableCustomTitleScreen = getBool(SUB_FEAT_BUILDING, "enableCustomTitleScreen", false,
                                "[WIP] タイトル画面のカスタム背景機能（現状機能しません）。");

                preventRainInVehicle = getBool(SUB_FEAT_VEHICLE, "preventRainInVehicle", true,
                                "車両のモデル面がある箇所への雨・雪・パーティクルの侵入を防止します。");

                enableVehicleRollFollow = getBool(SUB_FEAT_VEHICLE, "enableVehicleRollFollow", true,
                                "車両のロール（カント・傾き）にプレイヤーの視点を追従させます。");

                enableTrainMinimalChunkLoader = getBool(SUB_FEAT_VEHICLE, "enableTrainMinimalChunkLoader", true,
                                "車両周囲+3ブロックのみをロードする軽量チャンクローダーを有効にします。8両以上での台車消失やドア・チャイム遅延を防止します。");

                enableSoundPreload = getBool(SUB_FEAT_VEHICLE, "enableSoundPreload", true,
                                "列車のドア音やチャイム等の音声を事前キャッシュし、初回再生遅延を解消します。");

                Property propGlassCtm = config.get(SUB_FEAT_BUILDING, "enableGlassConnectedTextures", true);
                propGlassCtm.comment = "ガラス系ブロックの隣接結合テクスチャ (CTM) を有効にします。反映には F3+T または再起動が必要です。";
                propGlassCtm.setLanguageKey("crosstie.config.enableGlassConnectedTextures");
                enableGlassConnectedTextures = propGlassCtm.getBoolean(true);

                // ---- 2. Performance カテゴリ（サブカテゴリ分割） ---- //
                trainDistantCullingEnabled = getBool(SUB_PERF_TRAIN, "trainDistantCullingEnabled", true,
                                "256m以上離れた列車のクライアント側更新頻度を低減します。");

                railTesrThrottleEnabled = getBool(SUB_PERF_RAIL, "railTesrThrottleEnabled", true,
                                "LargeRail TESR の距離に応じた描画頻度スロットルを有効にします。");

                connectionCacheEnabled = getBool(SUB_PERF_MACHINE, "connectionCacheEnabled", true,
                                "配線/支柱の接続判定結果をキャッシュし、処理を軽量化します。");

                signboardGuiPagingEnabled = getBool(SUB_PERF_MACHINE, "signboardGuiPagingEnabled", true,
                                "サインボード選択 GUI を仮想スクロール化し、大量テクスチャ時の開き遅延を改善します。");

                installedObjectCullingEnabled = getBool(SUB_PERF_MACHINE, "installedObjectCullingEnabled", true,
                                "車止めの描画距離カリングとフラストラムカリングを有効にします。描画距離はバニラ設定に従います。");

                machineTesrCullingEnabled = getBool(SUB_PERF_MACHINE, "machineTesrCullingEnabled", true,
                                "RTM の machine の距離別描画制御（簡略描画・カリング）を有効にします。内部処理には影響しません。");

                machineSimplifiedLodChunks = getInt(SUB_PERF_MACHINE, "machineSimplifiedLodChunks", 10, 2, 64,
                                "RenderMachine を遠距離簡略描画へ切り替える距離（チャンク単位、デフォルト: 10）。");

                railLodEnabled = getBool(SUB_PERF_RAIL, "railLodEnabled", true,
                                "遠距離のカスタムレール動的描画を DisplayList へキャッシュし、スクリプト負荷を削減します。");

                railLodDistanceChunks = getInt(SUB_PERF_RAIL, "railLodDistanceChunks", 10, 0, 64,
                                "レール LOD キャッシュを開始する距離（チャンク単位、デフォルト: 10、0で全距離）。");

                railLodHysteresisBlocks = getInt(SUB_PERF_RAIL, "railLodHysteresisBlocks", 4, 0, 32,
                                "レール LOD 境界のヒステリシス片幅（ブロック単位、デフォルト: 4）。");

                railLodScriptBlacklist = getStrList(SUB_PERF_RAIL, "railLodScriptBlacklist", new String[0],
                                "レール LOD キャッシュから除外するモデル名・スクリプト名の部分一致リスト。");

                decorativeWireOptimizationEnabled = getBool(SUB_PERF_TRAIN, "decorativeWireOptimizationEnabled", true,
                                "電力供給に関与しないお飾り架線を信号伝播処理から除外し、MSPT を低減します。");

                detectorThrottlingEnabled = getBool(SUB_PERF_TRAIN, "detectorThrottlingEnabled", true,
                                "EntityTrainDetector の在線確認処理をスロットリングし、MSPT を低減します（ATC・信号連動は対象外）。");

                detectorThrottleInterval = getInt(SUB_PERF_TRAIN, "detectorThrottleInterval", 4, 1, 20,
                                "EntityTrainDetector のスロットリング間隔（tick単位、デフォルト: 4）。");

                enableServerMemoryOptimizer = getBool(SUB_PERF_MEMORY, "enableServerMemoryOptimizer", true,
                                "サーバー側の休眠チャンクキャッシュや不要キャッシュを定期整理し、メモリ枯渇を防止します。");

                dormantChunkCacheLimit = getInt(SUB_PERF_MEMORY, "dormantChunkCacheLimit", 32, 0, 500,
                                "Forge 休眠チャンクキャッシュの最大保持数（デフォルト: 32、0で無効化）。");

                farProxyEnabled = getBool(SUB_PERF_DH, "farProxyEnabled", true,
                                "Distant Horizons 有効時に遠景の RTM TileEntity を軽量プロキシ描画するかどうか（既定: true）。");

                farProxyRangeChunks = getInt(SUB_PERF_DH, "farProxyRangeChunks", 128, 1, 512,
                                "Distant Horizons 有効時の遠景 RTM プロキシ描画の最大距離（チャンク単位、既定: 128）。DH 64c以下はDH最大距離、64c超はDHの半分と自動連動します。");

                farProxyRenderRails = getBool(SUB_PERF_DH, "farProxyRenderRails", true,
                                "DH 遠景プロキシで大型レールを描画するかどうか（既定: true）。");
                farProxyDebugLogging = getBool(SUB_PERF_DH, "farProxyDebugLogging", false,
                                "Distant Horizons 遠景プロキシ描画の診断ログ ([CrossTie-DH-Proxy]) を5秒ごとに出力します（既定: false、再起動不要）。");

                farProxyDebugOverlay = getBool(SUB_PERF_DH, "farProxyDebugOverlay", false,
                                "DH デバッグオーバーレイ：MC標準描画距離とDH領域の境目に赤い線を描画し、ホットバー上に描画距離と視線先ブロックまでの実距離を表示します（既定: false、再起動不要）。");

                isDHTrainRendererActivated = getBool(SUB_PERF_DH, "isDHTrainRendererActivated", false,
                                "[WIP] Distant Horizons 遠景で RTM の列車・車両・設置物を全パス・車両 JS 対応で軽量描画します（既定: false）。");

                // ---- 3. Fixes カテゴリ（サブカテゴリ分割） ---- //
                fixAngelicaCloudRendering = getBool(SUB_FIX_ANGELICA, "fixAngelicaCloudRendering", true,
                                "Angelica シェーダー有効時のバニラ雲の二重描画を修正します。");

                fixAngelicaRebuildSync = getBool(SUB_FIX_ANGELICA, "fixAngelicaRebuildSync", true,
                                "Angelica/Celeritas のリビルド時に RTM レールのライティングが更新されない問題を修正します。");

                fixAngelicaWaterRenderDistance = getBool(SUB_FIX_ANGELICA, "fixAngelicaWaterRenderDistance", true,
                                "Angelica シェーダー有効時に水の描画距離が不正になる問題を修正します。");

                disableSignalCulling = getBool(SUB_FIX_RTM, "disableSignalCulling", true,
                                "信号機・踏切のカリングを無効化し、遠距離でも描画されるようにします。");

                fixOptiFineRailBrightness = getBool(SUB_FIX_OPTIFINE, "fixOptiFineRailBrightness", true,
                                "OptiFine/FastCraft 環境での LargeRail の UV 破壊（緑の縦線）を修正します（Angelica時は自動無効）。");

                fixOptiFineWireNormalize = getBool(SUB_FIX_OPTIFINE, "fixOptiFineWireNormalize", true,
                                "シェーダー環境で RTM ワイヤーが透明になる問題を修正します（Angelica時は自動無効）。");

                fixOptiFineWireShadowPass = getBool(SUB_FIX_OPTIFINE, "fixOptiFineWireShadowPass", true,
                                "OptiFine + シェーダー環境で影パス中にワイヤーが消える問題を修正します（Angelica時は自動無効）。");

                fixConnectedTrainClipping = getBool(SUB_FIX_RTM, "fixConnectedTrainClipping", true,
                                "連結車両のめり込み・離間を防ぐため、位置同期と編成単位の同期補正を行います。");

                fixRtmOccludedLighting = getBool(SUB_FIX_RTM, "fixRtmOccludedLighting", true,
                                "周辺ブロックに埋まった RTM 設備の光源値が暗くなる問題を改善します。");
        }

        /**
         * デフォルト値を全フィールドにセットする（エラーフォールバック用）。
         */
        private static void setDefaults() {
                enableNativeRenderGlobalDisplayLists = false;
                enableDiagnostics = false;
                enableSoundDebug = false;
                enableWireFastRemove = true;
                standingRoomEnabled = false;
                enableCustomTitleScreen = false;
                preventRainInVehicle = true;
                enableVehicleRollFollow = true;
                enableTrainMinimalChunkLoader = true;
                enableSoundPreload = true;
                enableGlassConnectedTextures = true;
                trainDistantCullingEnabled = true;
                railTesrThrottleEnabled = true;
                connectionCacheEnabled = true;
                signboardGuiPagingEnabled = true;
                installedObjectCullingEnabled = true;
                machineTesrCullingEnabled = true;
                machineSimplifiedLodChunks = 10;
                railLodEnabled = true;
                railLodDistanceChunks = 10;
                railLodHysteresisBlocks = 4;
                railLodScriptBlacklist = new String[0];
                decorativeWireOptimizationEnabled = true;
                detectorThrottlingEnabled = true;
                detectorThrottleInterval = 4;
                enableServerMemoryOptimizer = true;
                dormantChunkCacheLimit = 32;
                farProxyEnabled = true;
                farProxyRangeChunks = 128;
                farProxyDebugLogging = false;
        farProxyDebugOverlay = false;
                farProxyRenderRails = true;
                isDHTrainRendererActivated = false;
                fixAngelicaCloudRendering = true;
                fixAngelicaRebuildSync = true;
                fixAngelicaWaterRenderDistance = true;
                fixOptiFineRailBrightness = true;
                fixOptiFineWireNormalize = true;
                fixOptiFineWireShadowPass = true;
                fixConnectedTrainClipping = true;
                fixRtmOccludedLighting = true;
        }

        /**
         * 現在の設定ファイルオブジェクトを取得する。
         *
         * @return Configuration オブジェクト
         */
        public static Configuration getConfig() {
                return config;
        }

        /**
         * 設定値をシステムプロパティで上書きする。
         *
         * <p>
         * システムプロパティが設定されている場合、config ファイルの値より優先される。 このメソッドは
         * {@link CrossTie#preInit(FMLPreInitializationEvent)} の末尾で呼ばれる。
         */
        @SuppressWarnings("unused")
        public static void applySystemPropertyOverrides() {
                String propNative = System.getProperty("crosstie.enableNativeRenderGlobalDisplayLists");
                if (propNative != null) {
                        enableNativeRenderGlobalDisplayLists = Boolean.parseBoolean(propNative);
                        LOGGER.info("System property override: crosstie.enableNativeRenderGlobalDisplayLists={}",
                                        enableNativeRenderGlobalDisplayLists);
                }

                String propDiag = System.getProperty("crosstie.diagnostics");
                if (propDiag != null) {
                        enableDiagnostics = DIAGNOSTIC_LOGGING_ENABLED && Boolean.parseBoolean(propDiag);
                        LOGGER.info("System property override: crosstie.diagnostics={}", enableDiagnostics);
                }
        }

        /**
         * 旧フラットカテゴリ (features / performance / fixes) に保存されている既存の値を
         * 新しいサブカテゴリへ確実に引き継ぎ、旧キーを削除する。
         */
        private static void migrateFlatCategoriesToSubcategories() {
                // Features
                migrateKey(CAT_FEATURES, SUB_FEAT_BUILDING, "enableWireFastRemove");
                migrateKey(CAT_FEATURES, SUB_FEAT_BUILDING, "enableCustomTitleScreen");
                migrateKey(CAT_FEATURES, SUB_FEAT_BUILDING, "enableGlassConnectedTextures");
                migrateKey(CAT_FEATURES, SUB_FEAT_VEHICLE, "standingRoomEnabled");
                migrateKey(CAT_FEATURES, SUB_FEAT_VEHICLE, "preventRainInVehicle");
                migrateKey(CAT_FEATURES, SUB_FEAT_VEHICLE, "enableVehicleRollFollow");
                migrateKey(CAT_FEATURES, SUB_FEAT_VEHICLE, "enableTrainMinimalChunkLoader");
                migrateKey(CAT_FEATURES, SUB_FEAT_VEHICLE, "enableSoundPreload");

                // Performance
                migrateKey(CAT_PERFORMANCE, SUB_PERF_DH, "farProxyEnabled");
                migrateKey(CAT_PERFORMANCE, SUB_PERF_DH, "farProxyRangeChunks");
                migrateKey(CAT_PERFORMANCE, SUB_PERF_DH, "farProxyDebugLogging");
                migrateKey(CAT_PERFORMANCE, SUB_PERF_DH, "farProxyDebugOverlay");
                migrateKey(CAT_PERFORMANCE, SUB_PERF_DH, "farProxyRenderRails");
                migrateKey(CAT_PERFORMANCE, SUB_PERF_RAIL, "railTesrThrottleEnabled");
                migrateKey(CAT_PERFORMANCE, SUB_PERF_RAIL, "railLodEnabled");
                migrateKey(CAT_PERFORMANCE, SUB_PERF_RAIL, "railLodDistanceChunks");
                migrateKey(CAT_PERFORMANCE, SUB_PERF_RAIL, "railLodHysteresisBlocks");
                migrateKey(CAT_PERFORMANCE, SUB_PERF_RAIL, "railLodScriptBlacklist");
                migrateKey(CAT_PERFORMANCE, SUB_PERF_MACHINE, "connectionCacheEnabled");
                migrateKey(CAT_PERFORMANCE, SUB_PERF_MACHINE, "signboardGuiPagingEnabled");
                migrateKey(CAT_PERFORMANCE, SUB_PERF_MACHINE, "installedObjectCullingEnabled");
                migrateKey(CAT_PERFORMANCE, SUB_PERF_MACHINE, "machineTesrCullingEnabled");
                migrateKey(CAT_PERFORMANCE, SUB_PERF_MACHINE, "machineSimplifiedLodChunks");
                migrateKey(CAT_PERFORMANCE, SUB_PERF_TRAIN, "trainDistantCullingEnabled");
                migrateKey(CAT_PERFORMANCE, SUB_PERF_TRAIN, "decorativeWireOptimizationEnabled");
                migrateKey(CAT_PERFORMANCE, SUB_PERF_TRAIN, "detectorThrottlingEnabled");
                migrateKey(CAT_PERFORMANCE, SUB_PERF_TRAIN, "detectorThrottleInterval");
                migrateKey(CAT_PERFORMANCE, SUB_PERF_MEMORY, "enableServerMemoryOptimizer");
                migrateKey(CAT_PERFORMANCE, SUB_PERF_MEMORY, "dormantChunkCacheLimit");

                // Fixes
                migrateKey(CAT_FIXES, SUB_FIX_ANGELICA, "fixAngelicaCloudRendering");
                migrateKey(CAT_FIXES, SUB_FIX_ANGELICA, "fixAngelicaRebuildSync");
                migrateKey(CAT_FIXES, SUB_FIX_ANGELICA, "fixAngelicaWaterRenderDistance");
                migrateKey(CAT_FIXES, SUB_FIX_OPTIFINE, "fixOptiFineRailBrightness");
                migrateKey(CAT_FIXES, SUB_FIX_OPTIFINE, "fixOptiFineWireNormalize");
                migrateKey(CAT_FIXES, SUB_FIX_OPTIFINE, "fixOptiFineWireShadowPass");
                migrateKey(CAT_FIXES, SUB_FIX_RTM, "disableSignalCulling");
                migrateKey(CAT_FIXES, SUB_FIX_RTM, "fixConnectedTrainClipping");
                migrateKey(CAT_FIXES, SUB_FIX_RTM, "fixRtmOccludedLighting");
        }

        private static void migrateKey(String oldCategory, String newCategory, String key) {
                if (!config.hasCategory(oldCategory)) {
                        return;
                }
                net.minecraftforge.common.config.ConfigCategory oldCat = config.getCategory(oldCategory);
                if (!oldCat.containsKey(key)) {
                        return;
                }
                Property oldProp = oldCat.get(key);
                if (oldProp != null) {
                        net.minecraftforge.common.config.ConfigCategory newCat = config.getCategory(newCategory);
                        if (!newCat.containsKey(key)) {
                                if (oldProp.isList()) {
                                        config.get(newCategory, key, oldProp.getStringList());
                                } else {
                                        config.get(newCategory, key, oldProp.getString(), null, oldProp.getType());
                                }
                        }
                        oldCat.remove(key);
                }
        }

        /**
         * config ファイル上に存在するが {@link #KNOWN_KEYS} に含まれないキーを 全てのカテゴリから削除する。
         *
         * <p>
         * これにより Mod のアップデートで不要になった設定項目が config ファイルに
         * 残り続けることを防ぐ。各カテゴリの残存キーが0になった場合、カテゴリ自体も削除される。
         */
        private static void removeUnknownKeys() {
                int totalRemoved = 0;

                for (String catName : new HashSet<>(config.getCategoryNames())) {
                        if (!config.hasCategory(catName)) {
                                continue;
                        }
                        net.minecraftforge.common.config.ConfigCategory cat = config.getCategory(catName);

                        Set<String> keysInCat = new HashSet<>(cat.keySet());
                        int removedInCat = 0;
                        for (String key : keysInCat) {
                                if (!KNOWN_KEYS.contains(key)) {
                                        cat.remove(key);
                                        removedInCat++;
                                        LOGGER.debug("Removed obsolete config key: {}.{}", catName, key);
                                }
                        }

                        if (removedInCat > 0) {
                                totalRemoved += removedInCat;
                                LOGGER.info("Removed {} obsolete key(s) from category '{}'", removedInCat, catName);
                        }

                        // キーも子カテゴリも空になったカテゴリのみ削除する
                        // （features / performance / fixes 等の親カテゴリは子カテゴリを持つため削除しない）
                        if (cat.keySet().isEmpty() && cat.getChildren().isEmpty()) {
                                config.removeCategory(cat);
                                LOGGER.info("Removed empty config category '{}'", catName);
                        }
                }

                if (totalRemoved > 0) {
                        LOGGER.info("Config cleanup complete: {} obsolete key(s) removed", totalRemoved);
                }
        }
}
