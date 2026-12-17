# 激活提示词（PICO quilt 相框 · 下一阶段：lkg block API 调查 → 同步机制 → 复验收尾）

> 用法：把从「上一阶段…」起到文末整段粘贴给新会话 agent（自包含）。
> Living skills：`skills/pico-quilt-ops.md`（操作/环境 runbook）、
> `skills/pico-quilt-design.md`（设计 runbook）——**开工先读，收工追加会话日志，不删改历史**。
> 历史提示词存档：`ACTIVATION_PROMPT_REVIEWPASS.md`（审查/预检 pass）、
> `ACTIVATION_PROMPT_DESIGNPASS.md`、`ACTIVATION_PROMPT_M0_WEB.md`。
> **优先级（用户 2026-12-16 22:0x 指示）：§1 lkg block API 调查 + emulator 仿真 →
> §2 同步机制实现（SYNC_DESIGN.md）→ §3 视差增益复验 + 真机复验收尾 → §4 汇报；
> M2.2 仍门控。**

---

上一阶段（2026-12-16 21:5x–22:0x）已完成：**代码审查 pass 全 + 串流预检 PASS +
host override 真机接线实证 + 视差增益调整（代码已改、复验未完成）**：

- **§2 审查 pass**：`mac2pico/CODE_REVIEW.md` 产出（逐条 fix/defer）；KDoc/注释补齐
  （4 零 KDoc 文件模块头 + QuiltUi/QuiltController/Renderer/ParallaxCore 公共 API +
  manifest HARD CONSTRAINT 段）；死代码/命名审计（HomeStage/nMaxOf/album()/release()
  defer 待裁决；DEBUG_FIXED_FU/tileCropFlipV 旋钮文档化）；README 重排（§8 设计 pass/
  §9 预取/§10 真机准备/§11 运行工具/§12 限制/§13 索引）+ app/sender/tools 模块 README；
  回归 56→**60 tests 全绿**（+HostOverrideTest 4）。PLAN §7-45。
- **§3 串流连续性预检 PASS**（真机 PB3210MGLC040371B/B3110）：基线 = 活跃镜像会话
  （RemoteDisplayActivity 前台）；启动 app 44s 三时间点 VST 透视连续、镜像会话不掉线、
  无 camera 抢占/stage 错误/崩溃；用户同期头显 tap 落地（2D 触摸真机可用）。
  证据 `evidence/realdevice-stream-precheck-*`。PLAN §7-46。
- **§4-2/4-3 host override 真机实证**：`files/sender-host.txt`（192.168.31.253 = Mac
  LAN）override 生效 ⇒ 真机 `album probe OK: 15 entries` + 用户点行接收
  DepthGenDemo1 `sha256 OK`（LAN TCP 17 MB）+ 渲染截图 + TOTAL PSS ≈344 MB@960 档。
  证据 `evidence/realdevice-album-*`。PLAN §7-47/48。
- **同步机制设计完成**：`mac2pico/SYNC_DESIGN.md`（用户 21:54 立项：「串流下才能访问
  目录，串流断开后及时释放内存」）——链接会话状态机（watchdog 探测态）、OFFLINE
  ≥2 连败 ⇒ `releaseTileCache()`（recycle 位图/close 纹理/隐藏 qa/qb ⇒ 黑 backing，
  同解纯白开口）、磁盘缓存与恢复路径保留、host 可见性一行 UI、mDNS defer。
  **实现归本阶段 §1**。
- **视差增益（用户 21:54 追加「左右视角差别不明显」）**：`HeadPoseParallax.Config`
  `yawHalfRangeRad` 30°→**18°**；按公式端点实际在 ±yawHalfRange/2（旧 ±15°、新
  ±9°），斜率 1.83→**3.06 views/deg**@7×8（KDoc/README §4.2/测试注释已校正；
  测试符号化引用不受影响）。**代码已改、60 tests 绿、APK 已构建——emulator 注入
  扫掠复验（center/±5°/±9° POSE n + 截图）归本阶段 §3**（PLAN §7-49）。
- **lkg block API 调查立项（用户 22:0x，交本 agent）**：见 §1；线索清单 PLAN §7-50。
- 硬边界不变：VST Mixed 硬约束（manifest style=1 不动）；M0 语义只读；M2.2
  上墙/锚点/GLB 真框门控；改代码后 force-stop 再 launch；删除/移动文件先审计。

## 硬边界（不变）

- **VST Mixed 透视背景 = 硬约束**：`pico.spatial.stage.style=1` 不动；混合架构
  （qb OPAQUE @z0 + qa OpacityControllerComponent @z+0.001）只读不碰。
- **M2.2 上墙/锚点/GLB 真框接入仍门控**，未经用户明确指示不开始。
- 改代码后必须 `am force-stop` 再 launch（stale 进程教训）。
- 删除/移动用户文件前先审计（mv 静默覆盖教训）。
- 不破坏已验收交互：name 下拉开关、行点击同步、◁▷ 顺序/随机、shuffle 切换、
  mode/interval 持久化、缓存自动恢复（`last-quilt.txt` + `restoreLast()`）、
  host override（sender-host.txt）。

## 1. lkg block API 调查 + emulator 仿真（用户 22:0x 硬要求，先做）

问题：① 「lkg 提供的 block API」能否直接用于当前场景（PICO Spatial Kotlin app
quilt 相框）；② **VR 模式下能否直接产生左右视野差值**（per-eye 视角差/立体光场，
关联 HANDOFF §4 读法 (c)：gaze/eye-pose 驱动双眼权重）。

1. **先与用户确认「block API」所指**（本会话 grep 全 lkg 资产未发现字面 block API
   模块）。候选（PLAN §7-50 线索）：ViewWeave Unity SDK（`~/ViewWeaveHDRP` 在位，
   ViewWeave.Bridge.csproj）/ streamquilt（`~/Desktop/StreamQuilt`，Swift+Metal LKG
   实时 quilt）/ LKG Bridge REST API / `@lookingglass/webxr`（looking-glass-webxr-
   skill）/ 其他缩写。skills 参考：viewweave-lkg-unity、streamquilt、
   looking-glass-webxr-skill、webxr-pico-headset、lkg-go-quilt。
2. 判定接入可行性（当前 app = Kotlin/Spatial SDK 单 head-pose 映射；block API 若
   为 Unity/Metal/Web 栈 ⇒ 跨栈集成成本评估）。
3. **emulator 仿真**：按确认结果做最小实验（WebXR 页面经 webxr-pico-headset skill
   上 emulator/真机浏览器，或 app 内 per-eye 偏移 spike）；结论（可行/不可行/条件）
   写入 PLAN §7 与 SYNC_DESIGN 附录。
4. 若结论指向 per-eye 双眼权重 = 改 M0 语义映射 ⇒ **停，报用户裁决**（M0 只读纪律）。

## 2. 同步机制实现（SYNC_DESIGN.md 落地，用户硬要求）

1. `LinkPolicy` 纯函数（连败阈值/状态转换）+ 单测；watchdog 接入 OFFLINE 判定
   （≥2 连败，hysteresis 防单次超时误释）。
2. `QuiltFrameRenderer.releaseTileCache()`：recycle 位图 + close 纹理 + 清 LRU +
   generation++ + **隐藏 qa/qb 至首纹理**（黑 backing = M0 画布；同解纯白开口）；
   磁盘缓存/manifest/last-quilt 保留。
3. OFFLINE→ONLINE：复同步/restoreLast 重建 + 预取预热（TEX−POSE 负间隔复验法）。
4. host 可见性：dropdown footer / error 态一行 `sender <host>:<port>`。
5. 验收（SYNC_DESIGN §3 清单）：kill sender ⇒ ≤35 s 释放日志 + PSS 落差 + 开口黑；
   重启 sender ⇒ 复同步 sha256 OK + 渲染恢复；emulator 无文件行为零变化；
   测试 ≥60 全绿；证据 `evidence/realdevice-sync-*`。

## 3. 视差增益复验 + 真机/模拟器复验收尾

1. **视差增益复验（emulator）**：装新 APK ⇒ 注入扫掠 center/±5°/±9° ⇒ POSE n
   应 ≈27.5/12.2/42.8 与 0/55（旧斜率 1.83 views/deg 端点 ±15°）+ 三截图
   `evidence/parallax-gain-{center,left5,right5}.png` 目视差别加大。
   **inject-pose.sh 闭环过慢（曾被用户中断）**——用开环单步注入 + tag-filtered
   logcat（ops skill 有配方），或 `logcat -c` 后扫掠读 POSE 序列算斜率。
2. 视差五项复验（n=27.5/0/55、roll ±3、pitch 不动 n；真机头姿注入方式以实测记录）。
3. 2D 交互真机回归：name 下拉、行点击同步、◁▷、shuffle、… 菜单、缩略图行、
   当前行✓/chip；触摸热区 ≥44dp 体感（真机用户 tap 已部分落地，补系统化回归）。
4. 性能：稳态 fps + TOTAL PSS（真机 960 档参考 ≈344 MB；释放后落差记录）。
5. 证据 `evidence/realdevice-*` 入 evidence/；PLAN §7；两 skill 会话日志；HANDOFF 更新。

## 4. 汇报与门控

- 汇总报告用户；**M2.2 门控停**（上墙/锚点/GLB 不批准即停）。
- 待用户裁决残留（CODE_REVIEW §4）：HomeStage.kt 删除？nMaxOf/album()/release()
  死代码处置？QuiltReceiver.kt 改名（建议不做）？
- per-eye 双眼权重路线（若 §1 调查指向）= M0 语义改动 ⇒ 用户裁决 + M0 README 日志。

## 5. 环境 / 常用命令

- 构建：`cd pico-quilt-frame/mac2pico/app`，设
  `JAVA_HOME=<repo>/.cache/jdk17/jdk-17.0.21.1+2/Contents/Home`、
  `GRADLE_USER_HOME=<repo>/.cache/gradle-home`、
  `ANDROID_USER_HOME=<repo>/.cache/android-home`，然后
  `./gradlew testDebugUnitTest`（60）/ `assembleDebug`。
- quilt_ops 十 op 配置已生效（cordis.patch.yml 随 runtime 启动加载）；sender 直起：
  `mac2pico/sender/quilt-sender --album-dir ~/Desktop/images --port 47654 --keep-alive`。
- 模拟器 `emulator-5554`；**真机 `PB3210MGLC040371B`**（B3110，USB；serial 以
  `adb devices` 为准）。真机截图**必须** `pico-cli capture screenshot --device <serial>`
  （`adb exec-out screencap` 在真机被拒）；多设备在线时 --device 必传。
- **run-as 写文件引号教训**：`adb shell "run-as <pkg> sh -c '…'"` 外层双引号整串 +
  内层单引号；本地 bash 直接 `run-as pkg sh -c "…"` 会把引号剥掉（命令落到 shell
  user  cwd=/ 执行 ⇒ 报 No such file or directory，2026-12-16 实测）。
- **inject-pose.sh 闭环过慢**（每迭代全量 logcat -d + sleep；3 目标曾超 2 分钟被
  用户中断）——复验优先开环单步注入或 `logcat -c` + 扫掠读序列。
- 头姿闭环注入：`tools/inject-pose.sh <yaw> <pitch>`（真机注入方式待实测记录）；
  camera lease 残影会甩 yaw ⇒ 注入后截图前重读 POSE。
- 语料：`~/Desktop/images` 15 quilt；注册表 15；sender LIST=15。
- **用户可能并行操作头显/镜像会话**：截图撞车（系统 toast、视图切换）属环境因素，
  不据此判 app 回归；关键状态优先 logcat 硬证据。

## 6. 纪律

- 每子任务：验证 → 截图存档 → skill 状态快照/会话日志 → PLAN §7 追加。
- 设计验收用 design skill §4 清单。
- Living skills 开工先读、收工追加、不删改历史。
- 已知小残留：dropdown 首开 scrollTo 偶差数行；syncing/下拉动画瞬态未截证；
  tap E2E 环境性间歇（marker hook `files/demo-open-dropdown.txt` = 开态采证，收工删）。
