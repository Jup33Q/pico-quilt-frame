# 激活提示词（PICO quilt 相框 · 下一阶段候选：per-eye 产品化 / 门控反转 / 木纹 / 眼动语义 —— 优先级待用户定）

> 用法：把从「上一阶段…」起到文末整段粘贴给新会话 agent（自包含）。
> Living skills：`skills/pico-quilt-ops.md`（操作/环境 runbook）、
> `skills/pico-quilt-design.md`（设计 runbook）——**开工先读，收工追加会话日志，不删改历史**。
> 历史提示词存档：`ACTIVATION_PROMPT_LKG.md`、`_REVIEWPASS.md`、`_DESIGNPASS.md`、
> `_M0_WEB.md`、`_SSFIX.md`、`_HMDEYE.md`、`_PEREYE.md`、`_SWITCHFAST.md`、
> `_STALECACHE.md`（=上一版，双目 stale-cache 修补 + 文档体系）。
> 真相源：`mac2pico/CODE_REVIEW.md` §6 = 受保护代码登记处、§7/§8 = 近两相 pass 记录、
> `mac2pico/SHARESPACE_DESIGN.md`、`mac2pico/HMD_EYE_DESIGN.md`（§9 = 上相实证结论）。
> **GitHub**：`https://github.com/Jup33Q/pico-quilt-frame`（公开，代码+文档，MIT +
> THIRD-PARTY-NOTICES；push 需 repo-local git config 代理 127.0.0.1:7890——
> github.com:443 直连超时）。
> **官方文档新通道**：`/Users/jup33q/Library/PICO/sdk/6.3/agent-vault/spatial/documentation/*.md`。
> **优先级（待用户 2026-12-17 15:1x 后裁决）**：候选四项（见 §3+），动手前先确认。

---

上一阶段（2026-12-17 14:3x–15:1x）已完成：

- **§1 双目 stale-cache 修补（受保护代码，用户批准）+ 用户目视确认 ✓**：
  `StereoProbe.invalidateCache()`（清两级缓存 + `cacheEpoch` 世代防在途构建
  回填/回传 stale bitmap；不 recycle——composite 可能仍绑纹理、half 可能在途，
  recycle 会 crash；清引用即达内存目的）+ stage poll effect 顶部重置
  `stereoPair`/`stereoBitmap`。锁结构：两级缓存 + epoch 统一 `cacheLock`。
  StereoCacheTest 2 用例。**视觉语义零改动**（单格宽高比/开口照片纸位置/
  eyeSign/spread=0 钳制全保留）。
- **flips 竞态修复（用户报「视差的左右反了」，受保护 stereo 段）**：stereo poll
  effect（声明在前）抢在 attach effect 更新 `renderer.flips` 之前构建 ⇒ 立体用
  **上一个 quilt 的 flips** 合成；canonical↔reversed180 边界切换 ⇒ 栅格镜像 =
  左右反（logcat 铁证：`stereo v3` 光栅坐标与 variant flips 日志同毫秒差一代）。
  此 bug 早于提速存在（14:42 日志同款），canonical-only 切换不显形。修复 =
  stereo effect 用**自己的 manifest** 派生 flips（`flipsFor`，每 effect 一次，
  poll 循环零 spam）。**用户复确认「现在的视差对了」。**
- **rev 语义终裁（用户 15:1x，推翻 interim 理解）**：reversed180 = **生成端
  补救**——drawthings 视频生成时参考图左右视角放反，倒序拼接是补偿 ⇒ **最终
  quilt 已是 canonical 顺序，rev 标签与 app 渲染无关**（「rev 和不 rev 的渲染
  方式是一样的」）。旧映射 reversed180→flipsBOTH = **二次矫正**（把已正确的
  图弄反 = 用户报「有些图像左右视差受 rev 影响」根因；检测器 56/56 置换 =
  补救痕迹非渲染属性）。修复 = `flipsFor(REVERSED180)` 改 **NONE**（测试同步）；
  mono/stereo 同一 flipsFor 源 ⇒ 一律 canonical。注册表保留作检测记录。
  CODE_REVIEW §9 / PLAN §7-63。待用户头显复确认 4 张 rev180 quilt。
- **mono warm 鬼影修复（用户报「鬼影/上一章残留」）**：`decodedTiles` 只按视图号
  键控、原仅在 buildFrameGeometry（更晚）清 ⇒ `warmCenterTiles` ready 轮询**瞬间
  命中上一 quilt stale 中心格**（铁证：warm 1ms + attach 时 decoded=4608KB=旧
  576 档 tiles vs 新 quilt 960 档）⇒ carry 过重建 ⇒ 新框显旧 quilt 中心格 + 新
  解码被 gen bump 丢 ⇒ 鬼影链。修复 = `prepareQuilt` 内（warm 前）
  `tileGeneration++` + 清 tileInFlight/decodedTiles + 预算 reset（邻居字节重计）。
  **用户复确认鬼影消失。教训：按视图号键控的缓存跨 quilt 常驻 = stale 风险
  （stereo §7-1 / mono warm §8-3 两度踩中）——切换链第一动作必须失效。**
- **quilt 切换提速全项落地（用户采纳「图片切换这块可以采取当前方案」）**：
  - **缓存跳过**：`startReceive` 查 `quiltsDir()/name`+`.json` → 后台 sha256
    （13–34 ms 实测）→ 命中直接 VERIFIED（`cache hit, skipping transfer`）；
    mismatch/异常网络回退。切换 ~3.8 s → **<0.5 s**。
  - **last-tap-wins 队列**：传输期新请求入 `pending` StateFlow（旧守卫直接丢 =
    「快按无响应」根因），当前流 VERIFIED 后单流续传（`drainPending`）。
  - **不闪白**：`warmCenterTiles` 几何重建前解码中心 blend 格（644 ms 真解码；
    attachQuiltAssets carry 过重建，`warmTargets` 键控）。
  - **进度 icon 三态**：`ProgressRing`（accent 弧 = 真实 received/total）+
    `IconQueue`（排队）+ 既有 ✓；Spinner 保留给不定态。
  - **分段计时**：startReceive→CONNECTING→MANIFEST→RECEIVED `+Xms`；attach 链
    分段；`memory:` 行 = 预算用量 + `Debug.getPss()`（**不是 getRuntimeStats()——
    那是 String map，javap 实证**）+ 降级级别 + 窗口三引用。
  - **QuiltMemoryPolicy 接线**（先补 QuiltMemoryPolicyTest 10 用例再接线，用户
    前置要求）：L0 album 引用（setAlbum ← LIST）/ L1 **字节预算 LRU** 取代计数
    LRU（decodedTiles/tileTextures，DECODED 24 MB / TEX 40 MB，`admitDecodedTileLocked`
    /uploadTileTexture 字节淘汰，**不 recycle**——纹理可能仍引用像素）/ L2 邻居
    **预算门控中心格预取**（`prefetchNeighborQuilt`，`neighborTiles` 按 **quilt 名**
    键控——视图号跨 quilt 冲突，绝不并入主缓存；prepareQuilt 消费）/ trim-memory
    降级阶梯（NO_PREFETCH→SHRUNK→RESET，`onDegradeHook`；recover 未接线 = backlog）/
    `step()` 消费 `peekedNextName`（窗口与 shuffle 序列一致）/ `onQuiltVerified`
    窗口更新（restoreLast 也接）。
  - 实测 PSS 144–371 MB 波动正常；87 tests 绿。
- **文档注释体系 pass（§7-2 D1–D6）**：StereoProbe「双落点」过期 / QuiltFrameImmersive
  已删面板描述 / QuiltMemoryPolicy「有测试」谎称（过期注释复发类）/ README demo-stereo
  「收工已删」误标 / Immersive 4 个未用 imports（document 不删）。CODE_REVIEW §7/§8。
- **GitHub 公开**：Jup33Q/pico-quilt-frame（用户裁决：公开 + 仅代码文档，不含
  evidence/samples/m0-web-demo；MIT LICENSE 最宽许可 + THIRD-PARTY-NOTICES：
  **无 LG 源码复制**——M0 数学 = 项目自研 parallax.js/quilt.js 移植，LG 公开文档
  语义；PICO SDK = 专有外部依赖不随仓分发）。两次 commit 已推（cf4503f、76ccf11）。
- **双目门控「默认开」反转**（用户 14:2x 裁决）仍**未落地**（触碰受保护代码，
  动手前确认）。
- 87 tests 绿；marker `demo-stereo.txt` 在位（产品依赖严禁删）；证据
  `evidence/stalecache-switch-verify.log`、`speedup-flipsrace-diagnosis.log`。

---

## 当前任务（交本 agent，§ 顺序执行；**动手前先与用户确认优先级**）

### §1 per-eye 立体产品化（原 SWITCHFAST §2；容器 = Shared Space，用户裁决）

把「StereoImage bitmap 探针」升级为「相框开口本身的 per-eye 立体呈现」，去掉
decode-bound 滞后（探针扫掠中位 ~0.6 s/对）。数据源/映射不变（HMD →
`PerEyeParallax.perEyeViews` → (n_L,n_R)；M0 数学只读）；**必须保留 §1/§7 修复 +
视觉语义**（单格宽高比、开口照片纸位置、eyeSign 深度方向、钳制边缘 spread=0、
stereo 用当前 quilt 自己的 flips）。
1. **必查先行**：Shared Space **移动头** HMD 发射率（静止头 ~0.25 Hz 已测）。
   ≥~10 Hz ⇒ 直接产品化；仍稀疏 ⇒ 停报裁决（Shared 慢更新 + Full Space opt-in
   动态 / 其它数据源）。与 tile 解码管线共用 worker/缓存——提速的预取改动可复用。
2. **调查先行**：`ShaderGraphMaterial` + Camera Index Switch 节点（每眼采样）=
   候选；退路 A = 渲染器 tile 纹理管线（毫秒级上传）+ 开口双 quad 每眼 trick
   （勿回退双 ADD quad）；退路 B = 预解码连续视图段入 halfCache（~90 MB，LRU 裁）。
3. 判据：扫掠刷新 ≤~100 ms/对；开口单格宽高比 + 照片纸位置；深度自然（eyeSign
   不变）；钳制 spread=0。**双目效果用户头显目视（勿只信 log/截图）**。
4. 停报条件：材质两路线均不可行且退路 B 不可接受 ⇒ 停报（含自host XR 会话线）。

### §2 双目门控「默认开」反转（用户 14:2x 裁决，未落地）

marker 门控改**默认开** + 显式禁用 marker（彻底消除「误删 demo-stereo.txt 弄丢
双目」风险）。触碰受保护代码——动手前再确认一次；改动保留全部视觉语义。

### §3 木纹优化 + UV + 深度贴图（用户 backlog）

查 box UV 拉伸（底部单调根因候选；`set*TextureParameter` 带否 offset/scale/repeat
用 gradle 缓存 AAR javap 真名核对）；木纹第二 octave + 端头纹变体；**深度贴图
叠加意图先问用户澄清**（候选 = 木纹 normal 叠加 quilt/环境深度做框沿接触阴影）。

### §4 眼动语义收尾 + 回归 + 文档

immersive Stage 落地驻留选择 + 强度调制（应用层组合，不写进 ParallaxCore/QuiltCore；
Full Space 仅服务此线）；Shared Space 回归；HMD_EYE_DESIGN §9 滚动 / README /
PLAN §7 / 两 skill / HANDOFF 收尾；**QuiltMemoryPolicy.recover() 接线**（压力
消失恢复，现仅降级单向）= 小 backlog；M2.2 门控停；WebXR/自host XR 待裁决。

## 硬边界（不变）

- **M0 语义只读**：`ParallaxCore`/`QuiltCore`/`HeadPoseParallax` 映射数学不动。
- **双目视差代码 = 受保护**（CODE_REVIEW §6 登记：StereoProbe.kt / PerEyeParallax.kt /
  QuiltFrameStage 双目段 + marker `files/demo-stereo.txt` **产品依赖收工严禁删**）。
  需改先停报；改动必须保留视觉语义 + **rev 终裁：reversed180 = 生成端补救，
  最终图已 canonical，app 一律 canonical 渲染（flipsFor(REVERSED180)=NONE），
  严禁二次矫正；mono/stereo 共用同一 flips 映射**。
- **VST 透视背景 = 产品需求**：Shared 内建透视 + `materialbackground=0`；光影不
  破坏真实环境透出。
- 不破坏已验收交互：name 下拉、行点击同步、◁▷、shuffle、mode/interval 持久化、
  缓存恢复（`last-quilt.txt`+`restoreLast()`）、host override（`sender-host.txt`）、
  **切换提速全链（用户已采纳：缓存跳过/队列/进度环/预算 LRU/邻居预取）**。
- sender 协议不擅改；M2.2 门控；WebXR/自host XR 待裁决。
- 改代码后必须 `am force-stop` 再 launch；删/移用户文件前先审计；marker 收工删
  （`demo-stereo.txt` 除外）。
- 用户可能并行操作头显：截图撞车属环境因素，状态以 logcat 为准；**双目/观感需
  用户头显确认（主动请，勿只信截图/log——VR 3D 不进截图）**。
- GitHub push 走 repo-local git config 代理（127.0.0.1:7890，已配置）；仓库公开
  ——**提交前检查无敏感新增**（LAN IP/设备序列号属既有内容；新密钥严禁入仓）。

## 环境 / 常用命令

- repo = `/Users/jup33q/Documents/deepseek-harness/default-workspace/pico-quilt-frame`；
  构建 `cd mac2pico/app`，`JAVA_HOME=<repo>/.cache/jdk17/jdk-17.0.21.1+2/Contents/Home`、
  `GRADLE_USER_HOME=<repo>/.cache/gradle-home`、`ANDROID_USER_HOME=<repo>/.cache/android-home`；
  `./gradlew testDebugUnitTest`（**87**）/ `assembleDebug`。**构建门控教训**：管道
  退出码取 tail/head ⇒ 日志文件 + 显式 if（本会话又踩：`cmd | tail && break` 假成功）。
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
  提速后关键行：`cache hit, skipping transfer` / `queued (last-tap-wins)` /
  `warm centre tiles=ok|timeout` / `quilt attached` / `memory: decoded=…/…KB tex=…
  pss≈…MB degrade=… window=[prev/cur/next]` / `stereo v3 L=… R=…` /
  `stereo cache invalidated` / `neighbour prefetch ok|skipped`。
- 真机截图必须 `pico-cli capture screenshot --device PB3210MGLC040371B --out evidence/… --replace`。
- marker 钩子（run-as 写/删，收工删、`demo-stereo.txt` 除外）：`demo-open-dropdown.txt`、
  `demo-fullspace.txt`、`demo-eye-native.txt`、`frame-light.txt`。
- **官方 markdown 文档**：`/Users/jup33q/Library/PICO/sdk/6.3/agent-vault/spatial/documentation/`。
- SDK 字节码：`/tmp/pico-sdk/`；**真名 API 用 gradle 缓存 AAR javap**（/tmp 下 core jar
  被 R8 混淆）；`Debug.getRuntimeStats()` = String map（非统计对象），进程 PSS 用
  `Debug.getPss()`（KB）。
- 编译坑：`lengthToDp` 返回值是值类（用 `dpToLength(1000.dp, Meters)` 反推密度）；
  `StereoImage(SideBySide)` = 每眼全屏呈现（面板单格宽高比）；纹理/材质创建 Main
  线程 + `toGlobal()`；tile 解码 worker 单线程（`quilt-tile-decode`）+ 代际检查
  （`tileGeneration`）；**视图号键控缓存跨 quilt 必须切换即失效**（两度踩坑）。