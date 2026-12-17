# mac2pico（M1）计划 — Mac → PICO quilt 同步 + 模拟器端视差相框

> 状态：**执行中**（2026-12-15 激活）。激活提示词见 [ACTIVATION.md](ACTIVATION.md)。
> 语义真相源：[../m0-web-demo/README.md](../m0-web-demo/README.md)（M0.1 一维视角编号语义）。
> 执行进度与决策日志见 **§7**。

## 0. 目标与边界

**目标**
- **G1 Mac 端**：Swift CLI `quilt-sender`，用 **Network framework**（`NWListener`/`NWConnection`，TCP）
  把 quilt（整图 + manifest）从 Mac 推送给 PICO 端。
- **G2 PICO 端**：Kotlin app（PICO Spatial SDK），接收 quilt，渲染「挂在空间里的相框」，
  **水平头向 → 视角编号 n 视差**（M0.1 语义），**垂直头向 → ±3° 平面内 roll**（挂画 stand-in）。
- **G3 验证**：全部在 **PICO Emulator 6.3.0** 上完成（`pico-cli emulator start / app install /
  app launch / log / capture screenshot / emulator input / files push`）。

**非目标（本阶段明确不做）**
- 不做 MR 上墙 / 空间锚点 / 遮挡 —— 用**全虚拟 Stage**。
  （2026-12-16 用户修订：VST 透视**背景**为必需需求，见 §7-31；上墙/锚点/遮挡仍排除。）
  上墙属门控阶段 M2.2（见 §6）：其**之前**必须先完成 M2.0 Blender 参数化相框与 M2.1 web 模拟复跑。
- 不做真机（PICO 头显）验证。
- 不做 Mac GUI app（sender 是 CLI）。
- 不做 WebXR / Unity / 生产签名上架。
- 不改 M0 代码（只读引用；如需语义调整，先改 M0 README 决策日志再动代码）。

## 1. 现状证据（本机实测 2026-12-15）

| 项 | 状态 |
|---|---|
| pico-cli | 1.0.0；emulator 6.3.0、editor 6.3.8、perf 0.3.8；核心工作流可用 |
| pico-cli 警告 | `pico-cli setup` 未完成（Agent Host 插件 / managed CLI）——不阻塞 emulator/app/log/screenshot 工作流 |
| Android SDK | Platform 35 + Sources 35 在 `~/Library/Android/sdk`；adb 在 |
| Swift | 6.4.4（CLT，arm64-apple-macosx27.3）→ Network framework 可 `swiftc` 直接编，**无需完整 Xcode** |
| JDK / gradle / kotlinc | **缺失**（仅 /usr/bin/java stub）→ M1.0 前置：装 JDK 17；gradle 用项目 wrapper |
| PICO Spatial SDK | Kotlin 模块 `com.pico.spatial.{core,ui,foundation,sense,tracking,ml}` + BOM `com.pico.spatial:bom`；文档基线 JDK 17 / AGP 8.9.1 / Kotlin 2.0.21 / compileSdk 35 / minSdk 31 / BOM 6.2.8（emulator 6.3.0 可能对应更新 BOM，用 `pico-cli project compat` 与文档核对后锁定） |
| 模拟器输入 | `pico-cli emulator input` 可注入 controller 与 **eye-hand（头/眼）输入** → 头向视差可确定性测试 |
| M0 语义 | 一维 n ∈ [0, cols*rows−1]（nMax 动态）、两邻混合、roll ±3°、flipX/flipY；核心 = `quilt.js` / `parallax.js` 纯函数 |

## 2. 架构

```
mac                                pico emulator（Android-based, adb）
quilt-sender (Swift CLI)           pico-quilt-app (Kotlin, Spatial SDK)
  NWListener TCP :47654  ←───       socket client（java.net 即可）
  HELLO/MANIFEST/DATA*/DONE        校验 sha256 → cache → 解码 bitmap
  （samples/*.jpg 56 视角网格）      QuiltCore/ParallaxCore（纯 Kotlin = M0.1 语义）
                                    head yaw → n；head pitch → roll（纵向不动 n）
                                    全虚拟 Stage 相框 + 两邻混合渲染 + HUD
```

- **传输**：TCP（Network framework）。首阶段**不做 Bonjour 发现**——IP+端口手动指定
  （`quilt-sender --file X --host 10.0.2.2 --port 47654`）；发现层后续可加。
- **协议**（length-prefixed 二进制）：
  1. `HELLO` json `{protocol:1, sender:"quilt-sender"}`
  2. `MANIFEST` json `{name, cols, rows, tileWidth, tileHeight, aspect, nMax, byteLength, sha256, viewsOrder:"canonical-row-major-bottom-first"}`
  3. `DATA` × N（256 KiB/chunk）
  4. `DONE` 或 `ERROR{code,msg}`；接收端校验 sha256 后回 `ACK`。
- **emulator → Mac 地址**：Android 模拟器惯例 host loopback = `10.0.2.2`（PICO emulator 基于 adb，
  假定同惯例；**M1.1 第一步实测**）。不可达的 fallback：`pico-cli files push` 把图推进 app 沙箱、
  app 读本地文件（网络路径另用 adb forward 或换端口复测，结论记入 README）。

## 3. 里程碑与验收

### M1.0 环境 + Kotlin 核心移植（不依赖设备/网络）
- 装 JDK 17（brew `openjdk@17` 或 Temurin pkg）；`pico-cli project create` 生成 Spatial 模板
  （或 gradle init + BOM 依赖），`libs.versions.toml` 锁 JDK/AGP/Kotlin/BOM 版本。
- 移植 `QuiltCore.kt` / `ParallaxCore.kt`：`nMax / viewNumberToRaster / rasterCellViewNumber /
  centerViewNumber / poseToViewNumber / rollFromPose / blendAt / nearestAt / sampleAt / crosshairAt`
  —— 与 `parallax.js` 签名 1:1（含 flips 对象语义）。
- **Golden vectors**：node 脚本把 JS 核心导出 `vectors.json`（输入 → 期望输出，覆盖 4 种 flip × 56 格
  往返、7×8/5×6/3×2/1×1 动态 nMax、纵向输入不能移动 n、roll 线性/clamp、权重和恒 1），
  Kotlin 单测读取回放 + 镜像断言。
- **验收**：`./gradlew test` 全绿；vectors 回放数 ≥ JS 核心测试的 parallax 断言数（313 中 parallax 部分）。
  - **进度（2026-12-15）**：`pico-cli project create`（stage 模板）✅，BOM 锁 **6.3.4**（AGP 8.13.2 /
    Kotlin 2.1.20 / gradle wrapper 8.13 / compileSdk+minSdk 35）；`vectors/export-vectors.mjs` ✅ 已导出
    `vectors.json`（JS 基线 313 断言，其中 parallax 部分 **296**）；`QuiltCore.kt` / `ParallaxCore.kt` /
    `GoldenVectorsTest.kt` / `MirrorTest.kt` 已写就；**待 JDK 17 装好后跑 `./gradlew test` 验收**。
    协议侧附加：`net/QuiltReceiver.kt`（TCP client + sha256 + cache + ACK）与 `ProtocolTest.kt`
    （JVM 回环：MiniJson / manifest 往返 / 帧解析 / 端到端传输 + 坏哈希拒绝）已写就，同待 gradle。
  - **✅ 验收通过（2026-12-15 22:30）**：JDK 17.0.21.1（TUNA Temurin，工作区 .cache）+ gradle 8.13
    （华为云 wrapper 镜像）+ 阿里云 maven 镜像 → `./gradlew testDebugUnitTest` **BUILD SUCCESSFUL**：
    GoldenVectorsTest 18 / ProtocolTest 6 / MirrorTest 11 / HeadPoseParallaxTest 10 / ExampleUnitTest 1
    = **46 tests, 0 failed**；GoldenVectorsTest afterAll 断言回放计数 ≥ 296（JS parallax 断言数）通过。
    移植过程两处测试期望修正（均以 JS 真相源实测为准）：validateQuilt 不整除时 tile 取 floor（100/7→14）；
    aspectWarning 2% 边界因浮点 rel=0.020000000000000018 与 JS 同样告警。
    编译期修正记录：KDoc 内 `DATA*/DONE` 的 `*/` 终止注释；`setOpacity/setCullingMode` setter 风格；
    HMD 类在 `com.pico.spatial.tracking.hmd`；AttachmentPanel 是 builder 成员函数（无需 import）；
    org.json:json 版本 20240303；`kotlin.compiler.execution.strategy=in-process`（沙箱内 compile daemon 连不上）。

### M1.1 Mac sender + PICO receiver（emulator 网络链路）
- Swift `quilt-sender`：`NWListener` + 协议 + sha256；CLI `--file --host --port`；打印进度/哈希。
- Kotlin receiver：socket client → cache 目录 → 校验哈希 → 解码（`ImageDecoder`/`BitmapFactory`）→ 回调。
- **验收**：emulator logcat 显示 MANIFEST 字段 + 字节数 + sha256 与 Mac 端一致；app「已接收」状态截图；
  `pico-cli log` 无 error。10.0.2.2 不通则记录实测结论 + 走 files push fallback（两条路径都留证据）。
  - **进度（2026-12-15）**：`sender/main.swift`（NWListener/NWConnection TCP、HELLO/MANIFEST/DATA/DONE/
    ERROR/ACK、256 KiB 分块、CryptoKit sha256、JPEG/PNG 尺寸解析、整除校验、`--dry-run`/`--connect`/
    `--keep-alive`）✅ 编译通过并用真实样本（style-contract 11.5 MB）冒烟：sha256 与 `shasum` 一致。
    **协议回环测试 PASS**（`sender/tools/protocol_test.py`：起 listener → 模拟接收端 → 全帧校验 → ACK →
    sender rc=0）。Kotlin receiver 见 M1.0 进度（`QuiltReceiver.kt`）。**待**：JDK → gradle test →
    emulator 10.0.2.2 实测。

### M1.2 Spatial 渲染 + 头向视差（emulator）
- 全虚拟 Stage（**无 VST**）；相框 quad 置于用户前 ~1.2 m。
- head yaw → `n = nMax/2 + dyaw*k`（k 与 M0 strength 语义对齐）；head pitch → roll ±3°；
  **纵向头向不得移动 n**（核心层保证，渲染层只读 roll）。
- 两邻混合：两 quad alpha 叠加（权重 1−fu / fu，复刻 `lighter` 加权平均）或单 shader mix；
  HUD（n / views / roll / nMax / fps）用 SpatialUI overlay。
- **验收**：`pico-cli emulator input` 注入头向左/中/右/上/下 → logcat 输出 n≈0 / 27.5 / 55 与
  roll≈0 / ±3、且 pitch 变化时 n 不变；3–5 张模拟器截图入 `evidence/`。
  - **进度（2026-12-15）**：渲染代码 + 头向注入链完成；双 quad 混合只渲染一个（见 §7-19/20）。
  - **✅ 验收通过（2026-12-16 16:02）**：真实样本 style-contract（4032×8192，sha256 与 Mac 端一致）。
    闭环相机注入逐项收敛后 POSE log：center n=27.500 roll=+0.000（views 27|28 fu=0.500）；
    left n=0.000（yaw −30）；right n=55.000（yaw +30）；up roll=+3.000 且 n 不变 27.5；
    down roll=−3.000 且 n 不变 ⇒ 五项全中。截图 `evidence/m12-n27.5-center.png` /
    `m12-n0-left.png` / `m12-n55-right.png` / `m12-roll-plus3-up.png` / `m12-roll-minus3-down.png`；
    方向探针复验 n=0=BL 象限标记正立、n=3=TR 象限标记正立（M0.1 canonical 语义正确）。
    旧坏渲染 `m12-test-*.png` 已删除。`./gradlew testDebugUnitTest` 复跑全绿（46 tests）。

### M1.3 同步体验打磨 + 相册
- 相册（接收列表 + 切换）、断线重连、chunk 续传（可选）、已接收清单持久化。
- **验收**：两档样本（576×1024 与 960×1707）切换后视差正常；kill sender 重启后重新同步成功。
  - **✅ 验收通过（2026-12-16 16:40）**：两档切换正常（576 档 style-contract/十八条礁鱼
    reversed180(BOTH) 与 single-continuous/竞速座舱 canonical(NONE)；960 档 到末帧-s3635941963
    canonical，25 MB sha256 OK，region decoder 6720×13656）；kill sender → watchdog ERROR →
    sender 重启 → 自动复同步 十八条礁鱼 sha256 OK；持久化 files/quilts/<name>.json 复核通过；
    背景切 Mixed（VST 透视背景，emulator 实测提供）成功。证据 `evidence/m13-album-panel.png` /
    `m13-960tier-render.png` / `m13-resync-render.png` / `m13-mixed-vst-background.png`；
    细节见 §7-34。51 unit tests 全绿。

### M1.4 文档与证据收尾
- `mac2pico/README.md`：运行说明、协议表、验收对照、已知限制、决策日志；`evidence/` 截图；
  M0→M1 语义映射表（JS 函数 ↔ Kotlin 函数 ↔ 行为）。
  - **✅ 验收通过（2026-12-16 16:44）**：`mac2pico/README.md` 写就——运行说明（环境/构建/
    装机/验证工作流）、协议表（0x00–0x07 全类型 + payload）、M0→M1 映射表（纯函数核心
    1:1 + 位姿映射 + M1 组件职责）、渲染决策 5 条（bisect 定案）、变体表（quilt-variants
    → flips 接线）、验收对照（M1.0–M1.4 + 单目唯一性 (a) 验证说明）、已知限制 6 条、
    决策日志索引（PLAN §7-1..35 + M0 README）。证据索引齐备（m11/m12×5/m13×4）。

## 4. 风险与缓解

| 风险 | 缓解 |
|---|---|
| 本机无 JDK；gradle/maven 网络可能慢 | 先装 JDK 17；gradle wrapper + 工作区内 cache 目录（沿用 M0 `.cache/` 思路）；必要时镜像源 |
| PICO emulator 到 Mac TCP 不通 | M1.1 第一步实测 10.0.2.2；fallback `files push`；或 adb forward |
| Spatial SDK 自定义渲染 API 不确定（纹理 quad + pose 访问） | M1.2 先做 spike：最小模板渲染单图平面，验证 pose API 与混合方式，再投全量实现 |
| BOM 版本 vs emulator 6.3.0 不匹配 | `pico-cli project compat` + 文档基线表选定 BOM，锁进 `libs.versions.toml` |
| 大图内存（4032×8192 ≈ 132 MB bitmap） | 同 M0：整图解码一次、切换时 close 旧 bitmap；emulator OOM 则降级分 tile 流式解码（记为限制） |
| `pico-cli setup` 未完成 | 核心工作流不受影响（doctor 实测 ok）；如需 Agent 插件再跑一次 setup（需用户批准） |

## 5. 目录布局（执行后）

```
mac2pico/
├── PLAN.md            本文件（验收列随执行更新）
├── ACTIVATION.md      激活提示词
├── sender/            Swift CLI（quilt-sender）
├── app/               pico-cli project create 生成的 Kotlin 工程
├── vectors/           golden vectors.json + 导出脚本
├── blender/           gen_frame.py 参数化相框脚本 + frame-params.json（M2.0）
├── assets/            frame.glb 等导出资产（M2.0）
└── evidence/          M1 截图
```

## 6. 后续阶段（上墙前）：M2 —— Blender 参数化相框 → web 模拟复跑 →（门控）上墙

上墙（MR wall）不在 M1 范围；但**在到达上墙那一步之前**必须先完成以下两步（用户决策 2026-12-15）：

### M2.0 Blender 参数化相框设计
- 前置：本机无 Blender（2026-12-15 实测，brew cask 未装）→ `brew install --cask blender`
  （大包、下载慢，记入风险）；生成一律 headless：`blender --background --python gen_frame.py`。
- 参数化 schema（单一真相源 `blender/frame-params.json`，PICO 端 / web 端 / Blender 三处复用）：
  外框 W/H、边宽、边截面型（flat/round/bevel）、框深、内留白 mat（可选）、离墙 standoff、
  挂点位置/数量、观看中心高度。
- `blender/gen_frame.py`：读 schema 生成参数化网格 → 导出 `assets/frame.glb` 并回显参数；
  改参数只重跑脚本，**不手工建模**。
- **验收**：两组参数（如 60×80 cm / 100×140 cm）各产出 GLB；包围盒/顶点面数与 schema 一致；
  预览截图入 `evidence/`。
  - **✅ 验收通过（2026-12-16 16:47）**：brew 路线被 homebrew 目录权限卡死（需 sudo chown
    整个 /opt/homebrew，侵入过大）⇒ 改零侵入路线：`download.blender.org` 直下
    **Blender 4.5.18 LTS arm64 dmg** → 挂载 → `Blender.app` 复制入工作区
    `.cache/blender/`（沿用 .cache 哲学）→ `--background --python gen_frame.py -- --all`。
    60x80：bbox 60.000×4.500×80.000（W×H 断言 ✓，depth 含 standoff/hanging 记录值）、
    vertices=136 faces=90；100x140：bbox 100.000×6.000×140.000 ✓、vertices=200 faces=170；
    GLB `assets/frame-60x80.glb` / `frame-100x140.glb` + 预览 `evidence/frame-*-preview.png`
    （flat/bevel 截面、mat、standoff 墙影可见）。

### M2.1 web 端模拟复跑
- 把相框参数接入 M0 harness：按 `frame-params.json` 在视口周围绘制边框与 standoff 的轻量预览
  （不引入 3D），复核观看/视差语义与边框遮挡观感。
- 全量回归链：`node test/js/core.test.mjs`（313 断言）+ `mix precommit` + evidence 复拍，
  确认 M1/M2 改动后 M0.1 语义无漂移。
- **验收**：回归全绿 + 带框预览的新截图入 `m0-web-demo/evidence/`。
  - **✅ 验收通过（2026-12-16 16:50）**：`frame-params.json` 符号链接进
    `quilt_frame/priv/static/assets/`；`renderer.js drawFramePreview`（moulding 环带 + mat 带 +
    内影线 + standoff rim + 标签；opening 高度比例 px/cm；变体按 opening 宽高比匹配 tile
    宽高比）+ `viewer.js` fetch/HUD frame 行；**视差/roll/混合语义零改动**（M0 README 决策
    日志 11 记录）。回归：`node test/js/core.test.mjs` **313 passed** + `mix precommit`
    （compile warnings-as-errors + format + 7 tests）**全绿** + console clean；证据
    `m0-web-demo/evidence/09-frame-preview-border.png`（100x140 bevel 变体环带 + 视差照常）。
    踩坑：viewer.js 构造器编辑曾把构造器后半段孤立在类体（node --check 定位）；竖幅窄
    canvas 守卫过严改「开口剩余 <20% 才跳过」。

### M2.2 上墙（门控：需用户明确批准后才开工）
- MR Stage / VST + 空间锚点 + 真机；复用 `frame.glb` + M1 同步链路。
- **未经用户明确指示，不开始此阶段任何工作。**

## 7. 执行日志（进度 + 决策）

> 纪律：每个里程碑结束把验收结果与偏差追加到这里；M0 语义如有调整，先改 M0 README 决策日志再动代码。

### 2026-12-15（激活日，M1.0/M1.1 进行中）

**环境**
1. 实测确认：pico-cli 1.0.0 / emulator 6.3.0 / Android SDK 35 就绪；无 JDK、无 gradle、无 Blender；
   Swift CLT 6.4.4 在位。用户决策（会话内）：JDK 由用户自行 `brew install openjdk@17`。
2. `pico-cli project create --sdk-type spatial --template stage --name pico-quilt-app
   --package com.pico.quilt.app --dir app` 成功；`libs.versions.toml` 锁定 **spatialBom 6.3.4**、
   AGP 8.13.2、Kotlin 2.1.20、gradle wrapper 8.13、compileSdk/minSdk/targetSdk 35、abiFilters arm64-v8a。
   BOM 6.3.4 与 emulator 6.3.0 配套（文档基线 6.2.8 偏旧），无需再核对。
3. Swift 工具链决策：CLT 的 swiftc（6.4.4.3.6）与 CLT MacOSX.sdk（6.4.4.3.15 构建）版本不匹配
   （"SDK is not supported by the compiler"），改用 **Xcode.app 内置工具链 + 其 SDK** 编译，
   `-module-cache-path` 指到 `sender/.cache/`（沙箱禁写 /var/folders ModuleCache）。见 `sender/build.sh`。
4. NWListener 决策：`requiredLocalEndpoint` 不设 0.0.0.0（通配 = 默认不设），否则 init 抛错。

**M1.0 产物**
5. `vectors/export-vectors.mjs`：直接 import M0 JS 核心计算期望值（单一真相源，不手抄）；
   meta 记录 JS 基线 313 断言、quilt 段 17（静态可数，无循环）、**parallax 段 296**（= 验收下限）。
   覆盖：4 flips × 4 网格全 n 往返（372 条）、v2r 边界（round-then-clamp、±0.5 平局）、
   pose 扫描（49 点）+ 纵向不变对、roll 扫描（17 点）+ clamp、blend 显式例 + 权重和扫描（150 点）+
   dominant 扫描（104 点）、nearest/sample/crosshair、quilt.js 解析/校验/aspect 全例。
6. `QuiltCore.kt` / `ParallaxCore.kt`：与 JS 1:1（Double=f64、jsRound 精确复刻 Math.round 平局向 +∞
   且无 floor(x+0.5) 伪影、clamp NaN 直通、错误消息 jsNum/toFixed 格式复刻）。已记录的分歧：
   cols/rows 用 Int（Number.isInteger 守卫由类型保证）；超大数字符串（>Int 范围）JS 接受/Kotlin 拒绝
   （语料外）。`GoldenVectorsTest`（回放 + 计数 ≥296 校验）+ `MirrorTest`（NaN/平局/消息格式/不变量）。
7. vectors.json 已生成（210 KB）；`app/build.gradle.kts` 加 `testImplementation org.json:json` 与
   `vectors.path` 系统属性（指向模块外的 `../vectors/vectors.json`，防止手改）。

**M1.1 产物**
8. 协议线格式定稿：`[u32be len][1 type byte][payload]`；type：0x00 REQUEST（可选，app 选文件，
   M1.3 相册用——M1.1 sender 不等 REQUEST 直接发 file[0]）、0x01 HELLO、0x02 MANIFEST、0x03 DATA
   （256 KiB）、0x04 DONE、0x05 ERROR、0x06 ACK。viewsOrder="canonical-row-major-bottom-first"。
9. `sender/main.swift`：NWListener TCP（默认 :47654，`--host` 绑定地址、`--connect` client 模式、
   `--dry-run`、`--keep-alive`）；JPEG SOF / PNG IHDR 尺寸解析；整除校验（复刻 M0 拒绝语义）；
   aspect 软警告（0.02 容差）；CryptoKit sha256；逐块进度打印；ACK 后 rc=0。
10. 验证证据（Mac 本地，emulator 前）：
    - `quilt-sender --file style-contract_qs7x8a0.56.jpg --dry-run`：4032×8192 → tile 576×1024、
      nMax 55、sha256 与 `shasum -a 256` 完全一致。
    - `sender/tools/protocol_test.py`（Python 模拟 PICO 接收端）：**PASS** —— HELLO/MANIFEST/DATA×45/
      DONE/ACK 全链路，11,482,975 字节，sha256 与磁盘一致，sender 收 ACK 后正常退出。
11. `net/QuiltReceiver.kt`（纯 JVM Kotlin：Socket client + FrameStream + sha256 + cache/quilts/<name> +
    tmp 原子落盘 + ACK ok/false）+ `net/MiniJson.kt`（零依赖 JSON）+ `ProtocolTest.kt`
    （ServerSocket 假 sender 端到端：成功路径 + 坏 sha256 拒绝路径 + 无残留文件）。
12. M1.2 渲染 API 调研（SDK 6.3 agent-vault 文档）：头显位姿 = `HMDTrackingProvider().dataFlow` →
    `HMDPose(position, rotation: Quat)`；渲染 = `Entity` + `TransformComponent` + `ModelComponent`
    （MeshResource + Material）；纹理可 `TextureResource.load(path, LoadType.FROM_STORAGE)` 直接读
    接收的 JPEG（跳过 Bitmap 解码）。**风险新增**：纹理单张上限 256 MB / RGBA8 8192²——960×1707 档
    整图 6720×13656 ≈ 367 MB 超限，M1.3 需实测；超限则降级分 tile（每 tile 960×1707 ≈ 6.5 MB）
    或降采样（记为限制）。

### 2026-12-15（续）：构建环境落地 + M1.2 代码完成

13. JDK 17 决策：brew 官方源 SSL 失败 → 用户试 TUNA brew 镜像又遇 bottle manifest rename 错误
    （TUNA bottles 镜像缺 17.0.21.1 manifest）→ 最终走 **TUNA Adoptium 直下 Temurin**
    `OpenJDK17U-jdk_aarch64_mac_hotspot_17.0.21.1_2.tar.gz`（18 MB/s，9 s）解到工作区
    `.cache/jdk17/jdk-17.0.21.1+2/Contents/Home`（零系统侵入，沿用 M0 .cache 思路）。
14. gradle 决策：wrapper 默认源（services.gradle.org）SSL 失败 → `distributionUrl` 改
    **华为云镜像** `mirrors.huaweicloud.com/gradle/gradle-8.13-bin.zip`（实测 200）；
    `settings.gradle.kts` 的 plugin/dependency 仓库前置 **阿里云镜像**
    （gradle-plugin/google/public），原 google/mavenCentral/Volcengine 保留为 fallback。
    `GRADLE_USER_HOME` 指到工作区 `.cache/gradle-home`（沙箱禁写 ~/.gradle）。
    gradle 8.13 + JDK 17.0.21.1 启动验证通过。
15. M1.2 渲染 API 落码（SDK 6.3 agent-vault 文档逐一核对）：
    `SpatialView(modifier, update, attachments, initial)` 签名、`HMDTrackingProvider.dataFlow`
    → `HMDTrackingData(HMDPose(position, rotation: Quat))`、`ModelEntity(mesh, material)`、
    `UnlitMaterial.create(BlendingMode)` + `setBaseColor/setBaseColorTexture` + `opacity`、
    `TextureResource.load(path, LoadType.FROM_STORAGE)`、`MeshResource.createPlane/createBox`、
    RawMesh UV0 自定义 tile 网格（`QuiltTileMesh`，v=0 图像顶部约定，带 flipV 校准旗标）。
    两邻混合复刻 M0 `lighter`：黑底 quad + 两个 ADD quad（opacity=1−fu/fu，加法混合与顺序无关）。
    roll = rollPivot 绕法线旋转（整框随动，挂画 stand-in）。
16. 舞台配置：`pico.spatial.stage.style=3`（Full 全虚拟，无 VST——M1 边界）+ INTERNET 权限。
17. 头向注入调研：`pico-cli emulator input` 只有 controller/eye-hand（tap/drag/mode）；
    头姿注入走 **`pico-cli capture camera move`**（`--text "turn left 45 degrees"` 或
    `--horizontal/--vertical --relative`；`--ttl` 空闲自动回正）+ `pico-cli capture screenshot`
    出证据。M1.2 验证按此执行。
18. 新增代码：`render/HeadPoseParallax.kt`（纯数学：quat→dyawRight/dyUp、yaw→n、pitch→roll、
    校准；M0 px→rad 映射写进注释）+ `HeadPoseParallaxTest`（9 组）；`render/QuiltTileMesh.kt`、
    `render/QuiltFrameRenderer.kt`、`content/QuiltFrameStage.kt`、`net/QuiltController.kt`
    （相册数据层：filesDir/quilts + <name>.json 清单持久化）。

### 2026-12-16：M1.2 渲染 bisect 闭环 + 用户报映射/朝向修正

19. **混合根因（bisect 5→9）**：R3/R5 的 `BlendingMode.TRANSPARENT`+`setOpacity` 在 emulator 上
    静默丢失透明贡献（只渲染 i0）。bisect-4（qb 先创建 + x+0.5 偏移）证明 qb 实体可渲染 ⇒ 排除实体级；
    bisect-5 纯色无纹理仍不出红/蓝 ⇒ 排除纹理变量；bisect-6 官方 `OpacityControllerComponent`
    纯色组合在 fu≈0.13 下不可分辨；**bisect-9（绿 backing + 红 qb OPAQUE + 蓝 qa controller 0.5）
    → 洋红紫 = 两 quad 正确混合** ⇒ 采用官方 opacity 路径：qb OPAQUE@z0（不透明 pass）+
    qa OPAQUE+`OpacityControllerComponent(1−fu)`@z+0.001（半透明 pass far-to-near）⇒
    pixel=(1−fu)·c(i0)+fu·c(i1)，与 M0 `lighter` 加权平均一致。
20. **用户报「映射的 quilt 顺序不对，正反是反着的」**⇒ 2×2 朝向探针图（象限单色 + 左上白三角/
    右下黑点）标定：RawMesh UV0 路径采样区域不可预测（n=0 显示 TR 象限且标记翻转、n=3 又不同、
    n=1.5 与 n=0 相同），SDK 文档无 UV 原点约定 ⇒ **放弃自定义 UV**：逐视角**裁剪纹理**
    （`ParallaxCore.viewNumberToRaster` → Bitmap 裁剪 → `TextureResource` → 引擎原生
    `createPlane` quad UV 0..1）+ LRU(6) 纹理。`QuiltTileMesh.kt` 删除。
21. 探针复验：n=0 = BL 蓝象限、标记正立；n=3 = TR 绿象限、标记正立 ⇒ M0.1 canonical
    （view 0 = 左下、row-major bottom-first）渲染正确；`tileCropFlipV` 校准旗标保留未启用。
22. 渲染器重构：`prepareQuilt`（IO 解码）/ `attachQuiltAssets`（Main 建几何）/
    `ensureTileTexture`（Main、LRU）；每帧仅在整数格变化时换纹理；blend 权重走 controller。
23. M1.2 验收见 §3 M1.2 验收列（五项注入全中 + 5 截图 + 探针复验）。
24. **用户新需求（2026-12-16）**：点击相框后需要 quilt 选择面板，quilt 源绑定 `~/Desktop/images`
    （实测该目录含 8 张 `_qs7x8a0.56` quilt：顶层 4 + 03/04/05/06 各 1）⇒ 并入 M1.3：
    sender 加 album 模式（递归扫描）+ `LIST`/`REQUEST{name}` 协议扩展；app 加相框点击
    （`InteractableComponent`+`CollisionComponent`+`detectTapGestures(targetedToEntity)`）→
    AttachmentPanel 列表 → 点击同步；watchdog 周期 ping 实现 kill sender 后重同步。
25. **M1.3 内存方案修订**：放弃整图解码（960×1707 档整图 6720×13656 ≈ 367MB 超纹理上限且 OOM 风险），
    改 `BitmapRegionDecoder` **区域解码**只取当前 tile 区域（960×1707 ≈ 6.5MB/张）——
    同时解决 HANDOFF 预判的「分 tile 或降采样」问题且无质量损失。

### 2026-12-16（续）：M1.3 开工 + 用户三条新约束 + 暂停交接

26. **用户约束①**：点击相框后需要 quilt 选择面板，quilt 源绑定 `~/Desktop/images`。
    sender 已加 `--album-dir`（递归扫描 `_qs<C>x<R>a<A>` 图像，实测 8 条）+ 协议扩展
    `REQUEST{"list":true}` → `LIST 0x07` / `REQUEST{"name":X}` → 按名发送；
    receiver `requestAlbum()` + `receive(requestJson)` 已编译未端到端测。app 面板/点击未写。
27. **用户约束②**：quilt 拼接顺序以 **drift-viewer 工具正序结果**为准（= 源帧编号正序），
    images 中部分图拼接时开了倒序。判定工具 `mac2pico/tools/detect-variant.py`（源帧↔tile
    余弦匹配 + 4 候选置换；8/8 exact=56/56、margin 0.48；内容选目录避免 name 歧义）→
    `quilt-variants.json`：**reversed180 = 到末帧之间-s221918974、style-contract、
    十八条礁鱼保持原位、这是一个多层立体剪纸场景**；canonical = 其余 4 张。
    变体接线（assets → renderer.flips）未做；**接线后复拍 M1.2 证据**（style-contract 旧证据为
    flips=null 方向）。flips 映射：reversed180→BOTH、colflip→MIRROR_X、topfirst→MIRROR_Y。
28. **用户约束③（未决）**：「单目视角下看到的图像需要保持唯一性，不能有其他视角下的图像混入，
    双眼各自看到的画面需要通过 fov 等方法计算的结果一致」——三种读法（(a) 每眼状态一致+开口内
    仅意图视角；(b) 双眼投影符合 FOV 几何校验；(c) gaze/eye-pose 驱动视角权重=改 M0 语义需
    用户决策+M0 README 日志）记录在 HANDOFF §4；当前实现天然满足 (a)。新 agent 先确认再动。
29. 在途代码状态：`QuiltReceiver.kt`（LIST/AlbumItem/requestAlbum/requestJson）编译通过
    （`Socket().use{}`+non-local return 推断失败改 try/finally）；sender binary 已重建；
    app 装机版本 = RC3（无变体接线）。`./gradlew assembleDebug testDebugUnitTest` 全绿。
30. 暂停交接：HANDOFF.md 重写为 M1.3 开工前状态；激活提示词 `mac2pico/ACTIVATION_M1.3.md`。

### 2026-12-16（续二）：用户新增需求——背景完全透视

31. **用户约束④（2026-12-16）**：「背景需要完全透视」——app 背景须为真实环境 VST 透视
    （而非当前全虚拟黑背景）。SDK 指针：AndroidManifest `pico.spatial.stage.style`
    （文档 `spatial-sdk_spatial-container_manage-stages_declare-a-stage.md`）：当前 **3=Full**
    （全虚拟、无虚拟场景时纯黑背景）；**Mixed** = 虚拟实体始终渲染 + 环境光/VST 来自真实环境
    （即透视背景）；Progressive 用 immersion 混合（immersion=0 时不渲染虚拟实体，不符需求）；
    manifest 数值与名称的对应表以文档为准（新 agent 核对）。**本条为用户决策，修订 M1
    「全虚拟 Stage、不做 VST」的原边界**（PLAN §0 非目标里的 VST 排除作废）；上墙/锚点/遮挡/
    真机仍不在范围（M2.2 门控不变）。影响面评估：混合架构不受影响（qb OPAQUE 不透明，
    开口内不透视穿底；backing 仅为混合底垫）；UnlitMaterial 不受 IBL 影响；**emulator 是否提供
    VST 画面待实测**（不提供则记限制 + 截图记录可得状态）。任务归入 M1.3（阶段 style 切换 +
    实测 + 证据 + 决策日志）。

### 2026-12-16（续三）：M1.3 复工会话——HANDOFF §4 用户裁决

32. **用户裁决（HANDOFF §4，2026-12-16 16:23）**：「单目视角下看到的图像需要保持唯一性，
    不能有其他视角下的图像混入，双眼各自看到的画面需要通过 fov 等方法计算的结果一致」
    采**读法 (a)**：每眼内容状态一致 + 开口内仅出现意图视角（裁剪纹理架构已天然满足——
    整数 n 单视角唯一、分数 n 仅 i0/i1 两邻混合、无第三视角混入）⇒ **只需验证 + 文档化，
    不改 M0 语义**；(b) FOV 几何校验与 (c) gaze/eye-pose 驱动权重均不做。
    当前实现（n 由 head yaw 按 M0.1 语义、双眼共享同一 head pose）即读法 (a)，
    验证与文档化归入 M1.3 验收项。

33. **变体注册表接线完成 + M1.2 证据复拍（2026-12-16 16:26）**：
    - `core/VariantRegistry.kt`（纯 JVM：parse + variant→flips 映射）；
      `quilt-variants.json` 复制入 `app/src/main/assets/`（单一真相源仍在
      `mac2pico/quilt-variants.json`，`VariantRegistryTest` 断言 asset 副本字节一致，
      gradle `variants.path` 系统属性注入真相源路径）。
    - `QuiltController.variants`（assets lazy 加载）+ `flipsFor(name)`（未注册名 →
      canonical 兜底 + 告警日志）；`QuiltFrameStage` 在 prepareQuilt 前设
      `renderer.flips`；HUD statusText 追加 flips 标签（如 `reversed180(BOTH)`）。
    - 映射表（HANDOFF §3）：canonical→NONE、reversed180→BOTH、colflip→MIRROR_X、
      topfirst→MIRROR_Y；`VariantRegistryTest` 5 tests 覆盖（含 8/8 注册表内容断言）。
    - `./gradlew testDebugUnitTest` **51 tests 全绿**（46 旧 + 5 新）。
    - 装机实测 logcat：`variant registry loaded: 8 entries`、
      `variant 'style-contract…' = REVERSED180 → flips Flips(x=true, y=true)`、
      `quilt attached … flips=reversed180(BOTH)`。
    - **M1.2 五项证据全部复拍**（真实样本 style-contract，reversed180 方向；闭环注入
      收敛后 POSE：center n=27.500 roll=−0.000 views=27|28 fu=0.500；left n=0.000
      (yaw−30)；right n=55.000 (yaw+30)；up roll=+3.000 且 n 不变；down roll=−3.000
      且 n 不变）→ `evidence/m12-n27.5-center.png` / `m12-n0-left.png` /
      `m12-n55-right.png` / `m12-roll-plus3-up.png` / `m12-roll-minus3-down.png`
      （旧 flips=null 方向截图已替换）。注入工具固化：`tools/inject-pose.sh`
      （闭环：读 POSE → 算残差注入 → 重读收敛 ≤0.8°）。

34. **M1.3 全部任务完成并验收（2026-12-16 16:40）**：
    - **sender album 端到端**：sender 切 `--album-dir ~/Desktop/images`（8 条 LIST 实测）；
      app 进入即探测 album（LIST）；Mac 侧 Python 探针与 app 侧 `requestAlbum()` 双验证。
    - **点击相框 → 面板 → 同步**（用户约束①）：渲染器新增隐形碰撞体实体
      `quilt-tap`（`InteractableComponent`+`CollisionComponent` box 覆盖开口）；
      Stage `Modifier.pointerInput` + `detectTapGestures(context,
      targetedToEntity=TargetEntity.any{it.getName()=="quilt-tap"})` → 第二个
      `AttachmentPanel(id="album")`（sender LIST 8 行，当前项 ▶ 标记）→ 行点击
      `startReceive(name)`（REQUEST{"name"}）+ 关面板。装机实测全链路 PASS：
      576 档 style-contract/十八条礁鱼（reversed180→BOTH）、single-continuous/竞速座舱
      （canonical→NONE）、960 档 到末帧-s3635941963（25 MB sha256 OK）均经此路径同步。
    - **watchdog**（10 s LIST 探测）：kill sender → `watchdog: sender unreachable → ERROR`
      + 自动 `startReceive(lastRequestedName)`（sender 停时失败重试）；sender 重启 →
      probe OK 且 phase=ERROR ⇒ 自动复同步 → `RECEIVED 十八条礁鱼… sha256 OK`（验收 PASS）。
      legacy `--file` sender 回 HELLO 非 LIST ⇒ 判「alive 非 album」不误报。
    - **区域解码**（§7-25 方案落地）：`prepareQuilt` 整图 `decodeFile` →
      `BitmapRegionDecoder.newInstance`（+ 网格尺寸校验），`ensureTileTexture` 改
      `decodeRegion(Rect)`（~6.5 MB/tile）。960×1707 档实测：app TOTAL PSS **206 MB**
      （整图方案像素预算 ~367 MB 超限）；两档渲染均正常。`BitmapRegionDecoder` 在
      android-35 只有 `recycle()` 无 `close()`；`Options` 字段名 `inPreferredConfig`。
    - **持久化复核**：`files/quilts/` 6 个 quilt + 对应 `<name>.json`（run-as cat 核对
      字段完整）；重启后 album 数据层可用。
    - **背景完全透视**（用户约束④）：AndroidManifest `pico.spatial.stage.style` 3→**1**；
      数值-名称对应表双核对：SDK core-6.3.4 `StageStyle.value` 字节码反编译
      （0=Automatic/1=Mixed/2=Progressive/3=Full）+ declare-a-stage 文档。**emulator 实测
      提供 VST 透视背景**（虚拟房间环境可见，相框/HUD 作为虚拟实体渲染其前）；混合架构
      不受影响（qb OPAQUE 开口不透视穿底）。证据 `m13-mixed-vst-background.png`。
    - **证据**：`evidence/m13-album-panel.png`（面板 8 条）、`m13-960tier-render.png`
      （960 档区域解码渲染）、`m13-resync-render.png`（复同步后 reversed180 渲染）、
      `m13-mixed-vst-background.png`（VST 透视背景）。
    - **已知限制**：(1) `pico-cli emulator input tap` 偶发 host 侧重试（单命令多次投递，
      测试工具伪影，guest 侧无重复）；(2) 960 档 tile 切换瞬间 fps 下降（区域解码在
      Main 线程，emulator 可接受，M2 可移入 IO+缓存）；(3) 面板 world-anchored，
      头漂时行位置移动 ⇒ 行点击精度依赖当时姿态；(4) chunk 续传未做（原列为可选）。
    - `./gradlew testDebugUnitTest` **51 tests 全绿**（含 VariantRegistryTest 5）。

35. **算法效率优化（用户 2026-12-16 报告「emulator 上看着有点卡」）**：
    - 根因：960×1707 档 tile 的 `BitmapRegionDecoder.decodeRegion`（~100–300 ms
      纯 CPU）跑在 **Main 线程**（M1.2 遗留位置），头动扫掠时每个整数格变化都
      阻塞一帧 ⇒ 实测切换期 fps≈8。
    - 改法（`QuiltFrameRenderer`，渲染架构定案不变）：
      1. 解码移入单线程 executor（`quilt-tile-decode`，daemon；串行保证
         BitmapRegionDecoder 非线程安全无并发）；Main 只保留几 ms 的
         `TextureResource` 上传（SDK 要求纹理/材质创建在 Main，不变）；
      2. 已解码 tile 位图 access-order LRU 缓存（上限 6 张 ≈39 MB@960 档），
         回看/振荡免重解码；
      3. in-flight 去重 + `tileGeneration` 失效（quilt 切换/释放时丢弃过期结果，
         防 use-after-recycle；worker 内 decode 异常捕获）；
      4. 删除每帧冗余 `matB.setOpacity(1f)`（改 build 时一次）。
    - 实测（960 档 到末帧-s221918974 reversed180 + Mixed VST）：±30° 四次扫掠后
      稳态 **fps=61**（优化前切换期 fps≈8）；TOTAL PSS **212 MB**（优化前 206 MB，
      位图缓存增量在界内）；51 tests 全绿；渲染语义无变化（POSE 五项复验 n=27.5
      views=27|28 fu=0.500）。§7-34 已知限制 (2) 作废（切换期 fps 下降已修复）。

36. **M2.0 Blender 参数化相框完成（2026-12-16 16:47）**：brew cask 被 homebrew 目录权限
    卡死（sudo chown 侵入过大，弃）⇒ dmg 直下 Blender 4.5.18 LTS arm64 → `.cache/blender/`；
    `gen_frame.py --all` headless 两组 GLB（60x80 flat+mat / 100x140 bevel+mat），
    bbox W×H 断言 ✓、顶点面数回显、预览截图入 evidence（§6 M2.0 验收列）。

37. **M2.1 web 相框预览接入完成（2026-12-16 16:50）**：见 §6 M2.1 验收列；
    M0 语义零改动（M0 README 决策日志 11）；313 断言 + mix precommit 全绿。
    **M2.2 上墙仍停等用户明确批准。**

38. **桌面 .hop 整理 + 变体注册表扩充至 12 条（2026-12-16 16:58，用户指示）**：
    - 桌面 7 个 `.hop`（实为 zip）unzip：4 张带 `_qs` 尾缀的新 quilt
      （christmas_depth.png / colored-pencil / dreamy-shadertoy / steampunk-anime）
      入 `~/Desktop/images/` 顶层（studio sidecar `.json` 随图同放）；
      DepthGenDemo2/Param.jpg 经 sha256 判定为既有 quilt 字节级重复 → 弃；
      DepthGenDemo1.jpg（唯一、无尾缀）归拢 `~/Desktop/DepthGen/` 待用户处置；
      .hop 与临时解压目录删除（桌面其余既有内容未动）。
    - **注册表 +4 canonical**（用户指示「更新注册表」）：依据 = 4 个 sidecar 的
      `viewOrderReversed: false` + `invertViews: false`（7×8、aspect 0.56 核对）；
      detect-variant 源帧匹配对此 4 张不可用（无源帧集），故以 studio 元数据为准并记录。
      真相源 `quilt-variants.json` 与 app asset 副本同步更新（字节一致测试通过）；
      `VariantRegistryTest` 期望改 12 条；**51 tests 全绿**。
    - 验证：sender 重启后 LIST = **12 条**（Mac 探针 + 设备 `album probe OK: 12 entries`）；
      装机 APK 重装成功。⚠️ 新 quilt 的面板行点击 E2E 未完成：本 emulator 会话
      controller ray tap 完全失效（entity 与 2D 均无响应；eye_hand tap 仅 gaze 中心、
      忽略坐标）——同一构建在 16:33–16:36 曾成功 6 次行同步，判定为环境漂移而非
      app 回归（§7-34 限制 (1) 的加重形态）；注册表消费路径（name-keyed `flipsFor`）
      已有装机日志证据（style-contract REVERSED180→BOTH 等）。

39. **hop 解压文件夹清理 + 注册表 15 条（2026-12-16 17:03，用户指示）**：
    - DepthGenDemo1.jpg 按用户指示补标准尾缀 `DepthGenDemo1_qs7x8a0.56.jpg` 入 images
      （sidecar viewOrderReversed=false → canonical 入注册表）。
    - 桌面三个 quilt 名解压文件夹清理：steampunk-anime-style_qs7x8a0.56/（jpg+sidecar 与
      images 字节级重复；唯一 Spatial-Drawing.json 救援为
      `images/steampunk-anime-style.spatial-drawing.json`）；subject_gs_qs7x8a0.56/ 与
      "(1)"（**唯一** quilt，2016×4096=288×512 tile 第三档）→ 入 images；"(1)" 副本文件名
      含空格+(1) 会破 sender 尾缀正则 ⇒ 改名 `subject_gs-2_qs7x8a0.56.jpg`。三文件夹删除。
    - 注册表 **15 条**（+DepthGenDemo1 +subject_gs +subject_gs-2）；真相源/asset 同步；
      测试期望 15；**51 tests 全绿**；APK 重装；sender 重启后 LIST=**15**（Mac 探针核对
      含三新名）。桌面 quilt 名 loose 文件夹清零。
    - **移动后完整性审计（用户要求「删除前再确认没有重复命名/覆盖」，2026-12-16 17:06）**：
      8 项检查全过——① 全树 basename 无重名；② 不同名 quilt 无 sha 重复；③ 旧 8 张与
      m0-web-demo/samples 独立副本 sha 逐一一致（证明任何 mv 未覆盖旧件；且全部 mv 目标名
      在移动前均不存在，LIST 8→12→13→15 递进自洽）；④ steampunk images 件 sha 与删文件夹
      前记录一致（05eb6dc5…）；⑤ subject_gs 尺寸与移动前记录一致（2350508/3083809）；
      ⑥ DepthGenDemo1 尺寸 6720×13656 一致；⑦ 4 张 .hop quilt 字节数与 sender LIST 一致；
      ⑧ 7 个 sidecar 配对齐全 + spatial-drawing.json 在位。**无覆盖、无修复项。**

40. **quilt「无法显示」修复 + 面板滚动/命名优化收口（2026-12-16 20:55，用户报修）**：
    - 根因：emulator/app 重启后 M1.3 无缓存自动恢复 ⇒ 开口空白被感知为「quilt 无法显示」
      （进程/链路均活着，仅无 quilt 附加）。修复：onDone 写 `files/last-quilt.txt` marker；
      启动时 `QuiltController.restoreLast()`（marker + 缓存文件 + 缓存 manifest 三者齐备才恢复，
      **不依赖网络**）→ stage 附加。
    - 面板滚动：固定高度 360 dp `verticalScroll`（weight() 在 attachment panel 布局内不吃满）
      + 底部「▲ up / N quilt / ▼ down」tap 兜底（此 Compose 版本 ScrollState 无 scrollBy、
      value 私有 ⇒ `scope.launch { scrollState.scrollTo(clamp) }`，API 经 javap 核对）。
    - 命名/显示优化（§7 面板 v3/v4）：人读名 + 变体徽章 + 居中模态不变。
    - 验证链：▼ tap 滚动生效（截图对照）→ controller 行点击同步 style-contract
      （sha256 OK + marker 写入 run-as 核对）→ **停 sender + force-stop + 重启** →
      `restoring last quilt from cache … 11482975 bytes` + 渲染恢复（fps=69，
      reversed180(BOTH)）⇒ 证据 `evidence/m13-restore-from-cache.png`。
    - emulator 2D controller 输入在隔 3.5 h 后恢复正常（行点击/箭头均落地）；§7-34 限制 (1)
      的「完全失效」为本会话特定窗口。

41. **transport bar + name 下拉（2026-12-16 21:05，用户 sketch + 两轮指示）**：
    - 用户手绘 Apple-Music 风格图：相框下缘「◁ name ▷ shuffle」。实现
      `AttachmentPanel(id="transport")` 420×72dp @ (0,0.94,−1.19)：◁ 上一个 / 名字 ▾（点开
      下拉）/ ▷ 下一个 / `⇄ seq|shuf` 切换。顺序 = LIST 顺序循环；随机 = 随机取 ≠ 当前；
      mode 持久化 `files/quilt-pref.json`（QuiltController.PlayMode + toggle/load）。
    - 下拉：点名字展开/收起（`panelOpen`，▾/▴ 前缀防 ellipsis 吃字形）；面板 340×420dp @
      (0,0.68,−1.19) 挂在 bar 下（HUD 在展开时隐藏让位），列表 height 260dp + ▲▼ tap 滚动；
      ✕ close 行保留。不再居中模态。
    - 验证：下拉打开截图 `evidence/m13-dropdown-open.png`（列表挂 bar 下方、HUD 隐藏）；
      name tap 打开生效（日志「name dropdown tap」）；行点击/◁▷/toggle 均经装机验证
      （此前 m13-transport-bar.png 是 bar 首版）；名字精确坐标测量法（截图 zoom → 归一化）。
    - 用户结论：**「效果可以了」** ⇒ 功能 pass 验收；下一阶段 = 美观度设计 pass。
    - 遗留：tap 抖动（重试即可）；点击热区偏小/字号偏小（设计 pass P0）。

42. **设计 pass 立项 + design skill + 下一阶段激活提示词（2026-12-16 21:05）**：
    - 新 living skill `skills/pico-quilt-design.md`：现状快照、设计 token 建议（type/spacing/
      radius/accent/hit）、逐组件设计意见（transport / dropdown / HUD / frame / 材质）、
      P0/P1/P2 backlog、设计验收清单、1.2 m 可读性经验下限。
    - `ACTIVATION_PROMPT.md` 重写为「下一阶段：UI 美观度设计 pass」；ops skill 加 design
      skill 指针。
    - 设计 pass 只动 2D UI；**M2.2（GLB 真框接入/上墙）仍门控**。

43. **设计 pass（P0 全 + P1 全）+ 流式 view change（2026-12-16 21:40，用户验收「效果可以了」后的美观度迭代）**：
    - **QuiltUi.kt 新组件层**：QuiltTokens（spacing/radius/type/hit/accent/line）、手绘向量图标
      12 种（24 viewBox、2dp 线宽、named-arg Stroke——Pico 重打包 compose ui-graphics 的 Stroke
      位置参数序不同）、PressableBox 按压反馈、VariantChip、QuiltThumbnails（中心视角 tile
      96px 异步区域解码缓存）。
    - **P0**：bar 图标化 + 440dp 同宽 + 20dp card radius + 1dp 描边；dropdown 440×320
      （xmark 头/分隔线/64dp 行/缩略图/当前行 accent✓/变体 chip/footer 页码+滚动条/
      loading-empty-error+Retry/scrollTo 当前项/200ms 下拉动画）；HUD 去重 = 440×48 极简
      caption + debug 收进设置面板；syncing spinner + offline 琥珀态 + 接收 ✓ 反馈。
    - **P1**：自动轮播 + interval 持久化、6s idle 自动隐藏/按压+头动唤回、… 设置面板
      （Auto-play/interval/Debug HUD）。导航逻辑收敛为 QuiltController.step/pickNextIndex
      纯函数（NavigationTest 5 用例，**56 tests 全绿**）。
    - **流式 view change（用户追加）**：blend cell 切换按需解码（100–300ms@960 档）致画面滞后
      头动 ⇒ prefetchNeighborhood(±1) + 位图缓存 6→8；扫掠实测 TEX−POSE 穿越间隔全负
      （中位 −0.45s）⇒ 穿越瞬间缓存命中；fps 116。
    - **几何**：AttachmentPanel 锚定 = 中心（实测推翻 top 假设）；dropdown @ (0,0.79,−1.19)。
    - **环境（ops skill 同日条目）**：emulator 需 pico-cli 全套 stop+start 才恢复 VST（沙箱
      EPERM ⇒ danger-full-access 后台 job）；camera lease 残影甩 yaw；tap E2E 间歇不可靠 ⇒
      证据用 demo-open-dropdown marker hook 采集；VST Mixed 硬约束保持（manifest 未动、
      截图复核房间可见）。
    - **证据**：evidence/design-p0-before-{transport,dropdown}、design-p0-after4-{closed,
      dropdown-open}、design-p0-after5-settings-debug、design-p0-after6-rev180-chip、
      design-p1-state-{offline,recovered}、design-pass-final-closed（13 张）。
    - 残留：scrollTo 首开偶差数行；syncing/动画瞬态未截证；M2.2 仍门控。

44. **代码项目审查 pass 立项（2026-12-16 21:45，用户优先指示：审查优先于真机验证）**：
    - 范围：app/src 全量 Kotlin（main+test）注释/KDoc 完善、命名与死代码审计、文档完善
      （mac2pico/README 补设计 pass/预取/host-override/真机预检章节、模块 README、manifest
      注释、skill 互链）。
    - 种子扫描（21:45）：main 无 TODO/FIXME/HACK；**零 KDoc 文件** = Main.kt / HomeStage.kt /
      LaunchActivity.kt / SpatialApplication.kt + 7 个 test 文件（ExampleUnitTest/GoldenVectors/
      Mirror/VariantRegistry/Navigation/Protocol/HeadPoseParallax）；mac2pico/README 206 行
      （M1.4 基线，未含设计 pass/预取章节）。
    - 产出：`mac2pico/CODE_REVIEW.md` 审查报告（逐条 fix vs defer）+ 审查 pass 代码改动
      （**只动注释/文档，不动语义**；回归 56 tests 绿）。
    - 顺序：**审查 pass → 串流连续性预检 → 真机验证**（用户 21:45 优先级）；M2.2 上墙/锚点/
      GLB 真框仍门控。已记录进 ACTIVATION_PROMPT.md（§2 审查 / §3 预检 / §4 真机）。

45. **代码项目审查 pass 完成（2026-12-16 21:5x，审查会话）**：
    - **种子扫描修正**：7 个 test 文件实测均已有模块级 KDoc（M1.0/M1.3/设计 pass 期间
      补齐），真正零 KDoc 只有 4 个 main 文件；main 无 TODO/FIXME/HACK（仅 DEBUG_ 旋钮）。
    - **KDoc/注释（fix，零语义）**：4 文件模块头（Main/HomeStage/LaunchActivity/
      SpatialApplication，写「为什么」：单 Stage 契约、SDK stub、init 顺序约束、模板残留）；
      QuiltUi 12 图标 + labelSecondary + VariantChip、QuiltController 12 成员、
      QuiltFrameRenderer headCfg/hudText/release、ParallaxCore 审计头注；
      「为什么」五项核对（预取/锚定=中心/Mixed/双 quad bisect/marker hook）——4 项原已覆盖，
      Mixed 硬约束加固 manifest 注释（HARD CONSTRAINT + 互链 §7-31/34 + ops skill）；
      过期注释修正（AlbumEntry「UI reads this」→ sender LIST StateFlow）。
    - **死代码/命名审计（清点 + 文档化，未删代码）**：B1 HomeStage.kt 未引用模板残留、
      B2 nMaxOf、B3 album()/AlbumEntry、B7 renderer.release() 无引用 ⇒ defer 待用户裁决；
      B4 DEBUG_FIXED_FU/tileCropFlipV 旋钮保留 + KDoc 加固；B5 ParallaxCore 6 个 test-only
      函数 = 1:1 移植契约保留；B6 host 硬编码 10.0.2.2 = 下一阶段第一件事；B8 命名审计
      （frame 四义/QuiltReceiver.kt 主类 QuiltTransport/tile vs cell）document 不改名。
    - **文档（fix）**：README 新增 §8 设计 pass / §9 流式预取 / §10 真机准备（预检+host
      override+装机回归）/ §11 运行工具（quilt_ops/sender/inject-pose/detect-variant/
      protocol_test/vectors）+ §0/§2.2/§12/§13 修订（56 tests、缓存 8、host 限制、索引
      1–45）；新建 app/、sender/、tools/ 最小 README；CODE_REVIEW.md 产出（逐条
      发现→fix/defer→理由 + §4 用户裁决清单 4 项）。
    - **回归**：改动前基线 + 改动后 `./gradlew testDebugUnitTest` 均 **BUILD SUCCESSFUL
      56 tests / 0 failures**。
    - **下一步**：§3 串流连续性预检（真机前置）→ §4 真机验证（host override 接线第一）。

46. **串流连续性预检 PASS + 真机首启实测（2026-12-16 21:49，真机 PB3210MGLC040371B/B3110）**：
    - **基线（启动前）**：真机有**活跃镜像会话**——picostreamassistant RemoteDisplayActivity
      前台（头显正镜像 Mac 桌面）+ mirrorcast/picocast:sink/deviceservice 4 进程在跑；
      `adb exec-out screencap` 在真机被拒（VR 模式限制）⇒ 真机截图一律
      `pico-cli capture screenshot --device <serial>`（基线 = 镜像 Mac 桌面画面）。
    - **装机**：app-debug.apk（21:33 设计 pass 构建）`install -r` Success（真机未装过）。
    - **启动观察 ≥30 s**（t1=12s/t2=26s/t3=44s 三时间点截图 + dumpsys + logcat）：
      - VST 透视背景**连续**（真实房间画面三时间点均可见、不黑不冻不闪断）；
      - 镜像会话**不掉线**：focus 始终 RemoteDisplayActivity、4 进程前后一致、
        logcat 无 preemption/disconnect/stage style 错误、crash buffer 空、无 FATAL；
      - app 真机启动成功：watchdog started / scene built (0,1.4,−1.2) / head calibration
        captured；**用户同期在头显上交互**（name dropdown tap、shuffle 切换日志在案）
        ⇒ 2D 触摸在真机落地（§4-4 热区回归的利好证据）；
      - t2 截到 dropdown **loading 状态机**（spinner + 0 of 0）真机渲染正常；
      - t3 头显视图回到镜像桌面（用户切回/系统回面；会话未断）。
    - **预期内缺口实证**：watchdog `sender unreachable (failed to connect to /10.0.2.2
      (port 47654) …) → ERROR` ⇒ 真机够不到 Mac loopback = CODE_REVIEW B6 / §10-2
      host override 的实证依据。
    - **外观发现（待用户裁决，未夹带修改）**：无 quilt 附加时开口呈**纯白**
      （matA/matB baseColor=WHITE 且无纹理）——真机首启/无缓存态首次暴露；emulator
      因缓存恢复从未见到。候选处置：首纹理前隐藏 quad 或占位 glyph（逻辑改动，§4 报告）。
    - 证据：`evidence/realdevice-stream-precheck-{baseline-pico,t1,t2,t3}.png` +
      `realdevice-stream-precheck-{baseline,post}.txt`；结论 = 预检通过，§4 继续。

47. **host override 接线完成（2026-12-16 21:5x，§4-2）**：
    - `QuiltController`：`DEFAULT_HOST = "10.0.2.2"` + `HOST_OVERRIDE_FILE =
      "sender-host.txt"` + 纯函数 `resolveHostOverride(raw, default)`（trim 后非空取
      override，null/空白回退缺省）+ `loadHostOverride()`（init 时读 files/ 一次，
      **改文件后须重启 app**；非缺省值记 log）。emulator 无文件 ⇒ 行为零变化。
    - 单测 `net/HostOverrideTest`（4 用例：null/空/空白回退、trim 生效、缺省值与
      文件名断言）⇒ **60 tests / 0 failures**。
    - 真机用法：`adb -s <serial> shell run-as com.pico.quilt.app sh -c "echo <Mac-LAN-IP>
      > files/sender-host.txt"`（外层双引号整串，guest sh 剥内层引号教训）或
      `pico-cli files push`；重启 app 生效。
    - 状态：§4-3 装机复验待用户时机（预检会话期间用户正在头显上使用 app）。

48. **真机 §4-3 同步链路实证（2026-12-16 21:55–21:57，真机 PB3210MGLC040371B）**：
    - run-as 写文件引号教训（§4 纪律追加）：`adb shell "run-as <pkg> sh -c '…'"`
      外层双引号整串 + 内层单引号；本地 bash 直接 `run-as pkg sh -c "…"` 引号被剥 ⇒
      命令落到 shell user（cwd=/）执行报 No such file or directory（实测踩中）。
    - `files/sender-host.txt`=192.168.31.253（Mac LAN en0，与真机 192.168.31.215 同段）
      ⇒ 新 APK 装机后 `album probe OK: 15 entries`（watchdog 停止 10.0.2.2 失败链）；
      用户头显点行 ⇒ `connecting to 192.168.31.253:47654` + `RECEIVED
      DepthGenDemo1 17066841 bytes sha256 OK`（LAN TCP 全链路）+ 渲染截图
      `evidence/realdevice-album-connected-render.png`（开口内 quilt + transport bar +
      VST 房间）。TOTAL PSS ≈344 MB@960 档附加态（emulator 参考 212 MB）。
    - 真机截图必须 `pico-cli capture screenshot --device <serial>`（adb screencap 被拒）；
      用户并行操作头显/镜像会话 ⇒ 截图撞车（系统 toast、视图切换）属环境因素，
      关键状态以 logcat 硬证据为准。收工删 marker、force-stop 留干净状态
      （last-quilt.txt + sender-host.txt + quilts/ 在位 ⇒ 复启可恢复）。

49. **视差增益调整（用户 2026-12-16 22:0x「左右视角差别不明显，需要增加左右视角的差值」）**：
    - `HeadPoseParallax.Config.yawHalfRangeRad` 30°→**18°**。按公式
      `k = strength·nMax / yawHalfRangeRad`（rad⁻¹）：**端点（n=0/nMax）实际在
      ±yawHalfRange/2**（旧 ±15°、新 ±9°），斜率 1.83→**3.06 views/deg**@7×8
      （与 21:47 POSE 日志实测斜率 4.217/2.30°=1.83 吻合；旧文档「±30°=全范围」
      表述不准，KDoc/README §4.2/测试注释已校正）。
    - 测试符号化引用 cfg ⇒ 零断言改动；**60 tests 全绿** + APK 已构建。
    - **emulator 注入扫掠复验未完成**（inject-pose.sh 闭环过慢被用户中断；开环快注
      亦被 lkg 调查指令打断）——归下一 agent：装新 APK ⇒ center/±5°/±9° POSE n
      应 ≈27.5/12.2/42.8 与 0/55 + 三截图 `evidence/parallax-gain-*`。
    - 若用户体感仍不足：下一杠杆 = strength（M0 滑杆语义）或混合模式
      （nearest 单视角 vs blend 两邻混合）；见 SYNC_DESIGN §4 边界。

50. **lkg block API 调查立项（用户 2026-12-16 22:0x，交下一 agent）**：
    - 问题：① lkg 提供的 block API 能否直接用于当前场景（PICO Spatial Kotlin app
      quilt 相框）；② VR 模式下能否直接产生左右视野差值（per-eye 视角差/立体光场）。
    - 本会话已排查线索（均未发现字面「block API」模块）：lkg_blocks_viewer =
      Phoenix 脚手架（零 commit，无实现）；lkg-go-quilt skill = quilt 格式规范；
      looking-glass-webxr-skill = @lookingglass/webxr（LG 屏 WebXR polyfill）；
      viewweave-lkg-unity = ViewWeave Unity SDK（LKG 光场输出）；streamquilt =
      Swift+Metal LKG 实时 quilt（interlace + Bridge REST 校准）；webxr-pico-headset =
      PICO 头显 WebXR 真机调试（PicoPlyDrop PoC）；Desktop/lkg_depth_scene = Blender
      per-eye 深度对（left/right_depth.png、BASELINE 0.097）。
    - 下一 agent 动作：先与用户确认「block API」所指（候选：ViewWeave API /
      streamquilt API / LKG Bridge API / @lookingglass/webxr / 其他缩写），再判定
      接入可行性 + emulator 仿真（WebXR 页面或 app 内 per-eye 偏移实验），结论写入
      本 §7 与 ACTIVATION_PROMPT §1。与 HANDOFF §4 读法 (c)（gaze/eye-pose 驱动
      双眼权重）相关性高——若走 per-eye 路线需用户裁决 + M0 README 日志纪律。

51. **lkg block API 调查结论 + Shared Space 全量重构启动（容器层实证通过、3D 渲染待修）
     （2026-12-16 22:5x，本会话）**：
    - **§1 lkg block API 调查（用户确认 = Looking Glass Blocks）**：blocks.glass 云托管全息 +
      `@lookingglass/blocks.js` v0.2.0（JS 库，Kotlin 不能直接用）；GraphQL 栈无关但认证需
      向 LG 申请 Client ID + blocks.glass 当前网络不可直连（curl TCP 超时）⇒ 云内容源 defer。
      用户 quilt 已在 blocks.glass（CDN serve image_qs7x8a0.56.jpg）。**per-eye 结论**：原生
      Spatial SDK 无 per-eye 渲染（字节码实证 6.3.4）⇒ 唯一路线 WebXR（官方 Blocks VR =
      WebXR stereo 3D）；用户裁决 per-eye 保留独立后续线。
    - **Shared Space 全量重构启动（用户「直接全量重构」）**：PICO OS 6 Stage⇒Full Space、
      WindowContainer⇒Shared Space。设计 `mac2pico/SHARESPACE_DESIGN.md`。代码：Main.kt
      DefaultStage→DefaultWindowContainer；manifest stage.*→windowcontainer.*（Volumetric
      style=2 等，参照 pico-cli volumetric 模板 6.3.4）；内容/渲染/同步/视差零改动。
    - **真机实证通过（PB3210MGLC040371B）**：SHARED_SPACE ✅ / VST 透视 ✅ / Shared Space
      多窗口桌面 ✅ / 无崩溃 + 启动链全通 ✅ / 视差在跑 POSE n=27.5 ✅ / 同步链路零影响 ✅ /
      60 tests 绿。证据 evidence/ssharedspace-{launch,launch2}.png。
    - **残留（交下一 agent，ACTIVATION_PROMPT.md）**：3D quilt 相框内容在 WindowContainer
      不显示（用户确认「没有quilt和相框」；场景已建/quilt 已附加/POSE 在算但不可见）——头号
      疑点 = 渲染器米坐标 vs 窗口 dp 坐标模型/裁切/base panel 遮挡/渲染管线。
    - 状态：60 tests 绿；ACTIVATION_PROMPT.md 重写；旧版存档 ACTIVATION_PROMPT_LKG.md。

52. **quilt 显示宽高比 bug 修复（2026-12-17 12:3x–12:4x，本会话）**：
    - 根因：`QuiltFrameRenderer.prepareQuilt` 相框开口宽高比误用**整张 quilt 网格**比例
      `(cols*tileWidth)/(rows*tileHeight)`（7×8=0.492），而非**单视图格**比例
      `tileWidth/tileHeight`（576/1024=0.5625）⇒ 非方网格 quilt 被横向压扁 ~14%。
      对照 M0 `viewer.js`：主视口 `resizeViewport` 用 `tileWidth/tileHeight`；网格检查器
      `resizeInspector` 才用整网格比例——Kotlin 渲染器移植错了（抄了检查器公式）。
    - 修复：`prepareQuilt` + `buildStatic` 占位比例两处改单格比例；真机 logcat
      `display 0.354375→0.40500003 m`（0.405/0.72=0.5625 精确）。证据
      `evidence/ssharedspace-quilt-aspect-fixed.png`。60 tests 绿。

53. **HMD+眼动结合调查 + 用户裁决（2026-12-17 12:1x–12:3x，本会话）**：
    - 产出 `mac2pico/HMD_EYE_DESIGN.md`。字节码实证：HMDTrackingProvider/EyeTrackingProvider
      同实现 `DataProvider<T>`（dataFlow/start/supportState/state）；两条数据源都门控 Full Space。
    - **容器策略 D1 双模式**（用户裁决）：Shared Space 主容器 + `openStage`（StageStyle.Mixed）
      进 Full Space + 播放列表 icon 旁 Shared↔Full Space 切换图标。
    - **gaze 语义**（用户裁决）：驻留选择 + 视差强度调制。
    - **per-eye 眼动路线 A**（用户裁决「要求 per-eye」）：Native SDK + JNI spike。

54. **§1.1 D1 双模式实现（2026-12-17 12:3x，本会话）**：
    - `Main.kt`：`DefaultWindowContainer` + 非默认 `Stage(id="immersive", immersion=Immersion(100,0,100))`
      （非默认 Stage 无需 manifest——官方 WelcomeSpace 范式）；`IMMERSIVE_STAGE_ID="immersive"`。
    - `QuiltUi.kt` 新增 `IconFullspace`；`QuiltFrameStage.kt` transport bar name pill 旁切换图标
      → `LocalSpatialNavigator.current.openStage(id, StageStyle.Mixed)`。
    - `QuiltFrameImmersive.kt`（新）：Full Space 探针内容（log 空间态 + HMD supportState/dataFlow
      + "Return" `closeStage()` 往返）。
    - 60 tests 绿；真机 smoke 通过（SHARED_SPACE 启动、Stage 惰性不组合、无崩溃）。

55. **per-eye 眼动调查结论（2026-12-17 12:3x，本会话，钉死）**：
    - Spatial SDK `EyeTrackingProvider` 只给合成 gaze：`EyePose`=单 position+rotation、
      `EyeTrackingData`=单 eyePose+timestamp（反编译设备运行时 `/system/framework/
      spatial-sdk-foundation.jar` 证实）。
    - 底层 native/OpenXR 有 per-eye：native `PxrEyeTrackingData_`（left/rightEyeGazeVector/Point/
      Openness）、OpenXR `XR_EXT_eye_gaze_interaction`（Swan OS 6，`libopenxr_forwardloader.so`）、
      Unity `Pxr_GetPerEyePose`。取 per-eye = 绕开 Spatial SDK，走 native JNI（共存风险待 spike）。

56. **§2 S1 探针 v2 重建 + per-eye 视差方向（2026-12-17 12:4x–12:5x，本会话）**：
    - 探针 v2：每半 = 单个 raster 视图格（±1 视图，复用 `ParallaxCore.viewNumberToRaster`）→
      `BitmapRegionDecoder` 区域解码 → SideBySide 合成 → `decodeToImageBitmap` → `StereoImage`。
      marker `files/demo-stereo.txt` 已删（清理 quilt 显示，验证 S1 时重写）。
    - **用户新指示（12:5x）**：per-eye 视差——HMD 位姿 + 眼动 → 单眼 view dir → 对应 quilt 视图
      对 → 真双目视差（从「合成 head yaw→单一 n」升级到「每眼独立 n」）。
    - 状态：60 tests 绿；ACTIVATION_PROMPT.md 重写（per-eye 视差阶段）；旧版存档
      ACTIVATION_PROMPT_HMDEYE.md。

57. **per-eye P1 映射落地（2026-12-17 13:0x，本会话）**：
    - `render/PerEyeParallax.kt`（新，纯函数）：θ_eye = head yaw ± atan(IPD/2/视距)，
      n_eye 复用 `HeadPoseParallax.viewNumberFromYaw`（M0 数学只读，未新写/未改映射）。
      校准参数表 = `Config(ipdMeters=0.065, viewDistanceMeters=1.75, eyeSign=+1)`；
      符号约定：右眼 = dyaw+α（lenticular「右侧观察位⇒更高 n」+ M1.2 验收语义）。
    - `PerEyeParallaxTest` 10 用例（α 几何/对称/钳制/翻符号/异网格）；75 tests 全绿。
    - **真机符号实证（用户头显目视）**：「头转到最大角度时双目深度是对的」⇒ eyeSign=+1 正确。

58. **native per-eye spike 裁决（2026-12-17 13:0x，本会话，路线 A 实证）**：
    - 发现 `/system_ext/lib64/libopenxr_api.so` 导出 `Pxr_GetEyeTrackingData(1)`/
      `Pxr_GetEyeOrientation`/`Pxr_GetEyeTrackingAutoIPD`/`Pxr_GetPupilDistance`/
      `Pxr_Start/StopEyeTracking`（AArch64 反汇编：GOT 槽转发器，null 槽 ⇒ rc −8）。
    - JNI spike（`cpp/eye_probe.c` + CMake + NDK r27）：app 进程 dlopen **成功**、9/9 符号
      解析；但 Shared Space 与 Full Space 下调用全 rc=−8（实现未注册进 app 进程——SDK 走
      IPC 到 `com.pico.xr.openxr_runtime` 服务进程）；仅 AutoIPD 槽已注册但返回 0。
      无崩溃、SDK 不受扰（POSE 续流）。
    - **裁决材料**：in-process native per-eye 不可得（除非 app 自host XR 会话 = 与 Spatial
      SDK 会话冲突，工程量/风险另算）⇒ per-eye 产品路线 = P1（HMD+IPD，无需眼动）；
      合成 gaze（SDK）在 Full Space 可用 ⇒ 驻留/强度语义留待下相。停报条件触发 ⇒ 已报用户。

59. **眼动权限链 + Full Space 容器实证（2026-12-17 13:0x，本会话）**：
    - manifest `com.picovr.permission.EYE_TRACKING` + 运行时申请 + 轮询 grant（DIAG）：
      真机 4 s 内 GRANTED；`EyeTrackingProvider` supportState WITHOUT_PERMISSION→SUPPORTED、
      dataFlow ~80 Hz 真实合成 gaze 发射（R4 ✓）。
    - `HMDTrackingProvider` Full Space：supportState NOT_IN_FULL_SPACE→SUPPORTED、
      dataFlow **~80 Hz**（R5 ✓，Shared Space 曾 ~0.1 Hz）；校准首帧 capture。
    - **R1/R2/R3 往返实证**：`openStage(immersive, Mixed)` = `OpenStageResult$Allowed` +
      `getSelfSpaceState()=FULL_SPACE`；`closeStage()` 后 POSE 续流 + album probe OK 回
      SHARED_SPACE；VST Mixed 透视截图房间可见；Shared 窗口与 Stage 共存无破坏。
      marker `files/demo-fullspace.txt`（"1"=自动开 / "roundtrip"=12 s 自动关）无人值守钩子。

60. **S1 探针 v3 动态 per-eye + 用户反馈三轮（2026-12-17 13:1x–13:2x，本会话）**：
    - v2 静态 ±1 ⇒ v3 动态 (n_L,n_R)（`StereoProbe.kt` 共享逻辑，Shared+Immersive 双落点）。
    - **StereoImage 呈现语义修正（用户目视驱动）**：SideBySide = **每眼全屏呈现**（每眼收自己
      半块铺满整面板）⇒ 面板必须单格宽高比（=开口尺寸，本项目 9:16 vertical）；2× 宽面板把
      每眼视图横向拉伸 2× =「变形」报告根因。探针贴「相框照片纸」位置（开口平面前 0.03 m，
      替换贴图语义；产品集成 = 开口材质 per-eye 化，下相重写）。
    - 提速三轮（用户「慢」×2）：半分辨率解码（inSampleSize=2）+ 每视图半块 LRU 缓存 +
      JPEG q85 + ±2 邻域预取 + gate 120 ms/poll 100 ms ⇒ 摆动命中 ~30 ms；**连续扫掠仍
      decode-bound 中位 ~0.6 s**（半分辨率 JPEG 解码天花板）⇒ 平滑产品路线 = per-eye 材质
      （ShaderGraph Camera Index Switch over 渲染器 tile 纹理管线），写进下相提示词。
    - 尺寸参数化：面板 dp = 开口米数 ÷ 运行时 `PhysicalLengthConverter` 密度（dpToLength
      反推；0.8 mm/dp 实测）；**`lengthToDp` 返回值是值类不可 toDouble**（编译踩坑，已绕）。

61. **§2 相框光影/材质（2026-12-17 13:1x，本会话）**：
    - border box `UnlitMaterial` → `PhysicallyBasedMaterial`（baseColor 木色提亮、roughness
      0.85 哑光、metallic 0、程序化木纹 normal+roughness 贴图（`WoodTextures.kt` 纯函数 +
      5 单测）近似各向异性方向性高光）；quilt+backing 保持 Unlit（硬约束）。
    - **A/B 实证（marker `files/frame-light.txt` "nolight"）**：Shared Space 下系统/room IBL
      **不**给 PBR 相框供光（nolight = 近黑木框）⇒ 回退合成 `DirectionalLightComponent`
      （1500f，上右前下方）实证有效（木纹+明暗受光，VST 透视不破坏）。
    - 用户目视反馈入 backlog（写进下相提示词）：木纹底部线条单调、查 UV（box 每面 0..1 UV
      拉伸）、叠加深度贴图。

62. **用户裁决收口（2026-12-17 13:3x，本会话）**：
    - **per-eye 立体产品容器 = Shared Space**：开口位置单格宽高比光栅目视正确 ⇒
      immersive Stage 的冗余立体探针面板删除（QuiltFrameImmersive 只留 DIAG 面板）；
      立体不依赖 Full Space；Full Space 保留给眼动语义线。
    - 「视差又没了」= 往返/Full Space 后状态伪象；全新 Shared 启动视差正确（用户确认）。
    - **Shared HMD 发射率实测**：静止头 20 s = 5 条 POSE（~0.25 Hz）⇒ Shared 动态受发射率
      限制；移动头发射率 = 下相 §1 必查项（立体动态路线判定输入）。
    - 75 tests 绿；APK 装机（immersive 移除版）；marker 收工清理纪律执行。

63. **用户反馈（2026-12-17 13:4x，提为下相最高优先）**：quilt 前后切换（◁▷/行点击/轮播）
    响应慢。代码根因定位（未修）：① `startReceive(name)` 不查 `files/quilts/` 缓存——已
    接收 quilt 切回也全量 TCP + sha 验证；② attach 后首帧 2 个 tile 区域解码（~0.3–0.6 s）
    在关键路径、期间开口空纹理。下相 §1：测量归因 + 缓存跳过 + attach 预取 + 不闪白。
    ACTIVATION_PROMPT.md 重写（切换提速 = ①，per-eye 产品化 = ②…）。

## §7-62（2026-12-17 15:0x）切换提速 + 竞态修复 + GitHub 公开

切换提速全项落地（缓存跳过 13–34 ms sha / last-tap-wins 队列 / warm 不闪白 /
ProgressRing+IconQueue 三态 / 分段计时 / QuiltMemoryPolicy 接线：L0 引用 +
字节预算 LRU 24/40 MB + L2 邻居预算门控预取 + trim 降级阶梯）；两竞态修复 =
stereo flips 竞态（stereo effect 用自己的 manifest 派生 flips；rev 语义裁决：
rev 只影响物理栅格不影响 views 序号顺序）+ mono warm 鬼影（prepareQuilt 先
失效视图号键控缓存再 warm——stale 视图号缓存跨 quilt 常驻两度踩中，切换链
第一动作必须失效）。GitHub 公开 Jup33Q/pico-quilt-frame（代码+文档，MIT +
THIRD-PARTY-NOTICES；push 走 127.0.0.1:7890 代理）。87 tests 绿；用户采纳
切换方案 + 复确认视差正确/鬼影消失。CODE_REVIEW §8。

## §7-63（2026-12-17 15:1x）rev 语义终裁：reversed180 → 一律 canonical

用户裁决：reversed180 = 生成端补救（drawthings 参考图左右视角放反 → 倒序拼接
补偿），最终 quilt 已 canonical，与 app 渲染无关；rev 与 non-rev 渲染方式一致。
旧映射 flipsBOTH = 二次矫正（= 用户报「有些图像左右视差受 rev 影响」根因；
检测器 56/56 置换 = 补救痕迹非渲染属性）。修复：flipsFor(REVERSED180)→NONE
（测试同步）；注册表保留作检测记录。CODE_REVIEW §9。
