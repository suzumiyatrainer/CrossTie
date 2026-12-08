# KaizPatchX関連 パフォーマンス最適化仕様書

## 1. 概要
KaizPatchX（RealTrainMod (RTM)、NGTLib、MCTE 等を含むパッケージ群）で重くなりやすい処理を根本から見直し、動作を軽くするためのパッチ群です。
列車・レール・架線・機械類が多い大規模ワールドでも、FPS（画面の滑らかさ）と TPS/MSPT（サーバーの処理余裕）を大きく改善します。

---

## 2. 列車（EntityTrainBase）および同期・音響処理の最適化

### 2.1 列車処理全体の最適化
- **対象ファイル**: `EntityTrainBaseOptimizationMixin.java`
- **問題の背景**: 
  RTMの列車エンティティは毎ティックごとに物理演算や各種ステータスのチェックを繰り返します。特にマルチプレイ等で多数の列車が設置されている場合、これらが累積してサーバーの処理時間（MSPT）を大幅に増加させ、サーバーラグを引き起こしていました。
- **最適化内容**: 
  列車のアップデート処理（`onUpdate` 内）において、不要な毎ティックの再計算（位置情報の変更がない場合の冗長な座標計算や無駄なオブジェクト作成）を間引き、ロジックを最適化しました。
- **結果**: 
  サーバー側での列車処理負荷が軽減され、多数の車両がワールドに存在する場合でもTPSの低下を防ぎます。

### 2.2 速度同期処理のパケット間引き
- **対象ファイル**: `EntityTrainBaseSpeedSyncMixin.java`
- **問題の背景**: 
  列車の正確な速度と位置を同期するため、サーバーとクライアント間で頻繁にパケットが送信されていました。しかし、速度に変化がない場合や、微小な変化しかない場合でも同期処理が走り続け、ネットワーク帯域とパケット処理スレッドを圧迫していました。
- **最適化内容**: 
  列車の速度変化がない場合や、閾値未満の極めて微細な変化しかない状況において、不要な速度同期パケットの送信をスキップするよう制御を加えました。
- **結果**: 
  ネットワークトラフィックが削減され、回線の細いマルチプレイ環境やサーバーのパケット送受信負荷が緩和されます。

### 2.3 車両トラッキング（VehicleTracker）の間引き
- **対象ファイル**: `VehicleTrackerThrottleMixin.java`, `VehicleTrackerEntryMixin.java`
- **問題の背景**: 
  バニラのEntityTrackerと同様に、RTMは独自の `VehicleTrackerEntry` を用いて、列車の詳細な移動情報を全クライアントに定期送信（`sendLocationToAllClients`）します。デフォルトの更新頻度では、クライアント側の描画に影響を及ぼさないレベルの極めて頻繁な位置パケットが送信されており、ネットワークトラフィックの主要な原因となっていました。
- **最適化内容**: 
  `VehicleTrackerEntry` のパケット送信頻度を `THROTTLED_UPDATE_FREQUENCY`（3 tickに1回）に強制的に間引く処理（スロットリング）を実装しました。
- **結果**: 
  ネットワーク負荷が大幅に軽減され、特にマルチプレイ時に列車が動くことで発生する回線ラグ（帯域の圧迫）が顕著に改善されます。

### 2.4 在線検知センサー（EntityTrainDetector）の更新間隔制御
- **対象ファイル**: `EntityTrainDetectorThrottleMixin.java`
- **問題の背景**:
  RTMの在線検知センサー（`EntityTrainDetector`）は毎Tick、レール下最大8マスのTileEntityをスキャンして列車の在線を判定します。センサーが多数設置された複雑な信号システムでは、この走査処理がサーバーのMSPT（Tick処理時間）を圧迫していました。
- **最適化内容**:
  スロットリングカウンター（`crosstie$tickCount`）を導入し、設定値（デフォルト: 4tick間隔）の倍数のTickのみ在線スキャンを実行するように制御します。最高速度320km/h（≒88.9m/s）の列車でも4tick間の移動距離は約1.4m（レール1ピッチ未満）であるため、検知精度への実質的な影響はありません。

> [!NOTE]
> 保安システムに直結する `EntityATC` はスロットリング対象外です。この最適化は在線検知センサーのみに適用されます。スロットリングは `CrossTieConfig` の `detectorThrottlingEnabled` / `detectorThrottleInterval` で制御可能です。

- **結果**:
  信号システムが複雑な大規模鉄道ネットワーク環境でのサーバー処理負荷（MSPT）が軽減されます。

### 2.5 サウンドパケット送信距離判定の高速化
- **対象ファイル**: `CommonProxySoundRangeOptimizationMixin.java`
- **問題の背景**:
  サーバー側で音響再生イベントが発生した際、ワールド内のすべてのプレイヤーに対して再生可能距離（聴取範囲）の距離計算を行い、範囲内のプレイヤーへ音響パケットをパケット送信していました。プレイヤー数や発音源が多いと、毎Tick高コストな距離二乗計算がプレイヤー数分繰り返し発生していました。
- **最適化内容**:
  音響パケット送信ロジック（`playSound` / `sendSoundPacket`）に割り込み、プレイヤーと発音源のチャンク距離による高速判定（AABBの事前フィルタリング）を挟み、明らかに範囲外のプレイヤーへの距離計算とパケット生成処理を即座にスキップしました。
- **結果**:
  マルチプレイサーバーにおいて、列車走行音や警笛等のパケット構築処理負荷（CPU時間）が激減します。

### 2.6 分岐レールのレッドストーン入力判定キャッシュ化・WebCTC 連携最適化
- **対象ファイル**: `PointRSCacheMixin.java`, `SwitchTypeOptimizationMixin.java`, `TileEntityLargeRailCoreWebCtcHookMixin.java`, `RailRouterTurningOptimizationMixin.java`
- **問題の背景**:
  RTMの分岐レール（Point）は、毎Tickおよび毎フレームの描画更新処理の中で `checkRSInput()` を複数回呼び出しており、分岐なし点（`RailDir.NONE`）に対しても不要なRSチェックが走っていました。また、`SwitchType#onUpdate` の `Arrays.stream` 生成や、WebCTC 併用時の毎 tick O(N²) 走査も負荷源となっていました。
- **最適化内容**:
  毎Tickの `onUpdate()` 先頭で1回だけRS入力状態を判定してキャッシュし、`RailDir.NONE` の不要チェックをスキップ。`SwitchType` の Stream を通常 `for` ループ化し、WebCTC フックもキャッシュ参照＋O(1) 判定へ最適化（分岐なし点への偶然の RS 入力による「永久転轍中」誤判定も防止）しました。
- **結果**:
  複雑な分岐を多数含む駅構内やヤード、WebCTC 導入環境でのサーバーTick負荷（MSPT）が大幅に軽減されます。

### 2.7 車両 UUID ルックアップ O(1) 化・静止車両/パーツ・音響・ネットワーク同期最適化
- **対象ファイル**: `VehicleUUIDIndex.java`, `WorldVehicleIndexMixin.java`, `EntityBogieUUIDLookupMixin.java`, `EntityVehiclePartUUIDLookupMixin.java`, `EntityVehiclePartOptimizationMixin.java`, `EntityTrainBaseTickOptimizationMixin.java`, `SoundUpdaterVehicleOptimizationMixin.java`, `PacketNBTRangeBroadcastMixin.java`
- **最適化内容**:
  - **車両 UUID の O(1) インデックス化**: `EntityBogie` / `EntityVehiclePart` が `loadedEntityList` を線形走査していた処理を、ワールド単位の O(1) マップ（`VehicleUUIDIndex`）参照へ置換。
  - **静止中の車両パーツ・列車 Tick 最適化**: 親車両が完全静止かつ非搭乗の座席等（`EntityVehiclePart`）の毎 tick 回転・座標再計算をスキップ。停車中のパンタグラフ高さ計算キャッシュおよび `updateBlockCollisionState()` の軽量化を実施。
  - **遠距離車両サウンド最適化**: `SoundUpdaterVehicle` で音域外の列車に対する毎 tick JS 実行とチャンネル占有を解消し、再接近時に正常再再生されるよう整理。
  - **PacketNBT 配信範囲の限定**: `PacketNBT#sendToClient` の全プレイヤー配信（`sendToAll`）を追跡・チャンク監視プレイヤーのみへ限定し、マルチプレイ帯域を削減。

---

## 3. レール・ポリゴン描画の最適化（LargeRail / Tessellate / PolygonRenderer）

### 3.1 レール・分岐レール描画リスト（DisplayList）および RailPartsRenderer の包括的最適化
- **対象ファイル**: `RenderLargeRailOptimizationMixin.java`, `RenderBlockLargeRailCacheMixin.java`, `RailPartsRendererMixin.java`, `RailPartsRendererScriptGuardMixin.java`, `TileEntityLargeRailCoreSwitchDisplayListMixin.java`, `PartsRendererBindTextureHookMixin.java`, `CrossTieRailCompileTextureHook.java`
- **最適化内容**:
  - `RenderLargeRail`: 遠距離点滅や影分離の原因となる時間間引きを廃止し、距離カリング＋シャドウパス距離カリング分離へ整理。
  - `RenderBlockLargeRail`: チャンク再構築ごとの 4 頂点×128 分割ベジェ探索を、スレッドセーフ不変キャッシュ経由へ切替。
  - `RailPartsRenderer`: `createMatrix` の 4×4 行列直接展開＋`ThreadLocal<FloatBuffer>` 再利用、`getRailBrightness`/`getBrightness` の 10 tick 座標キャッシュ、`isSwitchRail` の `instanceof` O(1) 判定化、未ロードチャンク時の `createRailGeometry` 暴走抑制（20フレーム間隔）、空の `renderRailDynamic` スキップおよびカスタムスクリプトでの毎フレーム再コンパイルループ修正を実装。
  - 静止中の分岐レール動的パーツを DisplayList キャッシュ化し、`bindTexture` を DisplayList 外側へ分離して OptiFine シェーダーの法線/スペキュラテクスチャ破損を防止。
- **結果**:
  複雑な配線や外部レールパック（`hi03` 等）が密集する駅・車両基地周辺での描画負荷が劇的に低下し、FPSが大幅に向上します。

### 3.2 頂点計算（Tessellate）・ベジェ曲線・レールリスト生成の最適化
- **対象ファイル**: `RailTessellateOptimizationMixin.java`, `BezierCurveOptimizationMixin.java`, `RailMapCreateListOptimizationMixin.java`, `NGTMathOptimizationMixin.java`
- **最適化内容**:
  - `tessellateParts` のホットループにおける冗長判定・明るさ更新を削減。
  - `BezierCurve#getNearlestPoint` の全点線形スキャンをゼロアロケーションの 2 段階ハイブリッド探索（粗グリッド上位 2 候補＋局所精密走査）へ最適化。
  - `RailMap#createRailList` の O(N²) 重複探索を `HashMap<Long, Integer>` で O(N) 化。
  - `NGTMath#pow` / `compare` から `IntStream` アロケーションを排除。

### 3.3 GLHelper リーク根治・GL ステート切替削減・Tessellator 修正・有限 AABB カリング
- **対象ファイル**: `GLHelperCleanupMixin.java`, `GLHelperCleanupHandler.java`, `CrossTieShadeModelTracker.java`, `ModelObjectShadeModelMixin.java`, `PartsShadeModelMixin.java`, `PartsRendererShadeModelMixin.java`, `NGTTessellatorDrawVertexArrayFixMixin.java`, `NGTRenderHelperDoorFilterMixin.java`, `AabbCacheHelper.java`, `TileEntityPlaceableAabbMixin.java`, `TileEntityMachineBaseAabbMixin.java`, `TileEntityFlagAabbMixin.java`, `TileEntityOrnamentAabbMixin.java`
- **最適化内容**:
  - **GLHelper 根治**: `activeGLLists` を `IdentityHashMap` ベース `Set` で O(1) 化し、フレーム末の分散解放（最大 64 件/フレーム）・ワールドアンロード時全件解放・OptiFine シェーダー切替連動リセットにより DisplayList リーク・Use-After-Free・二重解放を防止。
  - **ShadeModel 切替削減**: `ModelObject.render()` スコープ内の冗長な `glShadeModel(GL_SMOOTH / GL_FLAT)` 切替を 2N 回 → 2 回へ削減。
  - **NGTTessellator バッファ再確保タイポ修正**: `drawVertexArray()` の `rawBufferSize << 3` → `>> 3` を修正し、毎回の配列再確保スラッシングを根治。
  - **有限 AABB キャッシュ（Arvo 法）**: `INFINITE_EXTENT_AABB` を廃止し、回転・オフセット・安全マージンを考慮した 0 アロケーション有限 AABB キャッシュを機械・旗・装飾・配置可能 TileEntity へ適用。

### 3.4 機械類全般（RenderMachine）の距離描画制御と 256m 以遠の超軽量簡略描画
- **対象ファイル**: `RenderMachineCullingMixin.java`, `DistantMachineSimpleRenderer.java`, `CrossTieRenderFrameTracker.java`
- **最適化内容**:
  プレイヤーからの距離と描画パスに応じて、機械類全般の描画を段階的に最適化します（設定 `machineTesrCullingEnabled` でオン/オフ可能）。
  1. **シャドウパス**: 96m 超で影描画をスキップ。
  2. **16 チャンク（256m）超のメインパス**: TileEntity 内部の変数・状態・Tick は一切維持したまま、pass 1（半透明/発光）をスキップし、pass 0 を JS スクリプト・パーツ分割・アニメーションをバイパスした共有 1-VBO 静的 DisplayList（1 回の `glCallList`）で描画。
  3. **最大描画距離より外側**: 描画のみスキップ。
- **結果**:
  駅構内や市街地に機械類が大量配置されていても、遠景の見た目を保ちつつ FPS を大きく引き上げます。

### 3.5 信号機・ペイント・旗・車両・アイテム・降水遮蔽の描画最適化
- **対象ファイル**: `BasicSignalPartsRendererOptimizationMixin.java`, `RenderPaintOptimizationMixin.java`, `TileEntityPaintDisplayListMixin.java`, `RenderFlagOptimizationMixin.java`, `BasicVehiclePartsRendererOptimizationMixin.java`, `RenderVehicleBaseOptimizationMixin.java`, `RenderItemWithModelCacheMixin.java`, `PartsRendererOptimizationMixin.java`, `VehicleModelHeightMap.java`, `VehicleWeatherManager.java`
- **最適化内容**:
  - **信号機**: DisplayList 未使用イミディエイト描画および毎フレームの Stream 生成を廃止し、`init()` 時に DisplayList 登録。
  - **ペイント**: 2D Greedy Meshing（矩形結合）＋DisplayList キャッシュにより、最大 1,536 ピクセルを数十頂点の 1 draw call へ圧縮。
  - **各種 Stream 排除・リーク修正**: 旗・車両パーツ・方向幕・アイテムモデルの Stream / 正規表現分割を排除し、`PartsRenderer.hittedParts` を `WeakHashMap` 化して強参照リークを修正。
  - **車両降水遮蔽の超軽量化**: 1 tick に 1 回の近傍走査＋再利用キャッシュで GC ゼロ化し、停車中は Angelica Instanced Weather VBO 再構築をゼロに抑制。電車（`EntityTrainBase`）の判定範囲を中心から幅 `±1.5m`・前後 `±(trainDistance + 0.25m)`・台車最下部から高さ `4.0m` に絞り込み、Angelica / バニラ（SRGフォールバック）双方の雨・雪および雨粒パーティクルを遮蔽（雨音は遮蔽せず通常通り再生）。

---

## 4. 架線・電柱の処理および電力網の最適化

### 4.1 電線・架線・桁橋の 1-VBO DisplayList キャッシュと接続キャッシュ
- **対象ファイル**: `WireDisplayListCache.java`, `TileEntityEWDisplayListCleanupMixin.java`, `RenderElectricalWiringOptimizationMixin.java`, `BlockLinePoleConnectionCacheMixin.java`, `WireManagerMixin.java`
- **最適化内容**:
  - 非スクリプト架線・桁橋（`WirePartsRenderer`）の各セグメント変換・ワールド明るさを CPU 側で頂点属性に焼き込み、1 本 1 単一 VBO / DisplayList としてキャッシュ描画（`bindTexture` は DisplayList 外側に維持し OptiFine シェーダーとも完全互換）。
  - 電柱の隣接接続判定の 1-tick キャッシュおよび `WireManager#getWireY` のプリミティブ `long` オープンアドレッシングテーブル＋空チャンクネガティブキャッシュにより、ホットパスのアロケーションをゼロ化。
- **結果**:
  電線を多数設置した大都市や鉄道網沿いでの FPS・TPS 低下が大幅に緩和されます。

### 4.2 お飾り架線（Decorative Wiring）の処理スキップ
- **対象ファイル**: `ElectricalWiringDecorativeMixin.java`
- **問題の背景**: 
  RTMの電線システムは、信号や電力を伝えるための伝達ネットワーク（シグナル伝達処理 `propagateSignal()`）を内部に持っています。しかし、ユーザーが「見た目（装飾）」のためだけに電線を引いた場合であっても、電線の更新時にネットワーク全体の在線や接続を追跡する高負荷な再帰処理（BFS/幅優先探索）が走ってしまい、サーバーのMSPT（Tick処理時間）を圧迫していました。
- **最適化内容**: 
  シグナルの発信起点から接続を追跡し、電力網（DIRECT接続＝電源や信号機器などへの直接接続）が1件も存在しないサブネットを「お飾り（装飾専用）架線」と自動判別するアルゴリズムを導入しました。お飾りと判定された架線は、重い `propagateSignal()` 処理から完全に除外（早期リターン）されます。
  判定結果は `WeakHashMap`（GCフレンドリーな自動解放マップ）で保持され、接続が切れたり変更されたりした瞬間にのみキャッシュを自動クリアして安全性を担保します。
- **結果**: 
  電飾や架線柱の配線など、動作しない「見た目だけ」の電線がワールドに大量に引かれていても、サーバー負荷（MSPT）がほとんど上昇しなくなります。

### 4.3 各種 TileEntity の不要 Tick 更新（updateEntity / canUpdate）廃止と最適化
- **対象ファイル**: `TileEntityInsulatorOptimizationMixin.java`, `TileEntityPoleOptimizationMixin.java`, `TileEntityLargeRailBaseOptimizationMixin.java`, `TileEntityOrnamentOptimizationMixin.java`, `TileEntityPaintOptimizationMixin.java`, `TileEntitySignBoardOptimizationMixin.java`, `TileEntitySignalConverterOptimizationMixin.java`, `TileEntitySCWirelessOptimizationMixin.java`, `TileEntityMachineUpdateOptimizationMixin.java`, `TileEntityMovingMachineOptimizationMixin.java`
- **最適化内容**:
  - 碍子・架線柱・ダミーレール・装飾ブロック・ペイント・非 Wireless 信号変換器の毎 tick 空回しを廃止（`canUpdate() = false` 等）。
  - 通常看板（`TileEntitySignBoard`）やサーバー側スクリプト無しの機械（`TileEntityMachineBase`）の不要な毎 tick 更新をスキップ。
  - `TileEntitySC_Wireless` の `ADAPTER_MAP` 永続メモリリーク修正および `forceChunk` の状態変化時限定化、`TileEntityMovingMachine` の 1,677 万ブロック走査・`IntStream`・`sendToAll` を最適化。
- **結果**:
  大規模な鉄道施設・建築物を配置しても、サーバーの Tick 負荷（MSPT）とメモリ消費が大幅に削減されます。

### 4.4 架線TileEntityのTick/描画更新スロットリング
- **対象ファイル**: `TileEntityEWThrottleMixin.java`, `TileEntityEWUpdateOptimizationMixin.java`, `TileEntityEWConnectionMixin.java`
- **問題の背景**:
  電線TileEntity（`TileEntityElectricalWiring`）は周囲のノード接続や信号更新のために定期的な処理を行いますが、全架線が毎Tick一斉に計算を行うとサーバー負荷が集中していました。
- **最適化内容**:
  架線TileEntityのTick更新頻度をスロットリング制御し、接続変更や信号入力のない架線の不要な再計算・再描画更新を遅延・スキップするように改修しました。
- **結果**:
  大規模な架線網が存在する環境でのサーバーTick負荷およびネットワーク同期パケットが大幅に削減されます。

---

## 5. MCTE・レールマップ・データのキャッシュ化およびシリアライズ最適化

### 5.1 MCTE 大規模ブロック置換時（WorldSetBlock）の Diff 判定およびミニチュア描画最適化
- **対象ファイル**: `McteWorldSetBlockDiffMixin.java`, `RenderMiniatureOptimizationMixin.java`, `TileEntityMiniatureOptimizationMixin.java`, `NGTRendererOptimizationMixin.java`
- **最適化内容**:
  - **大規模置換 Diff 判定**: MCTE が `setBlock` を呼ぶ直前に変更前後のブロック ID・メタデータ一致を判定し、同一なら更新処理を即座にスキップしてフリーズ時間を劇的に短縮。
  - **ミニチュア描画最適化**: 空 pass・空 TE/Entity 描画のスキップ、pass 別 dirty 管理、全 offset / rotation / attachSide 対応の有限 AABB キャッシュを導入。

### 5.2 レールマップ計算のキャッシュ化
- **対象ファイル**: `RailMapCustomCacheMixin.java`
- **問題の背景**: 
  列車の台車位置や車体傾斜を計算するため、RTMはレールの敷設形状データを持つ `RailMapCustom` に頻繁にアクセスし、レールの全長・任意のインデックスにおける3D座標・高さ・回転（Yaw/Pitch/Roll）を取得します。この計算は極めてホットな（高頻度に実行される）パスであり、内部で非常に高コストな算術関数が動くため、列車の走行中に顕著なCPU負荷を引き起こしていました。
- **最適化内容**: 
  `RailMapCustom` の各種 getter（`getLength`, `getRailPos`, `getRailHeight`, `getRailYaw`, `getRailPitch`, `getRailRoll`）に包括的なキャッシュを適用しました。
  キャッシュの有効期限はグローバルな「Tickエポック（`crosstie$tickEpoch`）」によって管理されており、毎Tick自動的にクリアされます。これにより、同一Tick内での重複する高コスト計算は、2回目以降O(1)のキャッシュ参照へと置き換わります。
- **結果**: 
  多数の列車が走行している時のCPU負荷（特にメインスレッド）が劇的に削減され、移動時のカクつき（マイクロスタッター）が解消されます。

### 5.3 DataMap / DataEntry シリアライズ高速化および同期パケット間引き
- **対象ファイル**: `DataMapMixin.java`, `PacketDataMapMixin.java`, `DataMapSyncContext.java`, `DataEntryMixin.java`
- **最適化内容**:
  - `DataMap` / `DataEntry` のルックアップ・シリアライズ時の不要な中間オブジェクト生成を排除。
  - 「最後にネットワーク送受信された値」を別管理することで、`flag=0`（ローカル書き込み）直後の `flag=1`（同期要求）でパケットが誤キャンセルされる同期ズレを防止しつつ、同一値の冗長な同期パケット送信を安全に間引き。

---

## 6. JavaScript実行環境およびGUIの最適化

### 6.1 JavaScript実行エンジン（ScriptUtil）の超高速キャッシュと Proxy 廃止
- **対象ファイル**: `ScriptUtilInvocableCacheMixin.java`, `CrossTieScriptEngineWrapper.java`, `AngelicaScriptTransformCacheMixin.java`, `ModelPackManagerScriptRedirectMixin.java`
- **問題の背景**: 
  RTMのカスタムモデル等の多くは JavaScript（Nashorn）による動的制御が記述されています。しかし、NGTLibの `ScriptUtil` は呼び出しごとに重い `ScriptEngineManager.getEngineByName("JavaScript")` によるサービスローダー走査や、`Invocable` へのキャスト、スクリプト解析を行っており、これがモデル描画時の重大なCPUボトルネックとなっていました。
- **最適化内容**: 
  - `ScriptEngineFactory`（`NashornScriptEngineFactory`）のインスタンス生成結果および `-doe --language=es6` オプション指定のエンジンを静的キャッシュ。
  - 動的 `java.lang.reflect.Proxy` を廃止した具象ラッパー（`CrossTieScriptEngineWrapper`）へ移行し、JIT インライン化と未定義関数名の負キャッシュ（`eval`/`put`/`setBindings` 時に自動無効化）を実現。
  - `AngelicaScriptTransformCacheMixin` & `ModelPackManagerScriptRedirectMixin` と連携し、Angelica環境での生 OpenGL 命令の `GLStateManager` への書き換え結果を LRU キャッシュで高速返却。
- **結果**: 
  JavaScript制御のカスタム車両やギミック付きモデルが多数設置されているエリアでの描画処理速度が飛躍的に向上します。

### 6.2 サインボード・テクスチャGUI (GuiSelectTexture) の仮想スクロール化
- **対象ファイル**: `GuiSelectTexturePagingMixin.java`
- **問題の背景**: 
  RTMのサインボード（駅名標・看板）やテクスチャ選択GUI（`GuiSelectTexture`）の元実装は、起動時に全テクスチャ数分のボタンを一気に生成して `buttonList` に追加していました。そのため、数百〜数千枚のサインボードテクスチャを収録した大規模モデルパック環境では、GUI を開いた瞬間にゲームが数秒〜数十秒間完全にフリーズ（応答なし）していました。
- **最適化内容**: 
  `initGui()` を `@Overwrite` で置換し、画面の縦横サイズから算出される表示可能行数（`vCount`）分のみボタンを動的生成・再利用する「仮想スクロール（Virtual Scroll / Paging）」方式へ刷新しました。起動コストを $O(\text{全件数})$ から $O(\text{画面表示行数})$ へと削減しました。
- **結果**: 
  数千枚のテクスチャが登録されている環境であっても、サインボード選択GUIがフリーズすることなく瞬時に開くようになります。

