# SHARESPACE_DESIGN — Stage（Full Space）→ WindowContainer（Shared Space）全量重构设计

> 用户 2026-12-16 22:3x 指示：「做 Shared Space（共享空间）模式」+ 裁决「直接全量重构到
> Shared Space」（非先 spike）；per-eye（WebXR 立体）保留为后续独立线，不在本重构内。
> 现状真相源：[README.md](README.md)、[SYNC_DESIGN.md](SYNC_DESIGN.md)、PLAN §7。
> 设备：PICO Space Pro（B3110 / swan，PICO OS 6）+ emulator-5554。
>
> **执行状态（2026-12-16 22:5x，本会话）**：容器层迁移已完成并真机实证——
> **R5 SHARED_SPACE ✅ / R1 VST 透视 ✅ / Shared Space 多窗口桌面 ✅ / 无崩溃 + 启动链全通 ✅ /
> 视差在跑（POSE n=27.5）✅ / 同步链路零影响 ✅ / 60 tests 绿**（证据
> `evidence/ssharedspace-{launch,launch2}.png`，PLAN §7-51）。
> **残留收口（2026-12-17 12:1x 会话）**：R3 3D 不显示 = 内容锚点用了 Stage 期 floor-space
> 坐标（窗口体积裁切）⇒ 改锚窗口体积中心 (0,0,0) + 面板平移 delta；另 quilt 宽高比 bug
> （整网格比 vs 单格比）同会话修复（`display 0.354→0.405 m`，证据
> `evidence/ssharedspace-quilt-aspect-fixed.png`）。
> **本相回归（2026-12-17 per-eye 会话）**：SHARED_SPACE 启动链全通 + 正视目视（相框四边
> 完整 + quilt 充满开口）+ Full Space 往返（openStage/closeStage，PLAN §7-59）+ 同步闭环
> （album probe 15 / kill-sender watchdog / 缓存恢复）零影响；75 tests 绿。

## 0. 背景与问题陈述

1. **PICO OS 6 两种空间状态**（官方 [SpaceState 文档](https://developer-cn.picoxr.com/spatial-api/6.0.0/spatialpack/core/com.pico.spatial.core.container/-space-state/index.html)、
   [空间容器&空间状态](https://developer.picoxr.com/zh/document/spatial-sdk/learn-about-spatial-containers-and-space-states/)）：
   - **Shared Space（共享空间）**：多应用共存于同一空间（类 3D 桌面/多任务）；**仅支持
     WindowContainer**（Planar 2D / Volumetric 3D，有边界）。
   - **Full Space（独占空间）**：单应用独占；**「应用一旦打开 Stage，即运行在 Full Space」**；
     容纳一个 Stage + 同应用 WindowContainer。
2. **当前 app = Stage 架构 ⇒ 跑在 Full Space**：manifest `pico.spatial.stage.*` +
   `Main.kt` 的 `DefaultStage { PicoTheme { QuiltFrameStage() } }` + `LaunchActivity :
   SpatialLaunchActivity`。用户要求改为 Shared Space 模式（相框作为有边界空间容器与
   其他应用/现实共存，PICO OS 6 多任务范式）。
3. **SDK 可行性已确认（字节码实证，6.3.4）**：
   - `com.pico.spatial.ui.foundation.dsl.WindowContainerKt`：**`DefaultWindowContainer(scope,
     WindowContainerScope.() -> Unit)`** 与 `DefaultStage` 平行；完整版
     `WindowContainer(scope, name, Form, WindowContainerSize, resizeType, resizeRestriction,
     enableMaterialBackground, volumeAlignment, volumeBasePanelType, captionBarType,
     placement, activityClass, worldScale, content)`。
   - `Form`：`PLANAR`（2D）/ `VOLUMETRIC`（3D）/ `AUTOMATIC`。
   - `launch(::mainApp)` 入口与 `SpatialAppScope` 不变；`WindowContainerScope` 与 `StageScope`
     同为 `SpatialContainerScope` 标记接口（前者多 `WindowContainerConstraintsScope` 缩放约束）。
   - `SpatialView(modifier, content, attachments = AttachmentPanelBuilder.() -> Unit, …)` 与
     `AttachmentPanel` 是**作用域无关 composable/builder** ⇒ `QuiltFrameStage`（879 行，
     SpatialView + 4 个 AttachmentPanel）理论上可整体平移到 WindowContainer 作用域。
   - 空间态查询：`getSelfSpaceState()` / `getSpaceState(pid)` → `SpaceState.SHARED_SPACE /
     FULL_SPACE / UNKNOWN`（实证用；具体入口实现时定位）。

## 1. 目标架构

```
mac                                PICO（PICO OS 6）
quilt-sender (TCP :47654)  ←───    quilt app（Kotlin Spatial SDK）
                                     └─ WindowContainer（Form.VOLUMETRIC，有边界）
                                         ├─ SpatialView：3D quilt 相框 + 两邻混合 + 头姿视差
                                         └─ AttachmentPanel ×4：hud / album / transport / settings
                                     空间状态 = Shared Space（与其他应用/现实共存）
                                     背景 = 真实环境透视（Shared Space 内建）
```

- **内容/逻辑零改动**：QuiltCore / ParallaxCore / HeadPoseParallax / QuiltFrameRenderer /
  QuiltController / QuiltReceiver / VariantRegistry / QuiltUi（设计系统）——全部容器无关，
  原样保留。
- **改动面**：仅容器层（Main.kt 的 Stage→WindowContainer、manifest/launcher、面板定位锚定）。

## 2. 迁移映射（逐文件）

| 文件 | 改动 | 说明 |
|---|---|---|
| `Main.kt` | `DefaultStage {…}` → `DefaultWindowContainer {…}`（或带参 `WindowContainer(scope, name, Form.VOLUMETRIC, size, …)`） | 核心一行；Volumetric 承载 3D 相框 |
| `content/QuiltFrameStage.kt` | **预期零改动**（SpatialView/AttachmentPanel 作用域无关）；若编译期需要 `WindowContainerScope` 接收者则加 | 风险见 §3 |
| `AndroidManifest.xml` | `pico.spatial.stage.*` meta-data 不再适用（WindowContainer 不用 stage style）；launcher activity 核对 | **VST 硬约束张力见 §4** |
| `platform/LaunchActivity.kt` | `SpatialLaunchActivity` stub 核对是否适用于 WindowContainer 启动 | 实现时实证 |
| `platform/SpatialApplication.kt` | 不变（`QuiltController.init` 先于 `launch`） | — |
| render/ net/ core/ | **零改动** | 容器无关 |

## 3. 风险与验证计划（按风险排序，实现时逐项真机实证）

| # | 风险 | 验证方法 | 不过的退路 |
|---|---|---|---|
| R1 | **VST 透视背景**：Shared Space 是否内建真实环境透视；双 quad 混合架构（qb OPAQUE 不透底）在 WindowContainer 下是否保持「开口不透视穿底」 | 真机截图核对房间可见 + 开口内 quilt 不透明 | 若透视丢失 ⇒ 查 WindowContainer 背景/材质配置（`enableMaterialBackground`/surroundings）；仍不行 ⇒ 报用户裁决 |
| R2 | **AttachmentPanel 在 WindowContainer 的渲染/锚定**：4 个面板（hud/album/transport/settings）世界坐标定位（如 transport @(0,0.94,−1.19)）在「有边界容器」下是否一致 | 真机截图 + 行点击/下拉回归 | 面板随容器锚定漂移 ⇒ 调 Placement/尺寸/面板坐标 |
| R3 | **SpatialView 3D 在 Volumetric 容器**：相框 + 两邻混合 + roll 渲染正确性 | POSE 五项复验（n=27.5/0/55、roll±3、pitch 不动 n）+ 截图 | 渲染异常 ⇒ 查 Volumetric 尺寸/世界缩放（WorldScale） |
| R4 | **容器尺寸/放置**：WindowContainer 有边界 vs Stage 无边界；相框 1.2 m + 面板布局是否被裁切 | 真机截图核对可见世界半宽 | 调 WindowContainerSize / placement |
| R5 | **空间态实证**：`getSelfSpaceState()` 返回 SHARED_SPACE | logcat 打印 + 多应用共存观察 | — |
| R6 | **同步链路/缓存恢复/预取**：sender TCP、last-quilt 恢复、prefetch 在新容器下不变 | kill sender 复同步 + 缓存恢复 + TEX−POSE 负间隔 | 逻辑容器无关，预期零影响 |

## 4. VST 硬约束的处理（需用户知情）

- 现行硬约束（manifest 注释 + PLAN §7-31/34）：`pico.spatial.stage.style=1`（Mixed）**不动**，
  产品需求 = VST 透视背景。
- **本重构的机制替换**：WindowContainer/Shared Space **不使用** `pico.spatial.stage.style`
  （那是 Stage 的 manifest 键）；Shared Space 背景**内建真实环境透视**。⇒ 「stage.style=1
  这个字面值」将不再适用，但**「VST 透视背景」这一产品需求通过 Shared Space 内建透视保留**。
- **纪律**：R1 真机实证透视等价性（房间可见 + 开口不穿底）后才算守住硬约束的**意图**；
  若实证不等价 ⇒ 停，报用户裁决。manifest 的 stage.style 注释同步改写为「Shared Space
  内建透视」并互链本文件（不删历史决策记录）。

## 5. 实现顺序（风险优先的增量，非独立 spike）

> 用户裁决「直接全量重构」⇒ 不设独立 spike 阶段；但实现按「最危险假设先验证」排序，
> 每步真机实证后再推进（工程纪律，非改变全量目标）。

1. **骨架 + R1/R5**：`Main.kt` 换 `DefaultWindowContainer`（Form.VOLUMETRIC）+ 最小内容
   （一个 quilt 平面或占位）+ logcat 打印 `getSelfSpaceState()`；装机真机 ⇒ 验
   SHARED_SPACE + VST 透视 + 基础渲染。**这是全量重构的第一步，也是 R1 的实证点。**
2. **R3**：迁移完整 3D 相框（QuiltFrameRenderer + 头姿视差）⇒ POSE 五项复验。
3. **R2/R4**：迁移 4 个 AttachmentPanel（hud/album/transport/settings）+ 定位校准 ⇒
   2D 交互全回归（下拉/行点击/◁▷/shuffle/设置/热区）。
4. **R6**：同步链路 + 缓存恢复 + 预取复验。
5. **收尾**：manifest/launcher 清理 + 注释/文档（README、本文件、PLAN §7、两 skill）+
   回归测试（≥60）+ 证据 `evidence/ssharedspace-*`。

## 6. 验收清单

- [ ] `getSelfSpaceState()` = SHARED_SPACE（真机 logcat 实证）+ 多应用共存观察。
- [ ] VST 透视背景：房间可见 + 开口内 quilt 不透视穿底（截图证据，R1）。
- [ ] POSE 五项复验全中（n=27.5/0/55、roll±3、pitch 不动 n）。
- [ ] 2D 交互全回归：name 下拉、行点击同步、◁▷ 顺序/随机、shuffle、… 菜单、缩略图行、
      当前行✓/chip、自动轮播、热区 ≥44dp。
- [ ] 同步链路：kill sender ⇒ watchdog ERROR；重启 ⇒ 自动复同步 sha256 OK。
- [ ] 缓存恢复：重启 app ⇒ restoreLast() 渲染恢复。
- [ ] emulator 行为核对（无 sender-host.txt ⇒ 10.0.2.2 缺省）。
- [ ] `./gradlew testDebugUnitTest` ≥60 全绿。
- [ ] 证据 `evidence/ssharedspace-*` 入 evidence/；PLAN §7；两 skill 会话日志；HANDOFF 更新。

## 7. 明确不做（边界）

- per-eye（WebXR 立体）= 后续独立线（用户保留），不在本重构内。
- M2.2 上墙/锚点/GLB 真框（门控不变）。
- Blocks 云内容源（defer；blocks.glass 当前网络不可直连 + 需 Client ID 申请）。
- 多用户共享（PICO OS 6 Shared Space = 多应用共存，非多用户联网；如用户指多用户需另立项）。
- M0 语义只读不变（视差数学/混合架构不动）。
