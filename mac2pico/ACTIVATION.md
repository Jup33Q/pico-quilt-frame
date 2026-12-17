# mac2pico（M1 + 上墙前 M2.0/M2.1）激活提示词

> 把下面整段粘贴给新会话/agent 即可开工。执行中一切范围争议以 [PLAN.md](PLAN.md) 为准
> （含 §6「上墙前阶段」）。上墙（M2.2）是门控阶段：未经用户明确指示不开始。

---

你接手 pico-quilt-frame 项目：M1（mac2pico）——Mac 端用 Network framework 把 quilt 同步给
PICO 端 Kotlin（PICO Spatial SDK）应用，并在 PICO Emulator 上验证「水平头向 → 视角编号 n 视差、
垂直头向 → ±3° roll」的挂画相框；M1 完成后继续**上墙前**的两个阶段：M2.0 用 Blender 设计
参数化相框、M2.1 复跑 web 端模拟回归。上墙（M2.2，MR/VST/锚点/真机）是门控阶段——
**未经用户明确指示不开始**。

工作区根：`/Users/jup33q/Documents/deepseek-harness/default-workspace/pico-quilt-frame`

先按顺序读（不要跳）：
1. `mac2pico/PLAN.md` —— 计划、里程碑、验收、风险、边界；**§6 为上墙前阶段**（范围真相源）
2. `m0-web-demo/README.md` —— M0.1 语义真相源（一维视角编号 n、动态 nMax = cols*rows−1、
   两邻混合、roll ±3°、flipX/flipY、测试钩子）
3. `m0-web-demo/quilt_frame/priv/static/assets/js/quilt.js` 与 `parallax.js` —— 待移植的纯函数核心

硬边界：
- M1 只验证于 **PICO Emulator**（`pico-cli emulator start / app install / app launch / log /
  capture screenshot / emulator input / files push`）。M1 不做 MR 上墙 / 透视 / 锚点（全虚拟 Stage），
  不做真机，不做 Mac GUI。
- Mac 端同步必须用 **Network framework**（Swift CLI：NWListener/NWConnection TCP）；
  PICO 端必须 Kotlin + PICO Spatial SDK。
- M2.0 相框必须 **Blender headless 脚本参数化生成**（`blender --background --python`），
  参数单一真相源 `blender/frame-params.json`（PICO 端 / web 端 / Blender 三处复用）；
  **不手工建模**，改参数只重跑脚本。
- M2.2 上墙门控：未经用户明确指示，不开始任何上墙工作。
- 不修改 M0 语义代码（只读）；M2.1 给 harness 加相框预览属于**新增**功能，如需改核心语义，
  先更新 M0 README 决策日志再动代码。

执行顺序（按 PLAN.md 里程碑推进，每个里程碑交付其验收证据后再进入下一个）：
- **M1.0** 装 JDK 17；Kotlin 核心移植（QuiltCore/ParallaxCore，与 parallax.js 签名 1:1）；
  golden vectors 从 JS 核心导出、Kotlin 单测回放全绿
- **M1.1** Swift sender（HELLO/MANIFEST/DATA/DONE + sha256）+ Kotlin receiver；
  emulator 网络链路打通（先实测 10.0.2.2，不通走 files push fallback 并记录）
- **M1.2** 全虚拟 Stage 相框渲染 + 头向视差（yaw→n、pitch→roll、纵向不动 n）；
  `pico-cli emulator input` 注入头向做确定性验证 + 截图入 `mac2pico/evidence/`
- **M1.3** 相册 / 断线重连 / 持久化
- **M1.4** `mac2pico/README.md` + 证据收尾 + M0→M1 语义映射表
- **M2.0** `brew install --cask blender`（前置，大包）；`blender/gen_frame.py` 参数化相框
  （外框 W/H、边宽、截面型、框深、mat、standoff、挂点、观看中心高度）→ `assets/frame.glb`；
  两组参数（60×80 / 100×140 cm）各产出 GLB 且与 schema 一致 + 预览截图
- **M2.1** 相框参数接入 M0 harness 做边框/standoff 轻量预览；全量回归
  （node 313 断言 + mix precommit + evidence 复拍）确认语义无漂移；新截图入 `m0-web-demo/evidence/`
- **停**：M2.2 上墙等用户明确批准。

环境备注（2026-12-15 实测）：pico-cli 1.0.0 + emulator 6.3.0 + Android SDK 35 已就绪；
Swift 6.4.4（CLT）可编 Network framework；**本机无 JDK、无 gradle、无 Blender**
（M1.0 装 JDK 17、gradle 用 wrapper；M2.0 用 brew cask 装 Blender）；Spatial SDK BOM
`com.pico.spatial:bom`（文档基线 6.2.8，用 `pico-cli project compat` 对 emulator 版本核对后锁定）。
沙箱若限制写 home 目录，gradle/maven/blender cache 指到工作区内（沿用 M0 `.cache/` 思路）。

纪律：每个里程碑结束跑对应验收、截图存档、把进度与偏差写进 PLAN.md 验收列与决策日志；
全部完成后做全量回归（JS 313 断言、mix precommit、gradle test、emulator 截图链、web 回归）并汇报。