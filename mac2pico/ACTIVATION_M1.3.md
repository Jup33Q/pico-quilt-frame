# ACTIVATION — pico-quilt-frame M1.3 续作（新 agent 激活提示词）

把下面整段粘贴给新会话即可开工：

---

你接手 pico-quilt-frame 项目（工作区根：/Users/jup33q/Documents/deepseek-harness/default-workspace/pico-quilt-frame）。
上一会话在 M1.3 开工前暂停，完整交接状态在 `mac2pico/HANDOFF.md`——按顺序读：
① `mac2pico/HANDOFF.md`（权威交接：里程碑状态、环境路径、渲染架构定案、变体真相源、
未决问题、M1.3 任务顺序、纪律）；
② `mac2pico/PLAN.md`（计划 + §3 验收列 + §7 执行日志，范围真相源）；
③ `m0-web-demo/README.md`（M0.1 语义真相源）；
④ 代码：`mac2pico/app/app/src/main/java/com/pico/quilt/app/` 下
`render/QuiltFrameRenderer.kt`、`content/QuiltFrameStage.kt`、`net/QuiltController.kt`、
`net/QuiltReceiver.kt`、`core/ParallaxCore.kt`；`mac2pico/sender/main.swift`。

硬边界（继承，不可越）：M1 只验证于 PICO Emulator；不做 MR 上墙/锚点/真机/Mac GUI
（**2026-12-16 用户修订：VST 透视背景为必需需求**，见约束④；上墙/锚点仍排除）；
Mac 同步必须 Network framework（Swift CLI NWListener/NWConnection TCP）；PICO 端 Kotlin +
PICO Spatial SDK；M2.0 相框必须 Blender headless 参数化（`blender/frame-params.json` 单一真相源）；
M2.2 上墙未经用户明确指示不开始；不修改 M0 语义代码（只读；如需改先更新 M0 README 决策日志
并获用户确认）。

新增用户约束（2026-12-16，已入 PLAN §7-26/27/28）：
- 点击相框 → quilt 选择面板；quilt 源绑定 `~/Desktop/images`（经 sender album 模式 LIST）；
- quilt 视角顺序以 drift-viewer 正序（源帧编号正序）为准；逐图倒序变体已判定于
  `mac2pico/quilt-variants.json`（reversed180 四张含 **style-contract**）；接线后复拍 M1.2 证据；
- 「单目唯一性 + 双眼 FOV 一致」含义未决（HANDOFF §4 三读法）——**第一件事向用户确认**，
  勿自行假设；读法 (c) 涉及改 M0 语义，必须用户决策。
- ④ 背景需要完全透视（2026-12-16）：stage 由 Full(3) 切 **Mixed**（VST 透视背景 + 虚拟实体
  始终渲染；manifest `pico.spatial.stage.style`，数值表核对
  spatial-sdk_spatial-container_manage-stages_declare-a-stage.md）；emulator VST 可用性待实测，
  不提供则记限制；混合架构/backing/IBL 不受影响（HANDOFF §5-8、PLAN §7-31）。

已完成并验证（证据见 HANDOFF §0/§2 与 `mac2pico/evidence/`）：
M1.0（46 tests 全绿、golden vectors ≥296）；M1.1 链路（10.0.2.2、sha256 端到端、回环 PASS）；
M1.2 渲染架构 + 五项注入验收（n=27.5/0/55、roll=0/±3、pitch 不动 n）+ 探针方向复验。

立即下一步（HANDOFF §5 顺序）：
1. 向用户确认 HANDOFF §4 的未决问题；
2. 变体注册表接线（quilt-variants.json → assets → QuiltController → renderer.flips；
   映射 reversed180→Flips.BOTH、colflip→MIRROR_X、topfirst→MIRROR_Y、canonical→NONE）+
   用真实样本复拍 M1.2 全部证据（左/中/右/上/下注入 + 3–5 张截图入 evidence/，旧 m12-* 替换）；
3. M1.3：sender album 端到端测试；app 点击相框（InteractableComponent+CollisionComponent+
   detectTapGestures targetedToEntity）→ AttachmentPanel 列表 → 点击同步；watchdog kill-sender
   重同步；两档样本验收（960×1707 档用 BitmapRegionDecoder 区域解码替换整图解码）；持久化复核；
   背景切 Mixed 透视 + emulator 实测 + 证据；
4. M1.4（README + 协议表 + M0→M1 映射表，含变体表与渲染决策）→ M2.0（重跑
   `brew install --cask blender` 盯到完成 + `gen_frame.py --all` 两组 GLB）→ M2.1（frame 预览接入
   M0 harness + 全量回归 `node test/js/core.test.mjs` 313 断言 / `mix precommit` / evidence 复拍）→
   全量回归汇报。**M2.2 停等用户批准。**

纪律：每里程碑验收→截图存档→进度与偏差写 PLAN.md 验收列与 §7 决策日志；环境命令模板见
HANDOFF §1（JAVA_HOME/GRADLE_USER_HOME/ANDROID_USER_HOME 都在工作区 .cache/ 内；改代码后
`am force-stop` 再 launch；杀 sender 用 `pgrep -fl quilt-sender` 确认 pid；相机注入是相对增量
+ 有漂移，用闭环收敛）。当前会话沙箱为 danger-full-access 免审批。