# CODE_REVIEW — mac2pico 代码项目审查 pass（2026-12-16 21:45 用户指示）

> 范围：`mac2pico/` 全量（app main+test Kotlin、sender、tools、vectors、
> manifest、文档）。纪律（PLAN §7-44）：**本 pass 代码改动只动注释/文档，
> 不动语义**；必须动逻辑的问题单列 §4 报告用户裁决，不夹带。
> 回归基线：`./gradlew testDebugUnitTest` **56 tests / 0 failures**（改动前
> 与改动后各跑一次，均绿）。
> 种子扫描修正：PLAN §7-44 称「零 KDoc = 4 个 main 文件 + 7 个 test 文件」；
> 实测复核（2026-12-16 21:5x）7 个 test 文件**均已有模块级 KDoc**（M1.0/
> M1.3/设计 pass 期间补齐），真正零 KDoc 的只有 Main.kt / HomeStage.kt /
> LaunchActivity.kt / SpatialApplication.kt 四个。种子扫描结论按此修正。

## 1. KDoc / 注释完善（已修，全部为注释改动）

| # | 发现 | 处置 | 理由 |
|---|---|---|---|
| A1 | 4 个零 KDoc 文件：`Main.kt` / `HomeStage.kt` / `LaunchActivity.kt` / `SpatialApplication.kt` | **fix**：各补模块头 KDoc（imports 之后，项目惯例） | 写「为什么」：Main = 单 Stage 组合根（第二 Stage 会分裂 Mixed-VST 契约）；LaunchActivity = SDK stub（manifest LAUNCHER 入口，stage-style meta-data 由 SDK 读取）；SpatialApplication = init 顺序约束（controller context 必须先于 composition，否则复现 M1.3「quilt 无法显示」竞态类）；HomeStage = 未引用模板残留（见 B1） |
| A2 | 公共 API 缺 doc comment：`QuiltUi.kt` 12 个图标 composable + `labelSecondary` + `VariantChip`；`QuiltController.kt` Phase/UiState/host/port/init/PlayMode/togglePlayMode/loadPlayMode/carouselInterval/autoPlay/setCarouselInterval/toggleAutoPlay；`QuiltFrameRenderer.kt` headCfg/hudText/release | **fix**：逐一补 KDoc（一行语义 + 必要的「为什么」） | QuiltTokens/QuiltThumbnails/RowThumbnail/PressableBox/IconPressable/Spinner 与 QuiltController 主要 ops（startReceive/requestAlbumNow/restoreLast/startWatchdog/step/pickNextIndex/variants/flipsFor）原已有 KDoc，复核通过 |
| A3 | 「为什么」类注释覆盖核对（激活提示词点名 5 项） | **核对 + 1 处加固** | ① 预取动机 = `prefetchNeighborhood` KDoc 已写（串流 view change 根因）✓；② 锚定=中心实测 = QuiltFrameStage album attachment 注释已写（320dp@0.85 实测推翻 top 假设）✓；③ Mixed 硬约束 = **加固** AndroidManifest 注释（HARD CONSTRAINT 段 + 互链 PLAN §7-31/34 + ops skill）；④ 双 quad 混合 bisect 结论 = renderer KDoc + README §5-1 已写（bisect-5/6/9 链）✓；⑤ marker hook 测试 affordance = QuiltFrameStage demoModes 注释已写（含「收工删 marker」）✓ |
| A4 | 过期注释：`AlbumEntry` 注释称「M1.3 UI reads this」 | **fix**：改为「legacy 注释过期——下拉读 sender LIST StateFlow，非本地注册表」 | 设计 pass 后 UI 数据源已变；过期注释误导读者 |
| A5 | KDoc 惯例核对 | **通过** | 全部 KDoc 块在 imports 之后；无 `*/` 出现在 KDoc 内（PLAN §7 M1.0 编译期踩坑）；中英混排沿用项目现状 |

## 2. 死代码 / 命名审计（清点 + 文档化；本 pass 不删代码）

| # | 发现 | 处置 | 理由 |
|---|---|---|---|
| B1 | `HomeStage.kt` = `pico-cli project create` 模板残留：空 composable + ~15 个未引用 imports；全仓无引用（仅 build 产物字符串命中） | **defer**（已加 KDoc 标注 UNUSED） | 删除属代码改动，超出「只动注释」边界；列入 §4 请用户裁决 |
| B2 | `QuiltController.nMaxOf` 无引用（运行时 HUD 经 `renderer.hudText()` 直接调 `ParallaxCore.nMax`） | **defer**（已加审计注释） | 验证 affordance（logcat 交叉核对 sender manifest）；删除请用户裁决 |
| B3 | `QuiltController.album()` + `AlbumEntry` 自设计 pass 起无引用（UI 读 sender LIST） | **defer**（已加审计注释 + 修正过期注释 A4） | 设备端缓存视图，未来离线/验证可用 |
| B4 | 调试旋钮 `DEBUG_FIXED_FU`（renderer）/ `tileCropFlipV`（renderer） | **fix（文档）**：KDoc 加固为「debug/calibration knob — 勿带着非默认值出厂」 | 二者均有证据价值：前者是 bisect 混合验证工具（钉住 0.5 观察 qa），后者是 README §5-2 记录的单点全局修正（引擎 UV v-origin 万一翻转的预案，探针已证明当前正立）；移除会丢失 bisect/校准 affordance |
| B5 | `ParallaxCore` 6 个函数仅 test 引用：`poseToViewNumber` / `rollFromPose` / `nearestAt` / `sampleAt` / `crosshairAt` / `rasterCellViewNumber` | **keep（文档）**：模块头加审计说明 | 该对象是 parallax.js 的 1:1 移植，golden vectors 回放覆盖每个公共函数；删任一个都破坏「移植完整性」契约（README §4.1 映射表逐条对应） |
| B6 | `QuiltController.host` 硬编码 `10.0.2.2`（emulator loopback），真机不可达 | **defer → 已实现（§4-2，PLAN §7-47）** | 真机验证前置代码项（host override：files/sender-host.txt，缺省回退 10.0.2.2，纯函数 resolveHostOverride 单测 HostOverrideTest 4 用例）——逻辑改动，审查 pass 后单独执行；真机实证：watchdog `failed to connect to /10.0.2.2`（PLAN §7-46） |
| B7 | `QuiltFrameRenderer.release()` 未接线（无 dispose 路径调用） | **defer**（已加审计注释） | Stage 生命周期 = 进程；M2.2 换框/释放纪律的参考实现（buildFrameGeometry 与其镜像） |
| B8 | 命名审计：「frame」一词四义——wire 帧 `QuiltFrame`（net）/ 头姿帧 `HeadFrame`（render）/ UI Stage `QuiltFrameStage` / 产品「相框 frame」；`QuiltReceiver.kt` 文件主类实为 `QuiltTransport`（README §4.3 已映射）；tile（逐视角裁剪纹理，README §5-2）vs cell（网格/raster 位置，BlendCell、blendI0/i1） | **document，不改名** | 改名 = 代码改动 + 高波及（测试/文档/日志 grep 全失效），收益仅美观；术语现状与 PLAN/README/skill 文档一致（quilt/variant/tile/blend 用词核对无冲突） |
| B9 | `ExampleUnitTest` / `ExampleInstrumentedTest` 模板冒烟测试 | **keep** | 计入 56 tests；零成本；模板基线 |
| B10 | main 源 TODO/FIXME/HACK 扫描 | **通过** | 全仓仅 `DEBUG_` 前缀命中（= B4 旋钮，已文档化）；无遗留标记 |

## 3. 文档完善（已修）

| # | 项 | 处置 |
|---|---|---|
| C1 | `mac2pico/README.md`（206 行，M1.4 基线） | **fix**：新增 §10 设计 pass（token/组件/证据 + 预取/流式 view change）、§11 运行工具（sender 直起/inject-pose/quilt_ops/marker hook/emulator 重启配方）、§12 真机准备（host override 计划 + 串流连续性预检 + 门控）；§2.2 测试数 51→56；§8 已知限制更新（缓存 6→8 + 预取、host 硬编码条目）；§9 决策索引更新（PLAN §7-1..45 + 本文件）；两 skill 互链 |
| C2 | 模块 README 缺失 | **fix**：`app/README.md`、`sender/README.md`、`tools/README.md` 各补最小 README（用途/构建/入口） |
| C3 | AndroidManifest 注释与 stage-style 决策日志互链 | **fix**（A3-③）：HARD CONSTRAINT 段互链 PLAN §7-31/34 + ops skill |
| C4 | 两 skill 与 README 互链核对 | **fix**：README §11 指向 `skills/pico-quilt-ops.md` / `pico-quilt-design.md`（workspace 相对路径注明）；两 skill 会话日志收工追加（不删改历史） |

## 4. 需用户裁决的条目（逻辑改动，未夹带进本 pass）

1. **B1 删除 `HomeStage.kt`**（未引用模板残留 + 无用 imports）——建议删；
   或保留作 SDK 模板参照。
2. **B2/B3/B7 死代码处置**：`nMaxOf` / `album()`+`AlbumEntry` / `release()`
   ——建议保留（验证 affordance，已文档化）；如要求精简可删。
3. ~~**B6 host override 实现**~~ **已完成（2026-12-16 §4-2，PLAN §7-47）**：
   `files/sender-host.txt` + `resolveHostOverride` 纯函数 + HostOverrideTest
   （60 tests 绿）；emulator 无文件行为零变化。剩余用户裁决项 = 1/2/4。
4. **B8 `QuiltReceiver.kt` → `QuiltTransport.kt` 文件改名**——纯美观，
   建议不做（波及测试/文档引用）。

## 5. 回归

- 改动前基线：56 tests / 0 failures（BUILD SUCCESSFUL，2026-12-16 审查 pass 会话）。
- 改动后：`./gradlew testDebugUnitTest` **BUILD SUCCESSFUL，56 tests / 0 failures**
  （含全部注释改动后复跑；PLAN §7-45）。
- 代码改动清单（全部注释/文档，零语义）：Main.kt、HomeStage.kt、
  LaunchActivity.kt、SpatialApplication.kt、QuiltUi.kt、QuiltController.kt、
  QuiltFrameRenderer.kt、ParallaxCore.kt、AndroidManifest.xml（XML 注释）。
- 文档改动：README.md（§8–§13 新增/重排 + §0/§2.2 修订）、CODE_REVIEW.md（本文件）、
  app/README.md、sender/README.md、tools/README.md（新建）、PLAN.md §7-45、
  skills/pico-quilt-{ops,design}.md 会话日志追加。

## 6. 受保护代码（PROTECTED — 用户确认在用，勿删勿改，需改先停报）

> 登记纪律：凡用户**目视确认在用/正确**的功能，其代码在顶部加
> `⚠️ PROTECTED` banner；后续任何会话（含 marker 清理、死代码精简、重构）
> **不得删改**，确需改动 = 停报请用户裁决。与 M0 只读核心
> （ParallaxCore/QuiltCore/HeadPoseParallax 映射数学）同等待遇。

### 6.1 双目视差 / per-eye 立体（binocular stereo parallax）

**状态**：用户确认在用。2026-12-17 目视「深度自然正确」→ 本会话 14:3x 重挂
marker 后用户复确认「现在好了」。设备 PB3210MGLC040371B / Shared Space。

**受保护代码清单**（均已加 `⚠️ PROTECTED` banner）：

| 文件 | 范围 | 职责 |
|---|---|---|
| `app/.../content/StereoProbe.kt` | 全文件 | 双目视差核心：per-eye (n_L,n_R) 对 → SideBySide 合成 + 半分辨率解码缓存 + **stale-cache 失效（`invalidateCache`/`cacheEpoch`，2026-12-17 §7-1 用户批准新增）** |
| `app/.../render/PerEyeParallax.kt` | 全文件 | per-eye 视图数学：θ_eye = head yaw ± atan(IPD/2/视距)（复用 M0 viewNumberFromYaw，只读） |
| `app/.../content/QuiltFrameStage.kt` | `stereoProbe` marker 读取 + poll 循环（含**切换时 `invalidateCache` + `stereoPair`/`stereoBitmap` 重置**，2026-12-17 §7-1）、`id="stereo"` AttachmentPanel、`stereoAttachment` 定位段 | 双目面板的呈现 + 每帧重建驱动 + 开口定位 |

**关键依赖（丢失即功能消失）**：

- ⚠️ **marker `files/demo-stereo.txt` 是产品依赖，不是可随手清的测试钩子**。
  双目效果**仅在此 marker 存在时渲染**。上一阶段收工按「marker 收工删」纪律清理
  时误删了它 ⇒ 双目效果消失（用户报「视差被改没了」的根因）。**收工清理 marker
  时严禁删除 `demo-stereo.txt`**（其余 demo-* 钩子可删）。
- 数据源链：HMDTrackingProvider（Shared Space 头姿）→ `renderer.dyawRightRad`
  → `StereoProbe.perEyeIntPair` → `PerEyeParallax.perEyeViews` → (n_L,n_R)。
  头动只改变**显示哪一对**视图；双目深度本身由 StereoImage(SideBySide) 的
  左右半分别路由到左右眼产生（静止头也成立）。

**已知限制（产品化 §2 待办，非破坏项）**：当前为 marker 门控的诊断探针
（decode-bound，扫掠中位 ~0.6 s/对）。§2 目标 = 升级为开口本身的正式 per-eye
立体呈现（≤100 ms/对）。产品化重写时**必须保留上述视觉语义**（单格宽高比、
开口「照片纸」位置、eyeSign 深度方向、钳制边缘 spread=0）。

## 7. 2026-12-17 14:4x 会话 pass（双目 stale-cache 修补 + 文档注释体系）

> 纪律沿用：§1 = 受保护代码的**用户批准修补**（用户报 bug + 口头批准「需要
> 修补」，视觉语义不变）；§2 = 只动注释/文档零语义。回归基线：改动前 75
> tests 绿 → 改动后 **77 tests / 0 failures**（+StereoCacheTest 2）。

### 7-1 双目 stale-cache 修补（受保护代码，用户批准）

- **症状**（用户报）：切换 quilt（◁▷ / 行点击 / 轮播）后立体面板仍显示旧
  quilt——「是不是背后还藏了一张没视差的 quilt？」= stale cache 残影，非多
  一张 quilt。
- **根因**：`StereoProbe` 的 `compositeCache`（键 `(nL,nR)`）/`halfCache`
  （键视图号 n）module 级、不含 quilt 身份、跨切换常驻；切换后头不动 ⇒
  per-eye 对不变 ⇒ `pairChanged` 误拒 + 缓存命中旧 quilt 数据。叠加
  QuiltFrameStage `stereoPair`（remember）切换时不重置。mono 管线无此问题
  （buildFrameGeometry 换 quilt 清 decodedTiles/tileTextures）——**未动 mono**。
- **修复（方案 A + 世代防回填）**：
  - `StereoProbe.invalidateCache()`：清两级缓存并 bump `cacheEpoch`；
    `buildBitmap` 入口捕获 epoch、所有缓存插入带 epoch 守卫、过期构建返回
    null（防已取消的旧协程把旧 quilt bitmap 赋回 `stereoBitmap`）。
  - **不 recycle() 的偏离说明**（提示词方案 A 原文含 recycle）：composite 是
    compose ImageBitmap（无公开 recycle）且可能仍绑定 StereoImage 纹理；
    half 可能被在途构建使用——recycle 任一都会 renderer crash。清引用即达
    内存目的（旧 quilt bitmap 不再被 module 缓存钉住，GC 释放）。
  - QuiltFrameStage poll effect 顶部：`invalidateCache()` + `stereoPair =
    null`（首 poll 必重建）+ `stereoBitmap = null`（首个重建前不残留旧立体；
    短暂空窗显示新 quilt mono，与 mono 管线清缓存行为一致——残留旧立体恰是
    用户所报 bug，故选清除而非保留）。
  - 锁结构调整：两级缓存 + epoch 统一 `cacheLock`（原 per-map 锁从不嵌套，
    epoch 检查跨两 map，单锁免嵌套次序风险）。
- **视觉语义保留核对**：单格宽高比 / 开口「照片纸」位置 / eyeSign / 钳制
  spread=0 —— 全部未触碰（仅缓存生命周期）。
- **真机验证**：装机重启后 logcat 见 `stereo cache invalidated (quilt
  switch, epoch=1/2)` + `stereo v3 L=… R=…`；**切换跟随 = 待用户头显目视
  确认**（VR 3D 不进截图；本会话已主动请用户验证）。
- 单测：`StereoCacheTest`（invalidate 幂等 + cacheSizes、pairChanged 门控
  语义）。epoch 竞态本体需真实 ImageBitmap，归设备侧 log 验证
  （`stereo build discarded as stale`）。

### 7-2 文档注释体系（零语义）

| # | 发现 | 处置 |
|---|---|---|
| D1 | `StereoProbe` KDoc 称双目机制「供 Shared + Immersive 双落点共用」 | **fix**：immersive 探针已删（用户裁决产品容器 = Shared），KDoc 改为仅 QuiltFrameStage |
| D2 | `QuiltFrameImmersive` KDoc §1-4 仍描述已删除的 immersive 立体面板 | **fix**：改为「REMOVED 2026-12-17（用户裁决）」+ 指向 §6 登记处 |
| D3 | `QuiltMemoryPolicy` KDoc 称「JVM-unit-tested by QuiltMemoryPolicyTest」——该测试**不存在** | **fix**：改为「created but NOT YET WIRED；测试 = 接线前置（backlog）」——过期注释复发类（同 A4 AlbumEntry 教训） |
| D4 | README §14 把 `demo-stereo.txt` 列入「收工已删」marker 清单 | **fix**：标注 ⚠️ 产品依赖收工严禁删 + 新增 stale-cache 修补条目 |
| D5 | KDoc 覆盖复核：main 全部文件均有模块级 KDoc；双目链路（StereoProbe/PerEyeParallax/QuiltFrameStage stereo 段）注释完备（含 §1 修复的「为什么」） | **通过** |
| D6 | `QuiltFrameImmersive` 残留 4 个未用 imports（ImageBitmap/StereoImage/TextureLayout/LocalPhysicalLengthConverter，immersive 面板删除遗留） | **document 不删**：删除属代码改动（虽零风险），KDoc 已标注，列入下方裁决项 |

### 7-3 需用户裁决的条目（未夹带）

1. **D6**：删除 `QuiltFrameImmersive` 的 4 个未用 imports（零语义清理）——
   建议删；保留亦无害（编译警告级）。
2. **双目门控「默认开」反转**（用户 14:2x 裁决，未落地）：marker 门控改默认
   开 + 显式禁用 marker——触碰受保护代码，动手前需再确认（§3+ backlog）。
3. 上一 pass 遗留裁决项（§4-1/2/4：HomeStage 删除、死代码处置、文件改名）
   状态不变。

### 7-4 回归

- 改动前基线：75 tests / 0 failures（上一会话收工）。
- 改动后：`./gradlew testDebugUnitTest` **BUILD SUCCESSFUL，77 tests / 0
  failures**（+StereoCacheTest 2；build.gradle.kts 加 `unitTests.isReturnDefaultValues
  = true`——仅测试配置，Log.i 在 JVM 单测返回默认值，无 APK 行为影响）。
- 代码改动：StereoProbe.kt（§7-1，受保护·批准）、QuiltFrameStage.kt（§7-1，
  受保护·批准）、StereoCacheTest.kt（新）、build.gradle.kts（testOptions）。
- 文档改动：StereoProbe/QuiltFrameImmersive/QuiltMemoryPolicy KDoc（D1–D3）、
  README §14（D4）、CODE_REVIEW §6/§7（本文件）、两 skill 会话日志追加。

## 8. 2026-12-17 15:0x 会话 pass（quilt 切换提速 + 两个竞态修复 + GitHub 公开）

> 用户裁决记录：① 切换提速方案**采纳**（「图片切换这块可以采取当前方案」）；
> ② 仓库**公开**上传 GitHub（Jup33Q/pico-quilt-frame，仅代码+文档，MIT +
> THIRD-PARTY-NOTICES：无 LG 源码复制，PICO SDK = 专有外部依赖）；
> ③ rev 语义澄清（用户）：**reversed180 标签只影响物理栅格存储位置（flips
> 映射），不影响 views→quilt 序号的逻辑顺序**——mono 与 stereo 必须共用
> 同一 viewNumberToRaster 映射（本 pass 两个竞态修复皆源于违背此原则）。
> 回归：87 tests / 0 failures（+QuiltMemoryPolicyTest 10）。

### 8-1 切换提速（§1 全项落地，用户采纳）

- **缓存跳过**：`startReceive` 先查 `quiltsDir()/name` + `.json`，后台 sha256
  校验（14–34 MB 实测 13–34 ms）⇒ 命中直接 VERIFIED（`cache hit, skipping
  transfer` 日志）；mismatch/异常 ⇒ 网络回退。实测切换 ~3.8 s → **<0.5 s**
  （用户「切换速度更快了」）。
- **last-tap-wins 队列**：传输期新请求不再丢弃（旧守卫 = 「快按无响应」根因），
  保留最新名（`pending` StateFlow），当前流 VERIFIED 后单流续传（`drainPending`）。
- **attach 预取不闪白**：`warmCenterTiles` 在几何重建前解码中心 blend 格
  （实测 644 ms 真解码；旧流程空纹理窗口 ~300–600 ms 消除）。
- **专门进度 icon**：`ProgressRing`（accent 弧 = 真实 received/total 比例）+
  `IconQueue`（排队态三横条）+ 既有 ✓ ——三态（排队/传输/完成）齐全。
- **分段计时日志**：startReceive→CONNECTING→MANIFEST→RECEIVED 全程 `+Xms`；
  attach 链 prepareQuilt/warm/attach 分段；`memory:` 行 = 字节预算用量 + PSS +
  降级级别 + 窗口三引用（实测 PSS 144–371 MB 波动正常）。
- **QuiltMemoryPolicy 接线**（先补 10 单测再接线，用户前置要求）：L0 album
  引用层（setAlbum ← sender LIST）/ L1 字节预算 LRU 取代计数 LRU
  （decodedTiles/tileTextures，DECODED 24 MB / TEX 40 MB）/ L2 邻居引用 +
  **预算门控中心格预取**（`prefetchNeighborQuilt`，neighborTiles 按 quilt 名
  键控——视图号跨 quilt 会冲突，故绝不并入主缓存）/ trim-memory 降级阶梯
  （NO_PREFETCH→SHRUNK→RESET，`onDegradeHook`）/ step() 消费 peekedNext
  （窗口与 shuffle 序列一致）。

### 8-2 flips 竞态修复（受保护 stereo 段，用户报「视差的左右反了」）

- **根因**：stereo poll effect（声明在前）与 attach effect 同以
  `quiltState.file/manifest` 为键重启；stereo 首次构建抢在 attach 更新
  `renderer.flips` 之前 ⇒ 立体用**上一个 quilt 的 flips** 合成；
  canonical↔reversed180 边界切换 ⇒ 栅格镜像 = 左右反。logcat 铁证：
  `stereo v3` 光栅坐标与 variant flips 日志同毫秒、差一代
  （style-contract BOTH 应 (3,3)/(3,4)，实建 (3,4)/(3,3)）。
  **此 bug 早于提速存在**（14:42:21 日志同款），canonical-only 切换时不显形。
- **修复**：stereo effect 顶部用**自己的 manifest** 派生 flips
  （`QuiltController.flipsFor(manifest.name)`，与 attach 同源），不再读
  `renderer.flips`；每 effect 运行一次（poll 循环零 flipsFor  spam）。
- **用户复确认**：「现在的视差对了」+ rev 语义澄清（见卷首 ③）。

### 8-3 鬼影修复（mono warm 路径，用户报「鬼影没有解决/上一章残留」）

- **根因**：`decodedTiles` 只按视图号键控、原仅在 buildFrameGeometry（更晚）
  清空 ⇒ `warmCenterTiles` 的 ready 轮询**瞬间命中上一 quilt 的 stale 中心格**
  （日志「warm ready in 1ms」+ attach 时 decoded=4608KB=上一张 576 档 tiles，
  而新 quilt 是 960 档 ⇒ 铁证）⇒ attachQuiltAssets 把 stale tiles carry 过
  重建 ⇒ 新相框显示上一 quilt 中心格，且新 quilt 自己的解码被 generation
  bump 丢弃 ⇒ **鬼影链**（每次切换延续）。与 §7-1 stereo stale-cache 同 bug 类。
- **修复**：`prepareQuilt` 内（warm 之前）`tileGeneration++` + 清
  tileInFlight/decodedTiles + 预算 resetUsage（邻居字节重计）⇒ warm 轮询等待
  新 quilt 真解码（实测 644 ms）；在途旧解码被 bump 丢弃。
- **用户复确认**：鬼影消失（「1」= 选项 1 ✓）。

### 8-4 回归与改动清单

- 87 tests / 0 failures（+QuiltMemoryPolicyTest 10；StereoCacheTest 2 在 §7）。
- 代码：QuiltController（缓存跳过/队列/窗口/计时/trim）、QuiltFrameRenderer
  （字节预算 LRU/warm/邻居预取/降级/prepareQuilt 失效）、QuiltFrameStage
  （warm 接线/hooks/三态 icon/setAlbum/stereo flips 竞态修复）、QuiltUi
  （ProgressRing/IconQueue）、QuiltMemoryPolicyTest（新）。
- **mono 视差数学（M0 只读）与 stereo 视觉语义零改动**；提速全部在缓存/
  调度/UI 层。

## 9. 2026-12-17 15:1x rev 语义终裁（用户裁决，推翻 §8-2 interim 理解）

- **用户裁决**：reversed180 = **生成端补救**——drawthings 视频生成时参考图
  左右视角放反，倒序拼接是对该错误的补偿 ⇒ **最终 quilt 图像已是正确的
  canonical 顺序，rev 标签与 app 渲染无关**。「rev 标签不应该影响物理栅格的
  存储位置，rev 和不 rev 的渲染方式是一样的」。
- **§8-2 interim 理解作废**（「rev 只影响物理栅格存储」）：检测器 56/56 的
  reversed180 置换 = **生成端补救的痕迹**（源帧视角放反 + 倒序拼接 ⇒ 单元
  格↔源帧标签呈 H4 置换），**不是最终图的渲染属性**。旧映射 reversed180 →
  flipsBOTH = **二次矫正**：把已正确的 canonical 图再镜像+反转 ⇒ 播放顺序
  反向 + 立体左右视差反向 = 用户报「有些图像的左右视差收到了 rev 标注的影响」
  的根因（canonical quilt 一直正确，故只有 rev180 四张显形）。
- **修复**：`VariantRegistry.flipsFor(REVERSED180)` BOTH → **NONE**（KDoc +
  测试同步；style-contract 断言 BOTH→NONE）；renderer.flips KDoc / README §6
  变体表 + 接线段更新（M1.3 旧复拍作废声明）。mono 与 stereo 经同一
  flipsFor 源 ⇒ 自动一致（一律 canonical）。
- **保留**：quilt-variants.json 注册表（检测记录/审计——detect-variant.py 的
  置换结果仍是拼接事实）；COLFLIP/TOPFIRST 映射未动（语料未出现；若未来
  出现需再与用户确认是否同属生成端补救）。
- **待用户头显复确认**：style-contract / 到末帧之间-s221918974 / 十八条礁鱼 /
  多层立体剪纸 四张 rev180 quilt 的 stereo（不再左右反）+ mono 播放方向自然。
