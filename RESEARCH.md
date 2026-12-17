# 调研报告：Looking Glass Quilt 资源与 PICO 视差相框开发前提

日期：2026-12-15 · 调研人：lead agent

## 1. 本机 Looking Glass / Quilt 文档与工具清单

| 资源 | 路径 | 价值 |
|---|---|---|
| ViewWeave v0.1.0（非官方 Unity Quilt SDK） | `~/ViewWeave-v0.1.0` | 最完整的 quilt 文档：`docs/quilt-capture.md`、`quilt-authoring.md`、`quilt-playback.md`、`quilt-video-export.md`；定义文件名约定 `name_qs{列}x{行}a{宽高比}.png` + JSON sidecar（相机矩阵/视角数/几何）；明确"以左下原点 tile 坐标读取、保持 tile 朝向" |
| Looking Glass Unity SDK v3.2.8 + 现成素材 | `~/LKGShaderGraphDemo/Assets/LookingGlass` | 官方插件；`Assets/Scenes/` 下有 `quilt_11x11.jpg`、`quilt_11x11_full.jpg`、多张 `quilt_*_rgb.png` + 配套 `quilt_*_depth.png`（带深度）；`Examples/DemoResources/iOSTestQuilt_qs11x6a0.56.png` 为标准命名样例 |
| AliceLG（Blender 插件，用户 fork，Blender 5.2 版） | `~/AliceLG` | "场景/照片 → quilt" 生成管线：单张 quilt 图或 quilt 动画、光场视口、配 Looking Glass Bridge 2.6.3 |
| SpatialInk Quilt Underlay 方案 | `~/chimera-vocal-synth/native/ChimeraMac/Apps/SpatialInk/QUILT_OVERLAY_PLAN.md` | quilt 规格权威参考：支持 56 (7×8)、66 (11×6)、121 (11×11)；`_qs<列>x<行>` 大小写不敏感检测；尺寸必须整除（例：6720×13656 = 7×8，tile 960×1707）；配套 `QuiltUnderlayModel.swift`、`QuiltCompositeShaders.metal`、StreamQuilt 依赖 |
| drift-viewer（quilt-maker，React/Vite） | `~/Documents/kimi/tasks/2026-09-06/12-58-30-3913a38a/drift-viewer` | quilt 合成工具：上传带编号帧图 → 按列数拼网格导出（COL_OPTIONS: auto/5/8/10/11/12）；另有帧序列播放器（场景 01 跑车漂移 / 02 山地车速降，各 121 帧）。**无 MCP 接口**（src 与 package.json 均无 mcp 代码，scripts 仅 dev/build/lint/preview），skill 文档在 `~/.config/opencode/skills/drift-viewer/SKILL.md` |
| lkg_blocks_viewer | `~/lkg_blocks_viewer` | Elixir/Phoenix 的 LG blocks 网页浏览器（参考） |
| PicoPlyDrop | `~/PicoPlyDrop` | 现成"Mac → PICO Spatial Kotlin 应用"传输架构（grabd + pico-receiver/grabviewer + webxr-viewer，V1 HTTP 协议文档），可复用为相框内容推送通道 |

DSH 技能目录中**没有** Looking Glass/Quilt 专用 skill；PICO 知识库（6.3）中也没有 quilt/light field 内容（parallax 仅出现在 UI 文档）。quilt 知识以上表本机文档为准。

## 2. 内容素材：`~/Desktop/images` 下的 quilt

递归搜索带 quilt 标志性后缀 `_qs*` 的文件，共 **8 张**，全部为 `_qs7x8a0.56`（7 列 × 8 行 = 56 视角，布局宽高比 0.56）：

```
style-contract_qs7x8a0.56.jpg                                  4032×8192
十八条礁鱼保持原位-s4183097022_qs7x8a0.56.jpg                    4032×8192
第一人称竞速座舱视角-s3413350426_qs7x8a0.56.jpg                  4032×8192
这是一个多层立体剪纸场景-s2275588334_qs7x8a0.56.jpg               4032×8192
03/到末帧之间-s221918974_qs7x8a0.56.jpg                         6720×13656
04/到末帧之间-s804198892_qs7x8a0.56.jpg                         6720×13656
05/到末帧之间-s3635941963_qs7x8a0.56.jpg                        6720×13656
06/single-continuous-shot-same-s1057302219_qs7x8a0.56.jpg      4032×8192
```

尺寸校验：4032/7=576、8192/8=1024 → tile 576×1024，宽高比 0.5625≈0.56 ✓；
6720/7=960、13656/8=1707 → tile 960×1707，宽高比 0.5624≈0.56 ✓（与 SpatialInk 文档示例完全一致）。
其余 620 个文件为编号源帧 PNG（子目录 01–11，文件名含生成 prompt 与 `-s<id>` 编号），可用于重新合成。

## 3. 拼接 convention 验证（drift-viewer 无 MCP，改用切片蒙太奇目视）

drift-viewer 不可 MCP 访问，故用 Pillow 将 `style-contract_qs7x8a0.56.jpg` 切为 7×8 tile 并生成带索引蒙太奇：
`evidence/quilt_tile_montage.png`（行主序 r0c0#0 → r7c6#55，左上原点）、`evidence/quilt_row4_strip.png`（第 4 行横切条）。

目视结论（水墨山水场景）：

- **网格语义为二维相机位场**：同一行内相邻列之间画面水平平移（列 = 水平机位），同一列内相邻行之间画面垂直平移（行 = 垂直机位），56 视角平滑覆盖相机运动范围，无跳变。
- **索引顺序**：行主序（row-major），从图像左上角开始（与常规图片光栅一致）。ViewWeave 侧"左下原点"指的是其内部 tile 坐标读取约定，与文件名网格描述不冲突；应用层以"文件名列×行 + 行主序切片"为准，并在渲染时做坐标翻转适配。
- **中心视角**：7 列中心为 col 3；8 行中心介于 row 3 与 row 4 之间（偶数行无精确中心视角，与 ViewWeave 中心视图取 `(views-1)/2` 的处理一致）。
- **视差方向符号**（哪边列对应相机左/右）：蒙太奇可见水平/垂直位移存在但方向符号属运行时校准量，做成应用内可翻转设置即可，不需要先验固定。

### 3.1 源帧编号 00–55 与 tile 映射实测（2026-12-15 增补）

子目录 03–06 各含 56 张编号源帧（0–55，与 quilt 的 `-s<id>` 后缀同 id，帧尺寸与 tile 精确一致：
03/04/05 为 960×1707，06 为 576×1024），即 quilt 的源视角序列。用"颜色+边缘"特征做模板匹配，
对 6 种候选索引→tile 假设计算平均余弦相似度：

| 目录 | 胜出假设 | 平均相似度 | 次优假设 | 含义 |
|---|---|---|---|---|
| 03 | 行主序、左上原点、列反转（H1） | 0.9999 | 0.9179 | = H2 旋转 180° |
| 04 | 行主序、左下原点、正序（H2） | 1.0000 | 0.918 | 规范约定 |
| 05 | H2 | 1.0000 | 0.858 | 规范约定 |
| 06 | H2 | 0.9998 | 0.807 | 规范约定 |

结论：

- **规范约定 = 左下原点、行主序、列左→右**（view n → bl_row = n//7, bl_col = n%7），
  与 ViewWeave 文档"PNG 以左下原点 tile 坐标读取"一致；4 个目录中 3 个符合。
- **dir 03 是其 180° 旋转变体**（生成/导出差异），次优假设相似度 ≤0.92，映射唯一可靠。
- 目视证据：`evidence/quilt_00-55_placement.png`（左 dir06 规范、右 dir03 变体，tile 上贴 00–55 编号）。
- **对应用的影响**：行/列两轴都是有效视差轴，180° 旋转变体等价于两轴同时反号——
  Phase 2 的"轴翻转/强度"设置即可覆盖全部已见变体；无需（也无法仅凭文件名）先验方向。
  若将来应用内附带源帧序列，可用同款模板匹配做自动朝向检测。

## 4. PICO 开发环境事实

- 真机：Pico **B3110**（codename `swan`，SpaceOS，Android 16 / SDK 36 / arm64），adb 序列号 `PB3210MGLC040371B`；模拟器 `emulator-5554`（`pico_spaceos_emulator_arm64`）在运行。双设备兼顾为用户确认目标。
- 工具链：`pico-cli` 已安装（`~/.npm-global/bin/pico-cli`），`dsh-pico-cli` 插件在本会话生效；知识库 6.3（spatial + unity）已装；workflow 包：`spatial-app-dev-workflow@4.0.0`、`spatial-codegen-workflow@3.0.0`、`spatial-3d-generation`、`spatial-editor-workflow`、`performance-workflow`。注意 `pico-cli setup` 的 Agent 插件用户级安装未完成（`project detect` 提示），开发前需补。
- 模板：workspace `demo/` 为 PICO Spatial Kotlin 工程（Compose + `spatial.bom`：core、ui.platform/foundation/design/sense/tracking），arm64、minSdk 35。
- 可用 API（知识库 6.3 api-reference 核实）：
  - ECS：`ModelComponent` + `MeshResource` + Material（相框画面载体）；`VideoComponent`（外部 Surface、支持立体视差设置）；`SceneCaptureComponent`（渲到 RenderTexture）；`LookAtComponent`（VIEWER 朝向）；`AnchorComponent`（相机锚定）。
  - 追踪：`com.pico.spatial.tracking.body`（含 HEAD 关节，世界坐标头部位置）；`tracking.hand/controller/eye/motion`。
  - 头部逐帧位姿的"viewer/camera transform"显式 API 在知识库中未直接命中 → 列为 Phase 1 验证项，候选：① Spatial 容器/viewer transform（用 graphify 知识库或 `pico-cli knowledge` 查证）；② BodyTracker HEAD 关节；③ 3DoF 陀螺仪角视差兜底。

## 5. 结论

- 内容、约定、工具链、设备四要素齐备，可以开工。
- quilt convention 已验证：`_qs7x8a0.56` = 7 列 × 8 行二维相机位场，tile 整除校验通过；
  源帧 00–55 实测映射为**左下原点行主序**（规范），dir 03 型 180° 旋转变体由轴翻转设置覆盖（§3.1）。
- 唯一待运行期验证项：头部 6DoF 位姿 API 的具体入口（三个候选已列）。