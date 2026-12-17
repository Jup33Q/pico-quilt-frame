# 激活提示词（PICO quilt 相框 · 下一阶段：代码项目审查 → 串流预检 → 真机验证）

> 用法：把从「上一阶段…」起到文末整段粘贴给新会话 agent（自包含）。
> Living skills：`skills/pico-quilt-ops.md`（操作/环境 runbook）、
> `skills/pico-quilt-design.md`（设计 runbook）——**开工先读，收工追加会话日志，不删改历史**。
> 历史提示词存档：`ACTIVATION_PROMPT_DESIGNPASS.md`（设计 pass）、`ACTIVATION_PROMPT_M0_WEB.md`。
> **优先级（用户 2026-12-16 21:45 指示）：§2 代码项目审查 → §3 串流连续性预检 → §4 真机验证。**

---

上一阶段（2026-12-16 21:40）已完成：**设计 pass P0 全 + P1 全**（向量图标化、字号层级
title26/name24/row22/meta16、bar+dropdown 440dp 同宽 + 20dp card radius + 1dp 描边、dropdown
缩略图/分隔线/当前行 accent✓/变体 chip/footer 页码+滚动条/loading-empty-error+Retry、HUD 去重
= 440×48 极简 caption + debug 收进 … 菜单、syncing spinner / offline 琥珀态 / 接收 ✓ 反馈、
自动轮播 + interval 持久化、6s idle 自动隐藏/按压+头动唤回、scrollTo 当前项 + 200ms 下拉动画）；
导航逻辑收敛为 `QuiltController.step/pickNextIndex` 纯函数（**56 tests 全绿**，+NavigationTest 5）；
**流式 view change**（用户追加要求）= tile 邻居预取 `prefetchNeighborhood(±1)` + 位图缓存 6→8，
扫掠实测「纹理就绪 − 视角穿越」全为负（中位 −0.45s）、fps 116；几何真相：AttachmentPanel 锚定 =
**中心**，dropdown 终值 440×320 @ (0,0.79,−1.19)。证据 `evidence/design-*` 13 张（PLAN §7-43、
HANDOFF §0.5、两 skill 日志已追加）。quilt_ops bundle 在 web profile 已 active；行配置已写入
`~/.dsh/profiles/web/cordis.patch.yml`（repoRoot/senderBin/adbPath/adbSerial/host=127.0.0.1/
port=47654/appPackage）——**配置只在 DSH runtime 启动 compose 时加载**（set_plugin 重建不重载
patch 层）⇒ pose_set/shot 冒烟留待下一次启动后的会话补做。用户已批准真机验证（M2.2 真机部分
解禁），但**先做 §2 审查 pass**；**上墙/锚点/GLB 真框接入仍门控**。

## 硬边界（不变）

- **VST Mixed 透视背景 = 硬约束**：AndroidManifest `pico.spatial.stage.style=1` 不动；混合架构
  （qb OPAQUE @z0 + qa OpacityControllerComponent @z+0.001）与 M0 语义（ParallaxCore/head 映射）
  只读不碰。
- **M2.2 上墙/锚点/GLB 真框接入仍门控**，未经用户明确指示不开始。
- 改代码后必须 `am force-stop` 再 launch（stale 进程教训）。
- 删除/移动用户文件前先审计（mv 静默覆盖教训）。
- 不破坏已验收交互：name 下拉开关、行点击同步、◁▷ 顺序/随机、shuffle 切换、mode/interval 持久化、
  缓存自动恢复（`last-quilt.txt` + `restoreLast()`）。

## 1. 环境 / 常用命令

- 构建：`cd pico-quilt-frame/mac2pico/app`，设
  `JAVA_HOME=<repo>/.cache/jdk17/jdk-17.0.21.1+2/Contents/Home`、
  `GRADLE_USER_HOME=<repo>/.cache/gradle-home`、`ANDROID_USER_HOME=<repo>/.cache/android-home`
  （repo = pico-quilt-frame checkout），然后 `./gradlew testDebugUnitTest`（56）/ `assembleDebug`。
- quilt_ops 十 op（sender_status/sender_start/sender_stop/app_install/app_restart/pose_set/
  pose_read/shot/album/log_tail）。**配置生效前提 = DSH runtime 重启**；未生效期间 sender_status
  可用、album 需显式 `host=127.0.0.1 port=47654`、sender_start/pose_set/shot 会报 repoRoot 缺失
  ⇒ 用 repo 命令直起 sender：`mac2pico/sender/quilt-sender --album-dir ~/Desktop/images
  --port 47654 --keep-alive`；头姿闭环用 `mac2pico/tools/inject-pose.sh <yaw> <pitch>`。
- 模拟器：`emulator-5554`；**emulator 重启必须 pico-cli 全套 stop+start 才恢复 VST**（沙箱 EPERM
  ⇒ danger-full-access 后台 job）；camera lease 残影会甩 yaw（注入后截图前重读 POSE）；
  `pico-cli emulator input tap` 间歇不可靠（ops skill §4），不据此判 app 回归。
- **真机**：`adb connect <device-ip>:5555` 或 usb；serial 以 `adb devices` 为准。
  **已知缺口（§4 第一件代码事）**：`QuiltController.host` 硬编码 `10.0.2.2`（emulator loopback），
  真机够不到 Mac sender ⇒ 先加 host override（建议 `files/sender-host.txt` 或 intent extra，
  缺省回退 10.0.2.2；纯函数可单测），README/skill 记录。
- 输入/截图：真机触摸用真手势或 `adb shell input tap`（2D attachment panel 是否吃 OS touch 以
  实测记录）；截图 `pico-cli capture screenshot` 或 `adb exec-out screencap -p`。
- 语料：`~/Desktop/images` 15 quilt；注册表 15；sender LIST=15。

## 2. 代码项目审查 pass（优先，用户 21:45 指示）

种子扫描（PLAN §7-44）：main 无 TODO/FIXME/HACK；**零 KDoc 文件** = `Main.kt` / `HomeStage.kt` /
`LaunchActivity.kt` / `SpatialApplication.kt` + 7 个 test 文件（ExampleUnitTest / GoldenVectorsTest /
MirrorTest / VariantRegistryTest / NavigationTest / ProtocolTest / HeadPoseParallaxTest）；
`mac2pico/README.md` 206 行（M1.4 基线，未含设计 pass/预取章节）。

任务顺序：
1. **KDoc/注释完善**：零 KDoc 文件补模块头注释；公共 API（composables、QuiltController ops、
   QuiltThumbnails、QuiltTokens）补 doc comment。项目惯例 = KDoc 块在 imports 之后（勿改惯例）。
   注释写「为什么」而非「是什么」：预取动机、锚定=中心实测、Mixed 硬约束、双 quad 混合 bisect
   结论、marker hook 的测试 affordance 性质。
2. **死代码/命名审计**：DEBUG_FIXED_FU / tileCropFlipV 等调试旋钮补文档或移除；未引用符号清点；
   命名与 PLAN/skill 术语一致（quilt/variant/tile/blend 用词）。
3. **文档完善**：`mac2pico/README.md` 增补设计 pass（token/组件/证据）、tile 预取、quilt_ops、
   host-override 计划章节；`app/`、`sender/`、`tools/` 各补最小 README（用途/构建/入口）；
   AndroidManifest 注释与 stage-style 决策日志互链；两 skill 与 README 互链核对。
4. **产出**：`mac2pico/CODE_REVIEW.md` 审查报告（逐条：发现 → fix/defer → 理由）；审查 pass 代码
   改动**只动注释/文档，不动语义**；回归 `./gradlew testDebugUnitTest` 56 绿；证据/日志入 PLAN §7-45
   与两 skill。
5. **纪律**：若发现必须动逻辑的问题 → 单列条目报告用户裁决，不夹带进审查 pass。

## 3. 串流连续性预检（真机验证前置，用户硬要求）

「串流」= ① VST 透视流（Mixed stage 的相机 feed）；② 设备镜像/投屏会话（PICO Connect / cast，
若在用）。emulator 上曾发生重启后 VST 全黑事故（ops skill 21:40 条目）= 本预检的先例。

1. **基线**：启动 app 前记录设备当前串流/镜像会话状态（投屏客户端连接态或 PC 侧会话日志 +
   一张截图）；无会话时记录「无会话」并以 VST 截图为基线。
2. **启动应用** `com.pico.quilt.app` 后观察 ≥30 s：
   - 透视背景可见且连续：3 个时间点截图，房间画面不黑屏/不冻结/不闪断；
   - 串流/镜像会话不掉线：客户端连接态保持，或 logcat 无 preemption/disconnect 事件；
   - `logcat -s QuiltFrame:V QuiltController:V` 无 camera 抢占 / stage style 错误。
3. **若打断**：记录复现步骤 + logcat 摘录 + 截图，**停在此处向用户报告**，不自行继续真机后续项。
4. 结论与截图入 `evidence/realdevice-stream-precheck.png` + PLAN §7。

## 4. 真机验证任务顺序（审查 pass 完成后）

1. §3 串流连续性预检（通过后才继续）。
2. host override 接线（sender-host.txt / intent extra）+ 单测。
3. 装机 + 启动：VST Mixed 透视、相框渲染（双 quad 混合）、视差五项复验
   （n=27.5/0/55、roll ±3、pitch 不动 n；真机头姿注入方式以实测记录）。
4. 2D 交互真机回归：name 下拉、行点击同步、◁▷、shuffle、… 菜单（Auto-play/interval/Debug HUD）、
   缩略图行、当前行✓/变体 chip；触摸热区 ≥44dp 体感记录。
5. 性能：稳态 fps + TOTAL PSS（960 档区域解码 + 预取 + 缩略图缓存预算；参考 emulator 212 MB）。
6. 证据 `evidence/realdevice-*` 入 evidence/；PLAN §7；两 skill 会话日志；HANDOFF 状态更新。
7. **M2.2 门控停**（上墙/锚点/GLB 真框不批准即停）。

## 5. 纪律

- 每子任务：验证 → 截图存档 → 写 skill 状态快照/会话日志 → PLAN §7 追加。
- 设计验收用 design skill §4 清单（可读性/热区/图标/状态矩阵/token/截图/回归）。
- Living skills 开工先读、收工追加、不删改历史。
- 已知小残留（勿重复踩）：dropdown 首开 scrollTo 偶差数行；syncing spinner/下拉动画瞬态未截证；
  tap E2E 环境性间歇（marker hook `files/demo-open-dropdown.txt` = dropdown/settings/debug 模式
  可采开态截图，收工删 marker）。