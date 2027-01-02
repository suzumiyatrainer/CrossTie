# モデルパック管理機能（CrossTiePackManager）の使い方

CrossTie には、RTM（RealTrainMod）のモデルパックをゲーム内から一覧確認・更新チェック・サーバー整合確認できる **モデルパック管理機能（CrossTiePackManager）** が搭載されています。

---

## 1. 主な機能

- **ゲーム内モデルパック管理 GUI**：エクスプローラー風のグリッド表示（既定）とリスト表示を切り替えながら、導入済みパックをスクロール・検索できます。
- **カスタムアイコン対応 (`icon.png`)**：パック ZIP / フォルダのルートに正方形の `icon.png` を配置すると、GUI 上にカスタムサムネイルが表示されます。未設定のパックには色違いの ZIP シルエットが自動適用されます。
- **自動更新チェック＆参加時 1 通通知**：`CrossTiePackManager.json` を同梱したパックの更新をバックグラウンドで確認し、更新がある場合のみワールド／サーバー参加時に件数だけの控えめなチャット通知を表示します。
- **マルチプレイ整合確認（クライアント vs サーバー）**：マルチプレイ時にサーバー側のモデルパック一覧を取得し、「一致 / バージョン不一致 / 未導入 / クライアントのみ」をひと目で比較できます。
- **閉じた時の自動差分リロード**：PackManager を閉じるとバックグラウンドで `mods/` の変更を検知し、対応可能な変更を自動で差分リロードします。
- **Discord Webhook 通知（サーバー向け）**：サーバー側でパック更新を検知した際、チャットチャンネルとは別の専用チャンネルへ Webhook 通知を送信できます。
- **依存関係チェック＆クラッシュレポート連携**：依存パック不足やバージョン不一致を検出し、D-1 / D-5 の `FileNotFoundException` クラッシュレポートに原因候補を自動追記します。

---

## 2. 管理画面の開き方

以下のいずれかの方法で開けます。

1. **Config 画面から開く**
   - `Mod Options` → `CrossTie` → `RTM` カテゴリ → **「モデルパック管理 (PackManager)」**（モデルパック再読み込みの 1 つ上に配置）
2. **コマンドから開く**
   - `/ctpm` または `/crosstiepackmanager`（クライアントコマンド、OP 権限不要）
   - `/ctpm s`（マルチプレイ時、最初から「サーバー比較」ビューを開く）
   - `/ct pm` または `/crosstie packmanager`（サーバー経由コマンド）
   - `/ct pm s`（サーバー比較ビューで開く）
   - `/ct pm check`（サーバー側で即座に再スキャン＆更新チェック＋Discord 通知判定を実行）
3. **チャット通知から開く**
   - 参加時の更新通知チャット内にある **`[管理画面を開く]`** をクリック

---

## 3. パック作者向け：`CrossTiePackManager.json` の書き方

モデルパックの **ZIP ルート**（または展開フォルダのルート、`assets/` と同じ階層）に `CrossTiePackManager.json`（UTF-8・BOM なし）を配置するだけで対応できます。

GUI 右下の **`JSONひな形コピー`** ボタンから、そのまま使えるテンプレートをクリップボードへコピーすることも可能です。

### 3.1 パック同梱用 JSON の形式

```json
{
  "schemaVersion": 1,
  "packId": "suzumiya-2000series",
  "name": "川島電鉄 2000系パック",
  "version": "1.2.0",
  "author": "Suzumiya",
  "description": "川島電鉄2000系（6両・8両編成対応）モデルパック",
  "updateUrl": "https://raw.githubusercontent.com/username/repo/main/updates.json",
  "homepageUrl": "https://github.com/username/repo",
  "dependencies": [
    {
      "packId": "shared-bogie-pack",
      "minVersion": "1.0.0",
      "downloadUrl": "https://drive.google.com/file/d/XXXXXXXXXXXX/view"
    }
  ]
}
```

| フィールド | 必須 | 説明 |
| :--- | :---: | :--- |
| `schemaVersion` | 推奨 | 現在は `1` を指定 |
| `packId` | **必須** | パックの一意 ID（英数字・`-`・`_` 推奨、例: `author-packname`） |
| `name` | **必須** | GUI に表示するパック名 |
| `version` | **必須** | 現在バージョン。`.`・`_`・`-` 区切り、日付形式（`ver2026_0501` 等）、`alpha/beta/rc`、`fix/hotfix/1.0c` すべて比較対応 |
| `author` | 任意 | 作者名 |
| `description` | 任意 | パックの簡単な説明 |
| `updateUrl` | 任意 | 最新バージョン情報を置く **HTTPS** URL（GitHub / Dropbox / Google Drive 対応） |
| `homepageUrl` | 任意 | 配布ページ・紹介ページの **HTTPS** URL |
| `dependencies` | 任意 | 前提パック配列（`packId`, `minVersion`, `downloadUrl`） |

> **未対応パックの扱い**
> `CrossTiePackManager.json` が入っていない通常パックもそのまま一覧に表示され、拡張子なしのファイル名が表示されます（「未対応」などの余計なラベルは表示されません）。

---

### 3.2 `updateUrl` 先の JSON 形式（3 パターン対応）

CrossTie は以下の 3 形式を自動判別します。

#### パターン A：単一パック用 JSON（最も手軽）

```json
{
  "latestVersion": "1.3.0",
  "downloadUrl": "https://drive.google.com/file/d/XXXXXXXXXXXX/view",
  "changelog": "・LED行先表示を追加\n・台車テクスチャを改善",
  "releasedAt": "2026-05-01"
}
```

#### パターン B：GitHub Releases API（更新のたびに JSON 編集不要）

`updateUrl` に以下を指定するだけで、`tag_name`・`html_url`・`body`・`published_at` を自動読み取りします。

```
https://api.github.com/repos/<ユーザー名>/<リポジトリ名>/releases/latest
```

#### パターン C：複数パックまとめカタログ JSON（作者・サーバー運営向け）

1 つの JSON で複数パックのバージョンを一括管理できます（`packId` で自動照合）。

```json
{
  "packs": {
    "suzumiya-2000series": {
      "latestVersion": "1.3.0",
      "downloadUrl": "https://www.dropbox.com/scl/fi/.../2000series_v1.3.0.zip?rlkey=...&dl=0",
      "changelog": "行先表示を追加",
      "releasedAt": "2026-05-01"
    },
    "suzumiya-signal-pack": {
      "latestVersion": "2.1.0",
      "downloadUrl": "https://github.com/username/signals/releases/latest",
      "changelog": "新型LED信号機を追加",
      "releasedAt": "2026-04-20"
    }
  }
}
```

### 3.3 対応ホスティングと URL 自動変換

`updateUrl` には **HTTPS URL のみ** 使用できます（セキュリティのため HTTP やローカルアドレスは拒否されます）。以下の共有リンクは CrossTie が自動で直接取得用 URL へ変換します。

- **GitHub**：`https://github.com/.../blob/...` → `raw.githubusercontent.com` へ自動変換
- **Google Drive**：`https://drive.google.com/file/d/<ID>/view` → 直接取得 URL へ自動変換（共有設定を「リンクを知っている全員が閲覧可」にしてください）
- **Dropbox**：共有リンク末尾の `dl=0` → `dl=1` へ自動変換

> **注意**：Discord の添付ファイル URL は短時間で期限切れになるため、**Google Drive・Dropbox・GitHub** の利用を推奨します。

---

## 4. カスタムアイコン（`icon.png`）の仕様

パックのルート（`CrossTiePackManager.json` と同じ階層）に `icon.png` を配置すると、GUI 上にアイコンが表示されます。

- **形式**：PNG
- **推奨サイズ**：正方形 **256×256**（64×64〜1024×1024 推奨）
- **サイズ制限**：最大 2MB（読み込む際に GUI 表示用へ自動リサイズされ、画面を閉じると GPU メモリから即解放されます）

---

## 5. サーバー運営者向け設定

### 5.1 Discord Webhook によるサーバーパック更新通知

既存の CrossTie Discord 連携（`config/CrossTie/discord.cfg`）が有効な場合、チャット用チャンネルとは **別のチャンネル** にパック更新通知を Webhook 送信できます。

`config/CrossTie/discord.cfg` に以下を設定してください：

```
general {
    B:enabled=true
    S:packUpdateWebhookUrl=https://discord.com/api/webhooks/xxxx/yyyy
}

events {
    B:sendPackUpdates=true
}
```

- `packUpdateWebhookUrl` は `env:環境変数名` または `file:config/CrossTie/pack_webhook.txt` のような秘密情報参照もサポートしています。
- 定期チェック間隔は `config/CrossTie/CrossTie.cfg` の `packUpdateServerCheckIntervalMinutes`（既定 `360` 分 = 6 時間、`0` で定期チェック無効）で調整できます。

### 5.2 未対応パックの配布リンクをサーバー側から補完する（`server_pack_links.json`）

`CrossTiePackManager.json` が入っていない外部パックでも、サーバーの `config/CrossTie/server_pack_links.json` に配布ページ URL を書いておくと、クライアントの「サーバー比較」画面から **ダウンロードボタン** が使えるようになります。

```json
{
  "ExampleTrainPack_v1.2.zip": "https://drive.google.com/file/d/XXXXXXXXXXXX/view",
  "SomeRailPack.zip": "https://www.dropbox.com/scl/fi/.../SomeRailPack.zip?rlkey=...&dl=0"
}
```

キーにはサーバー `mods/` 内のファイル名（または `packId`）を指定します。

---

## 6. 設定項目一覧（`config/CrossTie/CrossTie.cfg`）

`features.building_ui` カテゴリに以下が用意されています：

| 設定名 | 既定値 | 説明 |
| :--- | :---: | :--- |
| `enablePackUpdateChecker` | `true` | 非同期更新チェックを有効化 |
| `packUpdateNotifyOnJoin` | `true` | 参加時の更新件数チャット通知（1 通限り） |
| `packManagerAutoDiffReloadOnClose` | `true` | 管理 GUI 終了時の自動バックグラウンド差分リロード |
| `packManagerViewMode` | `GRID` | 初期表示モード（`GRID` / `LIST`） |
| `packUpdateServerCheckIntervalMinutes` | `360` | サーバー定期更新チェック間隔（分、`0` で無効） |
