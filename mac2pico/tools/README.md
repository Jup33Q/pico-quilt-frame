# tools — 验证与判定脚本

| 脚本 | 用途 | 用法 |
|---|---|---|
| `inject-pose.sh` | 闭环头姿注入（M1.2/M1.3 证据）：读 `QuiltFrame: POSE` 日志 → 算 yaw/pitch 残差 → `pico-cli capture camera move`（相对增量）→ 重读，≤0.8° 收敛（≤3 次重试） | `./inject-pose.sh <targetYawDeg> <targetPitchDeg> [retries]` |
| `detect-variant.py` | quilt 拼接方向判定：源帧 ↔ quilt tile 余弦匹配（24×24 灰度+梯度）+ 4 候选置换（canonical/topfirst/colflip/reversed180）→ 输出 `../quilt-variants.json` | `python3 detect-variant.py [images-root] [out-json]`（需 numpy + Pillow） |

注意：

- `inject-pose.sh` 的相机注入是**相对增量**且有 lease 残影风险（2026-12-16 实测
  零增量注入曾甩 yaw +111°）⇒ 注入后、截图前必须重读 POSE 确认（ops skill §4）。
- `detect-variant.py` 只在有源帧集（`~/Desktop/images/NN`）时可用；无源帧的图
  以 studio sidecar `viewOrderReversed` 为准（../README.md §6）。
- 注册表修改流程：真相源 `../quilt-variants.json` → cp 到
  `../app/app/src/main/assets/`（字节一致）→ `./gradlew testDebugUnitTest` →
  assembleDebug → install（ops skill §2）。