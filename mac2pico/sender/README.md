# sender — quilt-sender（Mac 侧 Swift CLI）

Apple **Network framework**（NWListener/NWConnection，TCP）把 quilt 整图 +
manifest 推给 PICO 侧 app。协议表（0x00–0x07）见 [../README.md §3](../README.md)；
`main.swift` 头部注释 = wire format 真相副本。

## 构建

```bash
cd mac2pico/sender && ./build.sh    # 必须 Xcode.app 内置工具链（build.sh 已处理；
                                    # CLT swiftc 与 CLT SDK 版本不匹配，勿改）
```

产物 `./quilt-sender`（arm64）。

## 运行

```bash
./quilt-sender --album-dir ~/Desktop/images --port 47654 --keep-alive   # album 模式（主路径）
./quilt-sender --file <quilt.jpg> --port 47654 --keep-alive             # legacy 单文件模式
# 工具：--dry-run / --connect HOST[:PORT]；tools/protocol_test.py = Python 模拟接收端回环
```

## 运维注意

- **pid 管理**：杀之前 `pgrep -fl quilt-sender` 取 pid 逐个 kill（曾杀错 pid 占端口，
  新 sender "Address already in use" 退出、app 连到旧内容）；重启后确认日志无 bind 错误。
- emulator → Mac = `10.0.2.2`（Android 模拟器惯例，M1.1 实测）；Mac 侧探针用
  `127.0.0.1`。真机不可达 10.0.2.2（host override 计划见 ../README.md §10-2）。
- album 扫描递归匹配 `_qs<C>x<R>a<A>`（case-insensitive、扩展名可选、整除校验
  复刻 M0 `quilt.js`）；变体判定工具 = `../tools/detect-variant.py`。