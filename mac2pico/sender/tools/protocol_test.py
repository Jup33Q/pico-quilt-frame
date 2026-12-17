#!/usr/bin/env python3
"""Loopback protocol test for quilt-sender — no emulator required.

Spawns the sender binary in listener mode on an ephemeral port, acts as the
PICO-side receiver (HELLO → MANIFEST → DATA×N → DONE → sha256 → ACK), and
asserts the sender exits 0 after a verified ACK.

Usage:
  python3 protocol_test.py [path/to/quilt.jpg]

Default sample: ../../m0-web-demo/samples/style-contract_qs7x8a0.56.jpg
"""
import hashlib
import json
import os
import socket
import struct
import subprocess
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
SENDER = os.path.join(HERE, "..", "quilt-sender")
DEFAULT_SAMPLE = os.path.join(
    HERE, "..", "..", "..", "m0-web-demo", "samples", "style-contract_qs7x8a0.56.jpg"
)


def read_frame(conn):
    head = b""
    while len(head) < 4:
        chunk = conn.recv(4 - len(head))
        if not chunk:
            return None
        head += chunk
    (length,) = struct.unpack(">I", head)
    body = b""
    while len(body) < length:
        chunk = conn.recv(length - len(body))
        if not chunk:
            raise IOError("connection closed mid-frame")
        body += chunk
    return body[0], body[1:]


def send_ack(conn, ok, error=None):
    payload = json.dumps({"ok": ok, **({"error": error} if error else {})}).encode()
    length = len(payload) + 1
    conn.sendall(struct.pack(">I", length) + bytes([0x06]) + payload)


def main():
    sample = sys.argv[1] if len(sys.argv) > 1 else DEFAULT_SAMPLE
    if not os.path.isfile(SENDER):
        print(f"FAIL: sender binary not found: {SENDER} (run ./build.sh)")
        return 2
    if not os.path.isfile(sample):
        print(f"FAIL: sample not found: {sample}")
        return 2

    port = 47999
    proc = subprocess.Popen(
        [SENDER, "--file", sample, "--port", str(port)],
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
    )
    try:
        # wait for the listener
        deadline = time.time() + 10
        while time.time() < deadline:
            if proc.poll() is not None:
                print(f"FAIL: sender exited early rc={proc.returncode}\n{proc.stdout.read()}")
                return 1
            try:
                conn = socket.create_connection(("127.0.0.1", port), timeout = 2)
                break
            except OSError:
                time.sleep(0.2)
        else:
            print("FAIL: sender never listened")
            proc.kill()
            return 1

        conn.settimeout(30)
        manifest = None
        received = 0
        sha = hashlib.sha256()
        done_seen = False
        while True:
            frame = read_frame(conn)
            if frame is None:
                print("FAIL: connection closed before DONE")
                return 1
            mtype, payload = frame
            if mtype == 0x01:  # HELLO
                hello = json.loads(payload)
                assert hello.get("protocol") == 1, f"bad protocol: {hello}"
                assert hello.get("sender") == "quilt-sender", f"bad sender: {hello}"
                print(f"  HELLO ok: {hello}")
            elif mtype == 0x02:  # MANIFEST
                manifest = json.loads(payload)
                print(f"  MANIFEST: {manifest['name']} {manifest['cols']}x{manifest['rows']} "
                      f"tile {manifest['tileWidth']}x{manifest['tileHeight']} "
                      f"nMax {manifest['nMax']} bytes {manifest['byteLength']}")
                print(f"  sha256: {manifest['sha256']}")
                assert manifest["viewsOrder"] == "canonical-row-major-bottom-first"
                assert manifest["nMax"] == manifest["cols"] * manifest["rows"] - 1
            elif mtype == 0x03:  # DATA
                received += len(payload)
                sha.update(payload)
            elif mtype == 0x04:  # DONE
                done_seen = True
                break
            elif mtype == 0x05:  # ERROR
                print(f"FAIL: sender ERROR: {payload!r}")
                return 1
            else:
                print(f"FAIL: unexpected frame type 0x{mtype:02x}")
                return 1

        if not done_seen:
            print("FAIL: no DONE")
            return 1
        with open(sample, "rb") as f:
            expected_sha = hashlib.sha256(f.read()).hexdigest()
        actual_sha = sha.hexdigest()
        if actual_sha != manifest["sha256"] or actual_sha != expected_sha:
            print(f"FAIL: sha256 mismatch: stream {actual_sha} manifest {manifest['sha256']} disk {expected_sha}")
            send_ack(conn, False, "sha256 mismatch")
            return 1
        if received != manifest["byteLength"] or received != os.path.getsize(sample):
            print(f"FAIL: byte length mismatch: {received}")
            send_ack(conn, False, "length mismatch")
            return 1

        print(f"  DATA ok: {received} bytes in 256KiB chunks; sha256 verified")
        send_ack(conn, True)
        conn.close()

        rc = proc.wait(timeout=10)
        out = proc.stdout.read()
        if rc != 0:
            print(f"FAIL: sender rc={rc} after ACK\n{out}")
            return 1
        if "ACK received" not in out:
            print(f"FAIL: sender did not report ACK\n{out}")
            return 1
        print("PASS: full protocol loopback (HELLO/MANIFEST/DATA/DONE/ACK + sha256)")
        return 0
    finally:
        if proc.poll() is None:
            proc.kill()


if __name__ == "__main__":
    sys.exit(main())
