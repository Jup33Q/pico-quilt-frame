# 激活提示词（PICO quilt 相框 · 下一阶段：HMD 头姿 + 眼动追踪结合线——Full Space 沉浸模式调查与实现）

> 用法：把从「上一阶段…」起到文末整段粘贴给新会话 agent（自包含）。
> Living skills：`skills/pico-quilt-ops.md`（操作/环境 runbook）、
> `skills/pico-quilt-design.md`（设计 runbook）——**开工先读，收工追加会话日志，不删改历史**。
> 历史提示词存档：`ACTIVATION_PROMPT_LKG.md`、`ACTIVATION_PROMPT_REVIEWPASS.md`、
> `ACTIVATION_PROMPT_DESIGNPASS.md`、`ACTIVATION_PROMPT_M0_WEB.md`、
> `ACTIVATION_PROMPT_SSFIX.md`（Shared Space 3D 渲染修复，已收口）。
> 真相源：`mac2pico/SHARESPACE_DESIGN.md`（Shared Space 重构，已收口）；本阶段产出
> `mac2pico/HMD_EYE_DESIGN.md`（新，§1 立项时写）。
> **优先级（用户 2026-12-17 12:1x 指示）：§1 HMD 头姿 + 眼动追踪（gaze）结合线
> （用户「把 HMD 和眼动追踪这些作结合」+「可以走 HMD」）→ §2 S1 StereoImage
> per-eye 路由真机实证（用户裁决「坚持 S1」）→ §3 Shared Space 回归收尾 →
> §4 文档/证据收尾 → 汇报；M2.2 仍门控；per-eye WebXR 独立线除非用户并入 §1。**

---

上一阶段（2026-12-17 11:4x–12:1x）已完成三大块：

- **§1 Shared Space 3D 渲染修复（已收口，真机实证）**：
  - 根因（双证据链）：① WindowContainer 的 SpatialView 内容空间 = **窗口体积本地
    空间**（右手系、米、原点 = 体积几何中心、+Z 朝用户、**界外裁切**；官方
    spatial-sdk-guideline coordinates-and-units + developer.picoxr.com 空间容器指南）
    ——Stage 时代锚点 `(0, 1.4, −1.2)` 米整体落在窗口体积外被裁切 ⇒ 相框 + 四面板
    全不可见（场景已建/POSE 在算但零像素）；② 窗口 960³ dp 实测仅 **0.768 m**
    （运行时 PhysicalLengthConverter 权威：**空间密度 0.8 mm/dp**，1250 dp/m）。
  - 修复：内容重锚到窗口中心 `(0,0,0)`（`QuiltFrameRenderer.buildStatic` root =
    `Vector3.ZERO`；四面板同 delta `(0,−1.4,+1.2)` 平移保持相对几何）+ manifest
    `defaultsize` 960³→**1250×2100×500 dp**（=1.0×1.68×0.4 m，各轴余量 ≥0.1 m；
    `defaultsize.unit=dp` 不变——与面板 dp 体系同密度缩放，跨设备一致）。
  - 实证：`evidence/ssharedspace-anchor-v2-launch.png`（相框+quilt+transport bar+
    album 下拉+VST 透视+Mac 镜像多窗口共存）；60 tests 绿；启动链全通
    （host override/watchdog/缓存恢复/album probe 15/scene built/quilt attached）；
    行点击同步真机实证（用户点行 ×2，RECEIVED sha256 OK）。
- **§2 用户三问调查（平台边界实证 + 文档佐证）**：
  - **头姿视差数据源（HMDTrackingProvider）仅 Full Space 可用**：官方文档「仅当应用
    模式为 Full Space 时才可获取头显追踪数据」+ 运行时实证 `supportState=
    NOT_IN_FULL_SPACE state=PENDING`、dataFlow 零发射（Shared Space）。
  - **眼动追踪（EyeTrackingProvider）双门控**：运行时实证 `supportState=
    WITHOUT_PERMISSION start=PENDING emits/s=0`；权限 = `com.picovr.permission.
    EYE_TRACKING`（manifest 声明 + 运行时动态申请）+ 头显设置>实验室>视线追踪开关/
    校准；设备 swan/PICO OS 6 在支持列表（PICO 4 Pro / Project Swan）；官方文档同样
    限制「仅 Full Space 时可获取视线追踪数据」。Privacy 模型：Shared Space 默认不可
    访问眼动/手势/环境等私有数据（用户授权 Full Space 独占后才可）。
  - **SpatialView `update` 回调 Shared Space 空闲时 ~0 Hz**（DIAG 实证 0–2 ticks/s）：
    窗口内容按需渲染 ⇒ 每帧头耦合动画在此模式结构性不支持（Stage 时代 fps 116 对照）。
  - **加载速度实测**：8.3 MB→1.2 s、17 MB→2.3 s（LAN TCP ≈7 MB/s，传输正常）；
    一次 20 s 卡顿 = **头显 Wi-Fi 漫游**（LAN 段 192.168.31.x → **192.168.3.x**；
    Mac en0=192.168.3.66、头显 192.168.3.65；`sender-host.txt` 已改 192.168.3.66）。
- **§3 双目视差三路线调查 + 用户裁决**：
  - **S1 StereoImage**（用户裁决「坚持 S1」）：SpatialUI `StereoImage(source,
    TextureLayout.SideBySide/TopAndBottom, modifier)` 吃双目图像对（官方 Dokka：
    SideBySide =「left and right eye images arranged side by side」）；per-eye 路由
    语义文档未明说 ⇒ 需真机探针。**探针已构建装机**：marker `files/demo-stereo.txt`
    门控；`stereo` AttachmentPanel 放 `StereoImage(SideBySide)`（400×400 dp），实体置
    相框正前方 `(0,0,0.15)`（相框平面 = 已知深度参照）；stereo 对 = 缓存 quilt 降尺度
    （inSampleSize 16）中心方形裁切 → 左右半图反向横移 ±6 px（非交叉视差，预期浮于
    相框后）。**探针 v1 真机反馈（用户 2026-12-17 12:2x）**：出现深度效应（per-eye
    路由疑似有效，待 v2 复核确认），但**内容语义错误** = 整张 quilt 网格图（cols×rows
    多视图格）中心裁切（多视图格拼贴）+ 合成 ±6 px 位移。**用户修正（硬指示）**：
    stereo/视差内容**必须基于 quilt 的多视图帧（raster 视图格）**产生——左半 = 左眼
    视图格、右半 = 右眼视图格（视图索引偏移由瞳距映射，探针可取 ±1 视图），格提取
    复用 `ParallaxCore.viewNumberToRaster`（M0 数学只读）；**不是**整图合成位移、
    **不是**把 quilt 变深度图（S2 深度图路线被用户否决为主机制，仅余退路待用户再批）。
    探针 v2 重建 = §2 首任务。
  - **S2 几何深度**：PICO OS 6 统一渲染（系统层 per-eye 合成）⇒ 提交带真实深度的
    3D 几何天然双目视差（无需 per-eye API）；quilt 语料本为深度生成艺术；落地需
    sender 协议补 depth map 或本地深度估计 + 位移 mesh（触渲染几何层；**用户已否决
    为主机制**，仅退路待再批）。
  - **S3 WebXR immersive**：PICO 浏览器 per-eye XRView；独占会话（非 Shared Space
    共存）= 用户保留的独立线。
  - 探针踩坑（已修）：PICO compose fork（ui-graphics 2.2.3）**无 `ImageBitmap(Bitmap)`
    工厂** ⇒ PNG 字节 `ByteArray.decodeToImageBitmap()` 扩展函数路线。

## 当前任务（交本 agent，§ 顺序执行）

### §1 HMD + 眼动追踪结合线（用户 2026-12-17 12:1x 指示）

目标：把 HMD 头姿（位姿/朝向）与眼动追踪（gaze）结合成产品可用能力——候选语义
（调查后定，勿预设）：head yaw→n 换格视差（**M0 数学只读复用**）+ pitch→roll +
gaze→（驻留选择 / 视差强度调制 / per-eye 偏移喂 S1 / 注视唤回 chrome）等组合。

1. **容器策略先行（最危险假设）**：两数据源都门控 Full Space ⇒ 结合线必须先解容器：
   - 路线 D1 **双模式**：Shared Space 主容器（现架构）+ 按需开 Stage 进 Full Space
     沉浸聚焦模式（HMD+gaze 仅在此模式可用）；实证「开 Stage 即 Full Space 独占、
     隐藏其他窗口」对产品语义的影响 + 回 Shared Space 的路径。
   - 路线 D2 **纯 Full Space 沉浸模式**：放弃该功能的 Shared Space 形态。
   - 路线 D3 与 per-eye WebXR 独立线并轨/并入（用户裁决项）。
   产出 `mac2pico/HMD_EYE_DESIGN.md`（决策 + 风险表 + 验证计划，仿 SHARESPACE_DESIGN）。
2. **眼动权限链实现 + 实证**：manifest 声明 `com.picovr.permission.EYE_TRACKING` +
   运行时 `ContextCompat.checkSelfPermission/requestPermissions`；UI 引导（头显设置>
   实验室>视线追踪开关 + 系统校准）；真机实证 `supportState` 迁移与 dataFlow 发射
   （DIAG 探针模式，参照 ops skill 会话日志 2026-12-17 条目）。
3. **HMD 位姿在 Full Space 回归每帧管线**：Stage 下 `update` 回调应回 per-frame
   （fps 实证）；HeadPoseParallax 校准 UX（首帧校准 vs 重校准入口）。
4. **结合映射实现 + 真机五项回归**（n=27.5/0/55、roll±3、pitch 不动 n + gaze 实证）。
5. 停报条件：容器策略不可行 / 权限链被 ROM 拒 / VST 透视意图不等价 ⇒ 停报用户裁决。

### §2 S1 探针 v2 真机实证（用户裁决：坚持 S1 + 内容语义修正）

1. **重建探针**（QuiltFrameStage stereo probe 块，marker/放置不变：
   `files/demo-stereo.txt`、`(0,0,0.15)`）：每半 = quilt 网格中**单个 raster 视图格**
   （左眼视图格 / 右眼视图格；视图偏移探针值 ±1 视图或瞳距→视图偏移映射标定）；
   格提取复用 `ParallaxCore.viewNumberToRaster`（只读）；裁格 → SideBySide 合成 →
   `ByteArray.decodeToImageBitmap()` → `StereoImage(SideBySide)`。
2. 请用户头显正视确认：(a) 深度分离仍在（v1 路由复核）；(b) 每半是单一连贯视图
   （无网格拼贴感）。
3. 路由存在 + 内容连贯 ⇒ S1 立项后续（stereo 对生产 = per-eye 视图选择管线 +
   瞳距→视图偏移标定）；否则 ⇒ 停报用户裁决。判定后删 marker + 探针代码（或留
   marker 门控，记 HANDOFF）。

### §3 Shared Space 回归收尾（上阶段遗留清单）

- 正视目视：相框四边完整 + quilt 充满开口 + transport bar/HUD caption 可见 + 无裁切残边。
- 2D tap 全项：name 下拉开/关、行点击同步、◁▷、shuffle、… 设置、点相框本体。
- 同步闭环：tap 置位 lastRequestedName 后 kill sender ⇒ watchdog ERROR ⇒ 重启 sender
  ⇒ 自动复同步 RECEIVED sha256 OK。
- manifest 定稿注释 + `volumebasepanel`/caption 观感核对（截图）。

### §4 收尾

文档（SHARESPACE_DESIGN 状态、README、PLAN §7、两 skill 会话日志、HANDOFF、
HMD_EYE_DESIGN）+ 证据 `evidence/ssharedspace-*`、`evidence/stereo-probe-*` 入档 +
提示词重写（旧版存档本文件）+ 汇报；**M2.2 上墙/锚点/GLB 门控停**；per-eye WebXR
独立线待用户指示（除非 §1 裁决并入）。

## 硬边界（不变）

- **M0 语义只读**：视差数学/混合架构/`ParallaxCore`/`QuiltCore` 不动（结合线只加数据源/容器，不改映射数学）。
- **VST 透视背景 = 产品需求**：Shared Space 内建透视 + `materialbackground=0`；沉浸模式若改变此意图 ⇒ 停报裁决。
- 不破坏已验收交互：name 下拉开关、行点击同步、◁▷ 顺序/随机、shuffle、mode/interval 持久化、缓存恢复（`last-quilt.txt`+`restoreLast()`）、host override（`sender-host.txt`）。
- M2.2 门控；per-eye WebXR 独立线（除非并入 §1）。
- 改代码后必须 `am force-stop` 再 launch；删除/移动用户文件前先审计。
- 用户可能并行操作头显：截图撞车属环境因素，关键状态以 logcat 为准；3D 可见性需用户头显确认时直接请用户看并描述。

## 环境 / 常用命令

- repo = `/Users/jup33q/Documents/deepseek-harness/default-workspace/pico-quilt-frame`；
  构建 `cd mac2pico/app`，`JAVA_HOME=<repo>/.cache/jdk17/jdk-17.0.21.1+2/Contents/Home`、
  `GRADLE_USER_HOME=<repo>/.cache/gradle-home`、`ANDROID_USER_HOME=<repo>/.cache/android-home`；
  `./gradlew testDebugUnitTest`（60）/ `assembleDebug`（~15 s）。**构建门控教训**：
  `gradlew | grep && install` 管道退出码取 head ⇒ 失败也装旧 APK；用日志文件 + 显式 if。
- app `com.pico.quilt.app`（入口 `.platform.LaunchActivity`）；真机
  `PB3210MGLC040371B`（B3110/PICO Space Pro/PICO OS 6/swan，USB）；
  force-stop→launch：`adb -s <serial> shell am force-stop com.pico.quilt.app` →
  `am start -n com.pico.quilt.app/.platform.LaunchActivity`。
- **LAN 已变 192.168.3.x**：Mac en0=192.168.3.66、头显 192.168.3.65；
  host override 写法 `adb shell "run-as com.pico.quilt.app sh -c 'echo 192.168.3.66 > files/sender-host.txt'"`（外层双引号整串）。
- sender：`mac2pico/sender/quilt-sender --album-dir ~/Desktop/images --port 47654 --keep-alive`（detached；杀前 `pgrep -fl`）。
- 日志：`adb -s <serial> logcat -d -s QuiltFrame:V QuiltController:V *:S`；崩溃 `-b crash`。
- 真机截图必须 `pico-cli capture screenshot --device PB3210MGLC040371B --out evidence/… --replace`（选项 `--out` 非 `--output`）。
- marker 钩子惯例：`files/demo-open-dropdown.txt`（dropdown/settings/debug）、
  `files/demo-stereo.txt`（S1 探针）——run-as 写/删，收工删。
- quilt_ops 十 op 已生效（sender_status/sender_start/sender_stop/app_install/app_restart/
  pose_set/pose_read/shot/album/log_tail）；头姿注入 `tools/inject-pose.sh`（闭环过慢教训）。
- PICO 文档全站 JS 渲染（web_fetch 只回壳）⇒ pico-cli 模板工程 + GitHub
  `Pico-Developer/PICO-Intelligent-Plugins` 官方 skills（spatial-sdk-guideline
  reference/coordinates-and-units.md 等）+ 真机实证。
