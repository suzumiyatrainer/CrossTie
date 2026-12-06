# Angelica および GTNHLib 関連の互換性修正仕様書

## 1. 概要
Minecraft 1.7.10 環境を大幅に近代化・最適化するGT New Horizonsプロジェクト発のコアMod群（**Angelica** および **GTNHLib**）を、RTMやその他のModと併用した際に発生する、表示の崩れ・シェーダーパック（影Mod）の不動作・クラッシュ等の互換性問題を修正するパッチ群です。

---

## 2. Angelica (Iris / Embeddium / Celeritas) 互換性修正

Angelicaは、描画パイプラインを近代的な OpenGL Core Profile ベースへと置き換えるため、従来の固定機能パイプライン（1.7.10バニラや旧Modが多用する描画手法）と深刻な競合を引き起こします。

### 2.1 ディスプレイリスト（DisplayList）競合によるJVMクラッシュの修正
- **対象ファイル**: `AngelicaRenderGlobalDisplayListCrashMixin.java`
- **問題の背景**: 
  RTMはレールなどの重いモデルを描画するために OpenGL の DisplayList を生成・管理しています。しかし、Angelicaがグラフィックメモリやレンダリングコンテキストを再構築するタイミング（描画設定の変更やディメンション移動など）で、RTM側が保持している古いDisplayList IDが不正な状態になり、グラフィックドライバがアクセス違反を起こしてゲームが即座にクラッシュ（強制終了）することがありました。
- **修正内容**: 
  Angelicaの `GLStateManager` および `GLSMDraws` の双方にフックを入れ、コンテキストが失われたリストを安全に破棄・保護するようにしました。なお、RTMのパーツ描画（`Parts.render()`）については、明るさ（ライトマップ）や行列が最初の描画時の値で固定されてしまうのを防ぐため、ネイティブ DisplayList へのバイパスを行わず Angelica 標準の `DisplayListManager` に任せる設計としています。
- **結果**: 
  Angelica併用時に設定変更やディメンション移動でゲームが突然強制終了する問題が解消され、かつパーツの明るさや色も正しく反映されるようになります。

### 2.2 カスタムモデルスクリプト内の生OpenGL命令の動的リダイレクト
- **対象ファイル**: `AngelicaScriptTransformCacheMixin.java`, `ModelPackManagerScriptRedirectMixin.java`, `ScriptGlRedirector.java`
- **問題の背景**: 
  RTMのカスタムモデル（JavaScript制御）では、車体やギミックの描画に `GL11.glScalef()` などの生のLWJGL OpenGLメソッドが頻繁に直接記述されています。しかし、Angelica環境下ではすべての描画ステートが `GLStateManager` によってキャッシュ・管理されているため、スクリプトから生のOpenGL命令が割り込むと、描画状態の同期が破壊され、モデルが著しく引き伸ばされたり、全く表示されなくなったりする不具合が生じます。
- **修正内容**: 
  JavaScriptのソースコードが読み込まれたタイミング（`ModelPackManager.getScript` および `AngelicaCompat.transformScript`）で、CrossTieの `ScriptGlRedirector` が割り込みます。
  スクリプト内の `Packages.org.lwjgl.opengl.GL11.glScalef` といった記述を正規表現で解析し、Angelicaの `GLStateManager.scale` などに動的に書き換えます。この変換結果は最大512件までLRUキャッシュに保持され、変換負荷はO(1)に最適化されています。
- **結果**: 
  Angelica環境下（および影Mod有効環境下）であっても、JavaScriptで制御される複雑なカスタム車両や踏切などのモデルが、位置やスケールを崩すことなく美しくレンダリングされます。

### 2.3 光源更新時におけるレールの明るさ同期不具合の修正
- **対象ファイル**: `AngelicaRebuildSyncRTMRailMixin.java`
- **問題の背景**: 
  レール（LargeRail）の側や上に松明などの光源を置いたり撤去したりした際、バニラ環境であればレールの明るさも即座に変わりますが、Angelica環境下ではレールの部分だけが古い暗さ（あるいは明るさ）のままになり、不自然な影が残るバグがありました。
- **技術的背景**: 
  Angelicaの高速描画エンジンは、ブロックの更新が起きるとチャンク全体のメッシュを即座に再構築（`scheduleRebuildForBlockArea`）しますが、TileEntityの描画（レールのTESR）に対しては更新の通知を行いません。結果、レールのDisplayListが古いライト情報のまま維持されてしまっていました。
- **修正内容**: 
  Angelicaのメッシュ再構築処理の末尾にフックし、更新が発生した座標範囲内に存在する RTMのレール（`TileEntityLargeRailCore`）を高速走査して、描画更新フラグ（`shouldRerenderRail = true`）を強制的にセットする処理を記述しました。
- **結果**: 
  光源の設置・破壊に伴う明るさの変化が、レールの描画に対してもタイムラグなく即座に反映されるようになります。

### 2.4  シェーダー有効時におけるバニラ雲の二重描画バグ修正
- **対象ファイル**: `AngelicaCloudRenderingFixMixin.java`
- **問題の背景**: 
  Angelicaに内蔵されているIris（シェーダーローダー）でシェーダーパック（影Mod）を有効化した際、シェーダー側の雲とバニラの矩形雲が両方同時に描画され、空の見た目が極めて不自然になる、あるいは激しく点滅するバグがありました。
- **修正内容**: 
  `RenderGlobal.renderClouds`（およびFancy/Fast雲描画）の開始時に、Iris のシェーダーパイプラインが有効であるかを検出し、有効な場合はバニラの雲描画処理をキャンセルするようにしました。
- **結果**: 
  シェーダーパックが適用されている間はバニラの不要な雲描画が完全に非表示になり、シェーダー側の空だけが美しく描画されます。

### 2.5 描画距離の境界における水面表示の乱れ修正
- **対象ファイル**: `AngelicaRenderDistanceWaterFixMixin.java`
- **問題の背景**: 
  Iris（シェーダー）有効時、描画距離（Render Distance）の最果てにあるチャンクにおいて、水面のレンダリングが乱れ、水面が透明になって底が透けたり、チラつきが発生するバグがありました。
- **修正内容**: 
  ワールド描画処理（`renderWorld`）の開始時に OpenGL の背面カリング（`GL_CULL_FACE`）を `GLStateManager` を通して強制的に有効化し、描画完了後に元の状態に戻すことで、長距離描画時の水面の描画ステートの不一致を定式化しました。
- **結果**: 
  遠方にある川や海などの水面が、描画距離の境界線上でも破綻することなく正常にレンダリングされます。

### 2.6 大文字・小文字ケース不一致によるシェーダー適用バグの修正
- **対象ファイル**: `AngelicaBlockMaterialMappingCaseFixMixin.java`, `AngelicaItemMaterialHelperCaseFixMixin.java`
- **問題の背景**: 
  Minecraft 1.7.10 の一部のMod（例：「竹Mod」の `BambooMod`など）は、Modの登録IDのドメイン名に大文字を維持した状態で登録されています。しかし、Angelica（Iris）のシェーダー割り当て機構（`BlockMaterialMapping` / `ItemMaterialHelper`）は標準でIDをすべて小文字（例：`bamboomod`）に強制変換した上でレジストリを探索するため、ブロックの検出に失敗し、シェーダーパックで設定された特殊効果（水面反射や草木の揺れなど）が適用されないバグがありました。
- **修正内容**: 
  Angelicaがブロック/アイテムIDを解決するメソッド（`resolveBlockOrNull` 等）に介入し、レジストリ内の登録名に対して大文字・小文字を区別しない（`equalsIgnoreCase`）比較を行うように修正しました。
- **結果**: 
  竹Modの温泉水や、その他のドメイン名に大文字が含まれるModのオブジェクトに対しても、シェーダーパックの特殊レンダリング（波、反射、揺れ等）が正しく適用されるようになります。

### 2.7 シェーダーIDマップの解析順序およびOptiFine互換化
- **対象ファイル**: `IdMapOrderFixMixin.java`
- **問題の背景**: 
  シェーダーパックに付属する `block.properties` や `item.properties`（どのブロック/アイテムにどのシェーダーIDを割り当てるかのマッピング）の解析結果が、OptiFine環境下とAngelica環境下で異なり、一部のブロックに正しいテクスチャや光沢が適用されない問題がありました。
- **修正内容**: 
  - ブロックマップの解析結果を格納するデータ構造を順序が保証されない `Int2ObjectOpenHashMap` から、挿入順が保持される `Int2ObjectLinkedOpenHashMap` に変更し、プロパティファイルに書かれた優先順位通りにIDが適用されるようにしました。
  - アイテムマップの格納時において、重複したキーがある場合は「最初に見つかった割り当て」を優先する（`putIfAbsent` に変更する）ことで、OptiFineと全く同一の挙動になるようにしました。
- **結果**: 
  OptiFine環境向けに設計された複雑なリアル系シェーダーパックであっても、Angelica環境下で完璧な互換性を持ってブロックやアイテムが描き分けられます。

---

### 2.8 Angelica/シェーダー環境下での NGTTessellator 頂点バッファ描画の修正
- **対象ファイル**: `NGTTessellatorMixin.java`（`ngtlib.NGTTessellatorSelectModeFixMixin` と連携）
- **問題の背景**:
  NGTLibの `NGTTessellator`（RTMが使用する独自の頂点バッファ）は、バニラの固定機能パイプラインを前提とした `drawVertexArray()` メソッドで頂点をGPUに送信します。しかし、Angelicaやシェーダー（OptiFine/shadersmod）が有効な環境では、独自の頂点配列描画がGPUステートと競合し、モデルが正しく表示されなかったり、大量の頂点データを一度に流し込んだ際にバッファ溢れで描画が消えるバグがありました。
- **修正内容**:
  `NGTTessellator.draw()` を `@Overwrite` で完全に上書きし、Angelica（`AngelicaCompat.isAvailable()`）またはシェーダーが有効な場合は、MinecraftのネイティブTessellatorにデータを転送して描画する `drawWithMinecraftTessellator()` に自動切り替えします。
  `drawWithMinecraftTessellator()` では法線・ブライトネス・カラー・テクスチャUVを適切に変換して頂点を再構築します。また、大量の頂点を送った後のrawバッファが過剰に大きい場合は縮小してメモリを節約します。
- **結果**:
  Angelica環境・シェーダー有効環境下でRTM/NGTLibが使用する `NGTTessellator` の頂点データが正しくGPUに転送され、カスタムモデルやレール・架線等の描画が正常に表示されるようになります。

### 2.9 SimpleWorldRenderer における TileEntity 描画ループの Stream API 排除による軽量化（※現在無効化）
- **対象ファイル**: `SimpleWorldRendererMixin.java`
- **補足**: 最新の Angelica/Celeritas ではターゲットメソッド構造が変更されたため、クラッシュ回避のため現在は自動適用を無効化しています。

### 2.10 ガラス・板ガラスの隣接結合テクスチャ（CTM）バグ修正とオン/オフ設定・透明階段 X-Ray 修正・擬態ブロック対応
- **対象ファイル**: `AngelicaCtmTextureGeneratorFixMixin.java`, `AngelicaGlassPaneCtmPropertiesFixMixin.java`, `AngelicaGlassPaneRendererFixMixin.java`, `AngelicaBlockStairsTransparentFixMixin.java`, `AngelicaCtmRecipePlusGlassMixin.java`, `AngelicaBlockOrientationRecipePlusGlassMixin.java`, `AngelicaBlockStateMatcherRecipePlusGlassMixin.java`, `GlassStairsRenderCompat.java`, `MimicBlockCompat.java`
- **問題の背景**:
  Angelica（MCPatcherForge CTM / NotFine FaceCulling）環境でガラスや板ガラスを並べた際、以下の不具合が発生していました。
  1. **枠線の縦横が逆になるバグ**: 結合テクスチャの自動生成時に縦用（`cVert`）と横用（`cHori`）が取り違えられており、横に並べた板ガラスの継ぎ目に縦枠が残り、上下の枠が消えてしまっていました。
  2. **板ガラスで CTM が効かない・崩れる問題**: 標準の CTM が有効でも、板ガラス用の CTM 設定がデフォルト無効のままだと結合表示されず、一部テクスチャ生成で崩れが発生していました。
  3. **CTM だけを切りたい場合の手段がない**: ガラスの単体テクスチャは維持したまま、隣接結合だけをオフにしたいケースに対応できませんでした。
  4. **透明ガラス階段の X-Ray・内部重複面問題**: NotFine の `MixinBlockStairs#isFaceNonObstructing` がレンダーパス 1（半透明）のみ非遮蔽扱いにしていたため、レンダーパス 0 かつ透過ブロックである通常ガラス階段（`Blocks.glass` ベース）の真下のブロック上面がカリングされて空が透けてしまっていました。また、階段の `Y = 0.5` 位置に内部水平面が二重描画されていました。
  5. **RecipePlusMod・擬態ブロック（竹Mod / H10BM）ガラス系ブロックの CTM 未適用**: 階段・ハーフ・1/4ブロックや擬態ガラスブロックがバニラガラスとは別ブロック扱いとなり CTM が適用されませんでした。
- **修正内容**:
  - 縦横テクスチャの割り当てミス・同一フォルダ内でのテクスチャ上書き汚染および板ガラス描画崩れを修正しました。
  - 標準 CTM が有効な場合は板ガラスの CTM も正しく動くように補正しました。
  - CrossTie の設定（`enableGlassConnectedTextures`、デフォルト `true`、ゲーム内 Config GUI から変更可能）を `false` にすると、通常ガラス・板ガラス・色付きガラス・遮光ガラスの隣接結合だけを無効化し、単体テクスチャのまま表示できるようにしました（反映には `F3+T` によるリソース再読み込みまたは再起動が必要です）。
  - 元ブロックが `!isOpaqueCube()` の階段ブロックを常に非遮蔽扱いとし、透明ガラス階段の X-Ray を防止しました。さらに `GlassStairsRenderCompat` により、ガラス階段のブロック内重複面・内壁を完全除去したシームレス描画を実現しています。
  - RecipePlusMod のガラス・色付きガラス系拡張ブロックおよび竹Mod / Ha10gen's BuildingMaterialMod（`h10bm`）の擬態ガラスブロックを元ブロック・色メタデータとして CTM 照合させつつ、同一形状・同一ブロック同士のみ接続（異形状間は非接続）するよう軽量実装しました。
- **結果**:
  ガラスや板ガラス・RecipePlusMod ガラス建材・擬態ガラスブロックの枠線が正しい向きで美しくつながり、透明ガラス階段の X-Ray や内部つなぎ目も解消されます。好みに応じてガラスの隣接結合オン/オフを簡単に切り替えられます。

### 2.11 pass 1 FBO スラッシング根絶および動的バウンディングボックス登録
- **対象ファイル**: `CrossTieBlendStateHelper.java`, `ModelObjectPass1BlendMixin.java`, `NGTRendererOptimizationMixin.java`, `AngelicaDynamicBoundsCompat.java`
- **問題の背景**:
  1. Angelica 2.2.47 の pass 1（`renderBlockEntitiesBeforeTranslucent`）では既に `GL_BLEND = ON` の状態で TESR が呼ばれますが、RTM の `ModelObject` や `NGTRenderer` が末尾で無条件に `glDisable(GL_BLEND)` や 2 引数 `glBlendFunc` を呼ぶため、1 TESR あたり 2 回の不要な FBO 再バインド（スラッシング）が発生していました。
  2. Angelica の `TileEntityRenderBoundsRegistry` に登録されていない RTM 系の有限 AABB 化済み TileEntity は動的境界として認識されず、カリング最適化の恩恵を十分に受けられませんでした。
- **修正内容**:
  - `CrossTieBlendStateHelper` を導入し、Angelica GLSM 環境下では Java 側キャッシュ状態を参照して冗長な `GL_BLEND` / `glBlendFunc` 変更を抑止し、FBO スラッシングを根絶しました（OptiFine / バニラ環境ではネイティブ `glIsEnabled` を呼ばずストールを回避）。
  - `AngelicaDynamicBoundsCompat` により、有限 AABB キャッシュ対象となる RTM / NGTLib / MCTE の具象 TileEntity クラス群を `TileEntityRenderBoundsRegistry.registerDynamicClass` へ自動登録しました。
- **結果**:
  Angelica 環境で半透明・発光パーツを多数描画する場面での FBO 切替コストが激減し、視界外カリングも正確に機能するようになります。

---

## 3. GTNHLib 互換性修正

GTNHLibはパフォーマンス向上用の内部APIを提供しますが、スレッド設計の違いなどから競合を引き起こすケースがあります。

> [!NOTE]
> **GTNHLib バージョン別の対応状況**:
> - **GTNHLib 0.9.x**: `MixinBlock_IconWrapper` クラスを介して `nhlib$getParticleIcon` を CrossTie の `GtnhLibIconCompat` にリダイレクトする ASM パッチが適用されます。
> - **GTNHLib 0.10.0+**: `MixinBlock_IconWrapper` が廃止され、`BlockIconTransformer` が `Block` クラスに直接 ASM フックを注入する方式に変更されました。CrossTie の対応パッチ（`@Deprecated`）は、クラス自体が存在しないため自動的にスキップされます。

### 3.1 オブジェクトプール（ObjectPooler）のスレッドセーフ化および GTNHLib 0.10.0+/0.11.12+ 互換対応
- **対象ファイル**: `ObjectPoolerThreadSafeMixin.java`
- **問題の背景**: 
  GTNHLibは、描画やオブジェクト生成にかかるJavaのメモリ確保（GC）を削減するために、使い回し可能な配列やクラスインスタンスを蓄積しておく `ObjectPooler` を持っています。しかし、このプールはシングルスレッドでの使用を前提として設計されており、非同期チャンクロードやマルチスレッド描画、別スレッドからの書き込みが発生した際に競合（`ConcurrentModificationException` 等）を起こし、サーバーやクライアントがクラッシュする重大な不具合がありました。また、GTNHLib 0.10.0 以降で内部のプールフィールド型が `ObjectArrayList` (fastutil) へ変更されたことによるリフレクション/アクセサの不整合も発生していました。
- **修正内容**: 
  `ObjectPooler` 内のオブジェクト蓄積・引き出し処理を、完全ロックフリーかつスレッドセーフな ConcurrentLinkedQueue (`crosstie$lockFreePool`) に置き換えました。さらに GTNHLib 0.10.0+ の `ObjectArrayList` 型フィールドに対応した `@Accessor` を用意し、`releaseInstances` の一括解放処理では GTNHLib 0.11.12 と同様に不要な `Arrays.asList` ラッパー生成を抑えた高速な要素返却ロジックへと最適化しました。
- **結果**: 
  GTNHLib導入環境下でのマルチスレッド処理実行時の安定性が飛躍的に向上し、原因不明の突発的なクラッシュが防止されると同時に、メモリアロケーションが最小化されます。

### 3.2 ブロックペイン（BlockPane）等のアイコン欠損によるクラッシュ防止およびモデル無効化
- **対象ファイル**: `MixinBlockPaneFix.java`, `MixinBlockPaneIconFallback.java`, `MixinBlockIconFallback.java`
- **問題の背景**: 
  GTNHLibが導入する `nhlib$isModeled` メソッドによって薄型ブロック（鉄格子や板ガラスなど）のカスタムモデル描画が行われ、他ModやRTMパーツとの表示崩れが起きる問題がありました。また、何らかの理由でModブロックのアイコン（テクスチャデータ）が一時的に取得できなかった場合に、ヌルポインタ参照（NullPointerException）を起こしてゲームが強制終了する不具合がありました。
- **修正内容**: 
  - `MixinBlockPaneFix`: `BlockPane`（鉄格子・板ガラス）に対して GTNHLib が追加する `nhlib$isModeled` / `nhlib$setModeled` に介入し、強制的に `false` を返してGTNHLibのカスタムモデルレンダリングをバイパスします。
  - アイコンデータの取得処理において、返されたオブジェクトがヌルである場合はバニラのデフォルトアイコン（Missing Textureアイコン）を安全な代替テクスチャとして割り当てるフォールバック機構を挟みました。
- **結果**: 
  鉄格子等の描画崩れが解消され、テクスチャの読み込み不良が発生した場合でも、ゲームがクラッシュすることなく安全に代替画像で描画が続行されます。

