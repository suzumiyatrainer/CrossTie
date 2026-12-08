# 🛠️ CrossTie

Minecraft 1.7.10용 RTM(RealTrainMod) 관련 모드 종합 최적화 및 호환성 패치 모드입니다.

> ⚠️ **빌드 및 개발 시 주의 사항**:
> `src/main/java/jp/kaiz/atsassistmod/block/tileentity/TileEntityIFTTT.java`는 CI 환경(GitHub Actions 등)에서의 컴파일 오류를 방지하기 위한 **컴파일 전용 더미 클래스(스텁)**입니다.
> 빌드 시 최종 배포 JAR 파일에서는 자동으로 제외(exclude)되므로, 게임 실행 시 동작에는 영향을 주지 않습니다.

[🇯🇵 日本語](./README.md) | [🇺🇸 English](./README.en.md) | [🇰🇷 한국어](./README.ko.md) | [🇨🇳 简体中文](./README.zh-cn.md) | [🇹🇼 繁體中文](./README.zh-tw.md)

---

### 📝 프로젝트 개요
CrossTie는 RTM / NGTLib / MCTE (KaizPatchX), Angelica, Bamboo(대나무 모드), Ha10gen's BuildingMaterialMod (H10BM), IntelliInput, GTNHLib, Hodgepodge, LiteLoader / Macro / Keybind Mod, ProjectRed, CustomNPC+, JourneyMap, WebCTC, RecipePlusMod, lwjgl3ify / White-Chat 등 여러 모드에 걸친 **렌더링 부하 감소, 업데이트 빈도 억제 및 호환성 수정**을 단일 JAR로 제공합니다.

> 💡 **자동 감지 기능**: 대상 모드는 시작 시 자동으로 감지되며, 존재하는 경우에만 해당 패치가 활성화됩니다.

---

## 📊 상태
[![Downloads(latest release)](https://img.shields.io/github/downloads/suzumiyatrainer/CrossTie/latest/total?style=flat-square&color=green&label=다운로드%20수%28최신%20릴리스%29)](https://github.com/suzumiyatrainer/CrossTie/releases/latest)

### 🔧 실행 환경 & 빌드 상태
| 항목 | 상태 / 버전 |
| --- | --- |
| **Build** | [![Build](https://github.com/suzumiyatrainer/CrossTie/actions/workflows/build-and-test.yml/badge.svg)](./.github/workflows/build-and-test.yml) |
| **Minecraft** | `1.7.10` |
| **Forge** | `10.13.4.1614` |
| **Java** | `25(mod:8)` |
| **Gradle** | `9.9.3` |
| **필수 모드** | `UniMixins 0.3.1+` |
| **빌드 시스템** | RetroFuturaGradle 2.0.4 |
| **최종 확인** | `2026-12-06` |

### 🔍 내부 구조 인덱스
* **Mixin 제어**: [`CrossTieMixinPlugin.java`](./src/main/java/net/suzumiya/crosstie/mixins/CrossTieMixinPlugin.java)
* **Late Mixin 제어**: [`CrossTieLateMixinPlugin.java`](./src/main/java/net/suzumiya/crosstie/late/CrossTieLateMixinPlugin.java)
* **ASM CoreMod**: [`CrossTieCorePlugin.java`](./src/main/java/net/suzumiya/crosstie/asm/CrossTieCorePlugin.java)
* **ASM Transformer**: [`CrossTieClassTransformer.java`](./src/main/java/net/suzumiya/crosstie/asm/CrossTieClassTransformer.java)
* **감지 가능 모드**: `RealTrainMod`, `NGTLib`, `MCTE`, `Angelica`, `Bamboo`, `h10bm (Ha10gen's BuildingMaterialMod)`, `IntelliInput`, `GTNHLib`, `Hodgepodge`, `LiteLoader`, `MacroMod`, `Keybind Mod`, `RailMapCustom`, `MinFo`, `ProjectRed`, `CustomNPC+`, `JourneyMap`, `ATSAssist`, `SignPicture`, `ArchitectureCraft`, `WebCTC`, `RecipePlusMod`, `lwjgl3ify`, `White-Chat`

---

## 🚀 권장 구성

원활한 플레이를 위한 권장 모드 버전 구성입니다.

| 모드명 | 권장 버전 | 구분 |
| --- | --- | --- |
| **CrossTie** | `1.0.0-Alpha18` | **코어** |
| **UniMixins** | `0.3.1+` | **필수** |
| **KaizPatchX** | `1.10.4` | 권장 |
| **Angelica** | `2.2.30+` | 권장 |
| **GTNHLib** | `0.11.52+` | 권장 |
| **Hodgepodge** | `2.7.193` | 선택 |
| **ArchaicFix** | `0.8.0+` | 선택 |
| **ShaderFixer** | `5.4+` | 선택 |

---

## ⚡ 이 모드의 기능

CrossTie는 RTM 관련 모드군(KaizPatchX)과 성능 최적화 모드군 사이에서 발생하는 다음 **4가지 핵심 항목**을 통합하여 해결하고 제공합니다.

1. **🏃 FPS 최적화**
   * LargeRail·분기 레일 DisplayList 렌더링 최적화, 기계류 전반의 거리별 렌더링 제어 및 256m 이원 1-VBO 초경량 간략 렌더링, 가선·거더교의 1-VBO DisplayList 캐싱, 신호기 DisplayList화, 페인트 2D Greedy Meshing, MCTE 미니어처 렌더링 최적화, GLHelper 누수 근절, Angelica pass 1 FBO 스래싱 근절, Arvo 방식 유한 AABB 캐시, NGTTessellator 버퍼 재할당 버그 수정, Proxy 폐지를 통한 Nashorn 스크립트 고속화, 표지판 GUI 가상 스크롤화 등.
   * 자세히: [`doc/KaizPatchX関連_パフォーマンス最適化.md`](./doc/KaizPatchX関連_パフォーマンス最適化.md)

2. **⏳ TPS / 서버 부하 최적화**
   * 애자·가선주·더미 레일·장식·페인트 등의 불필요한 Tick 업데이트 완전 폐지, 차량 UUID O(1) 인덱싱, 정지 차량 파츠·열차 Tick·MovingMachine 최적화, 재선 감지 센서·장식 가선·분기 레일 RS / WebCTC 연동 최적화, `PacketNBT` 전송 범위 제한·`DataMap` 동기화 최적화, 음향 패킷 수신 거리 고속 판정, MCTE 대규모 블록 교체 Diff 판정, GTNHLib 객체 풀 스레드 안전화 등.
   * 자세히: [`doc/KaizPatchX関連_パフォーマンス最適化.md`](./doc/KaizPatchX関連_パフォーマンス最適化.md)

3. **🤝 호환성 및 렌더링 버그 수정**
   * Angelica / OptiFine 환경에서의 RTM/MCTE 렌더링·라이팅 수정(동적 광원·매몰/차폐 오브젝트 광원 개선·가선 라이팅·1.12.2 매니페스트 마커 현대화), MCTE 에디터 공중 조준 시 화면 백화·깊이 차폐 수정, 연결 차량 주행 시 겹침 방지(실험적) 및 편성(`Formation`) 동기화 복구, 대차 오류 로그 NPE 크래시 수정, 전용 서버 크래시 수정, RecipePlusMod / 대나무 모드 / H10BM의 투명 유리·유리판·심리스 유리 계단·잔디 블록 렌더링 및 Angelica CTM 수정, LWJGL3ify 환경에서의 White-Chat Japanese IME 호환, IntelliInput 시작 시 프리징 회피, JourneyMap × GTNHLib (DFU) 호환성 수정, 대나무 모드 온천수에 셰이더 수면 효과 적용, 기타 주변 모드 충돌 수정.
   * 자세히:
     * [`doc/Angelica・GTNHLib関連互換性修正.md`](./doc/Angelica・GTNHLib関連互換性修正.md)
     * [`doc/OptiFine・FastCraft関連互換性修正.md`](./doc/OptiFine・FastCraft関連互換性修正.md)
     * [`doc/KaizPatchX関連_バグ修正.md`](./doc/KaizPatchX関連_バグ修正.md)
     * [`doc/その他周辺Mod互換性修正.md`](./doc/その他周辺Mod互換性修正.md)

4. **✨ 새로운 기능 추가 및 변경 내역**
   * 차량의 비·눈·빗방울 파티클 차내 유입 방지(빗소리 유지), 재시작 없는 모델 팩 재로드 기능, 2점간 와이어 삭제 기능, 차내 방송용 사운드 API, 유리 CTM 활성화/비활성화 설정 등.
   * *참고 (`standingRoomEnabled` / 열차 지붕 탑승 추종)*: Config의 `standingRoomEnabled`(기본값: `false`)는 현재 **WIP(미구현)** 상태이며, 활성화해도 작동하지 않습니다.
   * 자세히: [`doc/新規機能の使い方/`](./doc/新規機能の使い方/) / [`doc/変更履歴_1.0.0-Alpha18.md`](./doc/変更履歴_1.0.0-Alpha18.md)

---

## 🏗️ 아키텍처

CrossTie는 적절한 단계에서 안전하게 개입하는 **3계층 패치 메커니즘**을 가지고 있습니다.

### 1. ASM CoreMod (`CrossTieCorePlugin`)
Minecraft 시작 직후 가장 초기 단계에서 `IFMLLoadingPlugin`으로 작동합니다.
* **ModDetector**: `mods/` 폴더를 스캔하여 JAR/ZIP/litemod 파일명에서 설치된 모드를 자동 감지(모델 팩 전용 ZIP 및 `mods/modelpacks/`는 자동 제외).
* **MinFo 감지 + Angelica 설정 자동 조정**: MinFo가 감지된 경우 `config/angelica-modules.cfg`의 `B:enableFontRenderer`를 강제로 `false`로 재작성합니다.

### 2. ASM Class Transformer (`CrossTieClassTransformer`)
Mixin 단계 이전 클래스 로드 시에 바이트 코드를 직접 재작성합니다. Mixin으로 해결할 수 없는 '로드 순서 문제'나 'MixinTargetAlreadyLoadedException'을 완벽하게 회피합니다.

| 대상 클래스 / 메서드 | 내용 |
| --- | --- |
| **GTNHLib 0.9.x** `MixinBlock_IconWrapper` | `nhlib$getParticleIcon`을 `GtnhLibIconCompat`으로 리디렉션 *(구버전: GTNHLib 0.10.0+ 에서는 폐지됨 / 자동 스킵)* |
| **Hodgepodge** `StringPooler$GuavaPooler` | `getString(s)` → `s.intern()`으로 치환 (Guava 클래스 로더 충돌 회피) |
| **NGTLib/RTM** `ScriptUtil` | `doScript(String)` → `ScriptUtilFallback.doScript(String)` (Nashorn 부재 환경 대응) |
| **IntelliInput** `IntelliInput$1` | `EnumWindows` 콜백의 `GetWindowText`를 자체 프로세스로 제한하여 시작 시 프리징 회피 |
| **JourneyMap** `journeymap.*` | GTNHLib의 최신 DFU(`DataResult`의 interface화)와의 충돌을 `JourneyMapDfuBridge`로 리디렉션하여 복구 |
| **FML** `Loader` | `sortModList()` 선두에서 ModID의 대소문자 차이를 자동 정규화 |
| **VariableColorLight** `ShaderBindTransformer` | `basicClass == null` 시 발생하는 NPE 방어 |

### 3. Mixin (동적 적용)
`CrossTieMixinPlugin`이 감지된 설치 모드에 따라 필요한 Mixin만을 동적으로 적용합니다.
클래스 로더 문제를 방지하기 위해 일부 Mixin은 `CrossTieLateMixinPlugin`을 통한 지연 로드로 적용됩니다（예: ProjectRed, WebCTC, RecipePlusMod）.

상세한 패치 내용은 `doc/` 디렉터리 내의 각 문서를 참조해 주십시오.

---

## 📥 설치 방법

1. 다운로드한 `CrossTie-*.jar`를 `mods` 폴더에 넣습니다.
2. 필수 모드인 `UniMixins 0.3.1+`를 `mods` 폴더에 넣습니다.
3. 목적에 따라 RTM / Angelica / Bamboo / IntelliInput 등의 대상 모드를 추가합니다.
4. 평소처럼 게임을 시작합니다.

---

## 🛠️ 빌드 및 개발

이 프로젝트는 빌드 시스템으로 **RetroFuturaGradle (RFG)**을 사용하고 있습니다.

### 🧱 빌드 방법
표준 빌드 절차입니다. 컴파일된 `.jar` 파일은 `build/libs/` 내에 생성됩니다.
```bash
./gradlew build --no-daemon
```

### 💻 개발 환경 설정

#### IntelliJ IDEA
1. 명령 프롬프트 등에서 다음 명령을 실행하여 IDEA용 프로젝트 파일을 생성합니다.
```bash
./gradlew idea
```
2. IntelliJ IDEA에서 폴더를 열고 프로젝트를 가져옵니다.

#### Eclipse
1. 다음 명령을 실행하여 Eclipse용 프로젝트 파일을 생성합니다.
```bash
./gradlew eclipse
```
2. Eclipse에서 '기존 프로젝트를 작업 공간으로 가져오기'를 통해 프로젝트를 불러옵니다.

### ▶️ 개발 환경에서 실행
IDE 내에서 자동 생성된 실행 설정(Run Configuration)을 사용하거나, 다음 명령으로 테스트용 클라이언트를 시작할 수 있습니다.
```bash
./gradlew runClient
```