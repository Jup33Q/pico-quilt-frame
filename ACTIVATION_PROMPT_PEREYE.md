# 激活提示词（PICO quilt 相框 · 下一阶段：per-eye 视差 + 相框光影/材质）

> 用法：把从「上一阶段…」起到文末整段粘贴给新会话 agent（自包含）。
> Living skills：`skills/pico-quilt-ops.md`（操作/环境 runbook）、
> `skills/pico-quilt-design.md`（设计 runbook）——**开工先读，收工追加会话日志，不删改历史**。
> 历史提示词存档：`ACTIVATION_PROMPT_LKG.md`、`ACTIVATION_PROMPT_REVIEWPASS.md`、
> `ACTIVATION_PROMPT_DESIGNPASS.md`、`ACTIVATION_PROMPT_M0_WEB.md`、
> `ACTIVATION_PROMPT_SSFIX.md`（Shared Space 3D 渲染修复）、
> `ACTIVATION_PROMPT_HMDEYE.md`（HMD+眼动结合调查，已收口）。
> 真相源：`mac2pico/SHARESPACE_DESIGN.md`（Shared Space 重构，已收口）、
> `mac2pico/HMD_EYE_DESIGN.md`（HMD+眼动结合，本阶段滚动更新）。
> **优先级（用户 2026-12-17 12:5x 指示 + 12:5x 追加「123 结合」）**：
> ① **per-eye 视差**（HMD 位姿 + 眼动 → 单眼 view dir → quilt 视图对 → 真双目视差；
> 数据源/映射/路由**合并为一体**）→ ② **相框光影/材质**（PBR Lambert + 各向异性，基于
> room 场景 IBL，独立 track 可与 ① 并行）→ ③ Shared Space 回归/文档收尾 → 汇报；
> M2.2 仍门控；per-eye WebXR 独立线除非用户并入。

---

上一阶段（2026-12-17 12:1x–12:5x）已完成：

- **quilt 显示宽高比 bug 修复（已收口，真机实证）**：`QuiltFrameRenderer.prepareQuilt` 相框
  开口宽高比误用整网格比例 `(cols*tileWidth)/(rows*tileHeight)`（7×8=0.492）而非单格比例
  `tileWidth/tileHeight`（0.5625）⇒ 非方网格 quilt 被横向压扁 ~14%。对照 M0 `viewer.js`：
  主视口 `resizeViewport` 用单格比例，检查器 `resizeInspector` 才用整网格比例——Kotlin 渲染器
  移植抄错了。已改 `prepareQuilt` + `buildStatic` 占位两处；真机 `display 0.354375→0.40500003 m`
  （0.405/0.72=0.5625 精确）。证据 `evidence/ssharedspace-quilt-aspect-fixed.png`。
- **§1.0 HMD+眼动调查 + 裁决**（`mac2pico/HMD_EYE_DESIGN.md`）：D1 双模式 + Shared↔Full Space
  切换图标 + gaze 驻留选择/强度调制 + per-eye 路线 A（Native SDK + JNI spike）。
- **§1.1 D1 双模式实现（代码已落地，真机探针待验）**：`Main.kt` 非默认
  `Stage(id="immersive", immersion=Immersion(100,0,100))`（非默认 Stage 无需 manifest，官方
  WelcomeSpace 范式）+ `QuiltUi.kt` `IconFullspace` + `QuiltFrameStage.kt` transport bar name
  pill 旁切换图标 → `LocalSpatialNavigator.current.openStage(id, StageStyle.Mixed)` +
  `QuiltFrameImmersive.kt`（Full Space 探针内容 + `closeStage()` 往返）。60 tests 绿；真机 smoke
  通过（SHARED_SPACE 启动、Stage 惰性不组合、无崩溃）。
- **per-eye 眼动调查（钉死）**：Spatial SDK `EyeTrackingProvider` 只给合成 gaze（`EyePose` 单
  position+rotation，反编译设备运行时 `/system/framework/spatial-sdk-foundation.jar` 证实）；
  底层 native/OpenXR 有 per-eye（native `PxrEyeTrackingData_` 左右眼 vector/point/openness、
  OpenXR `XR_EXT_eye_gaze_interaction`、Unity `Pxr_GetPerEyePose`）。取 per-eye = 绕开 Spatial
  SDK 走 native JNI（与 Spatial SDK XR 会话共存风险待 spike）。
- **§2 S1 探针 v2 重建（代码已写，未装机验证）**：每半 = 单个 raster 视图格（±1 视图，复用
  `ParallaxCore.viewNumberToRaster`）→ `BitmapRegionDecoder` 区域解码 → SideBySide 合成 →
  `decodeToImageBitmap` → `StereoImage(SideBySide)`；marker `files/demo-stereo.txt` 已删。
- **相框光影 SDK 能力调查（2026-12-17 12:5x，本会话）**：当前相框 = `UnlitMaterial` 无光照木框。
  SDK 有 `PhysicallyBasedMaterial`（PBR：baseColor/roughness/metallic/AO/normal/emissive，
  **无显式 anisotropy 参数**）、`ShaderGraphMaterial`（自定义 BRDF）、光源组件
  `DirectionalLightComponent`/`PointLightComponent`/`SpotLightComponent` + IBL
  `SceneCaptureComponent`（捕获真实环境）+ `ImageBasedLightComponent`/`ImageBasedLightReceiverComponent`
  + `EnvironmentLightingSettingsComponent`/`StageEnvironmentLightingComponent`。

## 当前任务（交本 agent，§ 顺序执行）

### §1 per-eye 视差（HMD 位姿 + 眼动 → 单眼 view dir → quilt 视图对，最高优先，一体）

从「合成 head yaw → 单一 n（双眼同视图）」升级到「**每眼 view dir → 各自 n → 真双目视差**」。
数据源 / 映射 / 路由**合并为一趟**，按「最危险假设先行」排序：

1. **容器**：Full Space（D1 双模式，§1.1 代码已落地）。HMD + 眼动都门控 Full Space。
2. **数据源（最危险假设先行）**：
   - **HMD 位姿 Full Space 每帧回归**：Stage 下 `update` 回调 per-frame（fps 实证，Shared Space
     曾 ~0 Hz）+ HeadPoseParallax 校准 UX（首帧校准 vs 重校准入口）。
   - **per-eye 眼动 native spike（路线 A，用户裁决）**：JNI 调 `Pxr_GetEyeTrackingData`/
     `Pxr_GetPerEyePose` 读左右眼（leftEyeGazeVector/rightEyeGazeVector）；**真机验 native 层与
     Spatial SDK XR 会话共存**。共存不了 ⇒ 停报裁决（退路 P1 HMD+IPD，无需眼动）。
   - **眼动权限链**：manifest `com.picovr.permission.EYE_TRACKING` + 运行时申请 + UI 引导
     （设置>实验室>视线追踪 + 校准）；DIAG 实证 `supportState` 迁移 + `dataFlow` 发射。
3. **per-eye 视图映射（纯数学，M0 只读复用）**：每眼水平视角 θ_eye → n_eye，复用
   `HeadPoseParallax.viewNumberFromYaw(θ_eye, cols, rows, cfg)`（只读，不新写映射数学）。
   - P1 **HMD 位姿 + IPD 几何偏移**（无需 native spike，先落地）：θ_eye = head yaw
     ± atan(IPD/2 / 视距)；IPD 默认 65 mm 或系统 IPD，视距 ~1.75 m；7×8 @ ±18° ⇒ 双目差 ~3 视图。
   - P2 **per-eye gaze**（native spike 后）：每眼真实视线方向喂 n_eye。
   - 产出 per-eye 映射纯函数 + 单测（JVM）+ 校准参数表（IPD/视距/增益）。
4. **per-eye 渲染落点**：S1 `StereoImage(TextureLayout.SideBySide)` 吃 (n_L, n_R) 视图对
   （per-eye 路由；探针 v2 已奠基 = 每半单 raster 视图格，复用 `viewNumberToRaster`）→ 探针
   静态 ±1 视图对升级为**动态 (n_L, n_R)**。真机实证：(a) 深度分离仍在（v1 路由复核）；
   (b) 每半 = 单一连贯视图（无网格拼贴）。marker `files/demo-stereo.txt` 门控，判定后删。
5. **停报条件**：per-eye 映射与 VST 透视/相框深度参照不自洽 / native 与 Spatial SDK 不共存 /
   S1 路由与 per-eye 视图对无法并轨 ⇒ 停报用户裁决。

### §2 相框光影/材质（用户 2026-12-17 12:5x 追加「光影 / lambert / 各向异性」，独立 track）

给相框真实光影材质，替换无光照 `UnlitMaterial` 木框 stand-in（4 根 border box）。

1. **PBR 材质替换**：border box `UnlitMaterial` → `PhysicallyBasedMaterial`（`create(BlendingMode)`）：
   baseColor（木色）、roughness（高，木哑光）、metallic（低）、normalTexture（木纹法线贴图，
   方向性高光）+ ambientOcclusion。**quilt + backing 保持 Unlit**（平面 lenticular 图不应受光）。
2. **光源（用户问：Shared Space 有无基于 room 场景的光照？答案：有，待验证）**：
   - SDK 提供 **room 场景光照**：`SceneCaptureComponent`（捕获真实环境/VST）+ 
     `ImageBasedLightComponent`/`ImageBasedLightReceiverComponent`（IBL 环境光照）——即基于
     真实房间的环境光照估计，PBR 相框自动响应。
   - **待真机验证 Shared Space（WindowContainer）下是否可用**（`StageEnvironmentLightingComponent`
     暗示环境光照可能 Stage/Full Space 专属；Shared 若不可用 ⇒ 回退合成 `DirectionalLightComponent`
     / `PointLightComponent`，或转 Full Space 沉浸）。
3. **各向异性高光**：`PhysicallyBasedMaterial` 无显式 anisotropy 参数 ⇒ 先「木纹法线贴图 +
   roughness 方向性」近似；观感不足再上 `ShaderGraphMaterial` 自写各向异性 BRDF。
4. **真机实证 + 回归**：相框光影截图 `evidence/frame-light-*` + 60 tests 绿 + 用户目视确认
   （木纹/高光方向/受光自然，不刺眼、不破坏 VST 透视）。
5. **停报条件**：PBR 相框与 VST 透视光照不协调 / 各向异性只能 ShaderGraph 且工程量失控 ⇒
   停报裁决（先保 Lambert 漫反射 + roughness 高光一档）。

### §3 Shared Space 回归 + 文档收尾

- §1.1 真机探针：点全屏图标 → `getSelfSpaceState()=FULL_SPACE` + HMD dataFlow 发射 + VST
  Mixed 透视 + "Return" 回 SHARED_SPACE（往返实证，R1/R2/R3）。
- Shared Space 回归：正视目视（相框四边完整 + quilt 充满开口 + 无裁切残边）+ 2D tap 全项 +
  同步闭环 + manifest 定稿注释。
- 文档：HMD_EYE_DESIGN（per-eye 结论 + 相框光影结论 + 状态）、SHARESPACE_DESIGN 状态、README、
  PLAN §7、两 skill 会话日志、HANDOFF、提示词重写 + 证据 `evidence/hmdeye-*`、
  `evidence/stereo-probe-*`、`evidence/frame-light-*` 入档 + 汇报。**M2.2 门控停**；per-eye WebXR
  独立线待指示。

## 硬边界（不变）

- **M0 语义只读**：`ParallaxCore`/`QuiltCore`/`HeadPoseParallax` 映射数学不动（per-eye 只加数据源
  + 每眼应用既有 `viewNumberFromYaw`，不新写/不改映射）。
- **VST 透视背景 = 产品需求**：Shared Space 内建透视 + `materialbackground=0`；沉浸 Stage 用
  `StageStyle.Mixed` 保持透视等价；相框光影不破坏真实环境透出 ⇒ 改变意图即停报裁决。
- 不破坏已验收交互：name 下拉、行点击同步、◁▷、shuffle、mode/interval 持久化、缓存恢复
  （`last-quilt.txt`+`restoreLast()`）、host override（`sender-host.txt`）。
- M2.2 门控；per-eye WebXR 独立线（除非用户裁决并入）。
- 改代码后必须 `am force-stop` 再 launch；删除/移动用户文件前先审计。
- 用户可能并行操作头显：截图撞车属环境因素，关键状态以 logcat 为准；3D 可见性需用户头显确认。

## 环境 / 常用命令

- repo = `/Users/jup33q/Documents/deepseek-harness/default-workspace/pico-quilt-frame`；
  构建 `cd mac2pico/app`，`JAVA_HOME=<repo>/.cache/jdk17/jdk-17.0.21.1+2/Contents/Home`、
  `GRADLE_USER_HOME=<repo>/.cache/gradle-home`、`ANDROID_USER_HOME=<repo>/.cache/android-home`；
  `./gradlew testDebugUnitTest`（60）/ `assembleDebug`（~15 s）。**构建门控教训**：管道退出码
  取 head ⇒ 失败也装旧 APK；用日志文件 + 显式 if。
- app `com.pico.quilt.app`（入口 `.platform.LaunchActivity`）；真机 `PB3210MGLC040371B`
  （B3110/PICO Space Pro/PICO OS 6/swan，USB）；force-stop→launch：
  `adb -s <serial> shell am force-stop com.pico.quilt.app` →
  `am start -n com.pico.quilt.app/.platform.LaunchActivity`。
- **LAN 已变 192.168.3.x**：Mac en0=192.168.3.66、头显 192.168.3.65；host override 写法
  `adb shell "run-as com.pico.quilt.app sh -c 'echo 192.168.3.66 > files/sender-host.txt'"`。
- sender：`mac2pico/sender/quilt-sender --album-dir ~/Desktop/images --port 47654 --keep-alive`
  （detached；杀前 `pgrep -fl`）。
- 日志：`adb -s <serial> logcat -d -s QuiltFrame:V QuiltController:V *:S`；崩溃 `-b crash`。
- 真机截图必须 `pico-cli capture screenshot --device PB3210MGLC040371B --out evidence/… --replace`。
- marker 钩子：`files/demo-open-dropdown.txt`（dropdown/settings/debug）、`files/demo-stereo.txt`
  （S1 探针，已删，验证时重写）——run-as 写/删，收工删。
- PICO SDK 字节码参考（已解到 `/tmp/pico-sdk/`）：core/foundation/platform/design/tracking/sense
  6.3.4 AAR → classes.jar；设备运行时 `/system/framework/spatial-sdk-foundation.jar`（dex，含
  `com.pico.spatial.foundation.extensions.tracking.*` 真身）。
- PICO 文档全站 JS 渲染（web_fetch 只回壳）⇒ GitHub `Pico-Developer/PICO-Spatial-SDK-Sample-*`
  官方 samples（WelcomeSpace = Stage+WindowContainer 双容器范式）+ 真机实证。
