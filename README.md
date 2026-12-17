# pico-quilt-frame

PICO 空间头显（Shared Space）上的**透镜光栅 quilt 相框**：Mac sender 经 LAN TCP 同步
quilt 图像 → app 区域解码逐视角 tile 渲染 → 头姿视差（M0 数学移植）+ per-eye 双目视差。

## 结构

| 目录 | 内容 |
|---|---|
| `mac2pico/` | **PICO app**（Kotlin / PICO Spatial SDK 6.3.4）+ Mac sender + 全部设计/审查文档（入口 [mac2pico/README.md](mac2pico/README.md)） |
| `ACTIVATION_PROMPT_*.md` | 各阶段工作交接提示词存档（历史会话上下文） |
| `PLAN.md` / `RESEARCH.md` | 总计划与决策日志（§7 编号）/ 前期调研 |

## License

[MIT](LICENSE)（最宽泛的宽松许可，用户 2026-12-17 裁决）。涉及 Looking Glass
生态的衍生关系与 PICO SDK 等第三方条款见 [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md)
——本仓库**未复制任何 Looking Glass 源代码**；如后续引入异许可代码须单独登记。

## Quilt 示例（Looking Glass Blocks）

本项目 quilt = 透镜光栅条栅图，文件名尾缀 `_qs<C>x<R>a<A>`（如 `_qs7x8a0.56` =
7 列 × 8 行 = 56 个视角，A≈单 tile 宽高比），光栅自左上角行主序。示例 block：

- <https://blocks.glass/yingyi_gao/ba73bd3c-1478-4bfc-a3a7-adad4a550548>

> blocks.glass 主站在部分网络不可直连；图像的下载/部署交给使用者自己的 agent 完成，
> 拿到 `_qs…` 后缀的 quilt 图后放入 sender 的 `--album-dir` 即可同步进 app。

## 快速开始（详见 [mac2pico/README.md](mac2pico/README.md)）

```sh
# app（JDK 17 + Android SDK，NDK r27 用于 native 眼动 spike）
cd mac2pico/app && ./gradlew assembleDebug   # 测试: ./gradlew testDebugUnitTest

# Mac sender（Xcode 工具链）
cd mac2pico/sender && ./build.sh
./quilt-sender --album-dir <quilt 图目录> --port 47654 --keep-alive
```
