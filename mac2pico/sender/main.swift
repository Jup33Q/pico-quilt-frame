// quilt-sender — Mac-side quilt pusher for pico-quilt-frame (M1).
// (Compiled as main.swift; see build.sh. Source doc kept in header.)
//
// Transport: Apple Network framework (NWListener / NWConnection, TCP).
// The PICO emulator app dials the Mac (Android-emulator convention: host
// loopback = 10.0.2.2 — verified in M1.1; see mac2pico/README.md).
//
// Wire protocol v1 — every frame: [u32be len][len = 1 type byte + payload]
//   0x00 REQUEST  {"index":k}          app → sender, pick which quilt (optional;
//                                      absent ⇒ sender serves file index 0)
//                  {"list":true}       → sender replies LIST (album mode)
//                  {"name":"X.jpg"}    → sender serves that album file
//   0x01 HELLO    {"protocol":1,"sender":"quilt-sender"}
//   0x02 MANIFEST {"name","cols","rows","tileWidth","tileHeight","aspect",
//                  "nMax","byteLength","sha256","viewsOrder"}
//   0x03 DATA     raw chunk bytes (256 KiB each, last may be shorter)
//   0x04 DONE     {"sent":chunks,"byteLength":N}
//   0x05 ERROR    {"code","msg"}
//   0x06 ACK      {"ok":true} | {"ok":false,"error":msg}   receiver → sender
//                                      after sha256 verification
//   0x07 LIST     {"entries":[{"name","cols","rows","tileWidth","tileHeight",
//                  "byteLength"}]}     sender → app (album scan, M1.3)
//
// Quilt filename/grid semantics are the M0.1 ones (read-only truth source:
// m0-web-demo/quilt_frame/priv/static/assets/js/quilt.js):
//   suffix `_qs<C>x<R>a<A>` (case-insensitive, optional extension), raster is
//   row-major top-left, views are the 1-D sequence n ∈ [0, C*R−1].
//
// Usage:  ./quilt-sender --file <quilt.jpg> [--port 47654] [--host 0.0.0.0]
//                         [--keep-alive] [--connect HOST[:PORT]] [--dry-run]

import Foundation
import Network
import CryptoKit

// MARK: - Protocol constants

let kProtocolVersion = 1
let kViewsOrder = "canonical-row-major-bottom-first"
let kDefaultPort: UInt16 = 47654
let kChunkBytes = 256 * 1024

enum MsgType: UInt8 {
    case request = 0x00
    case hello = 0x01
    case manifest = 0x02
    case data = 0x03
    case done = 0x04
    case error = 0x05
    case ack = 0x06
    case list = 0x07
}

func makeFrame(_ type: MsgType, _ payload: Data) -> Data {
    var frame = Data()
    var len = UInt32(payload.count + 1).bigEndian // type byte + payload
    withUnsafeBytes(of: &len) { frame.append(contentsOf: $0) }
    frame.append(type.rawValue)
    frame.append(payload)
    return frame
}

func jsonPayload(_ obj: [String: Any]) -> Data {
    (try? JSONSerialization.data(withJSONObject: obj, options: [.sortedKeys])) ?? Data("{}".utf8)
}

// MARK: - Quilt file model (M0.1 filename + divisibility semantics)

struct QuiltFile {
    let url: URL
    let name: String
    let data: Data
    let sha256Hex: String
    let cols: Int
    let rows: Int
    let aspect: Double
    let width: Int
    let height: Int
    let tileWidth: Int
    let tileHeight: Int

    var nMax: Int { cols * rows - 1 }

    func manifestJSON() -> [String: Any] {
        [
            "name": name,
            "cols": cols,
            "rows": rows,
            "tileWidth": tileWidth,
            "tileHeight": tileHeight,
            "aspect": aspect,
            "nMax": nMax,
            "byteLength": data.count,
            "sha256": sha256Hex,
            "viewsOrder": kViewsOrder,
        ]
    }
}

/// Same pattern as quilt.js parseQuiltFilename: [0-9] (JS \d is ASCII-only),
/// case-insensitive, suffix searched anywhere, extension optional.
func parseQuiltFilename(_ name: String) -> (cols: Int, rows: Int, aspect: Double)? {
    let pattern = "_qs([0-9]+)x([0-9]+)a([0-9]+(?:\\.[0-9]+)?)(?:\\.[A-Za-z0-9]+)?$"
    guard let re = try? NSRegularExpression(pattern: pattern, options: [.caseInsensitive]) else { return nil }
    let range = NSRange(name.startIndex..., in: name)
    guard let m = re.firstMatch(in: name, options: [], range: range), m.numberOfRanges == 4 else { return nil }
    guard let cRange = Range(m.range(at: 1), in: name),
          let rRange = Range(m.range(at: 2), in: name),
          let aRange = Range(m.range(at: 3), in: name),
          let cols = Int(name[cRange]),
          let rows = Int(name[rRange]),
          let aspect = Double(name[aRange]) else { return nil }
    if cols <= 0 || rows <= 0 { return nil }
    if !aspect.isFinite || aspect <= 0 { return nil }
    return (cols, rows, aspect)
}

/// Minimal JPEG SOF scan for pixel dimensions (samples are JPEG).
func jpegDimensions(_ data: Data) -> (width: Int, height: Int)? {
    let b = [UInt8](data)
    var i = 0
    let n = b.count
    while i + 1 < n {
        if b[i] != 0xFF { i += 1; continue }
        var marker = Int(b[i + 1])
        i += 2
        while marker == 0xFF && i < n { marker = Int(b[i]); i += 1 } // fill bytes
        if marker == 0x01 || (marker >= 0xD0 && marker <= 0xD9) { continue } // standalone
        guard i + 2 <= n else { return nil }
        let segLen = (Int(b[i]) << 8) | Int(b[i + 1])
        if (marker >= 0xC0 && marker <= 0xC3) || (marker >= 0xC5 && marker <= 0xC7) ||
            (marker >= 0xC9 && marker <= 0xCB) || (marker >= 0xCD && marker <= 0xCF) {
            // SOF: precision(1) then height(2) width(2), big endian
            guard i + 7 <= n else { return nil }
            let height = (Int(b[i + 3]) << 8) | Int(b[i + 4])
            let width = (Int(b[i + 5]) << 8) | Int(b[i + 6])
            return (width, height)
        }
        if marker == 0xDA { return nil } // SOS: entropy data follows; no SOF seen
        i += segLen
    }
    return nil
}

/// Minimal PNG IHDR scan.
func pngDimensions(_ data: Data) -> (width: Int, height: Int)? {
    let b = [UInt8](data)
    guard b.count > 24, b[0] == 0x89, b[1] == 0x50, b[2] == 0x4E, b[3] == 0x47 else { return nil }
    let width = (Int(b[16]) << 24) | (Int(b[17]) << 16) | (Int(b[18]) << 8) | Int(b[19])
    let height = (Int(b[20]) << 24) | (Int(b[21]) << 16) | (Int(b[22]) << 8) | Int(b[23])
    return (width, height)
}

func imageDimensions(_ data: Data, name: String) -> (width: Int, height: Int)? {
    if name.lowercased().hasSuffix(".png") { return pngDimensions(data) }
    return jpegDimensions(data) ?? pngDimensions(data)
}

func sha256Hex(_ data: Data) -> String {
    SHA256.hash(data: data).map { String(format: "%02x", $0) }.joined()
}

func loadQuiltFile(_ url: URL) -> QuiltFile? {
    guard let data = try? Data(contentsOf: url) else {
        FileHandle.standardError.write(Data("error: cannot read \(url.path)\n".utf8))
        return nil
    }
    let name = url.lastPathComponent
    guard let grid = parseQuiltFilename(name) else {
        FileHandle.standardError.write(
            Data("error: '\(name)' has no valid _qs<C>x<R>a<A> suffix\n".utf8))
        return nil
    }
    guard let (width, height) = imageDimensions(data, name: name) else {
        FileHandle.standardError.write(Data("error: cannot determine image dimensions of \(name)\n".utf8))
        return nil
    }
    if width % grid.cols != 0 {
        FileHandle.standardError.write(
            Data("error: width \(width) is not divisible by columns \(grid.cols) (need a multiple of \(grid.cols))\n".utf8))
        return nil
    }
    if height % grid.rows != 0 {
        FileHandle.standardError.write(
            Data("error: height \(height) is not divisible by rows \(grid.rows) (need a multiple of \(grid.rows))\n".utf8))
        return nil
    }
    let tileWidth = width / grid.cols
    let tileHeight = height / grid.rows
    // soft aspect warning (quilt.js aspectWarning semantics, tolerance 0.02)
    let actualAspect = Double(tileWidth) / Double(tileHeight)
    let rel = abs(actualAspect - grid.aspect) / grid.aspect
    if rel > 0.02 {
        print(String(format: "warning: filename aspect A=%g differs from real tile aspect %.4f (%.1f%%)",
                     grid.aspect, actualAspect, rel * 100))
    }
    return QuiltFile(
        url: url, name: name, data: data, sha256Hex: sha256Hex(data),
        cols: grid.cols, rows: grid.rows, aspect: grid.aspect,
        width: width, height: height, tileWidth: tileWidth, tileHeight: tileHeight)
}

// MARK: - Frame reader (length-prefixed stream parser)

final class FrameReader {
    private var buffer = Data()

    /// Feed received bytes; return all complete frames.
    func consume(_ chunk: Data) -> [(MsgType, Data)] {
        buffer.append(chunk)
        var out: [(MsgType, Data)] = []
        let base = buffer.startIndex
        while buffer.count >= 4 {
            let lenField = buffer.withUnsafeBytes {
                $0.loadUnaligned(fromByteOffset: 0, as: UInt32.self)
            }.bigEndian
            let len = Int(lenField) // type byte + payload bytes
            if len < 1 { buffer.removeFirst(4); continue } // malformed guard
            if buffer.count < 4 + len { break } // incomplete frame, wait for more
            let typeRaw = buffer[buffer.startIndex + 4]
            let payload = buffer.subdata(in: (buffer.startIndex + 5)..<(buffer.startIndex + 4 + len))
            buffer.removeFirst(4 + len)
            out.append((MsgType(rawValue: typeRaw) ?? .error, payload))
        }
        _ = base
        return out
    }
}

// MARK: - Connection handling

/// Album catalog: quilt files under a source directory (user decision
/// 2026-12-16: the quilt source is bound to ~/Desktop/images). Scanned
/// recursively; entries carry filename grid semantics until served.
final class AlbumCatalog {
    struct Entry {
        let url: URL
        let name: String
        let cols: Int
        let rows: Int
        let byteLength: Int
    }
    let entries: [Entry]
    private var cache: [String: QuiltFile] = [:]

    init(dir: URL) {
        var found: [Entry] = []
        let fm = FileManager.default
        if let en = fm.enumerator(at: dir, includingPropertiesForKeys: [.isRegularFileKey],
                                  options: [.skipsHiddenFiles]) {
            for case let url as URL in en {
                let name = url.lastPathComponent
                if name.hasPrefix(".") { continue }
                guard let grid = parseQuiltFilename(name) else { continue }
                let attrs = try? fm.attributesOfItem(atPath: url.path)
                let bytes = (attrs?[.size] as? Int) ?? 0
                found.append(Entry(url: url, name: name, cols: grid.cols, rows: grid.rows, byteLength: bytes))
            }
        }
        self.entries = found.sorted { $0.name < $1.name }
    }

    /// Load (and cache) a catalog entry as a full QuiltFile (sha256 etc.).
    func loadQuilt(_ name: String) -> QuiltFile? {
        if let hit = cache[name] { return hit }
        guard let e = entries.first(where: { $0.name == name }),
              let q = loadQuiltFile(e.url) else { return nil }
        cache[name] = q
        return q
    }

    func listJSON() -> [String: Any] {
        ["entries": entries.map { e -> [String: Any] in
            // tile dims need pixel dims: cheap 1 MiB header scan, no full read
            var tw = 0; var th = 0
            if let h = FileHandle(forReadingAtPath: e.url.path) {
                let head = try? h.read(upToCount: 1 << 20)
                try? h.close()
                if let head, let (w, hh) = imageDimensions(head, name: e.name) {
                    tw = w / e.cols; th = hh / e.rows
                }
            }
            return [
                "name": e.name, "cols": e.cols, "rows": e.rows,
                "tileWidth": tw, "tileHeight": th, "byteLength": e.byteLength,
            ]
        }]
    }
}

final class TransferSession {
    let file: QuiltFile?
    let conn: NWConnection
    let keepAlive: Bool
    let album: AlbumCatalog?
    private let reader = FrameReader()

    init(file: QuiltFile?, conn: NWConnection, keepAlive: Bool, album: AlbumCatalog? = nil) {
        self.file = file
        self.conn = conn
        self.keepAlive = keepAlive
        self.album = album
    }

    func start() {
        conn.stateUpdateHandler = { [weak self] state in
            guard let self else { return }
            switch state {
            case .ready:
                if self.album != nil {
                    print("[+] client connected (album mode, awaiting REQUEST)")
                } else {
                    self.beginTransfer()
                }
            case .failed(let err):
                print("[-] connection failed: \(err.localizedDescription)")
                self.conn.cancel()
            case .cancelled:
                break
            default:
                break
            }
        }
        self.receiveNext()
        conn.start(queue: .global())
    }

    private func send(_ type: MsgType, _ payload: Data, completion: ((Error?) -> Void)? = nil) {
        let frame = makeFrame(type, payload)
        conn.send(content: frame, completion: .contentProcessed { err in
            if let err {
                print("[-] send failed: \(err.localizedDescription)")
            }
            completion?(err)
        })
    }

    private func beginTransfer() {
        print("[+] client connected: \(String(describing: conn.currentPath?.status))")
        guard let file else { return }
        sendHelloAndManifest(file)
    }

    private func sendHelloAndManifest(_ file: QuiltFile) {
        send(.hello, jsonPayload(["protocol": kProtocolVersion, "sender": "quilt-sender"]))
        let manifest = file.manifestJSON()
        print("[i] MANIFEST \(file.name): cols=\(file.cols) rows=\(file.rows) " +
              "tile=\(file.tileWidth)x\(file.tileHeight) nMax=\(file.nMax) " +
              "bytes=\(file.data.count) sha256=\(file.sha256Hex)")
        send(.manifest, jsonPayload(manifest)) { [weak self] err in
            guard err == nil else { return }
            self?.sendDataChunks(file)
        }
    }

    private func sendDataChunks(_ file: QuiltFile? = nil) {
        let data = (file ?? self.file)?.data ?? Data()
        var offset = 0
        var index = 0
        let total = max(1, (data.count + kChunkBytes - 1) / kChunkBytes)

        func sendNext() {
            guard offset < data.count else {
                send(.done, jsonPayload(["sent": total, "byteLength": data.count])) { err in
                    guard err == nil else { return }
                    print("[i] DONE sent, waiting for ACK…")
                }
                return
            }
            let end = min(offset + kChunkBytes, data.count)
            let chunk = data.subdata(in: offset..<end)
            offset = end
            index += 1
            let progress = Double(index) / Double(total)
            conn.send(content: makeFrame(.data, chunk), completion: .contentProcessed { err in
                if let err {
                    print("[-] send failed: \(err.localizedDescription)")
                    return
                }
                print(String(format: "[i] DATA %d/%d (%.0f%%)", index, total, progress * 100))
                sendNext()
            })
        }
        sendNext()
    }

    private func receiveNext() {
        conn.receive(minimumIncompleteLength: 1, maximumLength: 65536) { data, _, isComplete, error in
            if let error {
                print("[-] receive failed: \(error.localizedDescription)")
                self.conn.cancel()
                return
            }
            if let data, !data.isEmpty {
                for (type, payload) in self.reader.consume(data) {
                    self.handle(type: type, payload: payload)
                }
            }
            if isComplete {
                print("[i] peer closed connection")
                self.conn.cancel()
                return
            }
            self.receiveNext()
        }
    }

    private func handle(type: MsgType, payload: Data) {
        switch type {
        case .ack:
            let obj = (try? JSONSerialization.jsonObject(with: payload)) as? [String: Any]
            let ok = (obj?["ok"] as? Bool) ?? false
            if ok {
                print("[✓] ACK received — receiver verified sha256 (\(file?.sha256Hex ?? "?"))")
                if keepAlive {
                    print("[i] keep-alive: staying up for the next connection (Ctrl-C to stop)")
                    // per-request connections (M1.3): close this one; the
                    // listener accepts the next REQUEST connection.
                    conn.cancel()
                } else {
                    conn.cancel()
                    exit(0)
                }
            } else {
                let err = (obj?["error"] as? String) ?? "unknown"
                print("[-] receiver rejected transfer: \(err)")
                conn.cancel()
                exit(1)
            }
        case .request:
            let obj = (try? JSONSerialization.jsonObject(with: payload)) as? [String: Any]
            if (obj?["list"] as? Bool) == true, let album {
                print("[i] REQUEST list → LIST (\(album.entries.count) entries)")
                send(.list, jsonPayload(album.listJSON())) { [weak self] _ in
                    self?.conn.cancel() // one connection per request (M1.3)
                }
                return
            }
            if let name = obj?["name"] as? String, let album, let quilt = album.loadQuilt(name) {
                print("[i] REQUEST name=\(name)")
                beginTransferFor(quilt)
                return
            }
            let idx = obj?["index"] as? Int ?? -1
            print("[i] REQUEST index=\(idx)")
            if let album, idx >= 0, idx < album.entries.count,
               let quilt = album.loadQuilt(album.entries[idx].name) {
                beginTransferFor(quilt)
            } else if let file {
                beginTransferFor(file)
            } else {
                send(.error, jsonPayload(["code": "no-file", "msg": "no quilt available"]))
                conn.cancel()
            }
        case .error:
            let obj = (try? JSONSerialization.jsonObject(with: payload)) as? [String: Any]
            print("[-] receiver error: \(obj?["msg"] ?? "?")")
            conn.cancel()
        default:
            break
        }
    }

    private func beginTransferFor(_ quilt: QuiltFile) {
        sendHelloAndManifest(quilt)
    }
}

// MARK: - CLI

func fail(_ msg: String) -> Never {
    FileHandle.standardError.write(Data("error: \(msg)\n".utf8))
    exit(1)
}

func main() {
    var filePath: String?
    var albumDir: String?
    var port = kDefaultPort
    var host = "0.0.0.0"
    var keepAlive = false
    var connectSpec: String?
    var dryRun = false

    let args = Array(CommandLine.arguments.dropFirst())
    var i = 0
    while i < args.count {
        switch args[i] {
        case "--file":
            i += 1; guard i < args.count else { fail("--file needs a value") }
            filePath = args[i]
        case "--album-dir":
            i += 1; guard i < args.count else { fail("--album-dir needs a value") }
            albumDir = args[i]
        case "--port":
            i += 1; guard i < args.count, let p = UInt16(args[i]) else { fail("--port needs a number") }
            port = p
        case "--host":
            i += 1; guard i < args.count else { fail("--host needs a value") }
            host = args[i]
        case "--connect":
            i += 1; guard i < args.count else { fail("--connect needs a value") }
            connectSpec = args[i]
        case "--keep-alive":
            keepAlive = true
        case "--dry-run":
            dryRun = true
        case "--help", "-h":
            print("""
            quilt-sender — push a quilt to the PICO app over TCP (Network framework)

            usage: quilt-sender --file <quilt.jpg> [options]
              --file PATH        quilt image with _qs<C>x<R>a<A> filename suffix
              --album-dir DIR    serve every _qs<C>x<R>a<A> image under DIR
                                 (recursive); app picks via REQUEST/LIST (M1.3)
              --port N           listen port (default \(kDefaultPort))
              --host ADDR        bind address (default 0.0.0.0; from the emulator
                                 dial 10.0.2.2 = host loopback)
              --connect HOST[:P] client mode: connect to HOST:PORT instead of listening
              --keep-alive       keep serving after the first ACK (Ctrl-C to stop)
              --dry-run          print manifest + sha256 without sending
            """)
            exit(0)
        default:
            fail("unknown argument \(args[i])")
        }
        i += 1
    }

    guard filePath != nil || albumDir != nil else { fail("missing --file or --album-dir (see --help)") }

    var album: AlbumCatalog? = nil
    var quilt: QuiltFile? = nil
    if let albumDir {
        let expanded = (albumDir as NSString).expandingTildeInPath
        let cat = AlbumCatalog(dir: URL(fileURLWithPath: expanded))
        guard !cat.entries.isEmpty else { fail("no _qs<C>x<R>a<A> images under \(expanded)") }
        album = cat
        print("[i] album dir : \(expanded)")
        for e in cat.entries {
            print("[i]   \(e.name)  (\(e.cols)x\(e.rows), \(e.byteLength) B)")
        }
    } else if let filePath {
        let url = URL(fileURLWithPath: filePath)
        guard let q = loadQuiltFile(url) else { exit(1) }
        quilt = q
        print("[i] file      : \(q.url.path)")
        print("[i] name      : \(q.name)")
        print("[i] grid      : \(q.cols)x\(q.rows) (nMax \(q.nMax), viewsOrder \(kViewsOrder))")
        print("[i] image     : \(q.width)x\(q.height) → tile \(q.tileWidth)x\(q.tileHeight)")
        print("[i] bytes     : \(q.data.count)")
        print("[i] sha256    : \(q.sha256Hex)")
    }

    if dryRun { exit(0) }

    if let spec = connectSpec {
        // client mode (fallback experiment path)
        let parts = spec.split(separator: ":", maxSplits: 1)
        let h = String(parts[0])
        let p = parts.count > 1 ? (UInt16(parts[1]) ?? port) : port
        guard let nwPort = NWEndpoint.Port(rawValue: p) else { fail("bad port \(p)") }
        let conn = NWConnection(host: NWEndpoint.Host(h), port: nwPort, using: .tcp)
        print("[i] client mode: connecting to \(h):\(p)…")
        let session = TransferSession(file: quilt, conn: conn, keepAlive: false, album: album)
        session.start()
        RunLoop.main.run()
        return
    }

    // listener mode (primary path per mac2pico/PLAN.md §2)
    guard let nwPort = NWEndpoint.Port(rawValue: port) else { fail("bad port \(port)") }
    let params = NWParameters.tcp
    params.allowLocalEndpointReuse = true
    // 0.0.0.0 = wildcard: leave requiredLocalEndpoint unset (the default).
    if host != "0.0.0.0" {
        params.requiredLocalEndpoint = NWEndpoint.hostPort(host: NWEndpoint.Host(host), port: nwPort)
    }
    let listener: NWListener
    do {
        listener = try NWListener(using: params, on: nwPort)
    } catch {
        fail("cannot create NWListener on \(host):\(port): \(error)")
    }
    listener.newConnectionHandler = { conn in
        let session = TransferSession(file: quilt, conn: conn, keepAlive: keepAlive, album: album)
        session.start()
    }
    listener.stateUpdateHandler = { state in
        switch state {
        case .ready:
            print("[i] listening on \(host):\(port) — from the PICO emulator dial 10.0.2.2:\(port)")
            print("[i] waiting for the app to connect… (Ctrl-C to stop)")
        case .failed(let err):
            fail("listener failed: \(err.localizedDescription)")
        case .cancelled:
            break
        default:
            break
        }
    }
    listener.start(queue: .global())
    RunLoop.main.run()
}

main()
