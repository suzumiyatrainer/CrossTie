# 🛠️ CrossTie

專為 Minecraft 1.7.10 提供的 RTM (RealTrainMod) 相關模組綜合最佳化與相容性修補模組。

> ⚠️ **構建與開發注意事項**:
> `src/main/java/jp/kaiz/atsassistmod/block/tileentity/TileEntityIFTTT.java` 是一個**僅用於編譯的虛構類（Stub）**，用於防止在 CI 環境（如 GitHub Actions 等）下發生編譯錯誤。
> 該類在構建最終發布 JAR 檔案時會自動被排除（exclude），因此不會影響遊戲運行時的行為。

[🇯🇵 日本語](./README.md) | [🇺🇸 English](./README.en.md) | [🇰🇷 한국어](./README.ko.md) | [🇨🇳 简体中文](./README.zh-cn.md) | [🇹🇼 繁體中文](./README.zh-tw.md)

---

### 📝 專案簡介
CrossTie 將橫跨多個模組（例如 RTM / NGTLib / MCTE (KaizPatchX)、Angelica、Bamboo（竹 Mod）、Ha10gen's BuildingMaterialMod (H10BM)、IntelliInput、GTNHLib、Hodgepodge、LiteLoader / Macro / Keybind Mod、ProjectRed、CustomNPC+、JourneyMap、WebCTC、RecipePlusMod、lwjgl3ify / White-Chat 等）的**渲染負載降低、更新頻率抑制與相容性修復**功能整合在單一個 JAR 檔案中提供。

> 💡 **自動偵測功能**: 啟動時會自動偵測目標模組，僅在模組存在時啟用對應的修補程式。

---

## 📊 狀態
[![Downloads(latest release)](https://img.shields.io/github/downloads/suzumiyatrainer/CrossTie/latest/total?style=flat-square&color=green&label=%E4%B8%8B%E8%BC%89%E9%87%8F%28%E6%9C%80%E6%96%B0%E7%99%BC%E5%B8%83%29)](https://github.com/suzumiyatrainer/CrossTie/releases/latest)

### 🔧 執行環境與建置狀態
| 項目 | 狀態 / 版本 |
| --- | --- |
| **Build** | [![Build](https://github.com/suzumiyatrainer/CrossTie/actions/workflows/build-and-test.yml/badge.svg)](./.github/workflows/build-and-test.yml) |
| **Minecraft** | `1.7.10` |
| **Forge** | `10.13.4.1614` |
| **Java** | `25(mod:8)` |
| **Gradle** | `9.9.3` |
| **必備模組** | `UniMixins 0.3.1+` |
| **建置系統** | RetroFuturaGradle 2.0.4 |
| **最後確認** | `2026-12-06` |

### 🔍 內部結構索引
* **Mixin 控制**: [`CrossTieMixinPlugin.java`](./src/main/java/net/suzumiya/crosstie/mixins/CrossTieMixinPlugin.java)
* **延遲 Mixin 控制**: [`CrossTieLateMixinPlugin.java`](./src/main/java/net/suzumiya/crosstie/late/CrossTieLateMixinPlugin.java)
* **ASM CoreMod**: [`CrossTieCorePlugin.java`](./src/main/java/net/suzumiya/crosstie/asm/CrossTieCorePlugin.java)
* **ASM Transformer**: [`CrossTieClassTransformer.java`](./src/main/java/net/suzumiya/crosstie/asm/CrossTieClassTransformer.java)
* **可偵測模組**: `RealTrainMod`, `NGTLib`, `MCTE`, `Angelica`, `Bamboo`, `h10bm (Ha10gen's BuildingMaterialMod)`, `IntelliInput`, `GTNHLib`, `Hodgepodge`, `LiteLoader`, `MacroMod`, `Keybind Mod`, `RailMapCustom`, `MinFo`, `ProjectRed`, `CustomNPC+`, `JourneyMap`, `ATSAssist`, `SignPicture`, `ArchitectureCraft`, `WebCTC`, `RecipePlusMod`, `lwjgl3ify`, `White-Chat`

---

## 🚀 推薦配置

為確保流暢運作推薦的模組版本配置。

| 模組名稱 | 推薦版本 | 類別 |
| --- | --- | --- |
| **CrossTie** | `1.0.0-Alpha18` | **核心** |
| **UniMixins** | `0.3.1+` | **必備** |
| **KaizPatchX** | `1.10.4` | 推薦 |
| **Angelica** | `2.2.30+` | 推薦 |
| **GTNHLib** | `0.11.52+` | 推薦 |
| **Hodgepodge** | `2.7.193` | 選用 |
| **ArchaicFix** | `0.8.0+` | 選用 |
| **ShaderFixer** | `5.4+` | 選用 |

---

## ⚡ 本模組的功能

CrossTie 統整解決了 RTM 相關模組（KaizPatchX）與效能最佳化模組之間發生的以下 **4 項核心項目**。

1. **🏃 FPS 最佳化**
   * LargeRail 與道岔鐵軌 DisplayList 渲染最佳化、機械類整體的距離渲染控制及 256m 以外的 1-VBO 超輕量簡化渲染、架空線/桁樑橋的 1-VBO DisplayList 快取、號誌機 DisplayList 化、彩繪（Paint）2D Greedy Meshing、MCTE 微縮方塊渲染最佳化、GLHelper 洩漏根治、Angelica pass 1 FBO 抖動根治、Arvo 演算法有限 AABB 快取、NGTTessellator 緩衝區重分配錯誤修復、廢除 Proxy 的 Nashorn 腳本加速、站牌 GUI 虛擬滾動化等。
   * 詳情: [`doc/KaizPatchX関連_パフォーマンス最適化.md`](./doc/KaizPatchX関連_パフォーマンス最適化.md)

2. **⏳ TPS / 伺服器負載最佳化**
   * 徹底取消絕緣子、電線桿、佔位鐵軌、裝飾物、彩繪等不必要的 Tick 更新、車輛 UUID 的 O(1) 索引化、靜止車輛部件/列車 Tick/MovingMachine 最佳化、列車佔用偵測器/裝飾架空線/道岔紅石與 WebCTC 聯動最佳化、`PacketNBT` 廣播範圍限制與 `DataMap` 同步最佳化、音效封包聽覺距離高速判定、MCTE 大規模方塊替換 Diff 判定、GTNHLib 物件池執行緒安全化等。
   * 詳情: [`doc/KaizPatchX関連_パフォーマンス最適化.md`](./doc/KaizPatchX関連_パフォーマンス最適化.md)

3. **🤝 相容性與渲染錯誤修復**
   * 修復在 Angelica / OptiFine 環境下的 RTM/MCTE 渲染與光照問題（動態光源、被遮蔽/嵌入方塊內物件的光照改善、架空線光照、1.12.2 Manifest 標記現代化）、MCTE 選區編輯器瞄準空氣時畫面變白與深度遮蔽修復、連掛列車行駛時的穿模防止（實驗性）與編組（`Formation`）同步修復、轉向架錯誤日誌 NPE 崩潰修復、專用伺服器崩潰修復、RecipePlusMod / 竹 Mod / H10BM 的透明玻璃/玻璃板/無縫玻璃樓梯/草方塊渲染及 Angelica CTM 修復、LWJGL3ify 環境的 White-Chat Japanese IME 相容、IntelliInput 啟動卡死規避、JourneyMap × GTNHLib (DFU) 相容性修復、竹 Mod 溫泉水應用光影水面效果、以及其他周邊模組的衝突。
   * 詳情:
     * [`doc/Angelica・GTNHLib関連互換性修正.md`](./doc/Angelica・GTNHLib関連互換性修正.md)
     * [`doc/OptiFine・FastCraft関連互換性修正.md`](./doc/OptiFine・FastCraft関連互換性修正.md)
     * [`doc/KaizPatchX関連_バグ修正.md`](./doc/KaizPatchX関連_バグ修正.md)
     * [`doc/その他周辺Mod互換性修正.md`](./doc/その他周辺Mod互換性修正.md)

4. **✨ 新功能新增與變更紀錄**
   * 車輛遮蔽雨雪與雨滴粒子進入車廂（保留雨聲）、免重啟重新載入模型包功能、兩點間電線刪除功能、車廂內廣播用音效 API、玻璃 CTM 開關設定等。
   * *注意 (`standingRoomEnabled` / 車頂站立跟隨)*: 設定中的 `standingRoomEnabled`（預設: `false`）目前處於 **WIP（未實作）** 狀態，即使啟用也不會生效。
   * 詳情: [`doc/新規機能の使い方/`](./doc/新規機能の使い方/) / [`doc/変更履歴_1.0.0-Alpha18.md`](./doc/変更履歴_1.0.0-Alpha18.md)

---

## 🏗️ 架構

CrossTie 具有 **3 層修補機制**，在合適的階段安全地介入。

### 1. ASM CoreMod (`CrossTieCorePlugin`)
作為 `IFMLLoadingPlugin`，在 Minecraft 啟動後的最早階段執行。
* **ModDetector**: 掃描 `mods/` 資料夾，根據 JAR/ZIP/litemod 的檔案名稱自動偵測已安裝的模組（自動排除純模型包 ZIP 與 `mods/modelpacks/`）。
* **MinFo 偵測與 Angelica 設定自動調整**: 若偵測到 MinFo，則強制將 `config/angelica-modules.cfg` 中的 `B:enableFontRenderer` 改寫為 `false`。

### 2. ASM Class Transformer (`CrossTieClassTransformer`)
在類別載入時，早於 Mixin 階段直接修改位元組碼。完全避免了 Mixin 無法處理的「載入順序問題」與「MixinTargetAlreadyLoadedException」。

| 目標類別 / 方法 | 內容 |
| --- | --- |
| **GTNHLib 0.9.x** `MixinBlock_IconWrapper` | 將 `nhlib$getParticleIcon` 重新導向到 `GtnhLibIconCompat` *(舊版本: GTNHLib 0.10.0+ 中已廢棄，自動跳過)* |
| **Hodgepodge** `StringPooler$GuavaPooler` | 將 `getString(s)` 替換為 `s.intern()`（避免 Guava 類別載入器衝突） |
| **NGTLib/RTM** `ScriptUtil` | `doScript(String)` → `ScriptUtilFallback.doScript(String)`（適配缺少 Nashorn 的環境） |
| **IntelliInput** `IntelliInput$1` | 將 `EnumWindows` 回呼中的 `GetWindowText` 限制為目前處理程序，規避啟動卡死 |
| **JourneyMap** `journeymap.*` | 將與 GTNHLib 最新 DFU（`DataResult` 介面化）的衝突重新導向至 `JourneyMapDfuBridge` 修復 |
| **FML** `Loader` | 在 `sortModList()` 開頭自動正規化 ModID 大小寫差異 |
| **VariableColorLight** `ShaderBindTransformer` | 防禦 `basicClass == null` 時拋出的 NPE |

### 3. Mixin (動態套用)
`CrossTieMixinPlugin` 會根據偵測到的已安裝模組，動態套用所需的 Mixin。
為避免早期類別載入衝突，部分 Mixin 透過 `CrossTieLateMixinPlugin` 進行延遲載入（例如：ProjectRed、WebCTC、RecipePlusMod）。

詳細的修補內容，請參閱 `doc/` 目錄下的各文件。

---

## 📥 安裝方法

1. 將下載的 `CrossTie-*.jar` 放入 `mods` 資料夾。
2. 將必備前置 `UniMixins 0.3.1+` 放入 `mods` 資料夾。
3. 根據需求，新增 RTM / Angelica / Bamboo / IntelliInput 等目標模組。
4. 像往常一樣啟動遊戲。

---

## 🛠️ 建置與開發

本專案使用 **RetroFuturaGradle (RFG)** 作為建置系統。

### 🧱 建置步驟
標準建置步驟。編譯後的 `.jar` 檔案將生成在 `build/libs/` 目錄下。
```bash
./gradlew build --no-daemon
```

### 💻 開發環境設定

#### IntelliJ IDEA
1. 在命令提示字元等執行以下命令，生成 IDEA 用的專案檔案。
```bash
./gradlew idea
```
2. 在 IntelliJ IDEA 中打開資料夾並匯入專案。

#### Eclipse
1. 執行以下命令，生成 Eclipse 用的專案檔案。
```bash
./gradlew eclipse
```
2. 在 Eclipse 中透過「將現有專案匯入至工作區」匯入專案。

### ▶️ 在開發環境中執行
您可以使用 IDE 自動生成的執行設定（Run Configuration），或透過以下命令啟動測試客戶端：
```bash
./gradlew runClient
```