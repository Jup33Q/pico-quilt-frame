# HMD_EYE_DESIGN — HMD 头姿 + 眼动追踪（gaze）结合线设计

> 用户 2026-12-17 12:1x 指示：「把 HMD 和眼动追踪这些作结合」+「可以走 HMD」。
> 本文件 = 本阶段真相源（与 SHARESPACE_DESIGN.md 平行，互链）。§1 立项时写，随实现/实证
> 滚动更新状态；收工追加会话日志。
>
> 硬边界（不变）：M0 语义只读（视差数学/混合架构/`ParallaxCore`/`QuiltCore` 不动，结合线
> 只加数据源/容器，不改映射数学）；VST 透视背景 = 产品需求（沉浸模式若改变此意图 ⇒ 停报裁决）；
> M2.2 门控；per-eye WebXR 独立线（除非 §2 裁决并入）。

## 0. 背景与问题陈述

1. **现状**（SHARESPACE_DESIGN.md，已收口）：app = `DefaultWindowContainer`（Form.VOLUMETRIC，
   Shared Space 多应用共存 + 内建 VST 透视）；3D quilt 相框 + 四面板；头姿视差
   （HMDTrackingProvider → HeadPoseParallax → n/roll）；TCP 同步链路。
2. **两条数据源都门控 Full Space**（上阶段实证 + 本文 §1 字节码复证）：
   - HMD 位姿 `HMDTrackingProvider`：Shared Space 下 `supportState=NOT_IN_FULL_SPACE`、
     `state=PENDING`、`dataFlow` 零发射（真机 DIAG 实证）；官方文档「仅 Full Space 可获取
     头显追踪数据」。
   - 眼动 `EyeTrackingProvider`：**双门控** = 权限 `com.picovr.permission.EYE_TRACKING`
     （manifest + 运行时申请）+ 头显设置>实验室>视线追踪开关/校准 + **仅 Full Space**
     （`supportState=WITHOUT_PERMISSION` / `NOT_IN_FULL_SPACE`）。
3. **矛盾**：Shared Space（产品主形态）拿不到两条数据源 ⇒ 结合线必须先解容器。

## 1. 数据源 API 实证（字节码 6.3.4 + 上阶段真机 DIAG）

SDK 工件（`.cache/gradle-home` AAR → `classes.jar` → `javap`）：

| 符号 | 证据 |
|---|---|
| `com.pico.spatial.tracking.DataProvider<T>` | 接口：`start()→StartResult`、`stop()`、`getSupportState()→SupportState`、`getState()→State`、`getDataFlow()→SharedFlow<T>`、`getLatestData()`、`add/removeListener` |
| `DataProvider.SupportState` | `NONE` / `SUPPORTED` / `DEVICE_NOT_SUPPORTED` / `NOT_IN_FULL_SPACE` / `WITHOUT_PERMISSION` / `UNKNOWN` |
| `DataProvider.State` | `CREATED` / `STARTED` / `STOPPED` / `PENDING` / `UNKNOWN` |
| `DataProvider.StartResult` | `SUCCESS` / `PENDING` |
| `HMDTrackingProvider` | `implements DataProvider<HMDTrackingData>`；`HMDTrackingData(hmdPose: HMDPose(position,rotation), timestamp)` |
| `EyeTrackingProvider` | `implements DataProvider<EyeTrackingData>`；`EyeTrackingData(eyePose: EyePose(position,rotation), timestamp)` |

**关键事实（影响结合语义，2026-12-17 12:3x 修订）**：`EyePose` = **单个合成（cyclopean）位姿**
（`position: Vector3` + `rotation: Quat`），`EyeTrackingData` 只有 `eyePose` 单字段。
**Spatial SDK（Kotlin）层无 per-eye**（已证到设备运行时：`/system/framework/
spatial-sdk-foundation.jar` 反编译，`EyePose` 仅 position+rotation、`EyeTrackingData` 仅单
eyePose+timestamp）。但**底层 native/OpenXR 有 per-eye**：native `PxrEyeTrackingData_`
（leftEyeGazeVector / rightEyeGazeVector / left/rightEyeGazePoint / left/rightEyeOpenness）、
OpenXR `XR_EXT_eye_gaze_interaction`（Swan OS 6 路径，`libopenxr_forwardloader.so`）、
Unity `Pxr_GetPerEyePose`（「Get the pose of each eye」）。
⇒ 用户裁决「要求 per-eye」⇒ 路线 **A：Native SDK + JNI spike**（绕开 Spatial SDK 封装，
直接读 native/OpenXR per-eye；§4）。

## 2. 容器策略（最危险假设，先行）

两条数据源都门控 Full Space ⇒ 结合线必须让 app 进入 Full Space。字节码复证
`SpatialContainerApis` 提供动态容器切换：

```
openStageForResult(Context, Intent, StageProperties, Float brightness,
    StageStyle, int immersion, Float dimming, ColorScale,
    (OpenResult) -> Unit)     // 动态打开 Stage ⇒ Full Space
closeSpatialContainer(name, activityClass, SpatialContainerType.STAGE)  // 关闭 ⇒ 回 Shared
getSelfSpaceState(Context) / getSpaceState(Context, pid, ...) / getSpatialContainerStateObservable(Activity)
enforceSelfFullSpace(Context, ...)   // SDK 内部：非 Full Space 用追踪即抛
StageStyle: AUTOMATIC / MIXED / PROGRESSIVE / FULL   // MIXED = VST 透视 + 虚拟实体
StageProperties: name, brightness, Immersion, style, activityClass, upperLimbRenderMode, dimming, colorMultiply
```

三条候选路线：

| 路线 | 形态 | 优点 | 代价/风险 |
|---|---|---|---|
| **D1 双模式** | Shared Space WindowContainer 主容器（现架构）+ 按需 `openStageForResult` 开 Stage（`StageStyle.MIXED`）进 Full Space 沉浸聚焦模式（HMD+gaze 仅此可用）；`closeSpatialContainer(STAGE)` 回 Shared | 保住 Shared Space 产品 + VST（MIXED）；HMD+gaze 为 opt-in 沉浸模式；API 有原生 `openStageForResult`/`close` | 双容器复杂度；「开 Stage 即 Full Space 独占、隐藏其他窗口」对产品语义的影响需实证；WindowContainer→Stage 的 Activity 编排（`StageProperties.activityClass` + `Intent`）需真机验证 |
| **D2 纯 Full Space** | 放弃 Shared Space 形态，全程 `DefaultStage`（StageStyle.MIXED） | 最简；HMD+gaze 恒可用；Stage 本可承载同一 SpatialView+AttachmentPanel 内容树 | **推翻刚收口的 Shared Space 重构**（多应用共存 + 内建透视）；失去 Shared Space 产品语义 |
| **D3 并轨 per-eye WebXR** | 沉浸模式 = per-eye WebXR immersive（PICO 浏览器 XRView），HMD+gaze 与其并轨 | 一次性拿到 per-eye 立体 + HMD；避免两条沉浸线 | WebXR 独占会话（非 Shared Space 共存）= 用户保留的独立线；渲染模型不同（浏览器 vs Spatial SDK），工程量另算 |

**推荐 D1（双模式）**，理由：
1. 保住用户已裁决的 Shared Space 主形态与 VST 透视（`StageStyle.MIXED` 让沉浸 Stage 也透出
   真实环境，守住硬约束意图；不等于原 `pico.spatial.stage.style=1` 字面值，但语义等价）。
2. HMD+gaze 是**产品增量能力**（沉浸聚焦），不该为它推翻主容器。
3. API 原生支持（`openStageForResult`/`closeSpatialContainer`/空间态 observable），非黑科技。

**D3 是否并入 = 用户裁决项**（见 §2 待裁决）。默认按「D1 自建沉浸 Stage」推进，D3 保持独立线；
若用户裁决并入，则沉浸模式改走 WebXR，D1 的 Stage 编排简化为「点按钮 → 跳 WebXR 沉浸页」。

**裁决（用户 2026-12-17 12:3x）**：**D1 双模式**，且需在「播放列表 icon 附近」设一个
**Shared ↔ Full Space 切换图标**（即沉浸模式 = 显式 UI 切换，非自动）。gaze 语义 = **驻留选择
+ 视差强度调制**（不含注视唤回 chrome；§3 候选 2）。

## 3. 结合语义（候选，勿预设——实现前用户定稿）

M0 语义只读 ⇒ 结合线**只加数据源/容器，不改映射数学**。候选组合（HMD 位姿 + gaze 合成视线）：

1. **head yaw→n 换格视差 + pitch→roll**（已有 M0.1 语义，Full Space 下每帧回归——§1.3）。
2. **gaze→驻留选择**：合成视线方向命中相框/面板热区，驻留 T 秒触发（替代/补充 ray/tap）。✅ 定稿
3. **gaze→视差强度调制**：注视相框时 strength 放大（聚焦态），移开衰减。✅ 定稿
4. gaze→注视唤回 chrome：**本次不做**（用户未选）。
5. gaze→per-eye 偏移喂 S1：**Spatial SDK 层不可得**（只给 combined）；用户要求 per-eye
   ⇒ 走 native/OpenXR spike（§4 路线 A），拿到 per-eye gaze 后可喂 S1 或做真双目语义。

结合映射实现原则：HMD 位姿走现有 `HeadPoseParallax.fromHeadPose`（每帧 update）；gaze 走
`EyeTrackingProvider.dataFlow`（独立收集），两者在**应用层组合**（n/roll 来自 HMD，驻留/强度/
唤回来自 gaze），**不写进 ParallaxCore/QuiltCore**。

### 3.5 per-eye 视差（用户 2026-12-17 12:5x 指示，本阶段核心）

从「合成 head yaw → 单一 n（双眼同视图）」升级到「**每眼 view dir → 各自 n → 真双目视差**」：

1. **per-eye 视图映射（纯数学，M0 只读复用）**：每眼水平视角 θ_eye → n_eye，复用
   `HeadPoseParallax.viewNumberFromYaw(θ_eye, cols, rows, cfg)`（只读）。数据源两条路线：
   - P1 **HMD 位姿 + IPD 几何偏移**（无需眼动 native spike，先落地）：θ_eye = head yaw
     ± atan(IPD/2 / 视距)；7×8 @ ±18° ⇒ 双目差 ~3 视图。
   - P2 **per-eye gaze**（native 眼动 spike 路线 A）：每眼真实视线方向喂 n_eye。
2. **per-eye 渲染落点（用户裁决项）**：S1 `StereoImage(SideBySide)` 吃 (n_L, n_R) 视图对
   （per-eye 路由，探针 v2 已奠基）vs OS 6 统一合成（无 per-eye 渲染 API，上阶段已证）。
3. 硬边界不变：只加数据源 + 每眼应用既有映射，**不新写/不改 M0 数学**。

## 4. 决策（本节随用户裁决滚动更新）

- [ ] **D1 / D2 / D3**：推荐 **D1 双模式**（理由见 §2）。D3 并入与否 = 用户裁决项。
- [x] **容器策略（用户 2026-12-17 12:3x）**：**D1 双模式** + 播放列表 icon 附近设
      Shared↔Full Space 切换图标。
- [x] **gaze 结合语义（用户 2026-12-17 12:3x）**：**驻留选择 + 视差强度调制**（不含注视唤回）。
- [x] **per-eye 眼动路线（用户 2026-12-17 12:3x）**：Spatial SDK 只给合成 gaze ⇒
      **A：Native SDK + JNI spike**（先 spike 验 native/OpenXR 与 Spatial SDK 共存，
      再定 per-eye 语义落点）。
- [ ] **结合语义定稿**：gaze 用哪几项（§3 候选 1–4；1 恒有）。
- [ ] **校准 UX**：首帧自动校准（现有 `applyHeadPose` 首帧 capture calib）vs 显式重校准入口。

## 5. 风险表（按风险排序，实现时逐项真机实证）

| # | 风险 | 验证方法 | 不过的退路 |
|---|---|---|---|
| R1 | **WindowContainer 已开时 `openStageForResult` 是否被系统允许**（OpenResult 可能 NOT_ALLOWED）；Stage 的 `activityClass`/`Intent` 编排是否正确（是否需第二个 manifest 活动 + `pico.spatial.stage.*` 键） | 真机 logcat `OpenResult` + `getSelfSpaceState()` 迁 FULL_SPACE | 若动态开不被允许 ⇒ 改 D2（launch 直接 DefaultStage）或报用户裁决 |
| R2 | **沉浸模式对 Shared Space 其他窗口的影响**（开 Stage 即 Full Space 独占、隐藏其他窗口）——产品语义 | 真机观察：开 Stage 前后其他应用窗口是否隐藏/退出；关 Stage 后是否恢复 | 语义不可接受 ⇒ 报用户裁决（可能降级 D3 或放弃沉浸） |
| R3 | **VST 透视在沉浸 Stage（StageStyle.MIXED）等价性**（真实环境透出 + 开口不穿底） | 真机截图核对（同 SHARESPACE_DESIGN R1 判据） | 不等价 ⇒ 停报裁决（硬约束） |
| R4 | **眼动权限链被 ROM 拒**（`EYE_TRACKING` manifest+运行时申请 + 系统开关/校准） | `supportState` 迁移 `WITHOUT_PERMISSION→SUPPORTED` + `dataFlow` 发射（DIAG） | ROM 拒 ⇒ 停报裁决 |
| R5 | **HMD 位姿在 Full Space 回每帧**（Stage 下 `update` 回调 per-frame；Shared Space 曾 ~0 Hz） | fps 实证 + POSE 日志 | 仍 0 Hz ⇒ 停报裁决 |
| R6 | **gaze 数据质量/校准**（用户未在系统做视线校准 ⇒ 数据漂移/不可用） | 真机 `dataFlow` 发射 + 注视语义目视 | 引导用户系统校准；仍不可用 ⇒ gaze 项降级（只留 HMD 结合线） |
| R7 | **双容器共存的内存/生命周期**（WindowContainer 内容 + Stage 内容同进程） | PSS + 切换回归（60 tests + 同步链路零影响） | 拆进程或改 D2 |

## 6. 验证计划（实现顺序，风险优先）

1. **§1.1 容器策略实证（R1/R2/R3）**：DIAG 探针——`openStageForResult`（StageStyle.MIXED）
   从现有 WindowContainer 打开，logcat `OpenResult` + `getSelfSpaceState()` + 截图；
   关 Stage 回 Shared。产出「D1 可行 / 不可行」硬结论。
2. **§1.2 眼动权限链（R4）**：manifest `com.picovr.permission.EYE_TRACKING` + 运行时
   `ContextCompat.checkSelfPermission/requestPermissions` + UI 引导（设置>实验室>视线追踪 +
   系统校准）；DIAG 实证 `supportState` 迁移 + `dataFlow` 发射。
3. **§1.3 HMD 位姿 Full Space 每帧（R5）**：Stage 下 `update` 回调 per-frame（fps 实证）；
   HeadPoseParallax 校准 UX（首帧校准 vs 重校准入口）。
4. **§1.4 结合映射（R6/R7）**：§3 定稿语义落地 + 真机五项回归
   （n=27.5/0/55、roll±3、pitch 不动 n + gaze 实证）。
5. 停报条件：R1 不可行 / R4 被 ROM 拒 / R3 VST 不等价 ⇒ 停报用户裁决。

## 7. 验收清单

- [x] `getSelfSpaceState()` 迁 FULL_SPACE（沉浸模式）+ 回 SHARED_SPACE（关 Stage）——logcat
      （2026-12-17：`OpenStageResult$Allowed` + FULL_SPACE；closeStage 后 POSE 续流回
      SHARED_SPACE；marker `demo-fullspace.txt` "roundtrip" 无人值守往返）。
- [x] VST 透视等价（沉浸 Stage MIXED：房间可见 + 开口不穿底）——截图
      （`evidence/hmdeye-immersive-stereo-live.png`：真实房间透出 + 开口不穿底）。
- [x] 眼动 `supportState` SUPPORTED + `dataFlow` 发射——DIAG logcat（2026-12-17：权限 4 s
      GRANTED → WITHOUT_PERMISSION→SUPPORTED、~80 Hz 合成 gaze 发射）。
- [x] HMD 位姿 Full Space per-frame（fps ≥ 参照）——~80 Hz（emits 计数实证；Shared ~0.1 Hz）。
- [ ] 结合语义（§3 定稿项：驻留选择 + 强度调制）真机实证——**数据源已验证可用，语义实现
      留下相**（本相 = per-eye 视差 + 光影）。
- [x] 60 tests 绿（本相 75）+ 同步链路零影响 + Shared Space 主形态回归（§3 收尾）。
- [x] 证据 `evidence/hmdeye-*` 入 evidence/；PLAN §7-57…61；两 skill 会话日志；本文件 §9。

## 9. 本相实证结论（2026-12-17 per-eye 会话，滚动真相源）

1. **容器（R1/R2/R3）✅**：`openStage(immersive, StageStyle.Mixed)` = Allowed + FULL_SPACE；
   `closeStage()` 往返回 SHARED_SPACE；Shared 窗口与 Stage 共存无破坏；VST Mixed 透视等价。
2. **HMD（R5）✅**：Full Space dataFlow ~80 Hz（Shared Space ~0.1 Hz）；首帧校准 capture。
3. **眼动权限链（R4）✅**：manifest `com.picovr.permission.EYE_TRACKING` + 运行时申请 +
   轮询 grant；真机 4 s GRANTED；`EyeTrackingProvider` SUPPORTED + ~80 Hz 合成 gaze。
4. **native per-eye（路线 A）❌ in-process 不可得**：`/system_ext/lib64/libopenxr_api.so`
   导出 `Pxr_GetEyeTrackingData(1)` 等 9 符号；app 进程 dlopen 成功 + 符号解析，但 Shared/
   Full Space 下调用全 rc=−8（dispatch 槽未注册进 app 进程；SDK 走 IPC 到
   `com.pico.xr.openxr_runtime`）。无崩溃、SDK 不受扰。**⇒ per-eye 产品路线 = P1
   （HMD+IPD）；合成 gaze 留给 §3 定稿语义（驻留/强度）；自host XR 会话路线 = 用户裁决项。**
5. **P1 per-eye 视差 ✅（用户目视实证）**：`PerEyeParallax`（θ_eye = yaw ± atan(IPD/2/视距)，
   复用 `viewNumberFromYaw`）；**eyeSign=+1（右眼 +α）符号正确**（「头转到最大角度时双目
   深度是对的」）；α·k ≈ 3.25 视图/眼、spread ≈ 6.5（7×8 @ ±18°、65 mm、1.75 m）。
6. **StereoImage 呈现语义（用户目视驱动修正）**：SideBySide = 每眼全屏呈现（每眼收自己半块
   铺满面板）⇒ 面板 = 单格宽高比（开口尺寸）；2× 宽 = 每眼视图横向拉伸 2×（「变形」根因）。
   探针落点 = 相框开口「照片纸」位置（开口平面前 0.03 m）；产品集成（开口材质 per-eye 化）
   = 下相重写项。
7. **探针性能天花板**：半分辨率 JPEG + 每视图缓存 + ±2 预取后，摆动 ~30 ms、连续扫掠中位
   ~0.6 s（decode-bound）⇒ 平滑路线 = per-eye 材质（ShaderGraph Camera Index Switch over
   tile 纹理管线），下相。
8. **钳制语义**：dyaw 超 ±18° 后双眼同钳到端视图（spread=0）= M0 钳制只读语义，stereo 在
   边缘消失（设计内，文档化）。
9. **用户裁决（2026-12-17 13:3x）：per-eye 立体产品容器 = Shared Space**。Shared 开口位置
   的单格宽高比立体光栅目视「直接正确」⇒ ① Full Space 里的冗余立体探针面板**已删除**
   （「多出来的这个需要去掉」）；② 「没有进入 full space 的必要」= 立体不依赖 Full Space；
   Full Space 保留给眼动语义线（gaze 门控）。③ 「视差又没了」= 往返/Full Space 后的状态
   伪象——**全新 Shared 启动视差正确**（用户确认「这个是对的」）。
10. **Shared Space HMD 发射率实测（下相 §1 必查）**：Shared-only 静止头 20 s 仅 5 条 POSE
    （~0.25 Hz，yaw 恒 0）⇒ Shared 下 per-eye/mono 视差动态受 HMD 发射率限制；移动头时
    发射率待测（事件驱动假设）。产品化重写（下相 §1）须先钉死 Shared 移动头发射率，再定
    立体动态路线（Shared 慢更新可接受 vs Full Space opt-in 动态模式）。

## 8. 明确不做（边界）

- M0 语义只读（结合线不改 ParallaxCore/QuiltCore 映射数学）。
- per-eye WebXR 独立线（除非 §2 D3 裁决并入）。
- M2.2 上墙/锚点/GLB 门控。
- S2 深度图路线（已被用户否决为主机制，仅退路待再批）。
- gaze 不做「per-eye 偏移喂 S1」的 Spatial SDK 形态（SDK 层无 per-eye）；per-eye 走
  native/OpenXR spike（§4 路线 A，见 §1/§3）。
