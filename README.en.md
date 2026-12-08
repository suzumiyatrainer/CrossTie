# 🛠️ CrossTie

A comprehensive optimization and compatibility patch mod for RTM (RealTrainMod) related mods on Minecraft 1.7.10.

> ⚠️ **Build & Development Notice**:
> `src/main/java/jp/kaiz/atsassistmod/block/tileentity/TileEntityIFTTT.java` is a **compile-only dummy class (stub)** used to prevent compilation errors in CI environments (such as GitHub Actions).
> Since it is automatically excluded from the final production JAR during the build process, it does not affect game execution.

[🇯🇵 日本語](./README.md) | [🇺🇸 English](./README.en.md) | [🇰🇷 한국어](./README.ko.md) | [🇨🇳 简体中文](./README.zh-cn.md) | [🇹🇼 繁體中文](./README.zh-tw.md)

---

### 📝 Project Overview
CrossTie provides **rendering load reduction, update frequency suppression, and compatibility fixes** across multiple mods such as RTM / NGTLib / MCTE (KaizPatchX), Angelica, Bamboo, Ha10gen's BuildingMaterialMod (H10BM), IntelliInput, GTNHLib, Hodgepodge, LiteLoader / Macro / Keybind Mod, ProjectRed, CustomNPC+, JourneyMap, WebCTC, RecipePlusMod, lwjgl3ify / White-Chat, and more — all in a single JAR.

> 💡 **Auto-Detection Feature**: Target mods are automatically detected at launch, and the corresponding patches are enabled only if they exist.

---

## 📊 Status
[![Downloads(latest release)](https://img.shields.io/github/downloads/suzumiyatrainer/CrossTie/latest/total?style=flat-square&color=green&label=Downloads%28latest%20release%29)](https://github.com/suzumiyatrainer/CrossTie/releases/latest)

### 🔧 Environment & Build Status
| Item | Status / Version |
| --- | --- |
| **Build** | [![Build](https://github.com/suzumiyatrainer/CrossTie/actions/workflows/build-and-test.yml/badge.svg)](./.github/workflows/build-and-test.yml) |
| **Minecraft** | `1.7.10` |
| **Forge** | `10.13.4.1614` |
| **Java** | `25(mod:8)` |
| **Gradle** | `9.9.3` |
| **Required Mod** | `UniMixins 0.3.1+` |
| **Build System** | RetroFuturaGradle 2.0.4 |
| **Last Checked** | `2026-12-06` |

### 🔍 Internal Structure Index
* **Mixin Control**: [`CrossTieMixinPlugin.java`](./src/main/java/net/suzumiya/crosstie/mixins/CrossTieMixinPlugin.java)
* **Late Mixin Control**: [`CrossTieLateMixinPlugin.java`](./src/main/java/net/suzumiya/crosstie/late/CrossTieLateMixinPlugin.java)
* **ASM CoreMod**: [`CrossTieCorePlugin.java`](./src/main/java/net/suzumiya/crosstie/asm/CrossTieCorePlugin.java)
* **ASM Transformer**: [`CrossTieClassTransformer.java`](./src/main/java/net/suzumiya/crosstie/asm/CrossTieClassTransformer.java)
* **Detectable Mods**: `RealTrainMod`, `NGTLib`, `MCTE`, `Angelica`, `Bamboo`, `h10bm (Ha10gen's BuildingMaterialMod)`, `IntelliInput`, `GTNHLib`, `Hodgepodge`, `LiteLoader`, `MacroMod`, `Keybind Mod`, `RailMapCustom`, `MinFo`, `ProjectRed`, `CustomNPC+`, `JourneyMap`, `ATSAssist`, `SignPicture`, `ArchitectureCraft`, `WebCTC`, `RecipePlusMod`, `lwjgl3ify`, `White-Chat`

---

## 🚀 Recommended Configuration

Recommended mod versions for a smooth experience.

| Mod Name | Recommended Version | Category |
| --- | --- | --- |
| **CrossTie** | `1.0.0-Alpha18` | **Core** |
| **UniMixins** | `0.3.1+` | **Required** |
| **KaizPatchX** | `1.10.4` | Recommended |
| **Angelica** | `2.2.30+` | Recommended |
| **GTNHLib** | `0.11.52+` | Recommended |
| **Hodgepodge** | `2.7.193` | Optional |
| **ArchaicFix** | `0.8.0+` | Optional |
| **ShaderFixer** | `5.4+` | Optional |

---

## ⚡ What Does This Mod Do?

CrossTie collectively solves and provides the following **4 core features** regarding issues between RTM-related mods (KaizPatchX) and performance mods.

1. **🏃 FPS Optimization**
   * DisplayList rendering optimization for LargeRail and switch rails, distance-based rendering control and ultra-lightweight 1-VBO simplified rendering beyond 256m for machines, 1-VBO DisplayList caching for overhead wires/girders, signal DisplayList conversion, 2D Greedy Meshing for paint, MCTE miniature rendering optimization, GLHelper leak elimination, Angelica pass 1 FBO thrashing elimination, Arvo-method finite AABB caching, NGTTessellator buffer reallocation bug fix, proxy-free Nashorn script acceleration, signboard GUI virtual scrolling, etc.
   * Details: [`doc/KaizPatchX関連_パフォーマンス最適化.md`](./doc/KaizPatchX関連_パフォーマンス最適化.md)

2. **⏳ TPS / Server Load Optimization**
   * Complete removal of unnecessary tick updates for insulators, poles, dummy rails, ornaments, paint, etc., O(1) vehicle UUID indexing, idle vehicle part / train tick / MovingMachine optimization, train detector / decorative wire / switch rail RS / WebCTC integration optimization, `PacketNBT` range-limited broadcasting and `DataMap` sync optimization, fast hearing distance checks for sound packets, MCTE large-scale block replacement Diff checks, GTNHLib object pool thread-safety, etc.
   * Details: [`doc/KaizPatchX関連_パフォーマンス最適化.md`](./doc/KaizPatchX関連_パフォーマンス最適化.md)

3. **🤝 Compatibility & Rendering Bug Fixes**
   * RTM/MCTE rendering and lighting fixes under Angelica or OptiFine (dynamic lighting, occluded/embedded object lighting improvement, wire lighting, 1.12.2 manifest marker modernization), MCTE editor white-screen and depth-occlusion fix when aiming at air, connected train clipping prevention (experimental) and `Formation` synchronization recovery, bogie errorLog NPE crash fix, dedicated server crash fix, transparent glass / glass pane / seamless glass stair / grass block rendering and Angelica CTM fixes for RecipePlusMod / Bamboo / H10BM, White-Chat Japanese IME compatibility under LWJGL3ify, IntelliInput startup freeze workaround, JourneyMap × GTNHLib (DFU) compatibility fix, shader water effects for Bamboo Spa Water, and compatibility fixes for other surrounding mods.
   * Details:
     * [`doc/Angelica・GTNHLib関連互換性修正.md`](./doc/Angelica・GTNHLib関連互換性修正.md)
     * [`doc/OptiFine・FastCraft関連互換性修正.md`](./doc/OptiFine・FastCraft関連互換性修正.md)
     * [`doc/KaizPatchX関連_バグ修正.md`](./doc/KaizPatchX関連_バグ修正.md)
     * [`doc/その他周辺Mod互換性修正.md`](./doc/その他周辺Mod互換性修正.md)

4. **✨ New Features & Changelog**
   * Vehicle occlusion of rain, snow, and rain splash particles inside cabins (preserving rain sound), hot-reload of model packs without restart, 2-point wire removal feature, sound API for in-car announcements, glass CTM toggle configuration, etc.
   * *Note (`standingRoomEnabled` / Roof Standing Follow)*: `standingRoomEnabled` in the config (default: `false`) is currently **WIP (not implemented)** and has no effect even when enabled.
   * Details: [`doc/新規機能の使い方/`](./doc/新規機能の使い方/) / [`doc/変更履歴_1.0.0-Alpha18.md`](./doc/変更履歴_1.0.0-Alpha18.md)

---

## 🏗️ Architecture

CrossTie has a **3-layer patch mechanism** that safely intervenes at appropriate phases.

### 1. ASM CoreMod (`CrossTieCorePlugin`)
Runs in the very first phase immediately after Minecraft starts as an `IFMLLoadingPlugin`.
* **ModDetector**: Scans the `mods/` folder and automatically detects installed mods from JAR/ZIP/litemod filenames (automatically excludes modelpack-only ZIPs and `mods/modelpacks/`).
* **MinFo Detection + Angelica Settings Auto-Adjustment**: If MinFo is detected, forcibly rewrites `B:enableFontRenderer` in `config/angelica-modules.cfg` to `false`.

### 2. ASM Class Transformer (`CrossTieClassTransformer`)
Directly rewrites bytecodes at class loading, before the Mixin phase. It completely avoids "load order issues" and "MixinTargetAlreadyLoadedException" that Mixins cannot handle.

| Target Class / Method | Action |
| --- | --- |
| **GTNHLib 0.9.x** `MixinBlock_IconWrapper` | Redirects `nhlib$getParticleIcon` to `GtnhLibIconCompat` *(deprecated in GTNHLib 0.10.0+; auto-skipped)* |
| **Hodgepodge** `StringPooler$GuavaPooler` | Replaces `getString(s)` with `s.intern()` to avoid Guava classloader conflicts |
| **NGTLib/RTM** `ScriptUtil` | Replaces `doScript(String)` with `ScriptUtilFallback.doScript(String)` (for environments without Nashorn) |
| **IntelliInput** `IntelliInput$1` | Restricts `GetWindowText` in the `EnumWindows` callback to the current process to prevent startup freezes |
| **JourneyMap** `journeymap.*` | Redirects DFU calls to `JourneyMapDfuBridge` to fix conflicts with GTNHLib's newer DFU (`DataResult` interface change) |
| **FML** `Loader` | Automatically normalizes ModID case differences at the start of `sortModList()` |
| **VariableColorLight** `ShaderBindTransformer` | Guards against NPE when `basicClass == null` |

### 3. Mixin (Dynamic Application)
`CrossTieMixinPlugin` dynamically applies only the necessary Mixins based on the detected installed mods.
To avoid early classloading issues, some Mixins are applied via deferred loading through `CrossTieLateMixinPlugin` (e.g., ProjectRed, WebCTC, RecipePlusMod).

Please refer to the documents in the `doc/` directory for detailed patch contents.

---

## 📥 Installation

1. Place the downloaded `CrossTie-*.jar` in your `mods` folder.
2. Place the required `UniMixins 0.3.1+` in your `mods` folder.
3. Add target mods like RTM / Angelica / Bamboo / IntelliInput depending on your purpose.
4. Launch the game as usual.

---

## 🛠️ Build and Development

This project uses **RetroFuturaGradle (RFG)** as the build system.

### 🧱 Build Instructions
Standard build procedure. The compiled `.jar` file will be generated in `build/libs/`.
```bash
./gradlew build --no-daemon
```

### 💻 Development Environment Setup

#### IntelliJ IDEA
1. Run the following command in a command prompt to generate project files for IDEA.
```bash
./gradlew idea
```
2. Open the folder in IntelliJ IDEA and import the project.

#### Eclipse
1. Run the following command to generate project files for Eclipse.
```bash
./gradlew eclipse
```
2. Import the project in Eclipse via "Import existing projects into workspace".

### ▶️ Running in the Development Environment
You can start the test client by using the automatically generated Run Configuration in the IDE, or by running the following command:
```bash
./gradlew runClient
```