# 开发计划：PICO Space Pro（B3110）Quilt 视差相框

目标：在 PICO 头显（真机 B3110 + 模拟器双端）上运行一个 Spatial Kotlin 应用，把 `_qs7x8a0.56` 等多视角 quilt 图渲染为悬浮虚拟相框；用户头部 6DoF 移动/转动时，相框画面按 quilt 的二维相机位场实时切换/插值视角，产生"透窗看立体画"的视差效果。

前置调研见 [RESEARCH.md](RESEARCH.md)（convention、素材、工具链、API 候选均已核实）。

## 0. 已确认的设计决策（用户拍板）

- 视差驱动：**6DoF 头部位置 + 朝向**（非仅角视差）。
- 目标设备：**真机 B3110 与模拟器兼顾**。
- 内容来源：先用 `~/Desktop/images` 下 8 张现成 quilt；生成管线（AliceLG/ViewWeave）不在本期范围。

### M0 · 网页 Quilt 预览 Demo（2026-12-15 增补，先于 Phase 0）

先在网页端以**独立开发、零框架依赖、零现有代码污染**的方式验证 quilt 网格语义、
头部位姿→视角映射与双线性混合的数学和交互，验证过的纯函数模块（quilt 解析、视差映射）
后续直接移植 Kotlin。规格与启动方式见 [ACTIVATION_PROMPT_M0_WEB.md](ACTIVATION_PROMPT_M0_WEB.md)。

## 1. 总体架构

```
┌─ PICO Spatial Kotlin app（基于 demo/ 模板或 pico-cli project create 新工程）
│   ├─ QuiltLoader        解析文件名 _qs<C>x<R>a<A> / 显式配置；整除校验；
│   │                     单张大纹理上传（或 tile 流式），记录 tile 尺寸与网格
│   ├─ ParallaxSampler    头部位姿 → 连续网格坐标 (u,v)∈[0,C-1]×[0,R-1]；
│   │                     v1 最近邻 tile；v2 四邻 tile 双线性 UV 混合（shader）；
│   │                     轴符号/强度/中性位姿校准为可调参数
│   ├─ HeadPoseProvider   候选① Spatial viewer/camera transform（Phase 1 查证）
│   │                     候选② BodyTracker HEAD 关节；候选③ 陀螺仪 3DoF 兜底
│   ├─ FrameScene         ModelComponent + 平面 mesh 承载画面材质 + 相框边框 mesh；
│   │                     悬浮于用户前方 ~1.5–2m，LookAt 可选
│   ├─ AlbumUI            Spatial UI（Compose）：相册切换、校准按钮、
│   │                     视差强度/翻转设置、当前视角索引调试显示
│   └─ 部署               pico-cli app install / launch / log / capture screenshot
│                         （--device PB3210MGLC040371B 与 emulator-5554 双端）
└─ 内容推送（可选 V2）    复用 PicoPlyDrop 的 grabd HTTP 模式从 Mac 推 quilt 到设备
```

纹理内存策略：4032×8192 RGBA ≈ 132 MB 可接受；6720×13656 RGBA ≈ 367 MB 超限风险 →
加载时按需降采样到 tile 576×1024 档（或 tile 流式上传 + UV 索引），在 QuiltLoader 内做策略开关。

## 2. 阶段划分

### Phase 0 · 环境与工程（半天）
1. `pico-cli setup` 补完用户级 Agent 插件安装；`pico-cli doctor` 通过。
2. 以 `demo/` 为蓝本创建工程 `pico-quilt-frame/app`（或 `pico-cli project create`），
   接入 spatial BOM；确认 `./gradlew assembleDebug` 通过。
3. 双端冒烟：模拟器 + B3110 各 install/launch 一次空应用，`capture screenshot` 留证。

### Phase 1 · Quilt 加载与静态相框（1 天）
1. QuiltLoader：文件名约定解析 + 整除校验 + 降采样策略；单元测试覆盖 7×8 两种尺寸档。
2. FrameScene：相框平面显示 quilt 中心视角（col 3 / row 3.5 取整 col 3, row 3 或 4，可配置）。
3. **验证头部位姿入口**：在 Phase 1 内用最小代码确认候选①/② 哪个在双端可用，
   把结论写回 RESEARCH.md §4；选定 HeadPoseProvider 实现。
4. 验收：真机与模拟器上相框稳定悬浮、中心视角正确、无镜像/翻转错误
   （与 evidence/quilt_tile_montage.png 对照）。

### Phase 2 · 6DoF 视差（1–2 天）
1. ParallaxSampler v1：最近邻 tile 切换 + 一阶低通平滑；轴符号/强度设置项。
2. ParallaxSampler v2：shader 内四邻双线性 UV 混合（Material/ShaderGraph 或自定义 Surface 方案，
   依 Phase 1 查证结果选择 ModelComponent 材质路线或 VideoComponent Surface 路线）。
3. 中性位姿校准：进入应用时记录头部基准位姿，相对偏移驱动 (u,v)。
4. 验收：真机上前后左右移动头部，画面视差连续自然；转头（角视差）同样生效；
   模拟器上以模拟追踪验证逻辑正确性。

### Phase 3 · 相册与体验（1 天）
1. AlbumUI：扫描/内置 quilt 列表（先内置 8 张素材的缩略图）、切换过渡（交叉淡入）。
2. 相框美学：边框 mesh/材质、环境光、悬停高度与距离微调。
3. 性能：单纹理常驻 + 切换时释放；帧率目标 72/90 Hz（模拟器放宽）。

### Phase 4 · 双端验收与交付（半天）
1. 真机 B3110 与模拟器全功能走查；`pico-cli perf trace` 抽查。
2. 文档：README（构建/部署/操作）、convention 说明、已知限制。
3. 更新激活提示词为"验收版"。

## 3. 风险与对策

| 风险 | 对策 |
|---|---|
| 头部 6DoF 位姿 API 入口不确定 | Phase 1 最小验证 + 三候选兜底（viewer transform / HEAD 关节 / 3DoF） |
| 6720×13656 纹理内存 | 降采样到 576×1024 tile 档或 tile 流式；加载器策略开关 |
| 模拟器追踪模拟有限 | 视差正确性以真机为验收基准，模拟器只验逻辑 |
| 视差方向符号反直觉 | 应用内轴翻转设置，不需先验约定 |
| JPG tile 边界接缝 | v2 双线性混合天然弱化；必要时 tile 间 1px bleed |

## 4. 验收标准

- [ ] `pico-cli app launch` 后相框出现于用户前方，中心视角与 quilt 中心 tile 一致。
- [ ] 头部平移/转动产生连续视差（真机），无跳变、无镜像。
- [ ] 8 张素材均可在相册中切换显示。
- [ ] 真机 B3110 与模拟器均可运行；截图留证于 `evidence/`。