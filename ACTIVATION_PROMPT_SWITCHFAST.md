# 激活提示词（PICO quilt 相框 · 下一阶段：quilt 切换提速 + per-eye 立体产品化 + 木纹优化 + 眼动语义收尾）

> 用法：把从「上一阶段…」起到文末整段粘贴给新会话 agent（自包含）。
> Living skills：`skills/pico-quilt-ops.md`（操作/环境 runbook）、
> `skills/pico-quilt-design.md`（设计 runbook）——**开工先读，收工追加会话日志，不删改历史**。
> 历史提示词存档：`ACTIVATION_PROMPT_LKG.md`、`ACTIVATION_PROMPT_REVIEWPASS.md`、
> `ACTIVATION_PROMPT_DESIGNPASS.md`、`ACTIVATION_PROMPT_M0_WEB.md`、
> `ACTIVATION_PROMPT_SSFIX.md`、`ACTIVATION_PROMPT_HMDEYE.md`、`ACTIVATION_PROMPT_PEREYE.md`。
> 真相源：`mac2pico/SHARESPACE_DESIGN.md`（Shared Space，已收口）、
> `mac2pico/HMD_EYE_DESIGN.md`（HMD+眼动+per-eye，§9 = 上相实证结论真相源）。
> **官方文档新通道（解决「PICO 文档全站 JS 渲染」旧坑）**：
> `/Users/jup33q/Library/PICO/sdk/6.3/agent-vault/spatial/documentation/*.md` = 官方
> markdown 文档全集（llms.txt 索引）。先读它再 web_fetch。
> **优先级（用户 2026-12-17 13:2x–13:4x 指示，13:4x 把切换提速提为最高）**：
> ① **quilt 前后切换响应提速 + 传输链路优化 + PICO 端内存窗口**（用户 13:4x「前后 quilt
> > 图像切换的响应速度有点慢，优先级提高」+ 13:5x「同步只同步列表、一次只 stream 单张
> > quilt、专门 icon 显示传输进度」+ 13:6x「内存管理：同时只有上一个/当前/下一个 quilt，
> > 上一个下一个只保存名称和引用，随机和顺序切换时更新窗口」——代码根因已定位，见 §1）
> > → ② **per-eye 立体产品化**（用户预告
> > 「后面可能有些代码需要重写」；**产品容器 = Shared Space**，13:3x 裁决）→
> > ③ **木纹优化 + UV 检查 + 深度贴图叠加**（用户 13:2x backlog）→ ④ **眼动结合语义
> > 收尾**（驻留选择 + 强度调制；**Full Space 仅服务此线**）+ Shared Space 回归/文档
> > 收尾 → 汇报；M2.2 仍门控；native per-eye 自host XR 会话线 = 用户裁决项（已报）。

---

上一阶段（2026-12-17 12:5x–13:4x）已完成：

- **§1 容器/数据源全实证**：D1 双模式真机通过——`openStage(immersive, StageStyle.Mixed)` =
  `OpenStageResult$Allowed` + `getSelfSpaceState()=FULL_SPACE`；`closeStage()` 往返回
  SHARED_SPACE；VST Mixed 透视等价；Shared 窗口与 Stage 共存无破坏（R1/R2/R3 ✓）。HMD
  Full Space **~80 Hz**（Shared ~0.1 Hz 静止头；R5 ✓）；眼动权限链真机通过：manifest
  `com.picovr.permission.EYE_TRACKING` + 运行时申请 + 轮询 ⇒ **4 s GRANTED** →
  `EyeTrackingProvider` SUPPORTED + **~80 Hz 合成 gaze**（R4 ✓）。
- **native per-eye spike 裁决（路线 A，已停报）**：`/system_ext/lib64/libopenxr_api.so`
  导出 `Pxr_GetEyeTrackingData(1)` 等 9 符号（GOT 槽转发器，null 槽 ⇒ rc −8）；app JNI
  spike（`cpp/eye_probe.c` + CMake + NDK r27）dlopen 成功 + 符号解析，但 Shared/Full
  Space 调用全 **rc=−8**（实现注册在 `com.pico.xr.openxr_runtime` 服务进程，SDK 走 IPC）
  ⇒ **in-process native per-eye 不可得**；无崩溃 + SDK 不受扰 ⇒ 产品路线 = P1（HMD+IPD）；
  自host XR 会话 = 裁决项（未批）。
- **P1 per-eye 映射落地 + 符号实证**：`render/PerEyeParallax.kt`（θ_eye = head yaw ±
  atan(IPD/2/视距)；复用 `HeadPoseParallax.viewNumberFromYaw`，M0 只读）；校准表 IPD
  65 mm / 视距 1.75 m / eyeSign=+1；**用户头显目视深度正确 ⇒ 符号实证**；α·k ≈ 3.25
  视图/眼、spread ≈ 6.5（7×8 @ ±18°）。`PerEyeParallaxTest` 10 用例。
- **S1 探针 v3 + 用户反馈三轮**：动态 (n_L,n_R)（`content/StereoProbe.kt`）；
  **StereoImage(SideBySide) = 每眼全屏呈现** ⇒ 面板单格宽高比 = 开口尺寸（2× 宽横版 =
  每眼视图横向拉伸 2× =「变形」根因）；探针落点 = 相框开口「照片纸」位置；提速 =
  半分辨率解码 + 每视图半块 LRU + JPEG q85 + ±2 预取 ⇒ 摆动 ~30 ms、扫掠中位 ~0.6 s
  = decode-bound 天花板（产品化重写项）；尺寸 = 开口米 ÷ 运行时 PhysicalLengthConverter
  密度（0.8 mm/dp；**`lengthToDp` 返回值是值类不可 toDouble** 编译坑）。
- **§2 相框光影**：border `UnlitMaterial` → `PhysicallyBasedMaterial`（程序化木纹
  normal+roughness 近似各向异性，`WoodTextures.kt` + 5 单测）；quilt+backing 保持 Unlit；
  **A/B 实证 Shared 无 room/系统 IBL 供光** ⇒ 合成 `DirectionalLightComponent(白,1500f)`
  回退实证有效。用户 backlog：木纹底部单调 / 查 box UV / 叠加深度贴图。
- **用户裁决收口（13:3x）**：**per-eye 立体产品容器 = Shared Space** ⇒ immersive 冗余
  立体面板**已删除**；立体不依赖 Full Space；「视差又没了」= 往返后伪象（全新 Shared
  启动正确）。**Shared 静止头 HMD 仅 ~0.25 Hz**（移动头发射率 = 下相必查）。
- **用户反馈（13:4x，提为最高优先）**：**quilt 前后切换（◁▷/行点击/轮播）响应慢**。
  代码根因已定位（本会话实证，未修）：① `QuiltController.startReceive(name)` **不查本地
  缓存**——已接收过的 quilt 再切回也走全量 TCP 传输 + sha256 验证（几 MB/次）；
  ② attach 后首帧所需的 2 个 tile 区域解码（~0.3–0.6 s @960 档）在关键路径上，期间
  开口空纹理（闪白/旧格残留观感）。⇒ 下相 §1 执行（测量归因 + 缓存跳过 + attach 预取）。
- 75 tests 绿；marker 收工已删；证据 `evidence/hmdeye-*`、`frame-light-*`、
  `stereo-probe-v3-*`、`ssharedspace-roundtrip-return.png`；PLAN §7-57…62；
  HMD_EYE_DESIGN §9；README §14/15；HANDOFF §7。
- **用户指示（13:5x，已同步进 §1）**：传输链路可进一步优化——**同步只同步列表
  （LIST）、一次只 stream 单张 quilt**、**专门 icon 显示传输进度**；根因补充实证：
  `startReceive` 的 in-progress 守卫对传输期新请求**直接丢弃**（快按 ◁▷/行点击无
  响应 = 「慢」的另一根因），现架构「LIST 探针 + 单张 REQUEST 流」保留并加固。
- **用户指示（13:6x，已同步进 §1-6）**：**PICO 端内存管理**——同时只驻留上一个/当前/
  下一个 quilt（三张滑动窗口）；**上一个/下一个只保存名称和引用**（manifest + 磁盘缓存
  路径引用，不驻解码数据）；**顺序/随机（shuffle）切换时更新窗口**。设计定稿（本会话，
  用户授权「设计更合理的机制」）= **分层驻留 L0 引用/L1 当前/L2 邻居引用 + 字节预算 LRU
  + 预算门控预取 + 纯 Kotlin `QuiltMemoryPolicy` 单测 owner**。现有管线基础：tile LRU(6/8)
  + bitmap LRU(8) 有界、`buildFrameGeometry` 换 quilt 清缓存、region decoder 单次持有；
  真机历史 TOTAL PSS ≈344 MB @960 档为参照基线。

---

## 当前任务（交本 agent，§ 顺序执行）

### §1 quilt 前后切换响应提速 + 传输链路优化（最高优先，用户 13:4x–13:5x）

慢链路三段（先测量归因，再修）：**网络传输 → 验证/落盘 → 几何重建+首 tile 解码**。

1. **测量先行（真机 logcat 归因）**：给切换链加分段时间日志（tap→CONNECTING→RECEIVING
   →VERIFIED→prepareQuilt done→attach done→首 TEX-A/TEX-B 赋值），对「已缓存 quilt 来回
   切换」与「首次接收」各测 3 次，钉死慢在哪段（预期：已缓存 = 全量下载白付 + 空纹理窗口；
   首次 = 网络主导）。
2. **缓存跳过（主修）**：`startReceive(name)` 先查 `quiltsDir()/name` + `name.json`：
   存在 ⇒ 校验 sha256（异步后台；不匹配回退网络接收）⇒ 直接 `UiState(VERIFIED, …)`
   （同 `restoreLast()` 路径，零网络）；命中日志 `cache hit, skipping transfer`。
   注意 `@Synchronized` + in-progress 守卫语义不变；`last-quilt.txt` marker 更新保留。
3. **attach 预取 + 不闪白**：`attachQuiltAssets()` 里立即对中心 blend 格（nMax/2 的 i0/i1）
   `requestTileDecode`（把 2 个解码移出首帧关键路径）；新纹理就绪前**保留旧格纹理/或至少
   不让开口空纹理**（候选：attach 延迟到首纹理就绪 ≤N ms，或 quad 先挂旧 TextureResource
   再切换——勿回退 M1.2 bisect 否决的双 ADD quad 老路）。
4. **判据（真机目视 + 日志）**：已缓存切换 tap→新 quilt 可见 ≤ ~300–500 ms 且无闪白；
   首次接收 = 网络主导（报实测 MB/s，不做协议变更除非停报批准）；60+ tests 绿 + 同步闭环
   回归（watchdog/复同步/缓存恢复/host override 零影响）。
5. **传输链路语义 + 专门进度 icon（用户 13:5x）**：
   - **同步语义加固**：watchdog/面板刷新 = LIST **只同步列表**；图像按需 **单张 stream**
     （一次只 stream 单张 quilt，现架构保留并加固——勿引入批量/预推传输）。
   - **快按 = last-tap-wins 队列**：现 `startReceive` in-progress 守卫对传输期新请求
     **直接丢弃**（「慢/无响应」根因之一）⇒ 改 pending 队列（保留最新选择，当前流结束
     后顺序流下一张）；单流不变；队列态在 UI 可见（见下）。
   - **专门传输进度 icon**：transport bar / name pill 内**专门 icon 显示真实进度**
     （百分比环或 bytes 进度，取代/增强现 16dp spinner；设计 token 见
     `skills/pico-quilt-design.md` §3.1-4：accent 仅激活态、hit ≥44dp、按压反馈）；
     队列态（排队中/传输中/✓ 完成）三态可见。
   - **传输路径优化候选（先测量再动）**：chunk/缓冲区大小、sender 端文件预热、
     单流内并行读；**sender 协议变更 = 停报裁决**（硬边界不变）。
   - **判据**：进度 icon 全程可见 + 百分比准确；队列无丢弃/无双流；三态 UI 目视确认。
6. **PICO 端内存管理机制（用户 13:6x 窗口约束 + 本相设计定稿：预算驱动滑动窗口）**：
   - **约束（用户原话）**：同时只有上一个/当前/下一个 quilt；**上一个/下一个只保存名称
     和引用**（manifest + 磁盘缓存路径，不驻解码数据）；顺序/随机切换时更新窗口。
   - **设计：分层驻留 + 字节预算滑动窗口**（比纯计数窗口更合理——跨 tile 档自适应、
     单一 owner 可单测、预取预算门控兼治 §1 切换延迟）：
     - **L0 全 album 引用层**：name + manifest + 磁盘路径引用（15 条全驻，轻量常驻）。
     - **L1 当前 quilt 完整管线**：region decoder + 工作集（blend 格 + 邻域预取）。
     - **L2 邻居引用层**：prev/next **仅名称+引用**（用户约束硬规定）。
     - **字节预算 LRU 取代计数 LRU**：`decodedTiles`/`tileTextures` 改按**字节预算**
       （DECODED_BYTES ≈24 MB、TEX_BYTES ≈40 MB，常量真机可调）——现计数 LRU(6/8 条)
       在 960 档 = 39–52 MB 过粗、小档又浪费；**单一 owner = 纯 Kotlin `QuiltMemoryPolicy`
       对象**（JVM 单测：窗口不变量/淘汰序/预算/降级，不碰 SDK 类型）。
     - **切换时更新窗口**：旧 previous → 释放解码数据+纹理 + recycle region decoder
       （引用保留）；current 升格；新 next = 引用 + **预算门控异步预取**（仅 next 的 2 个
       中心 blend 格入 LRU，headroom 才预取——消除切换解码等待又不违反「邻居不驻全量」）。
     - **shuffle 同策略**：窗口跟随 shuffle 序列（`pickNextIndex` 单一真相源），无特例。
     - **测量 + 降级**：切换时 log 缓存字节 + `TOTAL PSS`（参照历史 ≈344 MB @960 档）；
       设备内存压力时按序降级：停预取 → 缩预算 → （最后手段）清全量重起 current。
   - **判据**：连续切换 20 次（顺序+shuffle 交替）PSS 平稳 + 策略日志证实驻留全量 quilt
     ≤1、引用 = album 全量；切换无解码等待（预取命中率入日志）；75+ tests 绿
     （`QuiltMemoryPolicyTest` 新增用例）。
7. **停报条件**：若测量显示慢在协议/传输层且需改 sender 协议 ⇒ 停报裁决（不擅改协议）。

### §2 per-eye 立体产品化（代码重写项；容器 = Shared Space）

把「StereoImage bitmap 探针」升级为「**相框开口本身的 per-eye 立体呈现**」，去掉
decode-bound 滞后。**产品容器 = Shared Space（用户 13:3x 裁决）**；immersive 立体面板
已删除，勿复活（Full Space 只服务眼动语义线）。数据源/映射**不变**（HMD →
`PerEyeParallax.perEyeViews` → (n_L,n_R)；M0 数学只读）。

1. **必查先行：Shared Space 移动头 HMD 发射率**（静止头 ~0.25 Hz 已测；移动头待测）：
   ≥ ~10 Hz ⇒ Shared 动态立体可行直接产品化；仍稀疏 ⇒ 停报裁决二选一：(a) Shared
   静态/慢更新立体 + Full Space opt-in 动态模式；(b) 其它数据源提率。**勿预设**，先测。
   （注意：与 §1 的 tile 解码管线共用 worker/缓存——切换提速的预取改动会在此复用。）
2. **调查先行（agent-vault 文档 + 字节码 + 真机）**：`ShaderGraphMaterial` +
   **Camera Index Switch 节点**（Left/Right/Mono 每眼采样）= 候选 per-eye 材质路线；查
   shader graph 资产能否运行时/资产包加载。退路 A：渲染器 tile 纹理管线（毫秒级上传）
   + 开口双 quad 每眼 trick（勿回退双 ADD quad）。退路 B（保底）：quilt attach 预解码
   连续视图段入 halfCache（内存 ~56×1.6 MB ≈ 90 MB，LRU 裁剪）。
3. **落地判据**：扫掠刷新 ≤ ~100 ms/对；开口单格宽高比 + 照片纸位置；深度自然（eyeSign
   不变）；钳制边缘 spread=0 语义保留（M0 只读）。
4. **停报条件**：材质两路线均不可行且退路 B 不可接受 ⇒ 停报裁决（含自host XR 会话线）。

### §3 木纹优化 + UV + 深度贴图（用户 13:2x backlog）

1. **查 UV**：box 每面 0..1 UV ⇒ 256 px 木纹在长条 bar 拉伸（底部单调根因候选）；查
   `set*TextureParameter(MaterialTextureParameter)` 带否 offset/scale/repeat（javap 真名
   API）⇒ 带则按 bar 朝向设 repeat；不带则每 bar 独立材质/纹理变体或 box UV 缩放 knob。
2. **木纹质量**：加第二 octave 高频细节 + 端头纹变体；保持横纹方向性高光（各向异性近似）。
3. **深度贴图叠加**（用户指示）：意图先澄清一句（候选 = 木纹 normal 叠加 quilt/环境深度
   做框沿接触阴影/凹陷感）；意图不明 ⇒ 问用户（澄清，非停报）。
4. **真机实证**：`evidence/frame-light-*` 新截图 + 用户目视（不刺眼、不破坏 VST）。

### §4 眼动语义收尾 + 回归 + 文档

1. **眼动结合语义（HMD_EYE_DESIGN §3 定稿：驻留选择 + 强度调制）**：在 immersive Stage
   落地（gaze 命中热区驻留 T 秒触发；注视相框 strength 放大/移开衰减）；**应用层组合，
   不写进 ParallaxCore/QuiltCore**。
2. **Shared Space 回归**：正视目视 + 2D tap 全项 + 同步闭环 + manifest 定稿注释。
3. **文档收尾**：HMD_EYE_DESIGN §9 滚动、SHARESPACE_DESIGN、README、PLAN §7、两 skill
   日志、HANDOFF、本提示词重写 + 证据入档 + 汇报。**M2.2 门控停**；WebXR/自host XR
   独立线待指示。

## 硬边界（不变）

- **M0 语义只读**：`ParallaxCore`/`QuiltCore`/`HeadPoseParallax` 映射数学不动。
- **VST 透视背景 = 产品需求**：Shared 内建透视 + `materialbackground=0`；沉浸 Stage
  `StageStyle.Mixed`；光影不破坏真实环境透出 ⇒ 改变意图即停报裁决。
- 不破坏已验收交互：name 下拉、行点击同步、◁▷、shuffle、mode/interval 持久化、缓存恢复
  （`last-quilt.txt`+`restoreLast()`）、host override（`sender-host.txt`）。
- **sender 协议不擅改**（§1 停报条件含此）；M2.2 门控；WebXR/自host XR 待裁决。
- 改代码后必须 `am force-stop` 再 launch；删/移用户文件前先审计；marker 收工删。
- 用户可能并行操作头显：截图撞车属环境因素，状态以 logcat 为准；观感需用户头显确认
  （**主动请用户目视，勿只信截图**）。

## 环境 / 常用命令

- repo = `/Users/jup33q/Documents/deepseek-harness/default-workspace/pico-quilt-frame`；
  构建 `cd mac2pico/app`，`JAVA_HOME=<repo>/.cache/jdk17/jdk-17.0.21.1+2/Contents/Home`、
  `GRADLE_USER_HOME=<repo>/.cache/gradle-home`、`ANDROID_USER_HOME=<repo>/.cache/android-home`；
  `./gradlew testDebugUnitTest`（75）/ `assembleDebug`。**构建门控教训**：管道退出码取
  head ⇒ 日志文件 + 显式 if。**NDK r27.0.12077973 + cmake 3.22.1 已装**（app `ndkVersion`
  pin + `src/main/cpp/CMakeLists.txt` 在位）。
- app `com.pico.quilt.app`（入口 `.platform.LaunchActivity`）；真机 `PB3210MGLC040371B`
  （B3110/PICO Space Pro/PICO OS 6/swan，USB）；force-stop→launch：
  `adb -s <serial> shell am force-stop com.pico.quilt.app` →
  `am start -n com.pico.quilt.app/.platform.LaunchActivity`。
- **LAN 192.168.3.x**：Mac en0=192.168.3.66、头显 192.168.3.65；host override：
  `adb shell "run-as com.pico.quilt.app sh -c 'echo 192.168.3.66 > files/sender-host.txt'"`。
- sender：`mac2pico/sender/quilt-sender --album-dir ~/Desktop/images --port 47654 --keep-alive`
  （detached；杀前 `pgrep -fl`）。
- 日志：`adb -s <serial> logcat -d -s QuiltFrame:V QuiltController:V *:S`；崩溃 `-b crash`。
- 真机截图必须 `pico-cli capture screenshot --device PB3210MGLC040371B --out evidence/… --replace`。
- marker 钩子（run-as 写/删，收工删）：`demo-open-dropdown.txt`、`demo-stereo.txt`、
  `demo-fullspace.txt`（"1"/"roundtrip"）、`demo-eye-native.txt`（sym/full/live）、
  `frame-light.txt`（"nolight"）。
- **官方 markdown 文档**：`/Users/jup33q/Library/PICO/sdk/6.3/agent-vault/spatial/documentation/`。
- SDK 字节码：`/tmp/pico-sdk/`；**真名 API 用 gradle 缓存 AAR javap**
  （`<repo>/.cache/gradle-home/.../com.pico.spatial.core/core/6.3.4/*/core-6.3.4.aar`；
  /tmp 下 core jar 被 R8 混淆）；native 眼动符号 = `/system_ext/lib64/libopenxr_api.so`
  （已 pull /tmp/pico-sdk/device/）。
- 编译坑：`lengthToDp` 返回值是值类（用 `dpToLength(1000.dp, Meters)` 反推密度）；
  `StereoImage(SideBySide)` = 每眼全屏呈现（面板单格宽高比）；`PhysicallyBasedMaterial.
  create(BlendingMode)` + setBaseColor/setRoughness/setMetallic/setNormalTexture/
  setNormalScale/setRoughnessTexture（无 anisotropy）；纹理/材质创建 Main 线程 +
  `toGlobal()`；tile 解码 worker 单线程（`quilt-tile-decode`）+ 代际检查（`tileGeneration`）。
