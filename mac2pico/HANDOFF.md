# HANDOFF — pico-quilt-frame M1.3 开工前暂停（2026-12-16 16:20）

> 本文件是会话暂停时的**权威交接状态**。新 agent 接手先读本文件，再按
> `mac2pico/PLAN.md`（含 §3 验收列 + §7 执行日志）→ `m0-web-demo/README.md` →
> 关键代码的顺序读真相源。激活提示词见 `mac2pico/ACTIVATION_M1.3.md`。
> 硬边界与纪律不变：**M2.2 上墙未经用户明确指示不开始**；M0 语义代码只读。
> 边界修订（用户 2026-12-16）：M1 原「全虚拟 Stage、不做 VST」作废——**背景完全透视
> （VST Mixed）为必需需求**（PLAN §7-31 / 本文件 §5-8）；上墙/锚点/遮挡/真机仍排除。

## 0. 里程碑状态

| 里程碑 | 状态 | 证据/备注 |
|---|---|---|
| M1.0 | ✅ | 46 tests 全绿；golden vectors ≥296 断言回放 |
| M1.1 | ✅ | 10.0.2.2 实测通；sha256 端到端一致；Swift sender 回环 PASS |
| M1.2 | ✅（证据已按变体复拍） | 渲染架构定案（见 §2）；五项注入验收全中（n=27.5/0/55、roll=0/±3、pitch 不动 n）；**2026-12-16 变体接线后五项证据已复拍**（style-contract reversed180(BOTH)，见 PLAN §7-33） |
| M1.3 | ✅（2026-12-16 16:40 验收） | 变体注册表接线 + M1.2 证据复拍；sender album 端到端（8 条 LIST）；点击相框→面板→同步全链路（quilt-tap 碰撞体 + detectTapGestures + AttachmentPanel）；watchdog kill-sender 复同步 PASS；BitmapRegionDecoder 区域解码（960 档 PSS 206 MB）；持久化复核；**背景 Mixed VST 透视实测成功**（style 3→1，emulator 提供 VST）。证据 m13-*（PLAN §7-34）；51 tests 全绿 |
| M1.4 | ✅（2026-12-16 16:44） | `mac2pico/README.md`：运行说明 + 协议表 + M0→M1 映射表（含变体表与渲染决策 5 条）+ 验收对照 + 已知限制 + 决策日志索引（PLAN §3 M1.4 验收列） |
| M2.0 | ✅（2026-12-16 16:47） | Blender 4.5.18 LTS（dmg → `.cache/blender/`，brew 权限卡死弃用）；`gen_frame.py --all` 两组 GLB（bbox 断言 ✓、136/90 与 200/170 顶点面）+ 预览入 evidence（PLAN §7-36） |
| M2.1 | ✅（2026-12-16 16:50） | frame-params.json 符号链接 + `drawFramePreview` 边框/standoff 预览；语义零改动；313 断言 + mix precommit 全绿；`m0-web-demo/evidence/09-frame-preview-border.png`（PLAN §7-37） |
| M2.2 | ⛔ 门控 | 未经用户明确指示不开始 |

### 0.5 设计 pass 状态（2026-12-16 21:40，设计 pass 会话收工）

- **P0 全 + P1 全完成**（图标化/字号层级/440dp 同宽统一/dropdown 缩略图+chip+当前行✓/HUD 去重+
  debug 开关/syncing+offline 状态/轮播+间隔/自动隐藏/scrollTo+200ms 动画/footer 页码+滚动条/
  … 设置面板）；导航逻辑收敛为纯函数（**56 tests 全绿**，+NavigationTest 5）。
- **流式 view change**（用户 21:26 追加）：tile 邻居预取（prefetchNeighborhood ±1 + 缓存 6→8）
  消除头动解码滞后；扫掠实测纹理先于视角穿越就绪（中位 −0.45s），fps 116。
- **硬约束保持**：VST Mixed 透视背景未动（manifest/混合架构零改动；emulator 全套重启后截图
  复核房间可见）；M0 语义只读未碰。
- **环境教训**（详见 ops skill 同日条目）：emulator 须 pico-cli 全套 stop+start 才恢复 VST；
  camera lease 残影会甩 yaw；tap E2E 间歇不可靠 ⇒ 开态证据用 `files/demo-open-dropdown.txt`
  marker hook（dropdown/settings/debug）；quilt_ops 在本 profile 缺 repoRoot/senderBin 配置
  （bundle 安装待用户批准，次线）。
- 证据：`evidence/design-*` 13 张（PLAN §7-43）；skill 日志已追加（design/ops）。
- 残留：scrollTo 首开偶差数行；syncing/下拉动画瞬态未截证；M2.2 仍门控。
- **下一阶段优先级（用户 21:45）**：代码项目审查 pass（注释/KDoc/文档，PLAN §7-44，产出
  CODE_REVIEW.md，只动注释不动语义）→ 串流连续性预检 → 真机验证（已批准，M2.2 上墙/锚点/GLB
  仍门控）。激活提示词 `pico-quilt-frame/ACTIVATION_PROMPT.md`。

## 1. 环境（全部实测可用）

- **JDK 17**：`<repo>/.cache/jdk17/jdk-17.0.21.1+2/Contents/Home`（brew 两条路线都失败过，别再试）
- **构建模板**：
  ```bash
  cd <repo>/mac2pico/app
  export JAVA_HOME=<repo>/.cache/jdk17/jdk-17.0.21.1+2/Contents/Home
  export GRADLE_USER_HOME=<repo>/.cache/gradle-home
  export ANDROID_USER_HOME=<repo>/.cache/android-home
  ./gradlew assembleDebug          # 或 testDebugUnitTest
  ```
- **Swift sender**：`mac2pico/sender/`，`./build.sh`（必须 Xcode 工具链，build.sh 已处理）。
  **pid 管理教训**：`kill <pid>` 要用 `pgrep -fl quilt-sender` 确认实际进程（曾杀错 pid 导致
  旧 sender 占端口、新 sender "Address already in use" 退出、app 连到旧内容）；
  重启 sender 后确认 `/tmp/sender-*.log` 无 bind 错误。
- **模拟器/app**：`pico-cli emulator start`（暂停时在跑）；`pico-cli app install … --replace`；
  `pico-cli app launch com.pico.quilt.app`；**改代码后必须 `am force-stop` 再 launch**（否则跑旧进程）。
- **头向注入**：`pico-cli capture camera move --horizontal <deg> [--vertical <deg>]`，
  **增量相对当前姿态**（非绝对）；emulator 相机有闲置漂移且注入后 settling 不确定 ⇒
  用**闭环**：读 logcat POSE 行当前 yaw/pitch → 算差值注入 → 重读收敛（≤4 次重试）。
  截图 `pico-cli capture screenshot --out X --replace`。
- **面板交互测试**：`pico-cli emulator input tap --source controller --hand right --x N --y N`（归一化坐标）。
- **会话沙箱**：danger-full-access 免审批。
- **运行中状态**：sender = style-contract 真实样本 `--keep-alive` :47654；app 装着 **RC3** 构建
  （裁剪纹理 + OpacityControllerComponent 混合；**无变体接线**）。

## 2. 渲染架构定案（M1.2 bisect 结论，勿回退）

- **混合**：qb = OPAQUE 材质 @z0（不透明 pass）；qa = OPAQUE 材质 +
  `OpacityControllerComponent(1−fu)` @z+0.001（半透明 pass far-to-near）⇒
  pixel=(1−fu)·c(i0)+fu·c(i1)。`BlendingMode.TRANSPARENT`+`setOpacity` 在 emulator
  **静默丢失透明贡献**（bisect-5/6 证明），禁用；`OpacityControllerComponent` 是文档路径
  （bisect-9 绿backing+红qb+蓝qa@0.5→洋红紫 证明双 quad 正确混合）。
- **tile 机制**：**逐视角裁剪纹理** + 引擎原生 `createPlane`（UV 0..1）。
  RawMesh UV0 路径采样区域不可预测（探针 n=0 显示 TR 象限且标记翻转、n=3 又不同）且 SDK
  文档无 UV 原点约定 ⇒ 已删除 `QuiltTileMesh.kt`。裁剪数学 = `ParallaxCore.viewNumberToRaster`
  （M0.1 canonical 含 flips）→ `Bitmap`/`BitmapRegionDecoder` 区域 → `TextureResource` +
  LRU(6)。`tileCropFlipV` 校准旗标保留未启用（探针证明平面 UV 正立）。
- **线程**：`prepareQuilt`（IO 解码）/ `attachQuiltAssets`（Main 建几何）/
  `ensureTileTexture`（Main、LRU）；SDK 纹理/材质创建必须 Main。
- **探针**：`mac2pico/tools/` 外无探针生成脚本——探针图生成命令见 §7-2026-12-16 日志（2×2 象限单色 +
  左上白三角/右下黑点）；n=0 应显示 BL 象限标记正立、n=3 应显示 TR 象限标记正立。

## 3. 视角顺序真相源（用户决策 2026-12-16）

- **拼接顺序以 drift-viewer 工具正序结果为准**（= `~/Desktop/images/NN` 源帧编号 0..55 正序）；
  images 中部分图拼接时开了倒序。
- 逐图判定已做：`mac2pico/tools/detect-variant.py`（源帧 ↔ quilt tile 余弦匹配 + 4 候选置换，
  8/8 exact=56/56、margin 0.48）→ `mac2pico/quilt-variants.json`：
  - canonical：`到末帧之间-s804198892`(04)、`到末帧之间-s3635941963`(05)、
    `single-continuous-shot-same-s1057302219`(06)、`第一人称竞速座舱视角-s3413350426`(02)
  - **reversed180**：`到末帧之间-s221918974`(03)、**`style-contract`(10)**、
    `十八条礁鱼保持原位-s4183097022`(11)、`这是一个多层立体剪纸场景-s2275588334`(01)
- 变体 → app flips 映射：canonical→`Flips.NONE`；reversed180→`Flips.BOTH`(flipX+flipY)；
  colflip→`MIRROR_X`；topfirst→`MIRROR_Y`（后两者当前语料未出现，注册表代码需覆盖）。
- **2026-12-16 更新**：注册表扩至 **12 条**——桌面 .hop 批次 4 张新 quilt
  （christmas_depth / colored-pencil / dreamy-shadertoy / steampunk-anime）按 studio
  sidecar `viewOrderReversed: false` 判 canonical 入表（用户指示；无源帧集可跑
  detect-variant）。真相源与 app asset 副本同步；51 tests 全绿；sender LIST=12 实测。
  后续（用户指示）：DepthGenDemo1.jpg 补尾缀入表（13 条）；桌面三个 quilt 名解压文件夹
  清理（steampunk 重复件删、唯一 Spatial-Drawing.json 救援；subject_gs/(1) 唯一 quilt 救援
  入 images、"(1)" 改名 subject_gs-2）⇒ 注册表 **15 条**、LIST=15（PLAN §7-38/39）。
- **接线未做**：变体注册表（assets json → controller → `renderer.flips`）是 M1.3 第一项任务；
  接线后**复拍 M1.2 全部证据**（style-contract 是 reversed180，现有 m12-* 截图为旧方向）。

## 4. 未决问题（✅ 已裁决 2026-12-16 16:23：用户选读法 (a)——验证 + 文档化即可，不改 M0 语义；详见 PLAN §7-32。以下三读法保留存档）

**「单目视角下看到的图像需要保持唯一性，不能有其他视角下的图像混入，双眼各自看到的画面
需要通过 fov 等方法计算的结果一致」** —— 三种可能读法，实现差异巨大：
- (a) 每眼内容状态一致 + 开口内仅出现意图视角（裁剪纹理架构已天然满足：整数 n 单视角唯一、
  分数 n 仅 i0/i1 两邻混合、无第三视角混入）→ 只需验证 + 文档化；
- (b) 双眼投影几何符合 FOV 计算（相框角尺寸/位置与 1.2m 处 0.72m 宽的投影一致）→ 需引擎 FOV
  数据做几何校验（emulator 单截图只能做近似）；
- (c) n 由** gaze/FOV 中心**（而非 head yaw）计算，且双眼按各自 eye pose 分配视角权重
  （真 lenticular 立体语义）→ **改 M0 语义映射 = 违反 M0 只读纪律，必须用户明确决策并更新
  M0 README 决策日志后才能动**。
当前实现 = (a) 满足 + n 由 head yaw（M0.1 语义）+ 双眼共享同一 head pose（内容状态天然一致）。

## 5. M1.3 任务顺序（建议）

1. 向用户确认 §4；
2. 变体注册表接线 + 复拍 M1.2 证据（真实样本 style-contract，reversed180）；
3. sender album 模式端到端：`--album-dir ~/Desktop/images --keep-alive` 起 sender →
   app `requestAlbum()` 得 8 条 → `startReceive(name)` 同步指定 quilt；
4. app 面板 UX（用户要求）：**点击相框 → quilt 选择面板**；源绑定 ~/Desktop/images（经 sender LIST）；
   交互 API：`InteractableComponent`+`CollisionComponent`（box shape 覆盖开口）+
   `detectTapGestures(context, targetedToEntity = TargetEntity.any { it.name == "quilt-tap" })`
   （包 `com.pico.spatial.ui.foundation.gesture`）；面板 = 第二个 `AttachmentPanel`（列表行
   clickable → `startReceive(name)` + 关面板）；emulator 用 `pico-cli emulator input tap` 测；
5. watchdog 重同步：周期 `requestAlbum()` ping；失败 → phase=ERROR → 自动
   `startReceive(lastRequestedName)`（kill sender 重启后复同步 = M1.3 验收项）；
6. 两档样本验收：960×1707 档改 **BitmapRegionDecoder 区域解码**（整图 367MB 超纹理上限/OOM，
   区域解码只取当前 tile ≈6.5MB；替换 `prepareQuilt` 的整图 `decodeFile`）；
7. 持久化复核（files/quilts/<name>.json 已有）；验收 → evidence → PLAN §7。
8. **背景完全透视（用户约束④，2026-12-16）**：AndroidManifest `pico.spatial.stage.style`
   由 3=Full 切到 **Mixed**（VST 透视背景 + 虚拟实体始终渲染；数值-名称对应表核对
   `spatial-sdk_spatial-container_manage-stages_declare-a-stage.md`；Progressive immersion=0
   不渲染虚拟实体，不符需求）。影响面：混合架构不受影响（qb OPAQUE，开口不透视穿底；
   backing 仅混合底垫）；UnlitMaterial 不受 IBL 影响；**emulator 是否提供 VST 画面待实测**
   （不提供则记限制 + 截图记录可得状态）。验收：透视背景截图入 evidence + §7 日志。

然后 M1.4（README/映射表）→ M2.0（Blender）→ M2.1（回归 313 断言 + mix precommit + evidence）→
全量回归汇报；**M2.2 停**。

## 6. 纪律（不变）

- 每里程碑：验收 → 截图存档 `mac2pico/evidence/` → 进度+偏差写 PLAN.md 验收列与 §7 决策日志；
- M0 语义改动：先更新 M0 README 决策日志 + 用户确认，再动代码；
- 编译期踩坑备忘：KDoc 里不能出现 `*/`；org.json 20240303；HMD 类在 `com.pico.spatial.tracking.hmd`；
  AttachmentPanel 是 builder 成员函数；`Entity` 无 `parent` 属性；`Socket().use{}` 内含
  non-local return 会推断失败（改 try/finally 显式 socket）。

## 7. 2026-12-17 per-eye 相框光影阶段收工交接（覆盖 §0 里程碑状态）

- **已完成并真机实证**：D1 双模式容器（openStage Allowed / FULL_SPACE / closeStage 往返 /
  VST Mixed 透视 / Shared 窗口共存）；HMD Full Space ~80 Hz；眼动权限链（manifest +
  运行时 + 4 s GRANTED → SUPPORTED ~80 Hz 合成 gaze）；native per-eye spike 裁决（in-process
  不可得，rc −8；产品路线 P1）；P1 per-eye 映射（PerEyeParallax，eyeSign=+1 用户目视实证）；
  S1 探针 v3 动态 (n_L,n_R) + 开口位置单格宽高比面板；§2 PBR 木框 + 合成光回退（Shared 无
  room IBL 实证）。75 tests 绿。PLAN §7-57…61；HMD_EYE_DESIGN §9；README §14/15。
- **用户未闭环目视项（下相先收）**：① 探针尺寸/位置最终确认（单格比 + 开口位置已改，待看）；
  ② 扫掠刷新仍慢（decode-bound ~0.6 s 中位）⇒ per-eye 材质产品化（ShaderGraph Camera Index
  Switch over tile 纹理管线）= 代码重写项；③ 木纹优化 + UV 检查 + 深度贴图叠加（backlog）。
- **裁决项（停报已报）**：native per-eye 自host XR 会话路线（与 Spatial SDK 会话共存风险）
  是否立项；否则 P1 + 合成 gaze 语义（驻留/强度）为眼动终态。
- **环境增量**：NDK r27 + cmake 3.22.1 已装（sdkmanager）；LAN 192.168.3.x（Mac .66 /
  头显 .65）；marker 钩子已删（收工纪律）；`lengthToDp` 值类坑见 ops skill。
- **门控不变**：M2.2 上墙/GLB/锚点；per-eye WebXR 独立线待指示。
