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
        private static final int CONFIG_VERSION = 4;

        /**
         * コード上で定義された全設定キーの一覧。 この Set に含まれないキーが config ファイル上に存在する場合、 バージョン不一致時に自動削除される。
         */
        private static final Set<String> KNOWN_KEYS = new HashSet<>(Arrays.asList(
                        // General
                        "enableNativeRenderGlobalDisplayLists", "enableDiagnostics", "enableSoundDebug",
                        "enableModUpdateChecker", "modUpdateIncludePrereleases",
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
                        "enableWireFastRemove", "wireUtilsMaxDistance", "standingRoomEnabled", "enableCustomTitleScreen",
                        "preventRainInVehicle", "enableVehicleRollFollow", "enableVehicleInteriorPlayerLight",
                        "vehicleInteriorPlayerLightLevel", "enableTrainMinimalChunkLoader",
                        "enableSoundPreload", "enableGlassConnectedTextures",
                        "railInfoHudMode", "railInfoHudGaugeMm",
                        "enableScriptCrashReport", "scriptCrashReportChatNotify", "scriptCrashReportShareScope",
                        "enableModelPackCrashReport", "modelPackReportAutoOpenOnCrash", "enableMissingTextureReport",
                        "enableEnhancedDataMapEditor", "dataMapRefreshIntervalTicks",
                        "enableModelGuiFavoritesAndHistory", "modelGuiHistoryLimit", "enableTextureGuiTooltip",
                        "wiringOverlayMode", "wiringOverlayThroughWalls", "wiringOverlayMaxHops", "wiringOverlayMaxNodes",
                        "enableObjectPipette", "pipetteAllowSurvivalCopyToHeld", "enableTextureItemAirSelect",
                        "preferDifferentialPackReload", "enableSingleModelHotReload",
                        "enablePackUpdateChecker", "packUpdateNotifyOnJoin",
                        "packManagerAutoDiffReloadOnClose", "packManagerViewMode",
                        "packManagerConfirmMode",
                        "packUpdateServerCheckIntervalMinutes",
                        // Server Memory Optimization
                        "enableServerMemoryOptimizer", "dormantChunkCacheLimit", "autoSaveIntervalTicks",
                        // Distant Horizons Far Proxy
                        "farProxyEnabled", "farProxyRangeChunks", "farProxyDebugLogging", "farProxyRenderRails",
                        "farProxyDebugOverlay", "isDHTrainRendererActivated",
                        "farLightBoostEnabled", "farLightBoostNightOnly", "farLightBoostIntensity",
                        "farLightBoostMaxDist", "enableWebCtc121Optimization",
                        // Top-5 Performance Optimizations (P2-L6 / P3-2 / P2-T1 / P3-3 / P2-L4(2))
                        "enableCachedModelVertexInterning", "enableScriptInitFastPath",
                        "enableAngelicaBatchGuardFix", "enableLibspngTextureDecode",
                        "enableCoarseToFineBogieSearch"));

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
        private static final String SUB_PERF_MODEL = CAT_PERFORMANCE + ".model_loading";
        private static final String SUB_PERF_RENDERING = CAT_PERFORMANCE + ".rendering";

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

        /** CrossTie 本体の GitHub Releases 更新チェック・通知を有効にするかどうか。 */
        public static boolean enableModUpdateChecker = true;

        /** CrossTie 本体更新チェックで Beta / RC 等のプレリリース版も対象に含めるかどうか。 */
        public static boolean modUpdateIncludePrereleases = true;

        /** Rキー＋右クリックでのワイヤー物理削除・置換・接続機能を有効にするかどうか。 */
        public static boolean enableWireFastRemove;

        /** CrossTieWireUtils のサーバー側最大操作距離（ブロック単位）。デフォルト 64。 */
        public static int wireUtilsMaxDistance = 64;

        /** 列車屋根上への立ち乗り追従機能を有効にするかどうか。 */
        public static boolean standingRoomEnabled;

        /** カスタムタイトル画面(ランダムパノラマ)機能を有効にするかどうか。 */
        public static boolean enableCustomTitleScreen;

        /** 車両（Train/Vehicle）のモデル面が存在する箇所への雨・雪・パーティクルの侵入を防止するかどうか。 */
        public static boolean preventRainInVehicle;

        /** 車両のロール（カント・傾き）に視点を追従させるかどうか。クライアント側でのみ機能します。 */
        public static boolean enableVehicleRollFollow;

        /** 特殊発光（light テクスチャ）または車内灯が点灯中の車両に乗車・立ち乗りしているエンティティの明るさを同期補正するかどうか。 */
        public static boolean enableVehicleInteriorPlayerLight = true;

        /** 特殊発光中車両の乗車・立ち乗りエンティティに保証するブロックライトレベル（0〜15、既定 14）。 */
        public static int vehicleInteriorPlayerLightLevel = 14;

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

        /** レール情報オーバーレイ HUD の表示モード。 */
        public static net.suzumiya.crosstie.client.hud.RailInfoHudMode railInfoHudMode = net.suzumiya.crosstie.client.hud.RailInfoHudMode.CROWBAR;

        /** レール情報オーバーレイ HUD のカント mm 換算に用いる基準軌間 (mm)。 */
        public static int railInfoHudGaugeMm = 1067;

        /** RTM / ATSAssistMod 起因の JS エラーレポートを CrossTie/ScriptCrashReport へ自動出力するかどうか。 */
        public static boolean enableScriptCrashReport = true;

        /** JS エラーレポート保存時にチャットへワンクリック通知（VSCode 最優先起動）を表示するかどうか。 */
        public static boolean scriptCrashReportChatNotify = true;

        /** サーバー側で発生した JS エラーをクライアントへ共有する範囲 (author_and_op / op_only / all / none)。 */
        public static String scriptCrashReportShareScope = "author_and_op";

        /** P2-L6: KaizPatchX キャッシュモデルのデシリアライズ時に同一頂点・法線・UV を共有（インターン）するかどうか。 */
        public static boolean enableCachedModelVertexInterning = true;

        /** P2-L4②: モデル非接触スクリプトの初期化時に不要な deepCopy・署名計算・共有モデル同期復元を省略するかどうか。 */
        public static boolean enableScriptInitFastPath = true;

        /** P3-2: Angelica BatchStateGuard の早期バッチフラッシュ（Lightmap/TexEnv冗長呼び出し）を回避するかどうか。 */
        public static boolean enableAngelicaBatchGuardFix = true;

        /** P3-3: lwjgl3ify の libspng で RTM テクスチャを直接デコード・アップロードするかどうか。 */
        public static boolean enableLibspngTextureDecode = true;

        /** P2-T1: 台車追従・レール探索の 2 段階探索（粗→密）およびゼロアロケーション化を有効にするかどうか。 */
        public static boolean enableCoarseToFineBogieSearch = true;

        /** RTM モデルパックの JSON 構文エラー・3D モデル欠落・ModelPackException を診断レポートへ自動出力するかどうか。 */
        public static boolean enableModelPackCrashReport = true;

        /** 起動時モデルパッククラッシュで終了する際、VSCode（最優先）または既定エディタでレポートを自動起動するかどうか（1セッション最大1回）。 */
        public static boolean modelPackReportAutoOpenOnCrash = true;

        /** 描画時に RTM 関連の Missing Texture (.png 欠落) を検出してセッション診断レポートへ記録・通知するかどうか。 */
        public static boolean enableMissingTextureReport = true;

        /** RTM の既存 DataMapEditor 呼び出しを CrossTie のリアルタイム監視＆直接操作ウィンドウへ置き換えるかどうか。 */
        public static boolean enableEnhancedDataMapEditor = true;

        /** CrossTie DataMap ウィンドウのリアルタイム更新間隔（tick 単位、4 tick = 秒間 5 回、範囲 1〜40）。 */
        public static int dataMapRefreshIntervalTicks = 4;

        /** モデル・看板選択 GUI にお気に入り（右クリックピン留め）＆最近使った履歴タブを追加するかどうか。 */
        public static boolean enableModelGuiFavoritesAndHistory = true;

        /** モデル・看板選択 GUI のカテゴリ別「最近使った履歴」の保持上限件数（範囲 5〜100）。 */
        public static int modelGuiHistoryLimit = 30;

        /** 看板・旗・線路標識選択 GUI でホバー時に実寸サイズ・フレーム数・属性ツールチップを表示するかどうか。 */
        public static boolean enableTextureGuiTooltip = true;

        /** 配線・ワイヤレス接続可視化オーバーレイ（B-7）の表示モード。 */
        public static net.suzumiya.crosstie.electric.WiringOverlayMode wiringOverlayMode = net.suzumiya.crosstie.electric.WiringOverlayMode.CROWBAR_OR_WIRE;

        /** 配線・ワイヤレス接続可視化オーバーレイで壁越しの 2 パス半透明描画を有効にするかどうか。 */
        public static boolean wiringOverlayThroughWalls = true;

        /** 配線・ワイヤレス接続可視化オーバーレイの BFS 最大ホップ数（範囲 4〜128）。 */
        public static int wiringOverlayMaxHops = 32;

        /** 配線・ワイヤレス接続可視化オーバーレイの BFS 最大探索ノード数（範囲 32〜1024）。 */
        public static int wiringOverlayMaxNodes = 256;

        /** マウスホイールクリックによる RTM 全モデル分岐対応スポイト（B-6）を有効にするかどうか。 */
        public static boolean enableObjectPipette = true;

        /** サバイバル時に同種手持ちアイテムへ設定転写のみ許可するかどうか（アイテム増殖なし）。 */
        public static boolean pipetteAllowSurvivalCopyToHeld = true;

        /** 看板・旗・停止位置目標（RRS）の空中右クリックによるテクスチャ選択を有効にするかどうか。 */
        public static boolean enableTextureItemAirSelect = true;

        /** 再起動レスリロード時に変更パックのみを高速再読込する差分リロード（Tier 2）を優先するかどうか。 */
        public static boolean preferDifferentialPackReload = true;

        /** ワールド内で視線先の 1 モデルの JS / テクスチャのみを 0.5 秒で再読込する単体ホットリロード（Tier 1）を有効にするかどうか。 */
        public static boolean enableSingleModelHotReload = true;

        /** D-9: モデルパック（CrossTiePackManager.json）の非同期更新チェックを有効にするかどうか。 */
        public static boolean enablePackUpdateChecker = true;

        /** D-9: ワールド・サーバー参加時にパック更新ありを 1 通のみチャット通知するかどうか。 */
        public static boolean packUpdateNotifyOnJoin = true;

        /** D-9: モデルパック管理 GUI を閉じた際、バックグラウンドで差分リロードを自動実行するかどうか。 */
        public static boolean packManagerAutoDiffReloadOnClose = true;

        /** D-9: モデルパック管理 GUI の表示モード ("GRID" または "LIST")。 */
        public static String packManagerViewMode = "GRID";

        /** D-9: モデルパック管理 GUI の操作確認ダイアログ表示モード ("DESTRUCTIVE_ONLY" / "ALL" / "NONE")。 */
        public static String packManagerConfirmMode = "DESTRUCTIVE_ONLY";

        /** D-9: サーバー側の定期パック更新チェック間隔（分単位、既定 360 = 6時間、0 で定期チェック無効）。 */
        public static int packUpdateServerCheckIntervalMinutes = 360;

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

        /** /save-on 有効時の自動保存周期（tick単位、20 tick = 1秒）。既定 6000 (5分)。Hodgepodge の同機能実装済み Ver 導入時はそちらを優先。 */
        public static int autoSaveIntervalTicks = 6000;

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

        /** Distant Horizons 遠景で RTM の列車・車両・設置物エンティティを描画するかどうか（既定: true）。 */
        public static boolean isDHTrainRendererActivated = true;

        /** F-1: DH 遠景の前照灯・尾灯・信号現示の遠方視認性ブースト（ビルボードグロウ）を有効にするかどうか。 */
        public static boolean farLightBoostEnabled = true;

        /** F-1: 遠方視認性ブーストを薄暮・夜間のみに限定するかどうか（false 時は昼間も控えめ 0.25 倍で表示）。 */
        public static boolean farLightBoostNightOnly = false;

        /** F-1: 遠方視認性ブーストの発光強度（%、範囲 25〜200）。 */
        public static int farLightBoostIntensity = 100;

        /** F-1: 遠方視認性ブーストの最大表示距離（ブロック単位、範囲 256〜4096）。 */
        public static int farLightBoostMaxDist = 1536;

        /** E-2: WebCTC 1.2.1+ 向け差分スナップショットおよび O(|positions|) 在線判定最適化を有効にするかどうか。 */
        public static boolean enableWebCtc121Optimization = true;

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
                config.getCategory(SUB_PERF_MODEL)
                                .setLanguageKey("crosstie.config.category.performance.model_loading");
                config.getCategory(SUB_PERF_RENDERING)
                                .setLanguageKey("crosstie.config.category.performance.rendering");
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

                boolean rawDiagnostics = getBool(Configuration.CATEGORY_GENERAL,
                                "enableDiagnostics", false, "診断ログ (CrossTieDiagnostics) を有効にします。");
                enableDiagnostics = DIAGNOSTIC_LOGGING_ENABLED && rawDiagnostics;

                boolean rawSoundDebug = getBool(Configuration.CATEGORY_GENERAL,
                                "enableSoundDebug", false, "サウンド系API（車内放送等）のデバッグログ出力を有効にします。");
                enableSoundDebug = DIAGNOSTIC_LOGGING_ENABLED && rawSoundDebug;

                enableModUpdateChecker = getBool(Configuration.CATEGORY_GENERAL,
                                "enableModUpdateChecker", true,
                                "CrossTie 本体の新しい GitHub リリースを非同期チェックし、更新があれば参加時に通知します。");

                modUpdateIncludePrereleases = getBool(Configuration.CATEGORY_GENERAL,
                                "modUpdateIncludePrereleases", true,
                                "CrossTie 本体更新チェックで Beta / RC などのプレリリース版も対象に含めます。");

                // ---- 1.5. Features カテゴリ（サブカテゴリ分割） ---- //
                enableWireFastRemove = getBool(SUB_FEAT_BUILDING, "enableWireFastRemove", true,
                                "ワイヤ操作キー＋右クリックで選択、＋左クリックで一括削除・置換・接続を行います。");

                wireUtilsMaxDistance = getInt(SUB_FEAT_BUILDING, "wireUtilsMaxDistance", 64, 8, 256,
                                "ワイヤ一括操作（CrossTieWireUtils）でサーバー側が許可する最大距離（ブロック単位）。");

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

                enableVehicleInteriorPlayerLight = getBool(SUB_FEAT_VEHICLE, "enableVehicleInteriorPlayerLight", true,
                                "特殊発光（light テクスチャ）または車内灯が点灯中の車両に乗車・立ち乗りしているプレイヤーやモブの明るさを同期補正します。");

                vehicleInteriorPlayerLightLevel = getInt(SUB_FEAT_VEHICLE, "vehicleInteriorPlayerLightLevel", 14, 0, 15,
                                "特殊発光中車両の乗車・立ち乗りエンティティに保証するブロックライトレベル（0〜15、既定: 14）。");

                Property propGlassCtm = config.get(SUB_FEAT_BUILDING, "enableGlassConnectedTextures", true);
                propGlassCtm.comment = "ガラス系ブロックの隣接結合テクスチャ (CTM) を有効にします。反映には F3+T または再起動が必要です。";
                propGlassCtm.setLanguageKey("crosstie.config.enableGlassConnectedTextures");
                enableGlassConnectedTextures = propGlassCtm.getBoolean(true);

                Property propRailHudMode = config.get(SUB_FEAT_BUILDING, "railInfoHudMode",
                                net.suzumiya.crosstie.client.hud.RailInfoHudMode.CROWBAR.configName,
                                "レール情報オーバーレイ HUD の表示モード (CROWBAR / RAIL_OR_MARKER / ALWAYS / TOGGLE / PUSH / OFF)。",
                                net.suzumiya.crosstie.client.hud.RailInfoHudMode.getValidNames());
                propRailHudMode.setLanguageKey("crosstie.config.railInfoHudMode");
                railInfoHudMode = net.suzumiya.crosstie.client.hud.RailInfoHudMode
                                .fromConfigName(propRailHudMode.getString());

                railInfoHudGaugeMm = getInt(SUB_FEAT_BUILDING, "railInfoHudGaugeMm", 1067, 500, 2000,
                                "レール情報 HUD のカント高さ (mm) 換算に使う基準軌間 (762 / 1000 / 1067 / 1372 / 1435)。");

                enableScriptCrashReport = getBool(SUB_FEAT_BUILDING, "enableScriptCrashReport", true,
                                "RTM (KaizPatchX) / ATSAssistMod の JS エラーを CrossTie/ScriptCrashReport へ自動出力します。");

                scriptCrashReportChatNotify = getBool(SUB_FEAT_BUILDING, "scriptCrashReportChatNotify", true,
                                "JS エラーレポート保存時にチャットへワンクリック通知（VSCode 最優先起動）を表示します。");

                Property propShareScope = config.get(SUB_FEAT_BUILDING, "scriptCrashReportShareScope", "author_and_op",
                                "サーバー側 JS エラーをクライアントへ共有する対象 (author_and_op / op_only / all / none)。",
                                new String[] { "author_and_op", "op_only", "all", "none" });
                propShareScope.setLanguageKey("crosstie.config.scriptCrashReportShareScope");
                scriptCrashReportShareScope = propShareScope.getString();

                enableModelPackCrashReport = getBool(SUB_FEAT_BUILDING, "enableModelPackCrashReport", true,
                                "RTM モデルパックの JSON 構文エラー・3D モデル欠落・ModelPackException を CrossTie/ModelPackCrashReport へ自動出力します。");

                modelPackReportAutoOpenOnCrash = getBool(SUB_FEAT_BUILDING, "modelPackReportAutoOpenOnCrash", true,
                                "起動時のモデルパッククラッシュ時に VSCode（最優先）または既定のテキストエディタで診断レポートを自動で開きます（クライアントのみ・1セッション最大1回）。");

                enableMissingTextureReport = getBool(SUB_FEAT_BUILDING, "enableMissingTextureReport", true,
                                "描画時に RTM 関連の Missing Texture (.png 欠落) を検出した際、セッション診断レポートへ記録して控えめにチャット通知します。");

                enableEnhancedDataMapEditor = getBool(SUB_FEAT_BUILDING, "enableEnhancedDataMapEditor", true,
                                "RTM の既存 DataMapEditor 呼び出しを CrossTie のリアルタイム監視＆直接操作ウィンドウ（最前面固定・複数ウィンドウ・リサイズ対応）へ置き換えます。");

                dataMapRefreshIntervalTicks = getInt(SUB_FEAT_BUILDING, "dataMapRefreshIntervalTicks", 4, 1, 40,
                                "CrossTie DataMap ウィンドウのリアルタイム更新間隔（tick 単位、4 tick = 秒間 5 回）。");

                enableModelGuiFavoritesAndHistory = getBool(SUB_FEAT_BUILDING, "enableModelGuiFavoritesAndHistory", true,
                                "モデル・看板選択 GUI に「お気に入り（右クリックで登録/解除）」および「最近使った履歴」タブを追加します（クライアントローカル保存）。");

                modelGuiHistoryLimit = getInt(SUB_FEAT_BUILDING, "modelGuiHistoryLimit", 30, 5, 100,
                                "モデル・看板選択 GUI でカテゴリごとに保持する「最近使った履歴」の最大件数（デフォルト: 30）。");

                enableTextureGuiTooltip = getBool(SUB_FEAT_BUILDING, "enableTextureGuiTooltip", true,
                                "看板・旗・線路標識選択 GUI でプレビューにカーソルを合わせた際、実寸サイズ・アニメフレーム数・元パス等のツールチップを表示します。");

                Property propWiringOverlayMode = config.get(SUB_FEAT_BUILDING, "wiringOverlayMode",
                                net.suzumiya.crosstie.electric.WiringOverlayMode.CROWBAR_OR_WIRE.configName,
                                "配線・ワイヤレス接続可視化オーバーレイの表示モード（CROWBAR_OR_WIRE / CROWBAR / TOGGLE / PUSH / OFF）。",
                                net.suzumiya.crosstie.electric.WiringOverlayMode.getValidNames());
                propWiringOverlayMode.setLanguageKey("crosstie.config.wiringOverlayMode");
                wiringOverlayMode = net.suzumiya.crosstie.electric.WiringOverlayMode
                                .fromConfigName(propWiringOverlayMode.getString());

                wiringOverlayThroughWalls = getBool(SUB_FEAT_BUILDING, "wiringOverlayThroughWalls", true,
                                "配線・ワイヤレス接続可視化オーバーレイで、壁裏の配線も薄く透視描画（2パス描画）するかどうか。");

                wiringOverlayMaxHops = getInt(SUB_FEAT_BUILDING, "wiringOverlayMaxHops", 32, 4, 128,
                                "配線・ワイヤレス接続可視化オーバーレイの最大追跡ホップ数（デフォルト: 32）。");

                wiringOverlayMaxNodes = getInt(SUB_FEAT_BUILDING, "wiringOverlayMaxNodes", 256, 32, 1024,
                                "配線・ワイヤレス接続可視化オーバーレイの最大追跡ノード数（デフォルト: 256）。");

                enableObjectPipette = getBool(SUB_FEAT_BUILDING, "enableObjectPipette", true,
                                "マウスホイールクリックで RTM 全モデル／テクスチャ分岐対象の設定を吸い取るスポイトを有効にします。Ctrl併用時はオフセット・回転・スケールもコピーします。");

                pipetteAllowSurvivalCopyToHeld = getBool(SUB_FEAT_BUILDING, "pipetteAllowSurvivalCopyToHeld", true,
                                "サバイバルモード時、手に持っている同種アイテムへの設定転写のみを許可します（新規アイテム生成は行いません）。");

                enableTextureItemAirSelect = getBool(SUB_FEAT_BUILDING, "enableTextureItemAirSelect", true,
                                "看板・旗・停止位置目標（線路標識）を手に持って空中右クリックするとテクスチャ選択 GUI を開けるようにします。");

                preferDifferentialPackReload = getBool(SUB_FEAT_BUILDING, "preferDifferentialPackReload", true,
                                "タイトル画面のモデルパック再読み込み時、変更されたパックのみを高速に差分リロードします（Shift+クリックで強制フルリロード）。");

                enableSingleModelHotReload = getBool(SUB_FEAT_BUILDING, "enableSingleModelHotReload", true,
                                "ワールド内で専用ホットキーを押した際、視線先 1 モデルの JS とテクスチャのみを安全にホットリロードします（失敗時は自動ロールバック）。");

                enablePackUpdateChecker = getBool(SUB_FEAT_BUILDING, "enablePackUpdateChecker", true,
                                "CrossTiePackManager.json 対応モデルパックの更新チェックを非同期で実行します。");

                packUpdateNotifyOnJoin = getBool(SUB_FEAT_BUILDING, "packUpdateNotifyOnJoin", true,
                                "ワールド・サーバー参加時にモデルパックの更新件数を 1 通のみチャット通知します。");

                packManagerAutoDiffReloadOnClose = getBool(SUB_FEAT_BUILDING, "packManagerAutoDiffReloadOnClose", true,
                                "モデルパック管理 GUI を閉じた際、バックグラウンドで自動的に差分リロードを実行します。");

                Property propPackViewMode = config.get(SUB_FEAT_BUILDING, "packManagerViewMode", "GRID",
                                "モデルパック管理 GUI の初期表示モード（GRID / LIST）。",
                                new String[] { "GRID", "LIST" });
                propPackViewMode.setLanguageKey("crosstie.config.packManagerViewMode");
                String rawViewMode = propPackViewMode.getString();
                packManagerViewMode = "LIST".equalsIgnoreCase(rawViewMode) ? "LIST" : "GRID";

                Property propPackConfirmMode = config.get(SUB_FEAT_BUILDING, "packManagerConfirmMode",
                                "DESTRUCTIVE_ONLY",
                                "モデルパック管理 GUI の確認ダイアログ表示条件（DESTRUCTIVE_ONLY: 無効化・削除のみ / ALL: すべて確認 / NONE: 表示しない）。",
                                new String[] { "DESTRUCTIVE_ONLY", "ALL", "NONE" });
                propPackConfirmMode.setLanguageKey("crosstie.config.packManagerConfirmMode");
                packManagerConfirmMode = normalizePackManagerConfirmMode(propPackConfirmMode.getString());

                packUpdateServerCheckIntervalMinutes = getInt(SUB_FEAT_BUILDING, "packUpdateServerCheckIntervalMinutes",
                                360, 0, 10080,
                                "サーバー側でのモデルパック定期更新チェック間隔（分単位、既定: 360 = 6時間、0 で定期チェック無効）。");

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

                autoSaveIntervalTicks = getInt(SUB_PERF_MEMORY, "autoSaveIntervalTicks", 6000, 20, 72000,
                                "/save-on 有効時の自動保存周期（tick単位、20 tick = 1秒）。バニラ1.7.10は900(45秒)、既定6000(5分)。目安: 3600=3分 / 6000=5分 / 12000=10分 / 18000=15分。Hodgepodgeの同機能実装済みバージョン導入時はそちらを優先します。");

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

                isDHTrainRendererActivated = getBool(SUB_PERF_DH, "isDHTrainRendererActivated", true,
                                "Distant Horizons 遠景で RTM の列車・車両・設置物を全パス・車両 JS 対応で軽量描画します（既定: true）。");

                farLightBoostEnabled = getBool(SUB_PERF_DH, "farLightBoostEnabled", true,
                                "DH 遠景の前照灯・尾灯・信号現示を距離適応ビルボードグロウで視認性ブーストします。");

                farLightBoostNightOnly = getBool(SUB_PERF_DH, "farLightBoostNightOnly", false,
                                "遠方ライト視認性ブーストを夕方・夜間のみに限定します（false の場合は昼間も控えめに点灯確認できます）。");

                farLightBoostIntensity = getInt(SUB_PERF_DH, "farLightBoostIntensity", 100, 25, 200,
                                "遠方ライト視認性ブーストの発光強度（%、デフォルト: 100）。");

                farLightBoostMaxDist = getInt(SUB_PERF_DH, "farLightBoostMaxDist", 1536, 256, 4096,
                                "遠方ライト視認性ブーストの最大描画距離（ブロック単位、デフォルト: 1536）。");

                enableWebCtc121Optimization = getBool(SUB_PERF_TRAIN, "enableWebCtc121Optimization", true,
                                "WebCTC 1.2.1+（Kotlin刷新版）のレール・信号差分スナップショットおよび O(|positions|) 在線判定最適化を有効にします。");

                enableCachedModelVertexInterning = getBool(SUB_PERF_MODEL, "enableCachedModelVertexInterning", true,
                                "KaizPatchX キャッシュモデルのデシリアライズ時に同一頂点・法線・UV インスタンスを共有し、ヒープ消費量と GC 負荷を削減します。");

                enableScriptInitFastPath = getBool(SUB_PERF_MODEL, "enableScriptInitFastPath", true,
                                "モデル構造へ接触しない RTM 描画スクリプトの初期化時に不要なディープコピー・署名計算・共有モデル同期復元を省略します。");

                enableAngelicaBatchGuardFix = getBool(SUB_PERF_RENDERING, "enableAngelicaBatchGuardFix", true,
                                "Angelica 環境で冗長な enableLightmap / glTexEnvf による BatchStateGuard 早期バッチフラッシュを回避します。");

                enableLibspngTextureDecode = getBool(SUB_PERF_RENDERING, "enableLibspngTextureDecode", true,
                                "lwjgl3ify 環境で libspng を用いた RTM テクスチャの高速直接デコード＆ゼロコピー GL アップロードを有効にします。");

                enableCoarseToFineBogieSearch = getBool(SUB_PERF_TRAIN, "enableCoarseToFineBogieSearch", true,
                                "台車追従・レール探索の 2 段階探索（粗→密）およびゼロアロケーション化を有効にします。");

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

                // ---- GUI・cfg ファイル内のプロパティ表示順を関連項目連番で統一 ---- //
                applyPropertyOrder();
        }

        private static final java.util.Map<String, java.util.List<String>> CATEGORY_ITEM_ORDER = buildCategoryItemOrder();

        private static java.util.Map<String, java.util.List<String>> buildCategoryItemOrder() {
                java.util.Map<String, java.util.List<String>> map = new java.util.LinkedHashMap<>();

                map.put(Configuration.CATEGORY_GENERAL, Arrays.asList(
                                "enableNativeRenderGlobalDisplayLists",
                                "enableModUpdateChecker",
                                "modUpdateIncludePrereleases",
                                "enableDiagnostics",
                                "enableSoundDebug",
                                PROP_CONFIG_VERSION));

                map.put(CAT_FEATURES, Arrays.asList(
                                "building_ui",
                                "vehicle"));

                map.put(SUB_FEAT_BUILDING, Arrays.asList(
                                // 基本建築・WIP
                                "enableGlassConnectedTextures",
                                "enableCustomTitleScreen",
                                // ワイヤ操作 (B-1)
                                "enableWireFastRemove",
                                "wireUtilsMaxDistance",
                                // 配線可視化オーバーレイ (B-7)
                                "wiringOverlayMode",
                                "wiringOverlayThroughWalls",
                                "wiringOverlayMaxHops",
                                "wiringOverlayMaxNodes",
                                // レール情報 HUD (B-2)
                                "railInfoHudMode",
                                "railInfoHudGaugeMm",
                                // スポイト・空中右クリ選択 (B-6)
                                "enableObjectPipette",
                                "pipetteAllowSurvivalCopyToHeld",
                                "enableTextureItemAirSelect",
                                // モデル・看板 GUI (B-8 / B-9)
                                "enableModelGuiFavoritesAndHistory",
                                "modelGuiHistoryLimit",
                                "enableTextureGuiTooltip",
                                // リアルタイム DataMap (D-8)
                                "enableEnhancedDataMapEditor",
                                "dataMapRefreshIntervalTicks",
                                // リロード・ホットリロード (D-3 / D-6)
                                "preferDifferentialPackReload",
                                "enableSingleModelHotReload",
                                // モデルパック管理 (D-9)
                                "enablePackUpdateChecker",
                                "packUpdateNotifyOnJoin",
                                "packManagerAutoDiffReloadOnClose",
                                "packManagerViewMode",
                                "packManagerConfirmMode",
                                "packUpdateServerCheckIntervalMinutes",
                                // JS / モデルパック診断レポート (D-1)
                                "enableScriptCrashReport",
                                "scriptCrashReportChatNotify",
                                "scriptCrashReportShareScope",
                                "enableModelPackCrashReport",
                                "modelPackReportAutoOpenOnCrash",
                                "enableMissingTextureReport"));

                map.put(SUB_FEAT_VEHICLE, Arrays.asList(
                                "preventRainInVehicle",
                                "enableVehicleRollFollow",
                                "enableVehicleInteriorPlayerLight",
                                "vehicleInteriorPlayerLightLevel",
                                "enableTrainMinimalChunkLoader",
                                "enableSoundPreload",
                                "standingRoomEnabled"));

                map.put(CAT_PERFORMANCE, Arrays.asList(
                                "distant_horizons",
                                "rail",
                                "machine_object",
                                "train_signal",
                                "model_loading",
                                "rendering",
                                "server_memory"));

                map.put(SUB_PERF_DH, Arrays.asList(
                                "farProxyEnabled",
                                "farProxyRangeChunks",
                                "farProxyRenderRails",
                                "isDHTrainRendererActivated",
                                "farLightBoostEnabled",
                                "farLightBoostNightOnly",
                                "farLightBoostIntensity",
                                "farLightBoostMaxDist",
                                "farProxyDebugOverlay",
                                "farProxyDebugLogging"));

                map.put(SUB_PERF_RAIL, Arrays.asList(
                                "railTesrThrottleEnabled",
                                "railLodEnabled",
                                "railLodDistanceChunks",
                                "railLodHysteresisBlocks",
                                "railLodScriptBlacklist"));

                map.put(SUB_PERF_MACHINE, Arrays.asList(
                                "connectionCacheEnabled",
                                "installedObjectCullingEnabled",
                                "signboardGuiPagingEnabled",
                                "machineTesrCullingEnabled",
                                "machineSimplifiedLodChunks"));

                map.put(SUB_PERF_TRAIN, Arrays.asList(
                                "trainDistantCullingEnabled",
                                "enableCoarseToFineBogieSearch",
                                "decorativeWireOptimizationEnabled",
                                "detectorThrottlingEnabled",
                                "detectorThrottleInterval",
                                "enableWebCtc121Optimization"));

                map.put(SUB_PERF_MODEL, Arrays.asList(
                                "enableCachedModelVertexInterning",
                                "enableScriptInitFastPath"));

                map.put(SUB_PERF_RENDERING, Arrays.asList(
                                "enableAngelicaBatchGuardFix",
                                "enableLibspngTextureDecode"));

                map.put(SUB_PERF_MEMORY, Arrays.asList(
                                "enableServerMemoryOptimizer",
                                "dormantChunkCacheLimit",
                                "autoSaveIntervalTicks"));

                map.put(CAT_FIXES, Arrays.asList(
                                "angelica",
                                "optifine",
                                "rtm"));

                map.put(SUB_FIX_ANGELICA, Arrays.asList(
                                "fixAngelicaCloudRendering",
                                "fixAngelicaRebuildSync",
                                "fixAngelicaWaterRenderDistance"));

                map.put(SUB_FIX_OPTIFINE, Arrays.asList(
                                "fixOptiFineRailBrightness",
                                "fixOptiFineWireNormalize",
                                "fixOptiFineWireShadowPass"));

                map.put(SUB_FIX_RTM, Arrays.asList(
                                "disableSignalCulling",
                                "fixConnectedTrainClipping",
                                "fixRtmOccludedLighting"));

                return map;
        }

        private static void applyPropertyOrder() {
                for (java.util.Map.Entry<String, java.util.List<String>> entry : CATEGORY_ITEM_ORDER.entrySet()) {
                        String cat = entry.getKey();
                        if (config != null && config.hasCategory(cat)
                                        && !CAT_FEATURES.equals(cat)
                                        && !CAT_PERFORMANCE.equals(cat)
                                        && !CAT_FIXES.equals(cat)) {
                                config.getCategory(cat).setPropertyOrder(entry.getValue());
                        }
                }
        }

        /**
         * GUI 表示用に、指定カテゴリ（例: {@code "general"} / {@code "features.building_ui"}）の
         * 関連項目順リストを返す。未定義カテゴリは空リストを返す。
         */
        public static java.util.List<String> getOrderedItemNames(String qualifiedCategoryName) {
                java.util.List<String> list = CATEGORY_ITEM_ORDER.get(qualifiedCategoryName);
                return list != null ? list : java.util.Collections.emptyList();
        }

        /**
         * デフォルト値を全フィールドにセットする（エラーフォールバック用）。
         */
        private static void setDefaults() {
                enableNativeRenderGlobalDisplayLists = false;
                enableDiagnostics = false;
                enableSoundDebug = false;
                enableWireFastRemove = true;
                wireUtilsMaxDistance = 64;
                standingRoomEnabled = false;
                enableCustomTitleScreen = false;
                preventRainInVehicle = true;
                enableVehicleRollFollow = true;
                enableVehicleInteriorPlayerLight = true;
                vehicleInteriorPlayerLightLevel = 14;
                enableTrainMinimalChunkLoader = true;
                enableSoundPreload = true;
                enableGlassConnectedTextures = true;
                railInfoHudMode = net.suzumiya.crosstie.client.hud.RailInfoHudMode.CROWBAR;
                railInfoHudGaugeMm = 1067;
                enableScriptCrashReport = true;
                scriptCrashReportChatNotify = true;
                scriptCrashReportShareScope = "author_and_op";
                enableModelPackCrashReport = true;
                modelPackReportAutoOpenOnCrash = true;
                enableMissingTextureReport = true;
                enableEnhancedDataMapEditor = true;
                dataMapRefreshIntervalTicks = 4;
                enableModelGuiFavoritesAndHistory = true;
                modelGuiHistoryLimit = 30;
                enableTextureGuiTooltip = true;
                wiringOverlayMode = net.suzumiya.crosstie.electric.WiringOverlayMode.CROWBAR_OR_WIRE;
                wiringOverlayThroughWalls = true;
                wiringOverlayMaxHops = 32;
                wiringOverlayMaxNodes = 256;
                enableObjectPipette = true;
                pipetteAllowSurvivalCopyToHeld = true;
                enableTextureItemAirSelect = true;
                preferDifferentialPackReload = true;
                enableSingleModelHotReload = true;
                enablePackUpdateChecker = true;
                packUpdateNotifyOnJoin = true;
                packManagerAutoDiffReloadOnClose = true;
                packManagerViewMode = "GRID";
                packManagerConfirmMode = "DESTRUCTIVE_ONLY";
                packUpdateServerCheckIntervalMinutes = 360;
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
                autoSaveIntervalTicks = 6000;
                farProxyEnabled = true;
                farProxyRangeChunks = 128;
                farProxyDebugLogging = false;
        farProxyDebugOverlay = false;
                farProxyRenderRails = true;
                isDHTrainRendererActivated = true;
                farLightBoostEnabled = true;
                farLightBoostNightOnly = false;
                farLightBoostIntensity = 100;
                farLightBoostMaxDist = 1536;
                enableWebCtc121Optimization = true;
                enableCachedModelVertexInterning = true;
                enableScriptInitFastPath = true;
                enableAngelicaBatchGuardFix = true;
                enableLibspngTextureDecode = true;
                enableCoarseToFineBogieSearch = true;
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
         * D-9: モデルパック管理 GUI の表示モード ("GRID" / "LIST") を即時保存する。
         */
        public static void setPackManagerViewMode(String mode) {
                String normalized = "LIST".equalsIgnoreCase(mode) ? "LIST" : "GRID";
                packManagerViewMode = normalized;
                if (config != null) {
                        try {
                                Property p = config.get(SUB_FEAT_BUILDING, "packManagerViewMode", "GRID");
                                p.set(normalized);
                                config.save();
                        } catch (Exception e) {
                                LOGGER.warn("Failed to persist packManagerViewMode", e);
                        }
                }
        }

        public static String normalizePackManagerConfirmMode(String mode) {
                if ("ALL".equalsIgnoreCase(mode)) {
                        return "ALL";
                }
                if ("NONE".equalsIgnoreCase(mode)) {
                        return "NONE";
                }
                return "DESTRUCTIVE_ONLY";
        }

        /**
         * モデルパック管理 GUI の確認ダイアログ表示モード ("DESTRUCTIVE_ONLY" / "ALL" / "NONE") を即時保存する。
         */
        public static void setPackManagerConfirmMode(String mode) {
                String normalized = normalizePackManagerConfirmMode(mode);
                packManagerConfirmMode = normalized;
                if (config != null) {
                        try {
                                Property p = config.get(SUB_FEAT_BUILDING, "packManagerConfirmMode",
                                                "DESTRUCTIVE_ONLY");
                                p.set(normalized);
                                config.save();
                        } catch (Exception e) {
                                LOGGER.warn("Failed to persist packManagerConfirmMode", e);
                        }
                }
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
