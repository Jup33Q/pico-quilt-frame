# SYNC_DESIGN — 串流链接的 quilt 同步机制设计（用户 2026-12-16 21:54 立项）

> 用户原话：「quilt 列表没有连接到电脑，列表的 ip 地址访问有误，需要设计一个 quilt
> 同步的机制，串流下才能访问目录，串流断开后及时释放内存」。
> 状态：**设计完成，实现归下一阶段**（激活提示词 §1；逻辑改动不夹带进审查/预检 pass）。
> 现状真相源：[README.md](README.md) §10–§12、[CODE_REVIEW.md](CODE_REVIEW.md)、PLAN §7-46/47/48。

## 0. 问题陈述（实测证据）

1. **IP 访问有误**：`QuiltController.host` 曾硬编码 `10.0.2.2`（emulator loopback）；
   真机 watchdog 持续 `failed to connect to /10.0.2.2`（PLAN §7-46）。**已修**：
   `files/sender-host.txt` override（§7-47），真机实测 `album probe OK: 15 entries` +
   接收 DepthGenDemo1 `sha256 OK`（§7-48）。残留问题 = 配置不可见 + 无发现层。
2. **断开不释放内存**：sender 掉线后 tile 位图缓存（8 张 ≈52 MB@960 档）+ 纹理
   TextureResource 常驻；真机 960 档附加态 TOTAL PSS ≈344 MB（§7-48 实测）。
3. **无 quilt 时开口纯白**：untextured WHITE quad（真机首启暴露；emulator 因缓存
   恢复从未见到）。与 (2) 同解：释放缓存时隐藏 quad ⇒ 黑 backing = M0 画布语义。

## 1. 「串流」的定义（关键裁决点）

| 候选 | 含义 | 裁决 |
|---|---|---|
| **链接会话**（app⇄sender TCP，watchdog 探测态） | LIST/接收成功 = 活；探测连败 = 断 | **采用**：app 可观测、已实现（watchdog）、与目录访问同一生命周期 |
| OS 镜像/投屏会话（mirrorcast/picostreamassistant） | PICO Connect RemoteDisplay | **不采用为键**：app 无稳定系统 API 读取；且实测 TCP 到 Mac **不依赖**镜像会话（真机 LAN 192.168.31.253 与镜像会话独立；emulator 10.0.2.2 亦无镜像） |

用户体感「串流断开」= 头显与 Mac 的连接中断；在 app 侧的可观测等价物 = 链接会话
断开（watchdog ERROR 持续）。若用户坚持要 OS 镜像会话键（如「镜像断了就释放」），
需 spike 系统 API（cast/mirror 状态查询）——列为可选项，默认不做。

## 2. 机制设计

### 2.1 链接会话状态机（单一真相源）

```
            probe OK                    ≥2 连败（hysteresis）
  ONLINE  ───────────▶  ONLINE      OFFLINE ───────────▶  …（维持）
     │   （album 刷新/接收放行）          │  （释放内存；UI error/retry）
     └──────────────────────────────────┘
            probe OK 且曾 OFFLINE ⇒ 复同步/restore 重建（纹理按需预热）
```

- `probe OK` = `requestAlbumNow()` 成功（watchdog 10 s 周期 / 面板打开 / 进入 stage）。
- 连败计数 ≥2（≈20–35 s，含 15 s connect timeout 一次）⇒ 判定 OFFLINE；单次超时
  （Wi-Fi 抖动）不触发释放。
- OFFLINE 期间**心跳探测继续**（这是恢复检测的唯一路径）；但**数据访问门控**：
  LIST 结果不更新 UI 列表语义（保留 error 态）、`startReceive` 拒绝（现状已拒）。
  即「串流（链接）下才能访问目录」= 目录内容只在 ONLINE 态被消费。

### 2.2 断开释放（「及时释放内存」）

OFFLINE 判定即触发 `QuiltFrameRenderer.releaseTileCache()`：

- recycle 全部 decodedTiles 位图 + close 全部 TextureResource + 清 texLru/decodedTiles/
  tileInFlight（generation++ 使 in-flight 解码作废）；**保留**几何（frame/border/backing）、
  manifest、磁盘缓存（files/quilts/* + last-quilt.txt）——释放的是**内存**，不是恢复路径。
- **qa/qb 隐藏**（isVisible=false）直至首个纹理上传 ⇒ 开口露出黑 backing
  （M0 画布语义），同解纯白问题；首纹理到达（复同步/restore）恢复可见。
- 复同步路径不变：probe OK ⇒ watchdog 复同步 `startReceive(lastRequestedName)` 或
  `restoreLast()`（磁盘在 ⇒ 不依赖网络）⇒ 纹理按需解码 + 预取预热。
- 日志锚点：`link offline → tile cache released (N bitmaps, M tex)` /
  `link online → resync …`；验收读 PSS 落差（预期 −50 MB 级@960 档）。

### 2.3 host 可见性 + 发现层（修「IP 访问有误」的体感）

- **可见性（本阶段做）**：dropdown footer 与 error 态显示生效端点
  `sender 192.168.31.253:47654`（host:port 一行小字）；error 消息已含地址（保留）。
  配错 IP 时用户能一眼看到「在 dial 谁」。
- **发现层（defer，可选 spike）**：sender 侧 mDNS/Bonjour 广告 `_quilt._tcp`，
  app NsdManager 发现 ⇒ 免文件配置。范围外默认不做（文件 override 已覆盖两平台）。

### 2.4 纯函数与测试面

- `LinkPolicy.shouldRelease(consecutiveFailures: Int): Boolean`（= failures ≥ 2）+
  `LinkPolicy.isOnline(probeOk: Boolean, wasOnline: Boolean): LinkState` ⇒ JVM 单测。
- 释放路径设备验收：kill sender ⇒ ≤35 s 内 log + PSS 落差 + 开口黑 backing；
  重启 sender ⇒ 复同步 + 渲染恢复 + 纹理预热（TEX−POSE 负间隔复验法沿用）。

## 3. 验收清单（下一阶段执行）

- [ ] LinkPolicy 单测（连败阈值/状态转换）全绿；总测试数 ≥60。
- [ ] 真机：kill sender → ≤35 s `tile cache released` + PSS 落差 + 开口黑（非白）。
- [ ] 真机：重启 sender → 自动复同步 sha256 OK + 渲染恢复。
- [ ] dropdown/error 显示生效 host:port（截图证据）。
- [ ] emulator 回归无文件 ⇒ host=10.0.2.2 行为零变化；60+ tests 绿。
- [ ] 证据 realdevice-sync-* 入 evidence/；PLAN §7；两 skill 日志。

## 4. 明确不做（门控/边界）

- 上墙/锚点/GLB 真框（M2.2 门控不变）。
- OS 镜像会话键（除非用户明确要求 spike）。
- chunk 续传 / Bonjour（defer）。
- M0 语义只读不变。