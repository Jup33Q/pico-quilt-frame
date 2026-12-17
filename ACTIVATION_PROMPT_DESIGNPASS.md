# 激活提示词（Quilt 视差相框 · 开发启动）

> 用法：把下面整段粘贴给新会话的 agent（或作为 `pico-cli workflow start spatial-app-dev-workflow` 的任务输入）。
> 它自包含全部前提，agent 无需再重新调研。

---

你要在 macOS 上开发一个 PICO Spatial（Kotlin/Compose）VR 相框应用：把 Looking Glass 风格的
多视角 quilt 图渲染为悬浮虚拟相框，用头部 6DoF 位姿驱动 quilt 二维相机位场，产生实时视差。
目标设备双端兼顾：真机 Pico B3110（adb 序列号 `PB3210MGLC040371B`，SpaceOS / Android 16 / SDK 36 / arm64）
与模拟器 `emulator-5554`。

## 必读本机资料（按优先级）

1. `/Users/jup33q/Documents/deepseek-harness/default-workspace/pico-quilt-frame/RESEARCH.md` — 调研结论
2. `/Users/jup33q/Documents/deepseek-harness/default-workspace/pico-quilt-frame/PLAN.md` — 阶段计划与验收标准
3. `~/ViewWeave-v0.1.0/docs/quilt-capture.md`、`quilt-playback.md` — quilt 文件名/几何约定
4. `~/chimera-vocal-synth/native/ChimeraMac/Apps/SpatialInk/QUILT_OVERLAY_PLAN.md` — quilt 规格（56/66/121 视角、整除校验）
5. `~/LKGShaderGraphDemo/Assets/LookingGlass/README.md` — Looking Glass Unity SDK v3.2.8（仅参考）
6. PICO 知识库 6.3：`~/Library/PICO/sdk/6.3/agent-vault/spatial/`（api-reference 与 documentation；可用 `pico-cli knowledge` 命令查询）

## 已验证的 quilt convention（不要重复调研）

- 文件名后缀 `_qs<列>x<行>a<宽高比>`（大小写不敏感），如 `_qs7x8a0.56` = 7 列 × 8 行 = 56 视角。
- 像素尺寸必须整除：4032×8192 → tile 576×1024；6720×13656 → tile 960×1707；tile 宽高比 ≈ 0.56。
- tile 排布为**行主序、自图像左上角**的二维相机位场：列 = 水平机位，行 = 垂直机位；
  目视证据见 `pico-quilt-frame/evidence/quilt_tile_montage.png`。中心视角 col 3、row 介于 3–4。
- 视差方向符号是运行时校准量，做成可翻转设置，不要硬编码。

## 现成素材

`~/Desktop/images` 下 8 张 `_qs7x8a0.56` quilt（清单见 RESEARCH.md §2），作为内置相册。
6720×13656 的 3 张需降采样或 tile 流式加载（RGBA 全尺寸约 367 MB，有内存风险）。

## 工具链

- `pico-cli` 已安装；常用流：`doctor` → `project detect` → `emulator start` → `app install` →
  `app launch` → `log` / `capture screenshot`；多设备时加 `--device`。
- 若 `pico-cli project detect` 报用户 setup 未完成，先运行 `pico-cli setup`。
- 工程蓝本：`/Users/jup33q/Documents/deepseek-harness/default-workspace/demo/`
  （PICO Spatial Kotlin + Compose + spatial BOM，含 ui.tracking 依赖）。
- 头部 6DoF 位姿入口未定，按 PLAN.md Phase 1 验证三候选：
  ① Spatial 容器/viewer transform（用知识库查证）② `com.pico.spatial.tracking.body` 的 HEAD 关节
  ③ 陀螺仪 3DoF 角视差兜底。选定后写回 RESEARCH.md §4。

## 执行要求

1. 严格按 PLAN.md 的 Phase 0 → 4 推进，每阶段结束在真机或模拟器上 `capture screenshot` 留证到 `pico-quilt-frame/evidence/`。
2. QuiltLoader 的解析/整除校验/降采样逻辑要带单元测试（7×8 两种尺寸档全覆盖）。
3. 视差采样 v1 用最近邻 tile + 平滑；v2 再做四邻双线性 UV 混合。
4. 不要修改 `~/chimera-vocal-synth/native/build/SourcePackages/checkouts/` 下的生成依赖；
   不要删除 `~/Desktop/images` 与 `~/ViewWeave-v0.1.0` 的任何文件。
5. 每完成一个 Phase，用一句话向我汇报验收结果；遇到与计划冲突的事实（尤其头部位姿 API），
   先汇报再继续。

开始 Phase 0。