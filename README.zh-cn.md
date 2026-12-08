# 🛠️ CrossTie

面向 Minecraft 1.7.10 的 RTM (RealTrainMod) 相关模组综合优化与兼容性补丁模组。

> ⚠️ **构建与开发注意事项**:
> `src/main/java/jp/kaiz/atsassistmod/block/tileentity/TileEntityIFTTT.java` 是一个**仅用于编译的虚构类（Stub）**，用于防止在 CI 环境（如 GitHub Actions 等）下发生编译错误。
> 该类在构建最终发布 JAR 文件时会自动被排除（exclude），因此不会影响游戏运行时的行为。

[🇯🇵 日本語](./README.md) | [🇺🇸 English](./README.en.md) | [🇰🇷 한국어](./README.ko.md) | [🇨🇳 简体中文](./README.zh-cn.md) | [🇹🇼 繁體中文](./README.zh-tw.md)

---

### 📝 项目简介
CrossTie 将跨越多个模组（如 RTM / NGTLib / MCTE (KaizPatchX)、Angelica、Bamboo（竹 Mod）、Ha10gen's BuildingMaterialMod (H10BM)、IntelliInput、GTNHLib、Hodgepodge、LiteLoader / Macro / Keybind Mod、ProjectRed、CustomNPC+、JourneyMap、WebCTC、RecipePlusMod、lwjgl3ify / White-Chat 等）的**渲染负载降低、更新频率抑制与兼容性修复**功能集成在一个 JAR 文件中提供。

> 💡 **自动检测功能**: 启动时会自动检测目标模组，仅在模组存在时启用对应的补丁。

---

## 📊 状态
[![Downloads(latest release)](https://img.shields.io/github/downloads/suzumiyatrainer/CrossTie/latest/total?style=flat-square&color=green&label=%E4%B8%8B%E8%BD%BD%E9%87%8F%28%E6%9C%80%E6%96%B0%E5%8F%91%E5%B8%83%29)](https://github.com/suzumiyatrainer/CrossTie/releases/latest)

### 🔧 运行环境与构建状态
| 项目 | 状态 / 版本 |
| --- | --- |
| **Build** | [![Build](https://github.com/suzumiyatrainer/CrossTie/actions/workflows/build-and-test.yml/badge.svg)](./.github/workflows/build-and-test.yml) |
| **Minecraft** | `1.7.10` |
| **Forge** | `10.13.4.1614` |
| **Java** | `25(mod:8)` |
| **Gradle** | `9.9.3` |
| **前置模组** | `UniMixins 0.3.1+` |
| **构建系统** | RetroFuturaGradle 2.0.4 |
| **最后确认** | `2026-12-06` |

### 🔍 内部结构索引
* **Mixin 控制**: [`CrossTieMixinPlugin.java`](./src/main/java/net/suzumiya/crosstie/mixins/CrossTieMixinPlugin.java)
* **延迟 Mixin 控制**: [`CrossTieLateMixinPlugin.java`](./src/main/java/net/suzumiya/crosstie/late/CrossTieLateMixinPlugin.java)
* **ASM CoreMod**: [`CrossTieCorePlugin.java`](./src/main/java/net/suzumiya/crosstie/asm/CrossTieCorePlugin.java)
* **ASM Transformer**: [`CrossTieClassTransformer.java`](./src/main/java/net/suzumiya/crosstie/asm/CrossTieClassTransformer.java)
* **可检测模组**: `RealTrainMod`, `NGTLib`, `MCTE`, `Angelica`, `Bamboo`, `h10bm (Ha10gen's BuildingMaterialMod)`, `IntelliInput`, `GTNHLib`, `Hodgepodge`, `LiteLoader`, `MacroMod`, `Keybind Mod`, `RailMapCustom`, `MinFo`, `ProjectRed`, `CustomNPC+`, `JourneyMap`, `ATSAssist`, `SignPicture`, `ArchitectureCraft`, `WebCTC`, `RecipePlusMod`, `lwjgl3ify`, `White-Chat`

---

## 🚀 推荐配置

为保证流畅运行推荐的模组版本配置。

| 模组名称 | 推荐版本 | 类别 |
| --- | --- | --- |
| **CrossTie** | `1.0.0-Alpha18` | **核心** |
| **UniMixins** | `0.3.1+` | **必装** |
| **KaizPatchX** | `1.10.4` | 推荐 |
| **Angelica** | `2.2.30+` | 推荐 |
| **GTNHLib** | `0.11.52+` | 推荐 |
| **Hodgepodge** | `2.7.193` | 可选 |
| **ArchaicFix** | `0.8.0+` | 可选 |
| **ShaderFixer** | `5.4+` | 可选 |

---

## ⚡ 本模组的功能

CrossTie 汇总解决了 RTM 相关模组（KaizPatchX）与性能优化模组之间发生的以下 **4 项核心内容**。

1. **🏃 FPS 优化**
   * LargeRail 与道岔铁轨 DisplayList 渲染优化、机械类整体的距离渲染控制及 256m 以外的 1-VBO 超轻量简化渲染、架空线/桁梁桥的 1-VBO DisplayList 缓存、信号机 DisplayList 化、贴图/彩绘（Paint）2D Greedy Meshing、MCTE 微缩方块渲染优化、GLHelper 泄漏根治、Angelica pass 1 FBO 抖动根治、Arvo 算法有限 AABB 缓存、NGTTessellator 缓冲区重分配错误修复、废除 Proxy 的 Nashorn 脚本加速、站牌 GUI 虚拟滚动化等。
   * 详情: [`doc/KaizPatchX関連_パフォーマンス最適化.md`](./doc/KaizPatchX関連_パフォーマンス最適化.md)

2. **⏳ TPS / 服务器负载优化**
   * 彻底取消绝缘子、电线杆、占位铁轨、装饰物、彩绘等不必要的 Tick 更新、车辆 UUID 的 O(1) 索引化、静止车辆部件/列车 Tick/MovingMachine 优化、列车占用检测器/装饰架空线/道岔红石与 WebCTC 联动优化、`PacketNBT` 广播范围限制与 `DataMap` 同步优化、音效数据包听觉距离高速判定、MCTE 大规模方块替换 Diff 判定、GTNHLib 对象池线程安全化等。
   * 详情: [`doc/KaizPatchX関連_パフォーマンス最適化.md`](./doc/KaizPatchX関連_パフォーマンス最適化.md)

3. **🤝 兼容性与渲染错误修复**
   * 修复在 Angelica / OptiFine 环境下的 RTM/MCTE 渲染与光照问题（动态光源、被遮挡/嵌入方块内对象的光照改善、架空线光照、1.12.2 Manifest 标记现代化）、MCTE 选区编辑器瞄准空气时画面变白与深度遮挡修复、连挂列车行驶时的穿模防止（实验性）与编组（`Formation`）同步修复、转向架错误日志 NPE 崩溃修复、专用服务器崩溃修复、RecipePlusMod / 竹 Mod / H10BM 的透明玻璃/玻璃板/无缝玻璃楼梯/草方块渲染及 Angelica CTM 修复、LWJGL3ify 环境的 White-Chat Japanese IME 兼容、IntelliInput 启动卡死规避、JourneyMap × GTNHLib (DFU) 兼容性修复、竹 Mod 温泉水应用光影水面效果、以及其他周边模组的冲突。
   * 详情:
     * [`doc/Angelica・GTNHLib関連互換性修正.md`](./doc/Angelica・GTNHLib関連互換性修正.md)
     * [`doc/OptiFine・FastCraft関連互換性修正.md`](./doc/OptiFine・FastCraft関連互換性修正.md)
     * [`doc/KaizPatchX関連_バグ修正.md`](./doc/KaizPatchX関連_バグ修正.md)
     * [`doc/その他周辺Mod互換性修正.md`](./doc/その他周辺Mod互換性修正.md)

4. **✨ 新功能添加与更新日志**
   * 车辆遮挡雨雪与雨滴粒子进入车厢（保留雨声）、免重启重新加载模型包功能、两点间电线删除功能、车厢内广播用音效 API、玻璃 CTM 开关配置等。
   * *注意 (`standingRoomEnabled` / 车顶站立跟随)*: 配置中的 `standingRoomEnabled`（默认: `false`）目前处于 **WIP（未实现）** 状态，即使启用也不会生效。
   * 详情: [`doc/新規機能の使い方/`](./doc/新規機能の使い方/) / [`doc/変更履歴_1.0.0-Alpha18.md`](./doc/変更履歴_1.0.0-Alpha18.md)

---

## 🏗️ 架构

CrossTie 具有 **3 层补丁机制**，在合适的阶段安全地介入。

### 1. ASM CoreMod (`CrossTieCorePlugin`)
作为 `IFMLLoadingPlugin`，在 Minecraft 启动后的最初阶段运行。
* **ModDetector**: 扫描 `mods/` 文件夹，根据 JAR/ZIP/litemod 的文件名自动检测已安装的模组（自动排除纯模型包 ZIP 与 `mods/modelpacks/`）。
* **MinFo 检测与 Angelica 设置自动调整**: 如果检测到 MinFo，则强制将 `config/angelica-modules.cfg` 中的 `B:enableFontRenderer` 改写为 `false`。

### 2. ASM Class Transformer (`CrossTieClassTransformer`)
在类加载时，早于 Mixin 阶段直接修改字节码。完全避免了 Mixin 无法处理的"加载顺序问题"和"MixinTargetAlreadyLoadedException"。

| 目标类 / 方法 | 内容 |
| --- | --- |
| **GTNHLib 0.9.x** `MixinBlock_IconWrapper` | 将 `nhlib$getParticleIcon` 重定向到 `GtnhLibIconCompat` *(旧版本: GTNHLib 0.10.0+ 中已废弃，自动跳过)* |
| **Hodgepodge** `StringPooler$GuavaPooler` | 将 `getString(s)` 替换为 `s.intern()`（避免 Guava 类加载器冲突） |
| **NGTLib/RTM** `ScriptUtil` | `doScript(String)` → `ScriptUtilFallback.doScript(String)`（适配缺失 Nashorn 的环境） |
| **IntelliInput** `IntelliInput$1` | 将 `EnumWindows` 回调中的 `GetWindowText` 限制为当前进程，规避启动卡死 |
| **JourneyMap** `journeymap.*` | 将与 GTNHLib 最新 DFU（`DataResult` 接口化）的冲突重定向至 `JourneyMapDfuBridge` 修复 |
| **FML** `Loader` | 在 `sortModList()` 开头自动规范化 ModID 大小写差异 |
| **VariableColorLight** `ShaderBindTransformer` | 防御 `basicClass == null` 时抛出的 NPE |

### 3. Mixin (动态应用)
`CrossTieMixinPlugin` 会根据检测到的已安装模组，动态应用所需的 Mixin。
为防止早期类加载冲突，部分 Mixin 通过 `CrossTieLateMixinPlugin` 进行延迟加载（例如：ProjectRed、WebCTC、RecipePlusMod）。

详细的补丁内容，请参阅 `doc/` 目录下的各文档。

---

## 📥 安装方法

1. 将下载的 `CrossTie-*.jar` 放入 `mods` 文件夹。
2. 将必装前置 `UniMixins 0.3.1+` 放入 `mods` 文件夹。
3. 根据需要，添加 RTM / Angelica / Bamboo / IntelliInput 等目标模组。
4. 像往常一样启动游戏。

---

## 🛠️ 构建与开发

本项目使用 **RetroFuturaGradle (RFG)** 作为构建系统。

### 🧱 构建步骤
标准构建步骤。编译后的 `.jar` 文件将生成在 `build/libs/` 目录下。
```bash
./gradlew build --no-daemon
```

### 💻 开发环境设置

#### IntelliJ IDEA
1. 在命令提示符等中执行以下命令，生成 IDEA 用的项目文件。
```bash
./gradlew idea
```
2. 在 IntelliJ IDEA 中打开文件夹并导入项目。

#### Eclipse
1. 执行以下命令，生成 Eclipse 用的项目文件。
```bash
./gradlew eclipse
```
2. 在 Eclipse 中通过"将现有项目导入到工作空间"导入项目。

### ▶️ 在开发环境中运行
你可以使用 IDE 自动生成的运行配置（Run Configuration），或通过以下命令启动测试客户端：
```bash
./gradlew runClient
```