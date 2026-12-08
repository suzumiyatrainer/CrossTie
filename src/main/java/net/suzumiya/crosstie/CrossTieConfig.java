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
        private static final int CONFIG_VERSION = 1;

        /**
         * コード上で定義された全設定キーの一覧。 この Set に含まれないキーが config ファイル上に存在する場合、 バージョン不一致時に自動削除される。
         */
        private static final Set<String> KNOWN_KEYS = new HashSet<>(Arrays.asList(
                        // General
                        "enableNativeRenderGlobalDisplayLists", "enableDiagnostics", "enableSoundDebug",
                        "config_version",
                        // Performance
                        "trainDistantCullingEnabled", "trainSpeedSyncEnabled", "railTesrThrottleEnabled",
                        "connectionCacheEnabled", "signboardGuiPagingEnabled", "installedObjectCullingEnabled",
                        "machineTesrCullingEnabled", "machineSimplifiedLodChunks",
                        "railLodEnabled", "railLodDistanceChunks", "railLodHysteresisBlocks", "railLodScriptBlacklist",
                        "decorativeWireOptimizationEnabled", "detectorThrottlingEnabled",
                        "detectorThrottleInterval",
                        // Fixes
                        "fixAngelicaCloudRendering", "fixAngelicaRebuildSync", "fixAngelicaWaterRenderDistance",
                        "disableSignalCulling", "fixOptiFineRailBrightness", "fixOptiFineWireNormalize",
                        "fixOptiFineWireShadowPass", "fixConnectedTrainClipping", "fixRtmOccludedLighting",
                        // Features
                        "enableWireFastRemove", "standingRoomEnabled", "enableCustomTitleScreen",
                        "preventRainInVehicle", "enableVehicleRollFollow", "enableTrainMinimalChunkLoader",
                        "enableSoundPreload", "enableGlassConnectedTextures",
                        // Server Memory Optimization
                        "enableServerMemoryOptimizer", "dormantChunkCacheLimit"));

        /** config_version プロパティの名前 */
        private static final String PROP_CONFIG_VERSION = "config_version";

        /** config ファイルパス（{@link #reload()} で使用） */
        private static File configFile;

        private static Configuration config;

        // ---- カテゴリ名 ---- //

        /** パフォーマンス最適化カテゴリ */
        private static final String CAT_PERFORMANCE = "performance";

        /** 互換性修正カテゴリ */
        private static final String CAT_FIXES = "fixes";

        /** 追加機能カテゴリ */
        private static final String CAT_FEATURES = "features";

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

        /** ガラス系ブロック（通常ガラス・板ガラス・色付きガラス・色付き板ガラス・遮光ガラス）の隣接結合テクスチャ (Connected Textures / CTM) を有効にするかどうか。 */
        public static boolean enableGlassConnectedTextures = true;

        // ---- 設定項目 (Performance) ---- //

        /** 256m以上離れたTrainの更新頻度低減 */
        public static boolean trainDistantCullingEnabled;

        /** Train速度DataWatcher同期の最適化 */
        public static boolean trainSpeedSyncEnabled;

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
         * [実験的] KaizPatchX/RTM 環境で連結車両の前後車両同士がめり込む、または離れてしまう不具合を修正する。
         * 編成内の位置同期パケット送信位相の統一、クライアント側での編成単位バリア同期・車間距離補正、およびパケット遅延時の外挿ガードを有効化する。
         */
        public static boolean fixConnectedTrainClipping;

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

                        // ---- 不要項目の自動削除（KNOWN_KEYSに含まれないキーを掃除） ---- //
                        removeUnknownKeys();

                        // ---- Config バージョンチェック ---- //
                        int storedVersion = config.get(Configuration.CATEGORY_GENERAL, PROP_CONFIG_VERSION, 0).getInt();
                        if (storedVersion != CONFIG_VERSION) {
                                config.get(Configuration.CATEGORY_GENERAL, PROP_CONFIG_VERSION, CONFIG_VERSION)
                                                .set(CONFIG_VERSION);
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
         * GUI 等で変更されたメモリ上の設定をディスクに確実に保存し、
         * 各 static フィールドに即座に同期する。
         * ※ config.load() を呼ばないため、メモリ上の変更がディスクの古い値で巻き戻るのを防止する。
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

        /**
         * config ファイルから全設定値を読み込み、static フィールドに反映する。
         */
        @SuppressWarnings("unused")
        private static void loadValues() {
                // ---- 1. General カテゴリ ---- //
                Property prop = config.get(Configuration.CATEGORY_GENERAL, "enableNativeRenderGlobalDisplayLists",
                                false);
                prop.comment = "RenderGlobal.displayList のネイティブ最適化を有効にします。"
                                + " Angelica GLSM 使用時に RenderGlobal が DisplayList を使用する場合に適用されます。"
                                + " システムプロパティ 'crosstie.enableNativeRenderGlobalDisplayLists' でも設定可能です。" + " [再起動必須]";
                prop.setRequiresMcRestart(true);
                enableNativeRenderGlobalDisplayLists = prop.getBoolean(false);

                enableDiagnostics = DIAGNOSTIC_LOGGING_ENABLED && config.getBoolean("enableDiagnostics",
                                Configuration.CATEGORY_GENERAL, false, "診断ログ (CrossTieDiagnostics) を有効にします。"
                                                + " システムプロパティ 'crosstie.diagnostics=true' でも設定可能です。");

                enableSoundDebug = DIAGNOSTIC_LOGGING_ENABLED && config.getBoolean("enableSoundDebug",
                                Configuration.CATEGORY_GENERAL, false, "サウンド系API（車内放送等）のデバッグログ出力を有効にします。");

                // ---- 1.5. Features カテゴリ ---- //
                enableWireFastRemove = config.getBoolean("enableWireFastRemove", CAT_FEATURES, true,
                                "Rキー＋右クリックでのワイヤー物理削除機能を有効にします。");

                standingRoomEnabled = config.getBoolean("standingRoomEnabled", CAT_FEATURES, false,
                                "列車の屋根上（TRAIN_HEIGHT 以上の位置）に立つプレイヤーを列車の移動に追従させる立ち乗り機能を有効にします。\n"
                                                + "サーバー側のみで動作します。");

                enableCustomTitleScreen = config.getBoolean("enableCustomTitleScreen", CAT_FEATURES, true,
                                "タイトル画面のパノラマ背景をCrossTieオリジナルのランダムな画像に置き換えます。");

                preventRainInVehicle = config.getBoolean("preventRainInVehicle", CAT_FEATURES, true,
                                "車両（Train/Vehicle）のモデル面がある箇所への\n"
                                                + "雨・雪・パーティクルの侵入を防止します。");

                enableVehicleRollFollow = config.getBoolean("enableVehicleRollFollow", CAT_FEATURES, true,
                                "車両（列車・車など）のロール（カント・傾き）に\n"
                                                + "プレイヤーの視点を追従させます。");

                enableTrainMinimalChunkLoader = config.getBoolean("enableTrainMinimalChunkLoader", CAT_FEATURES, true,
                                "RTM列車の極軽量・最小限チャンクローダーを有効にします。\n"
                                                + "車両周囲+3ブロックのみロードし、8両以上での台車消失や\n"
                                                + "ドア・チャイムの遅延やズレを防止します。");

                enableSoundPreload = config.getBoolean("enableSoundPreload", CAT_FEATURES, true,
                                "列車のドア開閉音・チャイム等の初回再生遅延を解消します。\n"
                                                + "音声を事前キャッシュ（プリロード）します。");

                Property propGlassCtm = config.get(CAT_FEATURES, "enableGlassConnectedTextures", true);
                propGlassCtm.comment = "ガラス系ブロック（通常・板・色付き・遮光ガラス）の\n"
                                + "隣接結合テクスチャ (Connected Textures / CTM) を有効にします。\n"
                                + "無効(false)時は隣接結合せず、単体テクスチャで表示します。\n"
                                + "変更の反映にはリソース再読み込み(F3+T)または再起動が必要です。";
                propGlassCtm.setLanguageKey("crosstie.config.enableGlassConnectedTextures");
                enableGlassConnectedTextures = propGlassCtm.getBoolean(true);

                // ---- 2. Performance カテゴリ ---- //
                trainDistantCullingEnabled = config.getBoolean("trainDistantCullingEnabled", CAT_PERFORMANCE, true,
                                "256m以上離れたTrain Entityの\nクライアント側更新頻度を低減します。");

                trainSpeedSyncEnabled = config.getBoolean("trainSpeedSyncEnabled", CAT_PERFORMANCE, false,
                                "Train速度の DataWatcher 同期を最適化し、ネットワーク負荷を低減します。");

                railTesrThrottleEnabled = config.getBoolean("railTesrThrottleEnabled", CAT_PERFORMANCE, true,
                                "LargeRail TESR の距離に応じた描画頻度スロットルを有効にします。");

                connectionCacheEnabled = config.getBoolean("connectionCacheEnabled", CAT_PERFORMANCE, true,
                                "配線/支柱の接続判定結果をキャッシュし、パフォーマンスを向上します。");

                signboardGuiPagingEnabled = config.getBoolean("signboardGuiPagingEnabled", CAT_PERFORMANCE, true,
                                "サインボード選択 GUI を仮想スクロール方式にします。\n"
                                                + "テクスチャ数が多い環境での GUI 開き遅延を改善します。");

                installedObjectCullingEnabled = config.getBoolean("installedObjectCullingEnabled", CAT_PERFORMANCE,
                                true, "車止め（EntityBumpingPost）の描画距離カリングとフラストラムカリングを有効にします。"
                                                + " 描画距離はバニラの Render Distance 設定を使用します。");

                machineTesrCullingEnabled = config.getBoolean("machineTesrCullingEnabled", CAT_PERFORMANCE, true,
                                "RTM の machine（RenderMachine）の距離描画制御を有効にします。\n"
                                                + "近距離は通常描画、簡略描画距離以遠は共有 1-VBO 簡略描画、\n"
                                                + "最大距離以降は描画のみスキップします。\n"
                                                + "内部変数処理には影響しません。");

                machineSimplifiedLodChunks = config.getInt("machineSimplifiedLodChunks", CAT_PERFORMANCE, 10, 2, 64,
                                "RenderMachine の遠距離簡略描画（DistantMachineSimpleRenderer）へ切り替える距離（チャンク単位）。デフォルト: 10。");

                railLodEnabled = config.getBoolean("railLodEnabled", CAT_PERFORMANCE, true,
                                "遠距離帯（railLodDistanceChunks 以遠）のカスタムレール renderRailDynamic の描画出力を\n"
                                                + "DisplayList へキャプチャ・リプレイして Nashorn 実行コストを削減します。");

                railLodDistanceChunks = config.getInt("railLodDistanceChunks", CAT_PERFORMANCE, 10, 0, 64,
                                "レール動的リプレイキャッシュ（LOD）を開始する距離（チャンク単位）。デフォルト: 10（160m）。0で全距離対象。");

                railLodHysteresisBlocks = config.getInt("railLodHysteresisBlocks", CAT_PERFORMANCE, 4, 0, 32,
                                "レール LOD 境界のヒステリシス片幅（ブロック単位）。デフォルト: 4。");

                railLodScriptBlacklist = config.getStringList("railLodScriptBlacklist", CAT_PERFORMANCE, new String[0],
                                "レール動的リプレイキャッシュから除外するモデル名またはスクリプト名の部分一致ブラックリスト。");

                decorativeWireOptimizationEnabled = config.getBoolean("decorativeWireOptimizationEnabled",
                                CAT_PERFORMANCE, true, "電力供給に関与しないお飾り架線のネットワークを信号伝播処理から除外し、MSPT を低減します。");

                detectorThrottlingEnabled = config.getBoolean("detectorThrottlingEnabled", CAT_PERFORMANCE, true,
                                "EntityTrainDetector の在線確認処理をスロットリングし、MSPT を低減します。" + " ATC および信号連動設備には適用されません。");

                detectorThrottleInterval = config.getInt("detectorThrottleInterval", CAT_PERFORMANCE, 4, 1, 20,
                                "EntityTrainDetector のスロットリング間隔（tick単位）。デフォルト: 4。" + " 320km/h列車でも1ブロック未満の移動量なので安全です。");

                enableServerMemoryOptimizer = config.getBoolean("enableServerMemoryOptimizer", CAT_PERFORMANCE, true,
                                "サーバー実行時において、Forgeの休眠チャンクキャッシュ(dormantChunkCache)の定期クリーンアップや不要キャッシュのトリミングを行い、メモリ(ヒープ・ネイティブ)の枯渇を防ぐ最適化を有効にします。");

                dormantChunkCacheLimit = config.getInt("dormantChunkCacheLimit", CAT_PERFORMANCE, 32, 0, 500,
                                "Forge休眠チャンクキャッシュ(dormantChunkCache)の最大保持上限数。バニラ/Forgeのデフォルト(100〜200)から引き下げることで、アンロード済みチャンクのメモリ滞留を大幅に抑制します。0で完全無効化。");

                // ---- 3. Fixes カテゴリ ---- //
                fixAngelicaCloudRendering = config.getBoolean("fixAngelicaCloudRendering", CAT_FIXES, true,
                                "Angelica シェーダー有効時にバニラ雲が二重描画される問題を修正します。");

                fixAngelicaRebuildSync = config.getBoolean("fixAngelicaRebuildSync", CAT_FIXES, true,
                                "Angelica/Celeritas のブロックリビルド時に RTM レール TESR の" + " ライティングが更新されない問題を修正します。");

                fixAngelicaWaterRenderDistance = config.getBoolean("fixAngelicaWaterRenderDistance", CAT_FIXES, true,
                                "Angelica シェーダー有効時に水の描画距離が不正になる問題を修正します。");

                disableSignalCulling = config.getBoolean("disableSignalCulling", CAT_FIXES, true,
                                "シグナル/踏切のカリングを無効化し、遠距離でも描画されるようにします。");

                fixOptiFineRailBrightness = config.getBoolean("fixOptiFineRailBrightness", CAT_FIXES, true,
                                "OptiFine/FastCraft 環境で OpenGlHelper.lightmapTexUnit が 0 になることによる"
                                                + " LargeRail の UV 座標破壊（緑の縦線）を修正します。" + " Angelica 環境では自動的に無効化されます。");

                fixOptiFineWireNormalize = config.getBoolean("fixOptiFineWireNormalize", CAT_FIXES, true,
                                "RTMのワイヤー描画時の非均等スケールで法線が歪み、シェーダー環境で完全に透明になる問題を修正します。" + " Angelica 環境では自動的に無効化されます。");

                fixOptiFineWireShadowPass = config.getBoolean("fixOptiFineWireShadowPass", CAT_FIXES, true,
                                "OptiFine/FastCraft + shadersmod 環境で shadow pass 中にワイヤー（電線）が"
                                                + " 描画されず画面上で消えてしまう問題を修正します。" + " Angelica 環境では自動的に無効化されます。");

                fixConnectedTrainClipping = config.getBoolean("fixConnectedTrainClipping", CAT_FIXES, false,
                                "[実験的] KaizPatchX/RTM 環境で連結車両の前後車両同士がめり込む・離れてしまう不具合を修正します。"
                                                + " 位置同期パケットの送信位相統一・編成単位バリア同期・車間距離補正・遅延時外挿ガードを有効化します。");

                fixRtmOccludedLighting = config.getBoolean("fixRtmOccludedLighting", CAT_FIXES, true,
                                "RTM の架線柱・腕金・碍子・ストラクチャー・信号機・機械類が周辺ブロックに埋まっている／塞がっている場合に"
                                                + " 光源値が暗くなる問題を改善します（透過ブロックも考慮した上方向光源スキャン）。");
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
                enableCustomTitleScreen = true;
                preventRainInVehicle = true;
                enableVehicleRollFollow = true;
                enableTrainMinimalChunkLoader = true;
                enableSoundPreload = true;
                enableGlassConnectedTextures = true;
                trainDistantCullingEnabled = true;
                trainSpeedSyncEnabled = false;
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
                fixAngelicaCloudRendering = true;
                fixAngelicaRebuildSync = true;
                fixAngelicaWaterRenderDistance = true;
                fixOptiFineRailBrightness = true;
                fixOptiFineWireNormalize = true;
                fixOptiFineWireShadowPass = true;
                fixConnectedTrainClipping = false;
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
         * config ファイル上に存在するが {@link #KNOWN_KEYS} に含まれないキーを 全てのカテゴリから削除する。
         *
         * <p>
         * これにより Mod のアップデートで不要になった設定項目が config ファイルに
         * 残り続けることを防ぐ。各カテゴリの残存キーが0になった場合、カテゴリ自体も削除される。
         */
        private static void removeUnknownKeys() {
                int totalRemoved = 0;

                for (String catName : config.getCategoryNames()) {
                        net.minecraftforge.common.config.ConfigCategory cat = config.getCategory(catName);
                        if (cat.isChild()) {
                                continue; // 子カテゴリはスキップ
                        }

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

                        // 空になったカテゴリも削除
                        if (cat.keySet().isEmpty()) {
                                config.removeCategory(cat);
                                LOGGER.info("Removed empty config category '{}'", catName);
                        }
                }

                if (totalRemoved > 0) {
                        LOGGER.info("Config cleanup complete: {} obsolete key(s) removed", totalRemoved);
                }
        }
}
