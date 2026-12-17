# 激活提示词（PICO quilt 相框 · 下一阶段：双目 stale-cache 修补 + 文档注释体系 + 遗留 backlog）

> 用法：把从「上一阶段…」起到文末整段粘贴给新会话 agent（自包含）。
> Living skills：`skills/pico-quilt-ops.md`（操作/环境 runbook）、
> `skills/pico-quilt-design.md`（设计 runbook）——**开工先读，收工追加会话日志，不删改历史**。
> 历史提示词存档：`ACTIVATION_PROMPT_LKG.md`、`_REVIEWPASS.md`、`_DESIGNPASS.md`、
> `_M0_WEB.md`、`_SSFIX.md`、`_HMDEYE.md`、`_PEREYE.md`、`_SWITCHFAST.md`（=上一版，切换提速专题）。
> 真相源：**`mac2pico/CODE_REVIEW.md` §6 = 受保护代码（双目视差）登记处**、
> `mac2pico/SHARESPACE_DESIGN.md`（Shared Space）、`mac2pico/HMD_EYE_DESIGN.md`（§9 = 上相实证结论）。
> **官方文档新通道**：`/Users/jup33q/Library/PICO/sdk/6.3/agent-vault/spatial/documentation/*.md`
> = 官方 markdown 文档全集（llms.txt 索引）。先读它再 web_fetch。
> **优先级（用户 2026-12-17 14:3x 指示）**：① **双目 stale-cache 修补（切换 quilt 后
> 立体视图必须跟着换）**——用户报「切换 quilt 后产生视差的这个没变化，是不是背后还藏了
> 一张没视差的 quilt？需要修补」，根因已定位（见上一阶段 + §1）→ ② **完善文档注释体系**
> （用户要求，§2）→ ③ 遗留 backlog（切换提速 / per-eye 产品化 / 木纹 / 眼动语义，**动手前
> 先与用户确认优先级**，见 §3+）。**双目视差代码 = 受保护**（用户裁决，与 M0 只读同等待遇，
> 见硬边界）。

---

上一阶段（2026-12-17 13:35–14:3x）已完成：

- **双目视差（per-eye 立体）恢复 + 保护**（用户报「视差被改没了」）：
  - **根因两层（均已澄清）**：① 效果**不是被代码改坏**——上一阶段收工按「marker 收工删」
    纪律误删了 marker `files/demo-stereo.txt` ⇒ 双目面板（`StereoProbe`，marker 门控）消失；
    ② 本会话初判「HMD 追踪断连」是**误诊**——Shared Space 静止头本就锁定姿态（POSE 冻在
    中心 `n=27.5 yaw=+0.00` 属正常），追踪从未断（用户纠正：「追踪应该没断」）。重挂 marker
    （`run-as … echo 1 > files/demo-stereo.txt`）+ force-stop/launch ⇒ 用户头显复确认
    「现在好了」。
  - **保护落地（三层；用户裁决 = 与 M0 只读核心同等待遇，勿删改、需改先停报）**：
    ① `StereoProbe.kt` / `render/PerEyeParallax.kt` / `content/QuiltFrameStage.kt` 双目段
    （marker 读取 + poll 循环 + `id="stereo"` AttachmentPanel + `stereoAttachment` 定位段）
    加 `⚠️ PROTECTED` banner（并改掉面板处过期注释「判定后删」）；② `CODE_REVIEW.md` 新增
    **§6「受保护代码」登记处**（文件/职责清单 + marker 依赖链 + 产品化待办）；③ ops skill
    踩坑清单（`demo-stereo.txt` = 产品依赖，收工严禁删，附重挂命令）。**75 tests 绿**
    （纯注释改动、零语义，无需重装——注释不进 APK 行为）。
  - **用户裁决（14:2x，未落地）**：双目门控应反转为「**默认开**」（只有显式建禁用 marker
    才关）⇒ 彻底消除「误删 marker 弄丢双目」。属改动受保护代码，**已获用户口头批准但本
    会话未实施**——并入本相 §1 或单独任务，动手前再确认一次。

- **新发现 bug（用户报，本相 §1 修）**：**切换 quilt 后立体视图不跟着换**。用户原话：
  「切换 quilt 文件后产生视差的这个没变化，是不是背后还藏了一张没视差的 quilt？」代码根因
  已定位（未修）：**`StereoProbe` 两级缓存不认 quilt、跨切换常驻**——`compositeCache` 键 =
  `(nLeft,nRight)`、`halfCache` 键 = 视图号 `n`，均 module 级；切换后头没动 ⇒ per-eye 对
  不变 ⇒ `pairChanged` 门控不重建 + `compositeCache` 命中旧 quilt 合成图 / `halfFor(n)` 命中
  旧 quilt tile ⇒ 立体面板持续显示旧 quilt（或旧 tile 拼新视图）。叠加 `QuiltFrameStage` 的
  `stereoPair`（`remember`）在切换时不重置 ⇒ 门控误判「没变」。**mono 渲染管线无此问题**
  （`buildFrameGeometry` 换 quilt 会清 `decodedTiles`/`tileTextures`）。

- 75 tests 绿；证据：logcat（`stereo v3 L=/R=` 对日志、POSE 冻结归因）；**双目效果必须用户
  头显目视**（VR 3D 内容不进截图，勿只信日志/截图）。

---

## 当前任务（交本 agent，§ 顺序执行）

### §1 双目 stale-cache 修补：切换 quilt 后立体视图必须跟着换（用户报，最高优先）

**症状**：◁▷ / 行点击 / 轮播切换 quilt 后，立体面板（双目）仍显示旧 quilt（或旧 tile 拼的
视图），不更新到新 quilt。用户疑「背后藏了张没视差的 quilt」——实为 stale cache（上一阶段
已定位），非「多一张 quilt」。

**根因（代码已定位，两处）**：
1. `StereoProbe.compositeCache`（键 = `(nLeft,nRight)`）与 `halfCache`（键 = 视图 `n`）是
   module 级、**不含 quilt 身份**、跨切换常驻。切换后同头位 ⇒ 同 per-eye 对 ⇒ `buildBitmap`
   开头 `compositeCache` 命中旧 quilt 合成图；即便换对，`halfFor(n)` 仍 `halfCache` 命中旧
   quilt tile。
2. `QuiltFrameStage` 的 `stereoPair`（`remember`）在换 quilt（LaunchedEffect 重启）时**不重置**，
   `pairChanged(old,new)` 在 old==new 时误拒 ⇒ 不重建。

**修复方向（二选一；都触碰受保护代码——用户已批准「需要修补」，但必须保留视觉语义）**：
- **方案 A（推荐，最简 + 贴合「同时只驻当前 quilt」内存原则）**：`StereoProbe` 增
  `invalidateCache()`（清 `compositeCache`+`halfCache` 并 recycle 其 bitmap）；双目
  LaunchedEffect **顶部**调用它 + 置 `stereoPair = null`（新 quilt 首个对必触发重建）。
  `stereoBitmap = null` 是否同清 = 视觉权衡（清 ⇒ 短暂露出 mono 新 quilt 再出立体新 quilt，
  不清 ⇒ 短暂残留旧 quilt 立体）——**选不刺眼方案或问用户**。
- **方案 B（保留跨切换缓存）**：缓存键并入 quilt 名——`compositeCache[(name,nL,nR)]` /
  `halfCache[(name,n)]`，LRU 上限不变（内存中性）。改动面稍大。

**判据（真机）**：附 quilt A 立体显 A；切到 B（**头不动**）立体面板必须更新为 B（log 出
per-eye 对 + 确认是 B 的 tile）；来回切多次无残影；**用户头显目视确认（主动请，勿只信
log）**。75+ tests 绿（若把缓存键/失效逻辑抽纯函数则补单测）。**勿顺手改 mono 管线**（它没这
bug）。**收工严禁删 `demo-stereo.txt`**。

### §2 完善文档注释体系（用户要求）

**范围（只注释/文档，零语义；沿用 CODE_REVIEW.md pass 纪律：逻辑问题单列停报，不夹带）**：
1. **KDoc 覆盖审计**：app main 全部公共 composable/API（CODE_REVIEW §1 已覆盖一批，复核
   缺口，**尤其双目链路等其后新增代码**）。
2. **「为什么」注释**：非显然决策必须有动机注释（预取/锚定/Mixed/双 quad/marker 钩子/
   **§1 的 stale-cache 修复也要写清为什么**）。
3. **受保护代码登记**：以 `CODE_REVIEW.md` §6 为锚，凡用户确认在用的功能都登记其代码 +
   依赖文件/marker（现 = 双目视差）；新增受保护项随时登记。
4. **README / 两 skill 文档与代码对齐**（杜绝「判定后删」这类过期注释复发）。
**判据**：75+ tests 绿（零语义改动应保持绿）；CODE_REVIEW.md 更新；无过期注释。

### §3+ 遗留 backlog（动手前先与用户确认优先级）

- **quilt 切换提速**（原 §1，用户 13:4x 曾提最高）：测量归因 + 缓存跳过（`startReceive` 查
  本地缓存）+ attach 预取/不闪白 + last-tap-wins 队列 + 传输进度 icon + `QuiltMemoryPolicy`
  分层驻留/字节预算 LRU。根因 + 设计详见旧提示词 `ACTIVATION_PROMPT_SWITCHFAST.md` 与 PLAN。
  **注意：`QuiltMemoryPolicy.kt` 上一会话已创建但尚未接线**（纯 Kotlin + 预算/窗口/降级 API，
  无单测）——若做此项先补 `QuiltMemoryPolicyTest` 再接线渲染器/控制器。
- **per-eye 立体产品化**（原 §2）：把 `StereoProbe` 诊断探针升级为开口本身的正式 per-eye 立体
  呈现（扫掠 ≤100ms/对；候选 = ShaderGraph Camera Index Switch / 渲染器 tile 管线双 quad）。
  **必须保留 §1 修复 + 视觉语义**（单格宽高比、开口「照片纸」位置、eyeSign 深度方向、钳制
  边缘 spread=0）。容器 = Shared Space（用户裁决）。
- **双目门控「默认开」反转**（用户 14:2x 裁决，未落地）：marker 门控改默认开 + 显式禁用
  marker。**触碰受保护代码，动手前确认**。
- **木纹优化 + UV + 深度贴图**（原 §3）；**眼动语义收尾**（原 §4）+ Shared Space 回归 + 文档收尾。
- M2.2 仍门控；WebXR / 自host XR 独立线待裁决。

---

## 硬边界（不变 + 新增）

- **双目视差代码 = 受保护（新增，用户裁决 2026-12-17）**：`StereoProbe.kt` /
  `render/PerEyeParallax.kt` / `content/QuiltFrameStage.kt` 双目段 + marker
  `files/demo-stereo.txt`（**产品依赖，收工严禁删**；其余 demo-* 钩子可删）。勿删改，需改
  先停报。**§1 修复在此保护范围内——用户已批准，但改动必须保留视觉语义**（单格宽高比、开口
  「照片纸」位置、eyeSign 深度方向、钳制边缘 spread=0）。登记 = `CODE_REVIEW.md` §6。
- **M0 语义只读**：`ParallaxCore`/`QuiltCore`/`HeadPoseParallax` 映射数学不动。
- **VST 透视背景 = 产品需求**：Shared 内建透视 + `materialbackground=0`；光影不破坏真实环境
  透出 ⇒ 改变意图即停报裁决。
- 不破坏已验收交互：name 下拉、行点击同步、◁▷、shuffle、mode/interval 持久化、缓存恢复
  （`last-quilt.txt`+`restoreLast()`）、host override（`sender-host.txt`）。
- **sender 协议不擅改**；M2.2 门控；WebXR/自host XR 待裁决。
- 改代码后必须 `am force-stop` 再 launch；删/移用户文件前先审计；marker 收工删
  （**`demo-stereo.txt` 除外**）。
- 用户可能并行操作头显：截图撞车属环境因素，状态以 logcat 为准；**双目效果观感需用户头显
  确认（主动请用户目视，勿只信截图/log——VR 3D 内容不进截图）**。

## 环境 / 常用命令

- repo = `/Users/jup33q/Documents/deepseek-harness/default-workspace/pico-quilt-frame`；
  构建 `cd mac2pico/app`，`JAVA_HOME=<repo>/.cache/jdk17/jdk-17.0.21.1+2/Contents/Home`、
  `GRADLE_USER_HOME=<repo>/.cache/gradle-home`、`ANDROID_USER_HOME=<repo>/.cache/android-home`；
  `./gradlew testDebugUnitTest`（75）/ `assembleDebug`。**构建门控教训**：管道退出码取
  head ⇒ 日志文件 + 显式 if。**NDK r27.0.12077973 + cmake 3.22.1 已装**。
- app `com.pico.quilt.app`（入口 `.platform.LaunchActivity`）；真机 `PB3210MGLC040371B`
  （B3110/PICO Space Pro/PICO OS 6/swan，USB）；force-stop→launch：
  `adb -s <serial> shell am force-stop com.pico.quilt.app` →
  `am start -n com.pico.quilt.app/.platform.LaunchActivity`。
- **双目 marker 重挂（收工严禁删）**：
  `adb -s <serial> shell "run-as com.pico.quilt.app sh -c 'echo 1 > files/demo-stereo.txt'"`。
- **LAN 192.168.3.x**：Mac en0=192.168.3.66、头显 192.168.3.65；host override：
  `adb shell "run-as com.pico.quilt.app sh -c 'echo 192.168.3.66 > files/sender-host.txt'"`。
- sender：`mac2pico/sender/quilt-sender --album-dir ~/Desktop/images --port 47654 --keep-alive`
  （detached；杀前 `pgrep -fl`）。
- 日志：`adb -s <serial> logcat -d -s QuiltFrame:V QuiltController:V *:S`；崩溃 `-b crash`。
- 真机截图必须 `pico-cli capture screenshot --device PB3210MGLC040371B --out evidence/… --replace`
  （**VR 3D 内容不进截图；双目效果以用户头显目视为准**）。
- marker 钩子（run-as 写/删，收工删、`demo-stereo.txt` 除外）：`demo-open-dropdown.txt`、
  `demo-fullspace.txt`、`demo-eye-native.txt`、`frame-light.txt`。
- **官方 markdown 文档**：`/Users/jup33q/Library/PICO/sdk/6.3/agent-vault/spatial/documentation/`。
- SDK 字节码：`/tmp/pico-sdk/`；**真名 API 用 gradle 缓存 AAR javap**（/tmp 下 core jar 被 R8 混淆）。
- 编译坑：`lengthToDp` 返回值是值类（不可 toDouble，用 `dpToLength(1000.dp, Meters)` 反推密度）；
  `StereoImage(SideBySide)` = 每眼全屏呈现（面板单格宽高比）；纹理/材质创建 Main 线程 +
  `toGlobal()`；tile 解码 worker 单线程（`quilt-tile-decode`）+ 代际检查（`tileGeneration`）。