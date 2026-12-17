# app — pico-quilt-app（PICO Spatial SDK Kotlin 工程）

PICO 侧 app：接收 Mac sender 推送的 quilt，渲染空间视差相框（水平头向 → 视角 n，
垂直头向 → ±3° roll），VST Mixed 透视背景（`pico.spatial.stage.style=1`，硬约束）。
总览与协议见 [../README.md](../README.md)；设计 runbook = workspace
`skills/pico-quilt-design.md`，操作 runbook = `skills/pico-quilt-ops.md`。

## 构建 / 测试

```bash
cd mac2pico/app
export JAVA_HOME=<repo>/.cache/jdk17/jdk-17.0.21.1+2/Contents/Home
export GRADLE_USER_HOME=<repo>/.cache/gradle-home
export ANDROID_USER_HOME=<repo>/.cache/android-home
./gradlew assembleDebug            # APK：app/app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest        # 56 tests（GoldenVectors/Mirror/Protocol/Navigation/…）
```

装机：`pico-cli app install <apk> --replace`；**改代码后必须 `am force-stop
com.pico.quilt.app` 再 launch**（否则跑旧进程）。

## 源码入口（`app/src/main/java/com/pico/quilt/app/`）

| 路径 | 职责 |
|---|---|
| `platform/SpatialApplication.kt` | bootstrap：`QuiltController.init` 先于 `launch(::mainApp)`（顺序约束见 KDoc） |
| `Main.kt` | 组合根：DefaultStage + PicoTheme + QuiltFrameStage（单 Stage） |
| `content/QuiltFrameStage.kt` | Compose glue：HMD tracking → renderer；tap → 面板；transport bar / dropdown / HUD / 设置面板 |
| `content/QuiltUi.kt` | 设计 token + 向量图标 + 按压组件 + 变体 chip + 缩略图缓存（2D only） |
| `render/QuiltFrameRenderer.kt` | 场景图 + 双 quad 混合 + tile 区域解码管线（worker + LRU + 预取） |
| `render/HeadPoseParallax.kt` | quat → yaw→n / pitch→roll（纯数学，JVM 可测） |
| `core/QuiltCore.kt` / `core/ParallaxCore.kt` | M0.1 语义 1:1 移植（只读真相源 = m0-web-demo JS；golden vectors 回放） |
| `core/VariantRegistry.kt` | quilt-variants.json → M0.1 flips 映射 |
| `net/QuiltReceiver.kt` | TCP client（QuiltTransport）：帧解析 / sha256 / 原子落盘 / ACK / album 探针 |
| `net/QuiltController.kt` | app glue：StateFlow UI/album、watchdog、轮播/导航、变体注册表、持久化 |
| `net/MiniJson.kt` | 零依赖 JSON |

测试在 `app/src/test/`（JVM 单测 56）；`assets/quilt-variants.json` 必须与
`../quilt-variants.json` 字节一致（VariantRegistryTest 断言）。