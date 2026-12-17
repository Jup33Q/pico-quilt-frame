# 激活提示词（PICO quilt 相框 · 下一阶段：Shared Space 重构收尾——WindowContainer 内 3D 内容渲染修复）

> 用法：把从「上一阶段…」起到文末整段粘贴给新会话 agent（自包含）。
> Living skills：`skills/pico-quilt-ops.md`（操作/环境 runbook）、
> `skills/pico-quilt-design.md`（设计 runbook）——**开工先读，收工追加会话日志，不删改历史**。
> 历史提示词存档：`ACTIVATION_PROMPT_LKG.md`（lkg 调查 + Shared Space 重构启动）、
> `ACTIVATION_PROMPT_REVIEWPASS.md`、`ACTIVATION_PROMPT_DESIGNPASS.md`、`ACTIVATION_PROMPT_M0_WEB.md`。
> 本阶段设计真相源：`mac2pico/SHARESPACE_DESIGN.md`（Stage→WindowContainer 全量重构设计）。
> **优先级（用户 2026-12-16 22:5x 指示）：§1 修复 WindowContainer 内 3D 内容不显示 →
> §2 真机全交互/视差/同步回归 → §3 文档/证据收尾 → §4 汇报；per-eye（WebXR 立体）是
> 独立后续线（用户保留）不在本阶段；M2.2 仍门控。**

---

上一阶段（2026-12-16 22:1x–22:5x）已完成两大块：**§1 lkg block API 调查（结论已出）+
Shared Space 全量重构启动（容器层迁移真机实证通过，3D 内容渲染待修）**：

- **§1 lkg block API 调查结论**（用户确认「block API」= Looking Glass **Blocks**，
  blocks.glass 云托管全息服务 + 官方 SDK `@lookingglass/blocks.js` v0.2.0）：
  - blocks.js 是 JS/Node 库（graphql-request + Auth0 SPA）⇒ Kotlin app 不能直接用；
    GraphQL API 协议栈无关但**认证需填表向 LG 申请专属 Client ID** + **blocks.glass 当前
    网络不可直连**（curl TCP 超时；web_fetch 可达但头显同网大概率同样）⇒ **云内容源 defer**。
  - 用户自己的 quilt 已在 blocks.glass（embed 可达、CDN `dl.blocks.glass` serve
    `image_qs7x8a0.56.jpg`）——「官方 block 渲染」有现成参照物。
  - **per-eye（左右视野差值）结论**：原生 Spatial SDK **无 per-eye 渲染能力**（字节码实证
    SDK 6.3.4 全模块：引擎立体 pass 内部合成双眼、无 per-eye 材质/渲染钩子；仅 capture 侧
    `SceneCaptureCameraPoseMode.LEFT_EYE/RIGHT_EYE` + `EyeTrackingProvider` 注视数据）⇒
    per-eye 唯一路线 = **WebXR**（PICO 浏览器 immersive-vr 原生 per-eye XRView；官方 Blocks
    在 VR 头显就是 WebXR stereo 3D）。**用户裁决：per-eye 保留为独立后续线，不在本阶段。**
- **Shared Space 全量重构启动**（用户 22:3x 裁决「直接全量重构到 Shared Space」）：
  - **PICO OS 6 空间模式事实**：Stage ⇒ **Full Space**（独占）；WindowContainer ⇒
    **Shared Space**（多应用共存）；官方规则「应用打开 Stage 即运行在 Full Space」⇒
    Shared Space 只能经 WindowContainer 到达（[SpaceState 文档](https://developer-cn.picoxr.com/spatial-api/6.0.0/spatialpack/core/com.pico.spatial.core.container/-space-state/index.html)）。
  - **代码改动（容器层，内容/渲染/同步/视差零改动）**：
    - `Main.kt`：`DefaultStage {…}` → `DefaultWindowContainer {…}`（import 同步换）。
    - `AndroidManifest.xml`：`pico.spatial.stage.*` → `pico.spatial.windowcontainer.*`
      （Volumetric `style=2`、`defaultsize=960x960x960` dp、`worldscaletype=2` Fixed、
      `materialbackground=0`（无虚拟底 ⇒ VST 透视透出）、`volumebasepanel=0`；键值表对照
      **pico-cli volumetric 模板 6.3.4**：`pico-cli project create --sdk-type spatial
      --template volumetric --dir /tmp/voltmpl --name voltmpl --package com.example.voltmpl
      --force` 后读其 AndroidManifest.xml/Main.kt 为权威参照）。
    - `QuiltFrameStage.kt`：加 `getSelfSpaceState()` 实证日志（tag `QuiltFrame`）。
  - **真机实证通过（PB3210MGLC040371B，logcat 硬证据）**：
    - ✅ **R5 空间态 = SHARED_SPACE**（`space state = SHARED_SPACE`；WindowContainer 生效）。
    - ✅ **R1 VST 透视背景**（截图背景 = 真实房间；Shared Space 内建透视；materialbackground=0）。
    - ✅ **Shared Space 多窗口桌面**（截图见 Mac 镜像大窗口 + 程序坞 + 多空间窗口并存）。
    - ✅ **无崩溃 + 启动链全通**：host override 192.168.31.253 / watchdog / 缓存恢复
      DepthGenDemo1 / `album probe OK: 15 entries` / `scene built: root at (0,1.4,-1.2)` /
      `quilt attached … display 0.354x0.72m flips=canonical`。
    - ✅ **视差管线在跑**：`POSE n=27.500 views=27|28 fu=0.000`（中心视角）。
    - ✅ **同步链路零影响**（容器迁移不动 net/render/core，符合设计预期）。
    - ✅ **60 tests / 0 failures**（assembleDebug + testDebugUnitTest 双绿）。
  - 证据：`evidence/ssharedspace-launch.png`（窗口控制菜单「解除锁定/退出聚焦/关闭/最小化」
    = WindowContainer OS 窗口管理 + 透视背景）、`ssharedspace-launch2.png`（Shared Space 桌面）。

## 当前问题（交本 agent 修复）——§1 核心任务

**3D quilt 相框内容在 WindowContainer 里不显示**（用户头显确认「没有quilt和相框」）。
日志证明场景已建（`scene built`）、quilt 已附加（`quilt attached`）、视差在算
（`POSE n=27.5`），**但窗口里看不到任何 3D 内容**（相框/quilt/四面板均不可见；窗口
chrome/控制菜单在）。即：容器层迁移成功，**3D 内容渲染在 WindowContainer 上下文里断了**。

### 已 gathered 的调查线索（勿重复踩）

1. **坐标单位疑点**：`QuiltFrameRenderer` 全用**米**（`FRAME_DISTANCE=1.2f` 米、
   `FRAME_EYE_HEIGHT=1.4f` 米、root `(0,1.4,-1.2)` 米、注释「all units metres」）；而
   WindowContainer `defaultsize=960x960x960` 是 **dp**。⇒ 3D 内容坐标（米，世界空间）与
   窗口坐标（dp，窗口本地?）的映射关系是**头号疑点**：WindowContainer 里 SpatialView 内容
   的坐标系可能是**窗口本地**（窗口为原点/参考系）而非 Stage 的世界空间 ⇒ 米坐标的相框
   落在窗口体积外/错误位置/被裁切。
2. **挂载方式没错**：官方教程确认 Volumetric WindowContainer **同样用 SpatialView 承载 3D**
   （ModelEntity + TransformComponent + content.addEntity）；当前 app 的
   `SpatialView { content, attachments -> renderer.buildStatic { content.addEntity(it) } }`
   结构正确，且日志证明 content 块在跑、entity 已加。
3. **遮挡候选**：`volumebasepanel=0`（base panel 可见）可能遮挡；`materialbackground=0`
   已排除虚拟底。可试 `volumebasepanel=1`（None）排除。
4. **API 边界**：`containerHasVolume()`/`getContainerDepth()` 是 SDK **internal**（app 不可
   访问，编译报「internal in file」）——诊断日志只能用 public `getSelfSpaceState()`。
   `windowContainerConstraints(minW,minH,minD,maxW,maxH,maxD)` 是**窗口尺寸约束**（非 3D
   内容坐标定位）。
5. **文档获取**：PICO 开发者文档全站 JS 渲染，`web_fetch` 只回导航壳拿不到正文 ⇒ 靠
   **pico-cli 模板工程**（权威键值/DSL）+ **GitHub 官方样例**（Pico-Developer org）+
   **真机实证**（构建快 ~13s + 用户头显视角反馈）。
6. **渲染管线候选**：双 quad 混合（qb OPAQUE@z0 + qa OpacityControllerComponent@z+0.001）+
   UnlitMaterial + TextureResource 在 Full Space/Stage 已验收；Shared Space WindowContainer
   的渲染 pass 是否兼容待实证（若坐标修好仍不显，查这里）。

### 建议任务顺序

1. 读两 skill + `SHARESPACE_DESIGN.md` + 本提示词（§3 风险表 R1–R6 + §5 实现顺序）。
2. **诊断根因**（实证为主）：最小改动试探坐标模型——如把相框 root 临时移到窗口本地原点
   附近小偏移/缩小尺寸、或试 `volumebasepanel=1`、或加一个简单测试 ModelEntity（立方体）
   放几个候选位置看哪个显 ⇒ 定位「坐标系/裁切/遮挡/渲染管线」哪一环。每步 force-stop +
   launch + `pico-cli capture screenshot --device PB3210MGLC040371B --out evidence/…` +
   请用户头显确认看到什么（用户并行操作头显，截图撞车属环境因素，关键状态以 logcat 为准）。
3. **修复**：按根因调坐标/尺寸/约束/材质/渲染路径（内容/视差/同步逻辑尽量不动；若必须动
   坐标映射，记录决策）。
4. **真机回归**（SHARESPACE_DESIGN §6 验收清单）：相框 + quilt + 四面板（hud/album/transport/
   settings）可见 + VST 透视（开口不穿底 + 房间可见）+ POSE 五项（n=27.5/0/55、roll±3、
   pitch 不动 n）+ 2D 交互全回归（name 下拉/行点击同步/◁▷/shuffle/…菜单/缩略图/当前行✓/
   热区≥44dp）+ 同步链路（kill sender⇒watchdog ERROR；重启⇒复同步 sha256 OK）+ 缓存恢复。
5. **收尾**：manifest 调校（defaultsize/定位定稿）+ 文档（SHARESPACE_DESIGN 状态、README、
   PLAN §7、两 skill 会话日志）+ 证据 `evidence/ssharedspace-*` 入 evidence/ + HANDOFF 更新。
6. **汇报用户**；M2.2 门控停；per-eye（WebXR）独立后续线待用户另行指示。

## 硬边界（不变）

- **VST 透视背景 = 产品需求**：Shared Space 经 `materialbackground=0`（无虚拟底）+ 内建
  真实环境透视保留；原 manifest `stage.style=1` 字面约束随 Stage 移除失效，但**意图**
  （透视背景 + 开口内 quilt 不透视穿底）须真机实证守住；不等价 ⇒ 停报用户裁决
  （SHARESPACE_DESIGN §4）。
- **M0 语义只读**：视差数学/混合架构/`ParallaxCore`/`QuiltCore` 不动。
- **M2.2 上墙/锚点/GLB 真框门控**，未经用户明确指示不开始。
- **per-eye（WebXR 立体）= 独立后续线**（用户保留），不在本阶段；若修复触及 M0 语义映射
  ⇒ 停报用户裁决。
- 改代码后必须 `am force-stop` 再 launch（stale 进程教训）。
- 删除/移动用户文件前先审计（mv 静默覆盖教训）。
- 不破坏已验收交互：name 下拉开关、行点击同步、◁▷ 顺序/随机、shuffle 切换、mode/interval
  持久化、缓存自动恢复（`last-quilt.txt` + `restoreLast()`）、host override（sender-host.txt）。

## 环境 / 常用命令

- 构建：`cd <repo>/mac2pico/app`，设 `JAVA_HOME=<repo>/.cache/jdk17/jdk-17.0.21.1+2/Contents/Home`、
  `GRADLE_USER_HOME=<repo>/.cache/gradle-home`、`ANDROID_USER_HOME=<repo>/.cache/android-home`，
  然后 `./gradlew testDebugUnitTest`（60）/ `assembleDebug`（~13s）。repo =
  `/Users/jup33q/Documents/deepseek-harness/default-workspace/pico-quilt-frame`。
- app：`com.pico.quilt.app`，入口 `.platform.LaunchActivity`；**改代码后 force-stop 再 launch**：
  `adb -s PB3210MGLC040371B shell am force-stop com.pico.quilt.app` →
  `adb -s PB3210MGLC040371B shell am start -n com.pico.quilt.app/.platform.LaunchActivity`。
- **真机 `PB3210MGLC040371B`**（B3110/PICO Space Pro/PICO OS 6/swan，USB；serial 以 `adb devices`
  为准）；emulator-5554 当前未跑。
- **真机截图必须** `pico-cli capture screenshot --device PB3210MGLC040371B --out <path> --replace`
  （`adb exec-out screencap` 在真机被拒；**选项是 `--out`/`-o` 不是 `--output`**）。
- sender（Mac 侧，已在跑）：`mac2pico/sender/quilt-sender --album-dir ~/Desktop/images --port
  47654 --keep-alive`；`pgrep -fl quilt-sender` 核 pid；语料 `~/Desktop/images` 15 quilt、
  注册表 15、LIST=15。
- 日志：`adb -s PB3210MGLC040371B logcat -d -s QuiltFrame:V QuiltController:V *:S`
  （设备侧 tag 过滤，logcat 是 firehose）；崩溃 `logcat -d -b crash`。
- WindowContainer manifest 权威参照：`pico-cli project create --sdk-type spatial --template
  volumetric --dir /tmp/voltmpl --name voltmpl --package com.example.voltmpl --force` 读其
  `app/src/main/AndroidManifest.xml` + `Main.kt`（模板 HomeVolume 为空，3D 内容需自加）。
- 头姿注入：`tools/inject-pose.sh <yaw> <pitch>`（闭环过慢教训 ⇒ 开环单步或 `logcat -c` +
  扫掠读 POSE 序列）；camera lease 残影会甩 yaw ⇒ 注入后截图前重读 POSE。
- quilt_ops 十 op 已生效（cordis.patch.yml）；`quilt_ops pose_read/shot/album/log_tail` 可用。

## 纪律

- 每子任务：验证 → 截图存档 `evidence/` → skill 状态快照/会话日志 → PLAN §7 追加。
- Living skills 开工先读、收工追加、不删改历史。
- **用户可能并行操作头显/镜像会话**：截图撞车（系统 toast、视图切换、用户看别处）属环境
  因素，不据此判 app 回归；关键状态优先 logcat 硬证据；3D 可见性需用户头显视角确认时
  直接请用户看并描述。
- 已知小残留（上一阶段）：dropdown 首开 scrollTo 偶差数行；syncing/下拉动画瞬态未截证；
  tap E2E 环境性间歇（marker hook `files/demo-open-dropdown.txt` = 开态采证，收工删）。
