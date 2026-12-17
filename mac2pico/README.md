# mac2pico（M1）— Mac → PICO quilt 同步 + 模拟器端视差相框

> 计划与执行真相源：[PLAN.md](PLAN.md)（§3 验收列、§7 决策日志）。
> 语义真相源：[../m0-web-demo/README.md](../m0-web-demo/README.md)（M0.1 一维视角编号语义，只读）。
> 会话交接状态：[HANDOFF.md](HANDOFF.md)。
> 代码审查报告：[CODE_REVIEW.md](CODE_REVIEW.md)（2026-12-16 审查 pass）。
> 运行/设计 runbook：workspace `skills/pico-quilt-ops.md`、`skills/pico-quilt-design.md`。

M1 把 M0 的网页端 quilt 视差 harness 移植到 PICO：Mac 侧 Swift CLI `quilt-sender`
（Apple **Network framework** NWListener/NWConnection，TCP）把 quilt 整图 + manifest
推给 PICO 侧 Kotlin app（**PICO Spatial SDK**，全部验证于 **PICO Emulator 6.3.0**），
app 渲染「挂在空间里的相框」：**水平头向 → 视角编号 n 视差**（M0.1 语义）、
**垂直头向 → ±3° 平面内 roll**（挂画 stand-in）、两邻混合、quilt 选择面板、
断线重同步、VST 透视背景。

## 0. 边界（继承 + 2026-12-16 修订）

- 验证只在 PICO Emulator；不做真机 / MR 上墙 / 空间锚点 / 遮挡（上墙 = 门控阶段 M2.2，
  未经用户明确指示不开始）；不做 Mac GUI（sender 是 CLI）。
  （2026-12-16 21:40 修订：**真机验证已获用户批准**进入下一阶段——串流连续性预检 →
  host override → 装机回归，见 §10；上墙/锚点/GLB 真框接入仍门控不变。）
- **背景完全透视（VST Mixed）为必需需求**（用户 2026-12-16 修订，PLAN §7-31）：
  `pico.spatial.stage.style=1`（Mixed），emulator 实测提供 VST 画面。
- M0 语义代码只读；如需改先更新 M0 README 决策日志并获用户确认。
  「单目唯一性 + 双眼 FOV 一致」已裁决为读法 (a)：验证 + 文档化，不改 M0 语义（PLAN §7-32）。

## 1. 架构

```
mac                                pico emulator（Android-based, adb）
quilt-sender (Swift CLI)           pico-quilt-app (Kotlin, Spatial SDK)
  NWListener TCP :47654  ←───       socket client（java.net）
  --file X | --album-dir DIR        REQUEST{name}/LIST → HELLO/MANIFEST/DATA/DONE
  （递归扫描 _qs<C>x<R>a<A> 图像）   sha256 校验 → cache/quilts/<name>(+.json)
                                   QuiltCore/ParallaxCore（= M0.1 语义，golden vectors 回放）
                                   head yaw → n；head pitch → roll（纵向不动 n）
                                   裁剪纹理 tile + OpacityControllerComponent 两邻混合
                                   + 点击相框 → quilt 面板 + watchdog 重同步 + VST Mixed
```

- emulator → Mac：`10.0.2.2`（Android 模拟器惯例，M1.1 实测通）。
- 协议为 length-prefixed 二进制（§3 协议表）；一连接 = 一次 REQUEST/传输。

## 2. 运行

### 2.1 环境（全部在工作区内，零系统侵入）

| 项 | 位置 / 命令 |
|---|---|
| JDK 17 | `.cache/jdk17/jdk-17.0.21.1+2/Contents/Home`（Temurin TUNA 直下；brew 两条路线均失败过，勿再试） |
| gradle | 项目 wrapper 8.13（华为云镜像）；`GRADLE_USER_HOME=.cache/gradle-home` |
| Android SDK | `~/Library/Android/sdk`（platform 35）；`ANDROID_USER_HOME=.cache/android-home` |
| Swift sender | `sender/build.sh`（Xcode.app 内置工具链 + 其 SDK；CLT swiftc 与 CLT SDK 版本不匹配） |
| 模拟器 | `pico-cli emulator start`；app `pico-cli app install <apk> --replace` / `app launch com.pico.quilt.app` |

### 2.2 构建与装机

```bash
cd mac2pico/app
export JAVA_HOME=<repo>/.cache/jdk17/jdk-17.0.21.1+2/Contents/Home
export GRADLE_USER_HOME=<repo>/.cache/gradle-home
export ANDROID_USER_HOME=<repo>/.cache/android-home
./gradlew assembleDebug            # 单测：./gradlew testDebugUnitTest（56 tests）
pico-cli app install app/app/build/outputs/apk/debug/app-debug.apk --replace
# 改代码后必须：am force-stop com.pico.quilt.app 再 launch（否则跑旧进程）
```

```bash
cd mac2pico/sender && ./build.sh
./quilt-sender --album-dir ~/Desktop/images --port 47654 --keep-alive   # album 模式（M1.3 主路径）
./quilt-sender --file <quilt.jpg> --port 47654 --keep-alive             # legacy 单文件模式
# 工具：--dry-run / --connect HOST[:PORT] / tools/protocol_test.py（Python 模拟接收端回环）
```

### 2.3 验证工作流

- 头向注入（**相对增量**，有漂移 ⇒ 闭环收敛）：`tools/inject-pose.sh <targetYawDeg> <targetPitchDeg>`
  （读 logcat POSE → 算残差 → `pico-cli capture camera move` → 重读，≤0.8° 收敛）。
- 截图：`pico-cli capture screenshot --out <path> --replace`。
- 面板/行点击：`pico-cli emulator input tap --source controller --hand right --x N --y N`
  （归一化坐标；注意 host 侧偶发重试，单命令可能多次投递）。
- 日志锚点：`QuiltController`（HELLO/MANIFEST/RECEIVED/watchdog/album probe）、
  `QuiltFrame`（POSE n/roll/views/fu、TEX-A/B、tile decoded、quilt attached flips=…）。

## 3. 协议表（wire format v1）

每帧：`[u32be len][1 type byte][payload]`，`len = type + payload`。Swift 侧
`sender/main.swift` 与 Kotlin 侧 `net/QuiltReceiver.kt` 互为镜像（`tools/protocol_test.py` 回环验证）。

| type | 名称 | 方向 | payload |
|---|---|---|---|
| 0x00 | REQUEST | app → sender | `{"index":k}` 选第 k 个；`{"list":true}` 要 album；`{"name":"X.jpg"}` 选 album 文件；缺省 = legacy 单文件模式直发 file[0]（album 模式则等待 REQUEST） |
| 0x01 | HELLO | sender → app | `{"protocol":1,"sender":"quilt-sender"}` |
| 0x02 | MANIFEST | sender → app | `{name,cols,rows,tileWidth,tileHeight,aspect,nMax,byteLength,sha256,viewsOrder}`；`viewsOrder="canonical-row-major-bottom-first"` |
| 0x03 | DATA | sender → app | 256 KiB 块（末块可短） |
| 0x04 | DONE | sender → app | `{"sent":chunks,"byteLength":N}` |
| 0x05 | ERROR | sender → app | `{"code","msg"}` |
| 0x06 | ACK | app → sender | `{"ok":true}` / `{"ok":false,"error":msg}`（sha256 校验后） |
| 0x07 | LIST | sender → app | `{"entries":[{"name","cols","rows","tileWidth","tileHeight","byteLength"}]}`（album 扫描，递归 `_qs<C>x<R>a<A>`） |

quilt 文件名网格语义 = M0.1（`_qs<C>x<R>a<A>` 后缀、case-insensitive、扩展名可选、
整除校验复刻 `quilt.js`）；JPEG SOF / PNG IHDR 解析尺寸。

## 4. M0 → M1 语义映射表

### 4.1 纯函数核心（1:1，golden vectors 回放 ≥296 断言）

| M0（JS，只读真相源） | M1 Kotlin | 行为 |
|---|---|---|
| `quilt.js parseQuiltFilename` | `QuiltCore.parseQuiltFilename`（+ Swift sender 同语义复刻） | `_qs<C>x<R>a<A>` 解析 |
| `quilt.js validateQuilt` | `QuiltCore.validateQuilt` | 整除校验（不整除 → 明确报错，floor tile） |
| `quilt.js cellRect` | `QuiltCore.cellRect` | tile 像素矩形 |
| `quilt.js aspectWarning` | `QuiltCore.aspectWarning` | 2% 容差软警告 |
| `parallax.js nMax` | `ParallaxCore.nMax` | `cols*rows−1` 动态 |
| `parallax.js viewNumberToRaster` | `ParallaxCore.viewNumberToRaster` | view n → (i,j)/(rc,rr)，含 flips，round-then-clamp |
| `parallax.js rasterCellViewNumber` | `ParallaxCore.rasterCellViewNumber` | 反向编号 |
| `parallax.js centerViewNumber` | `ParallaxCore.centerViewNumber` | nMax/2 |
| `parallax.js poseToViewNumber` | `ParallaxCore.poseToViewNumber` | 横向 → n（dyUp 不进入映射） |
| `parallax.js rollFromPose` | `ParallaxCore.rollFromPose` | 纵向 → ±maxRoll clamp |
| `parallax.js blendAt` | `ParallaxCore.blendAt` | 两邻权重和恒 1 |
| `parallax.js nearestAt / sampleAt / crosshairAt` | 同名 | 采样模式 |
| （JS Math.round 平局语义） | `ParallaxCore.jsRound` | 精确复刻（无 floor(x+0.5) 伪影） |

### 4.2 位姿 → 视差/roll 映射（M0 指针 px ↔ M1 头姿 rad）

| M0 harness | M1 app | 说明 |
|---|---|---|
| 指针 dxRight [px]，strength 1 = 全画布 | `HeadPoseParallax.viewNumberFromYaw`：yaw-right [rad]，strength 1 = ±18°（2026-12-16 用户要求加大左右视角差：±30°→±18°，views/deg 0.92→1.53 @7×8） | `k = s·nMax / yawHalfRangeRad` |
| 指针 dyUp [px] → roll | `HeadPoseParallax.rollDegFromPitch`：pitch-up [rad]，±25° → ±3° | clamp ±maxRollDeg |
| 校准中心 = 点击处 | `HeadPoseParallax.Calibration` = tracking 首帧姿态 | 同 M0 calib 语义 |
| 纵向不动 n | 核心层保证（`PoseInput.dyUp` 仅签名兼容） | M0.1 规则 |

### 4.3 渲染与同步（M1 新增，决策见 §5）

| 组件 | 职责 |
|---|---|
| `render/QuiltFrameRenderer` | 场景图（root@1.4m/−1.2m → rollPivot → backing/qa/qb/border×4/quilt-tap）；每帧 `applyHeadPose` → n/roll/混合权重/纹理切换；tile 管线（区域解码 worker + 位图 LRU + Main 上传） |
| `render/HeadPoseParallax` | quat → yaw-right/pitch-up → n/roll（纯数学，JVM 可测） |
| `core/VariantRegistry` | quilt-variants.json → `ParallaxCore.Flips`（§6） |
| `net/QuiltTransport`（`QuiltReceiver.kt`） | TCP client：receive(requestJson)/requestAlbum + sha256 + 原子落盘 + ACK（JVM 可测，ProtocolTest 回环） |
| `net/QuiltController` | app  glue：StateFlow UI/album 状态、`startReceive(name)`、`requestAlbumNow()`、watchdog（10 s LIST 探测 + ERROR 自动复同步）、持久化清单 |
| `content/QuiltFrameStage` | Compose  glue：HMD tracking → renderer；`detectTapGestures(targetedToEntity="quilt-tap")` → album 面板；进入即 album 探测 + 启动 watchdog |
| `sender/main.swift` | NWListener/NWConnection、album 扫描、REQUEST 分发、sha256、进度 |

## 5. 渲染决策（M1.2 bisect 定案，勿回退；详见 PLAN §7-19/20/22）

1. **混合 = 双 quad + `OpacityControllerComponent`**：qb（cell i1）OPAQUE@z0 不透明 pass；
   qa（cell i0）OPAQUE + `OpacityControllerComponent(1−fu)`@z+0.001 半透明 pass far-to-near
   ⇒ pixel=(1−fu)·c(i0)+fu·c(i1) = M0 `lighter` 加权平均。
   `BlendingMode.TRANSPARENT`+`setOpacity` 在 emulator **静默丢失透明贡献**（bisect-5/6），禁用；
   bisect-9（红 qb + 蓝 qa@0.5 → 洋红紫）证明该路径双 quad 正确混合。
2. **tile = 逐视角裁剪纹理 + 引擎原生 `createPlane`（UV 0..1）**：RawMesh UV0 自定义网格采样区域
   不可预测且 SDK 无 UV 原点约定 ⇒ 删除 `QuiltTileMesh.kt`。裁剪数学 =
   `ParallaxCore.viewNumberToRaster`（含 flips）。`tileCropFlipV` 旗标保留未启用。
3. **区域解码（M1.3）**：960×1707 档整图 ~367 MB 超纹理上限/OOM ⇒ `BitmapRegionDecoder`
   只解当前 tile（~6.5 MB）；**解码在单线程 worker**（Main 只上传，几 ms）+ 位图 LRU(6)
   + in-flight 去重 + generation 失效（用户报卡顿后的效率优化，PLAN §7-35：扫掠后 fps=61）。
4. **Stage = Mixed（VST 透视背景）**：manifest `pico.spatial.stage.style=1`；数值表经 SDK
   core-6.3.4 `StageStyle.value` 字节码核对（0=Automatic/1=Mixed/2=Progressive/3=Full）；
   emulator 实测提供 VST。混合架构不受影响（qb OPAQUE 开口不透视穿底）；UnlitMaterial 不受 IBL 影响。
5. **线程纪律**：SDK 纹理/材质创建必须 Main；解码/网络在 worker；`toGlobal()` 防协程作用域资源被回收。

## 6. 变体真相源（用户约束②，2026-12-16）

拼接顺序以 **drift-viewer 正序**（= 源帧编号正序）为准；部分图拼接时开了倒序。
逐图判定：`tools/detect-variant.py`（源帧 ↔ quilt tile 余弦匹配 + 4 候选置换；
8/8 exact=56/56、margin 0.48）→ [quilt-variants.json](quilt-variants.json)：

| quilt | 变体 | app flips |
|---|---|---|
| 到末帧之间-s804198892 / -s3635941963、single-continuous-shot-same、第一人称竞速座舱视角 | canonical | `Flips.NONE` |
| 到末帧之间-s221918974、**style-contract**、十八条礁鱼保持原位、这是一个多层立体剪纸场景 | **reversed180** | `Flips.NONE`（⚠️ 2026-12-17 用户裁决：reversed180 = 生成端补救——drawthings 生成时参考图左右视角放反、倒序拼接补偿，**最终 quilt 已是 canonical**；app 再应用 flips = 二次矫正 ⇒ 播放反向/立体左右反。注册表保留作检测记录） |
| christmas_depth、colored-pencil-illustration-style、dreamy-shadertoy-inspired-fantasy、steampunk-anime-style（2026-12-16 桌面 .hop 批次） | canonical（依据 studio sidecar `viewOrderReversed: false`；无源帧集可跑 detect-variant） | `Flips.NONE` |
| DepthGenDemo1（.hop 批次唯一图，补标准尾缀）、subject_gs、subject_gs-2（hop 解压文件夹清理救援；2016×4096 = 288×512 tile 第三档；"(1)" 副本改名 -2 以过 sender 尾缀正则） | canonical（sidecar 同依据） | `Flips.NONE` |
| （语料未出现，代码覆盖） | colflip | `Flips.MIRROR_X` |
| （语料未出现，代码覆盖） | topfirst | `Flips.MIRROR_Y` |

接线：assets/quilt-variants.json（与真相源字节一致，`VariantRegistryTest` 断言）→
`QuiltController.flipsFor(name)` → `renderer.flips`（未注册名 → canonical 兜底 + 告警）。
M1.2 五项证据曾按 M1.3 旧映射（reversed180 → `Flips.BOTH`）复拍（PLAN §7-33）；
**2026-12-17 裁决后该复拍作废**——reversed180 现为 `Flips.NONE`（生成端补救，
最终图已 canonical），mono 与 stereo 一律 canonical 渲染（rev 与 non-rev 渲染
方式一致）。注册表文件保留作检测记录（detect-variant.py 的置换结果仍是拼接
事实，但不再是 app 渲染指令）。

## 7. 验收对照（M1.0–M1.3）

| 里程碑 | 结果 | 证据 |
|---|---|---|
| M1.0 核心移植 | ✅ 46→51 tests 全绿；golden vectors ≥296 回放 | `app/app/src/test/.../GoldenVectorsTest.kt`、`vectors/vectors.json` |
| M1.1 链路 | ✅ 10.0.2.2 通；sha256 端到端；协议回环 PASS | `evidence/m11-received-center-n27.5.png`、`sender/tools/protocol_test.py` |
| M1.2 渲染+视差 | ✅ 五项注入全中（n=27.5/0/55、roll=0/±3、pitch 不动 n）；探针方向复验；**变体接线后复拍** | `evidence/m12-n27.5-center.png` / `m12-n0-left.png` / `m12-n55-right.png` / `m12-roll-plus3-up.png` / `m12-roll-minus3-down.png` |
| M1.3 同步体验 | ✅ 两档切换正常；kill sender → watchdog → 复同步 sha256 OK；面板全链路；区域解码（960 档 PSS 212 MB）；持久化复核；**VST Mixed 实测** | `evidence/m13-album-panel.png` / `m13-960tier-render.png` / `m13-resync-render.png` / `m13-mixed-vst-background.png` |
| M1.4 文档 | ✅ 本文件 + PLAN §3/§7 | — |

单目唯一性裁决 (a) 的验证：裁剪纹理架构下整数 n 仅单视角、分数 n 仅 i0/i1 两邻混合、
无第三视角混入；双眼共享同一 head pose ⇒ 内容状态一致（PLAN §7-32；核心层
`blendAt` 权重和恒 1 由 golden vectors 扫描断言覆盖）。

## 8. 设计 pass（2026-12-16 21:40 验收，PLAN §7-43）

UI 美观度迭代，**只动 2D chrome，视差/混合架构零改动**。设计 runbook：
workspace `skills/pico-quilt-design.md`（token 表、逐组件意见、验收清单）。

- **组件层 `content/QuiltUi.kt`**：`QuiltTokens`（spacing 4/8/16、card 20/chip 10、
  type title26/name24/row22/meta16/caption16、hit 44、accent #FF2D55 仅激活态、
  amber 仅变体提示、line/stroke 黑 8–10%）+ 手绘向量图标 12 种（24 viewBox、
  2dp 线宽、named-arg Stroke——Pico 重打包 compose 的位置参数序不同）+
  `PressableBox`（scale 0.94 + 6% tint 按压反馈）+ `VariantChip` +
  `QuiltThumbnails`（中心视角 tile 96px 异步区域解码缓存，跨开关存活）。
- **transport bar / dropdown / HUD**：bar+dropdown 统一 440dp 同宽 + 20dp card
  radius + 1dp 描边同玻璃材质；dropdown 440×320 = xmark 头 / 分隔线 / 64dp 行
  （缩略图 + name22 + meta16 + 当前行 accent✓ + 变体 chip）/ footer 页码+滚动条 /
  loading-empty-error+Retry 状态机 / scrollTo 当前项 + 200ms 下拉动画；
  HUD 去重 = 440×48 极简 caption（`n 27.50 · roll +0.0°`）+ debug 全串收进
  （…）设置面板「Debug HUD」开关后。
- **状态反馈**：syncing = name pill 内 spinner + ◁▷ 禁用；offline = bar 琥珀
  「sender offline · retry」+ ⚠、点按重试；接收验证后 2.5s accent ✓。
- **P1**：自动轮播（toggleAutoPlay + interval 10/20/30/60s 持久化 quilt-pref.json）
  + 6s idle 自动隐藏（chromeAlpha 0.15）/按压+头动唤回 + 设置面板。
- **导航单一真相源**：`QuiltController.step()/pickNextIndex` 纯函数
  （NavigationTest 5 用例；51→**56 tests** 全绿）。
- **几何真相**：AttachmentPanel 锚定 = **中心**（320dp@0.85 盖住 bar 的实测推翻
  top 假设）；dropdown 终值 440×320 @ (0,0.79,−1.19)（顶≈0.905 贴 bar 底 0.914、
  底≈0.675 > 视口底 0.61）。
- **证据**：`evidence/design-*` 13 张（PLAN §7-43）。
- **测试 affordance**：`files/demo-open-dropdown.txt` marker（内容 = 模式列表
  dropdown/settings/debug）→ 组合起始开态，供 tap 链路环境漂移期采证；收工删。

## 9. 流式 view change（tile 预取，PLAN §7-43）

根因：blend cell 切换时按需区域解码（960 档 100–300ms）期间材质留旧纹理 ⇒
画面滞后头动。修复（`render/QuiltFrameRenderer.kt`）：

1. `prefetchNeighborhood(i0, i1)`：blend 邻居 ±1 预取入队；live cell 由调用方
   先入队，FIFO 保其优先于预取积压。
2. 位图缓存 `TILE_BITMAP_CACHE` 6→8（≈52 MB@960 档，PSS 预算内）。
3. 实测（8×2° yaw 扫掠、17 cell）：`tile decoded`/TEX 赋值 − POSE 穿越时刻
   **全为负**（−0.17…−1.93s、中位 −0.45s）⇒ 纹理先于穿越就绪、穿越瞬间缓存
   命中毫秒级上传；fps 116。

验证法（ops skill）：`logcat -c` → 小步 yaw 扫掠 → 比对 `tile decoded`/`TEX-`
与 POSE 穿越时刻序（Log.d 被抑制时以 POSE−TEX 间隔判别，负值 = 预取命中）。

## 10. 真机准备（下一阶段，用户 2026-12-16 21:45 优先级）

顺序：**串流连续性预检 → host override → 装机回归**（M2.2 上墙/锚点/GLB
真框仍门控；阶段顺序 = 激活提示词 ACTIVATION_PROMPT.md §3→§4）。

1. **串流连续性预检**（真机验证前置，用户硬要求）：启动 app 前记录设备串流/
   镜像会话基线；启动 `com.pico.quilt.app` 后观察 ≥30s（VST 透视连续 3 时间点
   截图、会话不掉线、`logcat -s QuiltFrame:V QuiltController:V` 无 camera
   抢占/stage style 错误）。打断 ⇒ 停并向用户报告。先例：emulator 重启后
   VST 全黑事故（ops skill 21:40 条目）。证据 `evidence/realdevice-stream-precheck.png`。
2. **host override**（已实现，PLAN §7-47）：`QuiltController.host` 缺省
   `10.0.2.2`（emulator loopback，CODE_REVIEW.md B6 实证真机不可达）；
   `files/sender-host.txt`（一行 = Mac LAN 地址，如 192.168.31.253）在 init 时
   override，**改后重启 app 生效**；纯函数 `resolveHostOverride` 单测
   （HostOverrideTest 4 用例，60 tests 全绿）。写入：`adb shell run-as
   com.pico.quilt.app sh -c "echo <IP> > files/sender-host.txt"` 或 files push。
3. **装机回归**：VST Mixed 透视、双 quad 混合渲染、视差五项复验（n=27.5/0/55、
   roll ±3、pitch 不动 n）、2D 交互回归（name 下拉、行点击同步、◁▷、shuffle、
   … 菜单、缩略图行、当前行✓/chip；触摸热区 ≥44dp 体感）、性能（稳态 fps +
   TOTAL PSS，参考 emulator 212 MB）。

## 11. 运行工具（quilt_ops 与脚本）

- **quilt_ops**（dsh-pico-cli bundle，`quilt-ops.js`，十 op：sender_status/
  sender_start/sender_stop/app_install/app_restart/pose_set/pose_read/shot/
  album/log_tail）：行配置已写入 `~/.dsh/profiles/web/cordis.patch.yml`
  （repoRoot/senderBin/adbPath/adbSerial/host=127.0.0.1/port=47654/appPackage）。
  **配置只在 DSH runtime 启动 compose 时加载**（set_plugin 重建不重载 patch 层）。
  runbook：workspace `skills/pico-quilt-ops.md`。
- **sender 直起**（配置未生效期间）：`sender/quilt-sender --album-dir
  ~/Desktop/images --port 47654 --keep-alive`；杀之前 `pgrep -fl` 取 pid 逐个 kill。
- **头姿闭环注入**：`tools/inject-pose.sh <yaw> <pitch>`（读 POSE → 残差 →
  `pico-cli capture camera move` → 重读，≤0.8° 收敛）；camera lease 残影会甩
  yaw ⇒ 注入后截图前重读 POSE。
- **变体判定**：`tools/detect-variant.py`（源帧 ↔ tile 余弦匹配 + 4 候选置换）
  → `quilt-variants.json`（真相源；asset 副本字节一致由 VariantRegistryTest 断言）。
- **协议回环**：`sender/tools/protocol_test.py`（Python 模拟接收端）。
- **golden vectors**：`vectors/export-vectors.mjs`（从 M0 JS 核心导出，勿手改
  vectors.json）。

## 12. 已知限制

1. `pico-cli emulator input tap` 偶发 host 侧重试（单命令多次投递）——测试工具伪影；
   2026-12-16 后段完全失效（环境漂移，不据此判 app 回归；ops skill §4）。
2. 面板 world-anchored：头漂时行位置移动，行点击精度依赖当时姿态。
3. chunk 续传未做（PLAN 原列可选）；断线 = 整 quilt 重传（watchdog 自动）。
4. VST 画面依赖 emulator 能力（本实测提供）；真机行为未验证（§10 下一阶段）。
5. 960 档首屏/首次扫掠有 ~100–300 ms/tile 的一次性解码延迟（worker 上，不阻塞
   渲染）；邻居 ±1 预取 + 位图缓存 8 张封顶（§9）使扫掠期不再等待解码。
6. 上墙/锚点/遮挡不在 M1 范围；真机验证已批准进入 §10（M2.2 门控不变）。
7. `QuiltController.host` 硬编码 10.0.2.2 ⇒ 真机需 host override（§10-2）。

## 13. 决策日志索引

执行期全部决策与偏差见 [PLAN.md §7](PLAN.md)（1–45 条）与
[../m0-web-demo/README.md 决策日志](../m0-web-demo/README.md)（M0 侧 1–10 条）；
代码审查逐条见 [CODE_REVIEW.md](CODE_REVIEW.md)。
关键裁决：M0 语义只读；VST Mixed 修订（§7-31）；FOV 读法 (a)（§7-32）；
变体真相源与复拍（§7-27/33）；区域解码与效率优化（§7-25/35）；设计 pass +
预取（§7-43）；审查 pass 只动注释（§7-44/45）。

## 14. per-eye 视差（P1：HMD+IPD）与眼动链（2026-12-17，PLAN §7-57…60）

- **映射**：`render/PerEyeParallax.kt`（纯函数，M0 只读复用 `viewNumberFromYaw`）：
  θ_eye = head yaw ± atan(IPD/2/视距)；校准表 = IPD 65 mm / 视距 1.75 m / eyeSign +1
  （右眼 +α；真机目视实证符号正确）。7×8 @ ±18° ⇒ α·k ≈ 3.25 视图/眼、spread ≈ 6.5。
- **数据源**：HMD `HMDTrackingProvider` Full Space ~80 Hz（Shared ~0.1 Hz）；眼动
  `EyeTrackingProvider`（合成 gaze）Full Space + 运行时权限 `com.picovr.permission.EYE_TRACKING`
  （真机 4 s GRANTED → SUPPORTED → ~80 Hz）。**native per-eye（libopenxr_api.so Pxr_*）
  in-process 不可得**（dispatch 槽 −8；SDK 走 IPC）⇒ 产品路线 P1；自host XR 会话 = 裁决项。
- **呈现（用户目视驱动修正）**：`StereoImage(SideBySide)` = 每眼全屏呈现 ⇒ 面板 = 单格
  宽高比（开口尺寸）；探针贴相框开口「照片纸」位置（开口平面前 0.03 m）。marker
  `files/demo-stereo.txt` 门控——⚠️ **产品依赖，收工严禁删**（曾误删致双目消失，
  CODE_REVIEW §6）；`files/demo-fullspace.txt`（"1"/"roundtrip"）= 无人值守
  Full Space 探针；`files/demo-eye-native.txt`（sym/full/live）= native spike
  （这两个一次性钩子收工可删）。
- **切换 stale-cache 修补（2026-12-17 14:4x，用户报「切换 quilt 后视差不跟着换」）**：
  根因 = `StereoProbe` 两级缓存只按视图号做键、跨切换常驻 + stage `stereoPair`
  不重置 ⇒ 切换后头不动 ⇒ 旧 quilt 合成图/tile 持续命中。修复（受保护代码，
  用户批准）= `StereoProbe.invalidateCache()`（清缓存 + `cacheEpoch` 世代防在途
  构建回填）+ stage poll effect 顶部重置 `stereoPair`/`stereoBitmap`；mono 管线
  无此问题（未动）。单测 StereoCacheTest（77 tests 绿）。详见 CODE_REVIEW §7。
- **性能**：半分辨率解码 + 每视图半块 LRU + JPEG q85 + ±2 预取 ⇒ 摆动 ~30 ms；连续扫掠
  中位 ~0.6 s（decode-bound 天花板）⇒ 平滑产品路线 = per-eye 材质（下相重写项）。
- 容器：D1 双模式真机实证（openStage Allowed / FULL_SPACE / closeStage 往返 / VST Mixed
  透视 / Shared 窗口共存）。证据 `evidence/hmdeye-*`、`evidence/stereo-probe-v3-*`、
  `evidence/ssharedspace-roundtrip-return.png`。

## 15. 相框光影/材质（2026-12-17，PLAN §7-61）

- border box `UnlitMaterial` → `PhysicallyBasedMaterial`（木色 baseColor / roughness 0.85 /
  metallic 0 / 程序化木纹 normal+roughness 贴图近似各向异性方向性高光，`WoodTextures.kt`）；
  quilt+backing 保持 Unlit（平面 lenticular 图不受光，硬约束）。
- **Shared Space 无 room/系统 IBL 供光**（A/B 实证：nolight = 近黑木框）⇒ 回退合成
  `DirectionalLightComponent(白, 1500f, 无阴影)`（上右前下）实证有效；marker
  `files/frame-light.txt` "nolight" = A/B 开关（收工已删）。
- 用户目视 backlog（下相提示词）：木纹底部线条单调、查 box UV 拉伸、叠加深度贴图。
- 证据 `evidence/frame-light-shared-{nolight,light,lit}.png`。
