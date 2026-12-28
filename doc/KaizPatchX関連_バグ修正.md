# KaizPatchX関連 バグ修正仕様書

## 1. 概要
KaizPatchX（RealTrainMod (RTM)、NGTLib、MCTE 等を含むパッケージ群）において、特定の条件下で発生する描画の崩れ・同期ズレ・クラッシュなどの不具合を修正するパッチ群です。
それぞれの不具合について「なぜ起きていたのか」「どう直したのか」「導入するとどう良くなるのか」をまとめています。

---

## 2. エンティティ・システム関連のバグ修正

### 2.1 クライアント側列車移動の平滑化および補間バグの自己相殺修正（※廃止・削除済み）

> [!NOTE]
> 関連実装（`EntityTrainClientSmoothingMixin.java`）は無効化・削除済みです。以下は過去の仕様記録です。

- **問題の背景**:
  マルチプレイサーバーにおいて、他のプレイヤーが運転している列車や自動運転中の列車は、サーバーから送られてくる位置更新パケットの間隔（通常20tickに数回）の都合上、ガクガクとコマ送りのように動いて見えていました。
  これに対してクライアント側で滑らかに移動を補間（Lerp / 線形補間）する処理を入れようと試みたものの、補間処理が正常に働かず、列車がカクついたままでした。
- **バグの根本原因**:
  位置補間処理の中で、電車の現在位置を徐々に目標座標に近づけるために `setPositionAndRotation` メソッドを呼び出しますが、このメソッドを呼んだ瞬間に「サーバーから目標値が送られてきた時」に動く目標値記録用のフック（`@Inject(at=RETURN)`）が再帰的に動いてしまっていました。
  結果として、**「補間中の中間座標（まだ目標に達していない位置）」が「次の最終目標値」として即座に上書きされてしまう現象**が発生し、補間処理が自己相殺（自己破壊）していました。
- **修正内容**:
  Mixin内部に補間適用中を示すフラグ（`crosstie$isApplyingSmooth`）を新設しました。
  補間処理として `setPositionAndRotation` を呼び出す間はこのフラグを `true` にし、その間に発生した目標値記録処理（`recordTarget`）を完全にスキップして再帰ループを遮断しました。
- **結果**:
  自己相殺バグが解消され、クライアント側での線形補間（Lerp）が正しく働くようになり、マルチプレイ時の列車の移動や旋回が非常に滑らかに描画されるようになります。

### 2.2 サウンドAPI競合によるエラーとメモリリークの修正

- **対象ファイル**: `MixinSoundAPIEntityTrainBase.java`
- **問題の背景**:
  列車の走行音、ブレーキ音、警笛（汽笛）などが正しく再生されなかったり、長時間プレイしているとゲームの動作が著しく重くなり、最終的にメモリ不足（Out Of Memory）でクラッシュすることがありました。
- **バグの根本原因**:
  RTMは列車の音響処理にSoundAPIを使用していますが、列車のエンティティがデスポーン（消滅）した際や、チャンクがアンロードされた際に、作成された音響インスタンスの破棄命令が適切にSoundAPI側に伝わっていませんでした。これにより、サーバー/クライアント上に解放されないオーディオソースが残り続け、メモリリークと再生チャンネルの枯渇を招いていました。
- **修正内容**:
  列車エンティティの廃棄処理（`setDead` や `onChunkUnload` 等）にフックし、関連付けられているSoundAPIの全再生チャンネルとオーディオリソースを即座かつ安全にクローズ・解放する処理を追加しました。
- **結果**:
  電車の音が出なくなるバグが解決し、長時間のプレイでもオーディオ関連のメモリリークが発生しなくなります。

### 2.3 KaizPatch モデルロード時の安全フォールバック
- **対象ファイル**: `ModelLoaderKtFallbackMixin.java`
- **問題の背景**:
  KaizPatch を適用した環境において、破損したモデルファイルや予期せぬフォーマットのモデルパックを読み込む際、`CachedPolygonModel.createCachedModel` メソッド内で例外が発生してゲーム起動時やモデル読み込み時にクラッシュする問題がありました。
- **修正内容**:
  `ModelLoaderKt.loadModel` 内の `createCachedModel` 呼び出しを `@Redirect` でキャッチし、例外発生時にはスタックトレースをログに出力した上で、ロード済みの元の `PolygonModel` へ安全にフォールバックさせる処理を追加しました。
- **結果**:
  一部のモデルデータの読み込みに問題が発生した場合でもゲーム全体のクラッシュを回避し、安全に継続動作させることができます。

### 2.4 MCTE等による特殊ブロック一括破壊時のクラッシュ修正
- **対象ファイル**: `BlockLargeRailBaseBreakBlockMixin.java`, `BlockElectricalWiringBreakBlockMixin.java`
- **問題の背景**:
  MCTEの範囲編集などで、レール（LargeRail）や電線（ElectricalWiring）が置かれている領域を一括で削除・置換した際、TileEntityがすでに消失している状態でブロック破壊処理（`breakBlock`）が呼び出され、`NullPointerException` が発生してサーバーがクラッシュする問題がありました。
- **修正内容**:
  ブロック破壊処理の開始時にTileEntityの存在と型を安全にチェックし、不正な状態（Null等）の場合は残りの処理を安全にスキップするガードロジックを追加しました。
- **結果**:
  MCTEなどの外部ツールでレールや電線を含む領域を一括消去・編集しても、クラッシュすることなく安全に処理が完了するようになります。

### 2.5 連結車両走行時のめり込み防止
- **対象ファイル**: `VehicleTrackerSyncPhaseMixin.java`, `PacketVehicleMovementSyncMixin.java`, `ConnectedTrainSyncHandler.java`, `EntityVehicleBaseSyncInterpMixin.java`
- **問題の背景**:
  複数両をつないだ連結列車が高速で走行すると、前後の車両同士が一瞬めり込んだり車間が詰まったりすることがありました。これは、①サーバー側で車両ごとに位置パケットを送るタイミングがバラバラであること、②クライアント側で通信スレッドから直接座標を書き換えるため同一フレーム内で一部車両だけ位置が更新されてしまうこと、③通信の揺らぎでパケットが1〜2tick遅れるとその車両だけ一瞬止まってしまうこと、の3点が原因でした。
- **修正内容**:
  設定 `fixConnectedTrainClipping` が有効なとき、以下の3段階で同期を整えます。
  1. **サーバー送信タイミングの統一**: 各車両の送信カウンタをワールド共通の経過時間に揃え、同じ編成の車両が同じタイミングで位置パケットを送るようにします。
  2. **クライアント側の一括適用**: 受信した位置パケットをいったんキューに溜め、メインスレッドの Tick 開始時に編成全体へ一括反映します。
  3. **パケット遅延時の外挿ガード**: 走行中に一時的にパケットが遅れても最大 2 tick まで直前の移動速度で滑らかに補間し、急停止によるめり込みを抑えます。
- **結果**:
  高速走行中の連結車両でも車間が安定し、前後の車両がめり込む現象が大きく軽減されます。

### 2.6 編成（Formation）同期欠損の自動修復とワールド切替時のクリーンアップ
- **対象ファイル**: `FormationSyncHelper.java`, `FormationBoundaryMixin.java`, `EntityTrainBaseFormationSafeMixin.java`, `ContainerTrainControlPanelFormationSyncMixin.java`, `GuiTrainControlPanelFormationSyncMixin.java`, `RTMEventHandlerMixin.java`
- **問題の背景**:
  マルチプレイでのログイン直後や遠方から列車に近づいたとき、編成情報パケット（`PacketFormation`）が車両エンティティの出現より先に届いてしまい、クライアント側で「連結されているのに1両だけと認識される」「車両管理GUIの編成タブが欠ける」といった現象が起きていました。また、別ワールドへ入り直した際に前のワールドの編成データが残って不整合を起こすこともありました。
- **修正内容**:
  - 車両より先に届いた編成情報を `FormationSyncHelper` で一時保持し、車両が出現したタイミングや参照時に自動で編成リンクを復元（Self-Healing）します。
  - プレイヤーが列車の視界に入ったときや、車両管理GUIを開いた・編成タブへ切り替えたときに、サーバーから最新の編成情報を再送し、GUIのボタン一覧もリアルタイムに再構築します。
  - ワールド接続・アンロード・ロード時に古い編成キャッシュを確実にクリアします。
- **結果**:
  長編成の列車に近づいたときや管理GUIを開いたときでも、連結状態が欠けずに正しく表示されるようになります。

### 2.7 乗車中列車のレール破壊時に発生する台車エラーログ NPE クラッシュの修正
- **対象ファイル**: `EntityBogieErrorLogNullMixin.java`
- **問題の背景**:
  プレイヤーが乗車している列車の足元のレールを破壊した際、台車（`EntityBogie`）が参照する列車（`getTrain()`）が `null` になった状態でエラー通知処理（`errorLog()`）が呼ばれ、`NullPointerException` でサーバーがクラッシュすることがありました。
- **修正内容**:
  `errorLog()` の先頭で `getTrain() == null` をチェックし、通知対象が存在しない場合は何もせず安全に終了するようにしました。
- **結果**:
  乗車中の列車があるレールを誤って破壊しても、サーバーがクラッシュしなくなります。

### 2.8 専用サーバー（Dedicated Server）でのクライアント専用クラス参照クラッシュ修正
- **対象ファイル**: `TileEntityLargeRailCoreSwitchDisplayListMixin.java`, `TileEntityOrnamentAabbMixin.java`, `TileEntityPaintDisplayListMixin.java`, `BlockExSlabGlassMixin.java`, `BlockExStairsGlassMixin.java`, `CrossTieMixinPlugin.java`
- **問題の背景**:
  DisplayList や `getRenderBoundingBox()` 等のクライアント専用要素を共通 TileEntity Mixin 内に混在させていた場合、専用サーバー環境で `@SideOnly(Side.CLIENT)` クラス／メソッドを参照して起動・実行時クラッシュが発生する恐れがありました。
- **修正内容**:
  クライアント専用の DisplayList・AABB キャッシュ Mixin をそれぞれ専用クラスへ分離し、`CrossTieMixinPlugin` で `isClient` 条件を厳格化するとともに、`BlockExSlabGlassMixin` / `BlockExStairsGlassMixin` にも `@SideOnly(Side.CLIENT)` を明示しました。
- **結果**:
  専用サーバー（マルチプレイサーバー）でも安全に起動・安定動作します。

---

## 3. 描画・レンダリング関連のバグ修正

### 3.1 カリング（描画省略判定）の誤作動によるオブジェクト消失バグ修正

- **対象ファイル**: `TileEntitySignalNoCullingMixin.java`, `TileEntityCrossingGateNoCullingMixin.java`, `RenderEntityInstalledObjectCullingMixin.java`
- **問題の背景**:
  RTMで設置した信号機、踏切の遮断機、および設置物（InstalledObject）に近づいたり、プレイヤーが視点を左右に振ったりした際、オブジェクトが画面の端（あるいは特定の角度）に入った瞬間に不自然にパッと消えてしまう（カリングされる）バグがありました。
- **バグの根本原因**:
  MinecraftおよびRTMは描画負荷を抑えるために視界外のオブジェクトを描画しない「カリング」を行います。しかし、信号機の高いアームや踏切の長い遮断棒、複雑なInstalledObjectの3Dモデルは、システム上のバウンディングボックス（描画可否を判定するための見えない箱）のサイズ計算が実際のモデルサイズと一致しておらず、極めて小さく設定されていました。そのため、本体が画面内にあっても「描画境界の外にある」と誤判定されていました。
- **修正内容**:
  - 対象のTileEntityおよびエンティティのバウンディングボックスの拡張・再計算を適切に行うようにフックを記述しました。
  - 特に誤判定が発生しやすい信号機・踏切に関しては、カリング判定を強制的に無効化（常に描画対象とする）し、描画パイプラインへ確実にモデルデータを送るように介入しました。
- **結果**:
  視点を動かした際に信号機や踏切が不自然に消えたり点滅したりする描画崩れが完全に解消されます。

### 3.2 車両モデル描画時の行列（Matrix）バグ修正

- **対象ファイル**: `RtmPartsMatrixPushMixin.java`, `BasicVehiclePartsRendererMixin.java`
- **問題の背景**:
  一部の車両追加パックや、ドアの開閉・パンタグラフの昇降といった可動パーツを持つモデルを描画する際、パーツの表示位置が大幅にずれたり、ゲームが突然クラッシュ（OpenGLの「Stack Overflow / Underflow」エラー）したりする現象が発生していました。
- **バグの根本原因**:
  RTMの車両パーツレンダラーにおいて、3D空間の位置や回転を設定するためのOpenGL行列スタック処理（`glPushMatrix()` と `glPopMatrix()`）の数が一致していませんでした。ある描画パスで行列をプッシュしたものの、条件分岐によってポップされないまま処理が終了する、あるいはその逆が発生し、OpenGLの行列状態が崩壊していました。
- **修正内容**:
  車両パーツの描画（Render）ライフサイクルを Mixin で追跡し、パーツ描画の開始時と終了時において、行列スタックの整合性が確実に保たれる（必ずプッシュとポップが対になる）ように補正コードを注入しました。
- **結果**:
  可動パーツや複雑なサブパーツを多数持つ車両パックでも、パーツ位置が狂うことなく、またOpenGLエラーによるクラッシュを引き起こさずに安全に描画できるようになります。

### 3.3 1.12.2規格マーカーにおける描画近代化MOD・シェーダー環境互換パッチ（Angelica & OptiFine）

**詳しくはこちら** → [マーカー描画不良問題の修正](/doc/各修正の概要/RTM-NGTLib/マーカー描画不良問題の修正.md)

- **対象ファイル**: `GLHelperSelectBypassMixin.java`, `RenderMarkerBlock1122MathPickingMixin.java`, `RenderMarkerBlockBaseMixin.java`, `InternalGUIMathPickingMixin.java`, `MarkerRenderState.java`, `ActionPartsLoadNameMixin.java`, `NGTTessellatorSelectModeFixMixin.java`
- **問題の背景**:
  近代化・高速化MODである **Angelica（GLSMによる描画近代化）** や、**OptiFine + シェーダーパック（Shaders）** 有効環境下において、1.12.2マニフェストマーカーのアンカー線（調整用の矢印）や距離の十字マーク、立方体グリッド（GRID）が完全に消滅して見えなくなるバグが発生していました。また、文字・GUIが画面を覆うほど超巨大化して表示が崩れるバグや、クリック判定（ピッキング）が一切機能しなくなるバグが併発していました。
- **バグの根本原因**:
  1. **判定消失・巨大化**: マウス判定に使用される OpenGL レガシー機能の `GL_SELECT`（選択モード）が、GLSMやシェーダーの描画最適化（FBO）と致命的に競合し、ヒット判定が常に `0` になる上、プロジェクション行列（`GL_PROJECTION`）の復帰に失敗して状態を破壊し、文字等の超巨大化を引き起こしていました。
  2. **線・マークの消滅**: テクスチャを無効化した状態での描画（`glDisable(GL_TEXTURE_2D)`）を行うと、シェーダーやGLSMによって描画情報（アンカー線やグリッド、距離十字など）が「不要なジオメトリ」としてFBOの書き込みから完全に破棄（discard）されてしまっていました。
  3. **GUIの透明度崩れ・ボタンの境界消滅**: 背景と文字で描画パス（テクスチャ有効無効、および使用するテッセレータ）が乖離したことでシェーダー上の前後関係が反転し、さらにボタン描画の内部で `glDisable` が走り以降のボタンが消滅していました。
- **修正内容**:
  1. **GL_SELECTの完全無効化と数学的ピッキングへの移行**:
     * `GLHelperSelectBypassMixin` にて、問題を引き起こす `GL_SELECT` のピッキング処理自体をバイパス（No-op化）して行列破壊を根底から防止。
     * 代わりに、`gluProject` を用いて3D空間のアンカー線やGUIボタンの座標を2Dスクリーン座標に投影し、画面中央（照準）との距離・交差から数学的判定を行うロジックに置き換え、操作性を完全復旧。
  2. **動的1x1白色テクスチャによる G-Buffer 破棄の回避**:
     * 状態管理クラス `MarkerRenderState` を新設し、1x1ピクセルのダミー白色テクスチャを動的に一度だけ生成。
     * アンカー線（`RenderMarkerBlock1122MathPickingMixin`）、距離マークとグリッド（`RenderMarkerBlockBaseMixin`）、GUI背景と各ボタン（`InternalGUIMathPickingMixin`）の描画時に、テクスチャを無効化せず、代わりにこの白色テクスチャを一時的にバインドして Tessellator 経由のパスで描画。
- **結果**:
  Angelica環境およびOptiFine Shaders環境のいずれにおいても、アンカー線やグリッド、距離の十字マークが本来のカラーで正しく描画され、GUIの透明度や文字サイズも崩れずに操作可能な状態で正常動作するようになります。

### 3.4 OptiFine+シェーダー環境における黒の電線描画不良の修正

**詳しくはこちら** → [黒の電線描画不良問題の修正](/doc/各修正の概要/RTM-NGTLib/黒の電線描画不良問題の修正.md)

- **対象ファイル**: `NGTTessellatorMixin.java`
- **問題の背景**:
  OptiFineとシェーダー（影MOD）を導入した環境において、`basicwirerenderer`（`RenderBasicWire.js`）で描画される架線（電線）などのオブジェクトが描画されず、完全に透明になって消えてしまう（ポストのみが表示される）バグが発生していました。
- **バグの根本原因**:
  1. `RenderBasicWire.js` では単色描画のため事前に `GL_TEXTURE_2D` が無効化されていました。
  2. `NGTTessellatorMixin` 側には「シェーダー有効時はジオメトリ消失を防ぐため、強制的に `GL_TEXTURE_2D` を有効化しダミーUV(0, 0)を付与する」というワークアラウンドがありましたが、この時に無地の白テクスチャを明示的にバインドしていませんでした。
  3. 結果として、直前にバインドされていたテクスチャ（ブロックアトラスなど）の (0, 0) がサンプリングされ、そこが透明ピクセルだった場合にアルファ値が0になり、描画全体が透明になって消滅していました。
  4. また、ワイヤー描画では法線（Normal）が指定されておらず、シェーダーパックによっては陰影計算に失敗して描画が破棄される問題もありました。
- **修正内容**:
  1. **白ピクセルの強制バインド**: `GL_TEXTURE_2D` を強制有効化する際、1x1サイズの「完全な白色（不透明）」テクスチャを動的に生成・バインドするようにし、設定カラー（黒色）が正確に乗るように修正しました。
  2. **状態復元とデフォルト法線**: 描画終了後に元のテクスチャバインド状態へ復元する処理を追加。さらに、法線情報を持たない描画に対しては、シェーダー環境下でダミーの法線（0.0, 1.0, 0.0）を自動付与して計算エラーを防ぎました。
- **結果**:
  OptiFine+Shader環境において、架線（ワイヤー）が消失せず本来の指定色で正常に描画されるようになります。

### 3.5 車両ホバー・選択パス時のモデルコンテキスト混線防止ガード
- **対象ファイル**: `EntityVehicleBaseModelSetGuardMixin.java`, `RenderVehicleBaseContextMixin.java`, `PartsRendererCheckMouseActionGuardMixin.java`, `PartsRendererPickPassGuardMixin.java`
- **問題の背景**:
  プレイヤーが車両にカーソルを合わせたり、マウスピッキング（選択パス）を行ったりする際、描画スレッドと選択判定処理の間でモデルデータのコンテキストや GL 行列が交錯し、車体やパーツが瞬間的に化けたり、別の車両のテクスチャ/モデル情報と混線するバグが発生していました。
- **修正内容**:
  - `EntityVehicleBaseModelSetGuardMixin` & `RenderVehicleBaseContextMixin`: レンダリングコンテキストおよびモデルデータのセット処理にガードを差し込み、描画中およびホバー選択中におけるマルチスレッド/ネスト呼び出し時のデータ上書きを保護。
  - `PartsRendererCheckMouseActionGuardMixin` & `PartsRendererPickPassGuardMixin`: マウス操作チェックおよびピッキングパス実行時に、パーツレンダラーの状態変数を安全に保存・復元する保護処理を追加。
- **結果**:
  複雑な編成列車や複数車両が密接して配置されている場合でも、マウスホバーや右クリック判定時にモデルが破綻したりデータが混線する不具合が完全に解消されます。

### 3.6 MCTE ミニチュアブロックの動的光源・ライティング互換（OptiFine & Angelica）
- **対象ファイル**:
  - OptiFine環境: `RenderMiniatureOptifineLightMixin.java`, `RenderItemMiniatureOptifineLightMixin.java`, `McteWorldOptifineLightMixin.java`
  - Angelica環境 (Late Mixin): `RenderMiniatureAngelicaLightMixin.java`, `RenderItemMiniatureAngelicaLightMixin.java`, `McteWorldAngelicaLightMixin.java`, `NGTRendererMixin.java`, `DirectTessellatorLightMixin.java`
- **問題の背景**:
  MCTE のミニチュアブロック（3D縮小配置ブロック）に対し、手持ち松明などの動的光源（Dynamic Lights）や Angelica / OptiFine のシェーダーライティングが適用された際、ミニチュアが真っ黒に陰になったり、白飛びを起こす不具合がありました。また、Angelica環境下では描画コンテキストの違いからミニチュアの表示が破綻するケースがありました。
- **修正内容**:
  - OptiFine/Angelica環境それぞれに応じたライティング同期 Mixin を用意（Angelica用はクラスロード順序の都合上 `CrossTieLateMixinPlugin` 経由で適用）。
  - ミニチュアブロックのレンダリング直前に、その座標の正確なスカイライト/ブロックライトをサンプリングし、ライトマップ UV および `DirectTessellator` / `NGTRenderer` の描画バッファへ正確に同期注入。さらにシャドウパス実行中の不要なミニチュア描画をキャンセル。
- **結果**:
  MCTEミニチュアブロックおよびアイテム状態のミニチュアが、OptiFine や Angelica の動的光源・シェーダー環境下でも正しく自然な明るさで美しくレンダリングされます。

### 3.7 架線・ワイヤーおよび RTM 埋没・遮蔽オブジェクトのライティング（明るさ）改善
- **対象ファイル**: `RtmLightingHelper.java`, `TileEntityRendererRtmLightingMixin.java`, `WirePartsRendererLightingMixin.java`
- **問題の背景**:
  RTM の架線柱・腕金・碍子・ストラクチャー・信号機・機械類や架線・ワイヤー（`WirePartsRenderer`）は、原点が周辺ブロックに埋まっていたり塞がっていたりすると光源値が極端に暗くなる（真っ黒に潰れる）問題がありました。また、架線パーツに周囲のライトマップが適切に反映されないケースもありました。
- **修正内容**:
  - `RtmLightingHelper` および `TileEntityRendererRtmLightingMixin` を追加（設定 `fixRtmOccludedLighting`、デフォルト `true`）。KaizPatchX（RTM / NGTLib / MCTE）由来の TileEntity 描画時に、空気ブロックだけでなくガラス・葉・柵・ハーフブロック等の透過ブロックも考慮して上方向へ光源スキャンを行い、自然な基準光源値を算出します（GC ゼロの固定長座標キャッシュ付き）。
  - ワイヤーの各パーツ描画時にもワールド座標から正しい明るさ情報を取得してライトマップへ適用します。
- **結果**:
  ブロックに埋め込んだ架線柱・信号機・機械類や架線・ワイヤーが、昼夜やトンネル内などの環境光に合わせて自然な明るさで表示されるようになります。

### 3.8 MCTE 選択範囲エディタ空中照準時の画面白化・デプス遮蔽修正
- **対象ファイル**: `RenderEditorGlStateFixMixin.java`
- **問題の背景**:
  MCTE の範囲選択エディタ（`RenderEditor`）で終点が未確定のまま空中を向くと、`glPushMatrix()`・`glEnable(GL_RESCALE_NORMAL)`・`glDisable(GL_TEXTURE_2D)` を呼んだ直後にそのまま return してしまい、行列スタックのリークとテクスチャ無効化が残留して RTM オブジェクトやプレイヤーの手が真っ白になる不具合がありました。また、半透明の選択ボックス描画時に `glDepthMask(true)` でデプス書き込みを行っていたため、選択範囲内の RTM オブジェクトがデプステストで遮蔽されて消える問題もありました。
- **修正内容**:
  - ターゲット未取得時は GL ステートを変更する前に `renderEditor` を早期キャンセルし、終了時に `GL_RESCALE_NORMAL` を確実に無効化しました。
  - `renderBox` での半透明ボックス描画時に `glDepthMask(false)` を適用し、終了後にブレンド関数を通常のアルファブレンドへ復元しました。
- **結果**:
  MCTE の選択ツール使用時に空中を向いても画面やオブジェクトが真っ白にならず、選択範囲内の RTM オブジェクトも消えずに正しく表示されます。

