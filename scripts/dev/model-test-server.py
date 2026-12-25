#!/usr/bin/env python3
"""
로컬 모델 받기 시험 서버 (디버그 빌드 전용, 코어 C).

실제 GitHub Releases 가 생기기 전에 기기에서 받기 경로 전체(UIDT 작업, 이어받기, 해시, 압축 풀기, 설치,
네트워크 기록)를 돌려 본다. 하는 일:
  1. 임의 내용의 시험 묶음(파일 N개, 파일별 gzip)을 임시 폴더에 만든다.
  2. Range/If-Range/ETag 를 지원하는 HTTP 서버를 127.0.0.1:<port> 에 띄운다.
  3. adb reverse tcp:<port> tcp:<port> 로 기기의 127.0.0.1 을 이 서버에 잇는다.
  4. 앱 내부 files/download-test/bundle.json 을 run-as 로 놓는다(디버그 앱이 이 묶음을 받는다).

실패 흉내(--mode):
  normal   정상
  drop     파일마다 첫 요청을 절반쯤에서 끊는다(이어받기 206 확인)
  corrupt  첫 파일의 첫 응답 한 바이트를 바꾼다(해시 불일치 → 1회 재시도 → 성공)
  html     첫 파일을 text/html 로 준다(실패 확인)
  slow     초당 약 2MB 로 천천히(취소·진행 알림 확인)

예:
  python scripts/dev/model-test-server.py --serial s23u:42661 --mode drop
  (앱을 앞에 띄운 뒤) ./scripts/dev/potoq.ps1 download start   (또는 adb shell am broadcast -a app.potoq.debug.DIAG -p com.ouor.potoq.debug --es cmd "'download start'")
  adb -s s23u:42661 logcat -s Potoq/DownloadTest Potoq/Download
끝나면 Ctrl+C: bundle.json 과 adb reverse 를 지운다(설치된 시험 묶음은 앱 데이터에 남는다: 다시 받기 op=redownload 또는 앱 데이터 삭제).
"""
import argparse
import gzip
import hashlib
import http.server
import json
import os
import subprocess
import sys
import tempfile
import threading
import time

PACKAGE = "com.ouor.potoq.debug"
BUNDLE_ID = "potoq-test-bundle"


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def make_bundle(out_dir: str, sizes_mb: list, port: int) -> dict:
    files = []
    for i, size in enumerate(sizes_mb):
        raw = os.urandom(int(size * 1024 * 1024))
        gz = gzip.compress(raw, compresslevel=1)
        name = f"part{i}.bin"
        with open(os.path.join(out_dir, name + ".gz"), "wb") as f:
            f.write(gz)
        files.append({
            "path": f"test/{name}",
            "size": len(raw),
            "sha256": sha256(raw),
            "url": f"http://127.0.0.1:{port}/{name}.gz",
            "compression": "GZIP",
            "compressedSize": len(gz),
            "compressedSha256": sha256(gz),
        })
    return {"bundleId": BUNDLE_ID, "allowedHosts": ["127.0.0.1"], "files": files}


def make_handler(root: str, mode: str):
    first_seen = set()
    lock = threading.Lock()

    class Handler(http.server.BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.1"

        def log_message(self, fmt, *args):
            sys.stderr.write("[server] " + (fmt % args) + f" range={self.headers.get('Range')}\n")

        def do_GET(self):
            name = self.path.lstrip("/").split("?")[0]
            path = os.path.join(root, name)
            if not name.endswith(".gz") or not os.path.isfile(path):
                self.send_error(404)
                return
            with open(path, "rb") as f:
                data = f.read()
            etag = '"' + sha256(data)[:16] + '"'
            with lock:
                first = name not in first_seen
                first_seen.add(name)
            is_first_file = name == "part0.bin.gz"

            if mode == "html" and is_first_file:
                body = b"<html><body>sign in</body></html>"
                self.send_response(200)
                self.send_header("Content-Type", "text/html; charset=utf-8")
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)
                return

            if mode == "corrupt" and is_first_file and first:
                data = bytearray(data)
                data[len(data) // 2] ^= 0xFF
                data = bytes(data)

            start = 0
            rng = self.headers.get("Range")
            if_range = self.headers.get("If-Range")
            if rng and rng.startswith("bytes=") and (if_range is None or if_range == etag):
                start = int(rng[len("bytes="):].split("-")[0])
                if start >= len(data):
                    self.send_response(416)
                    self.send_header("Content-Range", f"bytes */{len(data)}")
                    self.send_header("Content-Length", "0")
                    self.end_headers()
                    return
                self.send_response(206)
                self.send_header("Content-Range", f"bytes {start}-{len(data) - 1}/{len(data)}")
            else:
                self.send_response(200)
            self.send_header("Content-Type", "application/octet-stream")
            self.send_header("ETag", etag)
            self.send_header("Accept-Ranges", "bytes")
            self.send_header("Content-Length", str(len(data) - start))
            self.end_headers()

            body = data[start:]
            cut = len(body) // 2 if (mode == "drop" and first) else None
            chunk = 64 * 1024
            sent = 0
            try:
                while sent < len(body):
                    if cut is not None and sent >= cut:
                        self.connection.shutdown(2)  # 연결을 끊는다(이어받기 시험)
                        return
                    piece = body[sent:sent + chunk]
                    self.wfile.write(piece)
                    sent += len(piece)
                    if mode == "slow":
                        time.sleep(chunk / (2 * 1024 * 1024))
            except (BrokenPipeError, ConnectionResetError):
                pass

    return Handler


def adb(serial: str, *args, check=True):
    return subprocess.run(["adb", "-s", serial, *args], check=check, capture_output=True, text=True)


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--serial", default="s23u:42661")
    p.add_argument("--port", type=int, default=8765)
    p.add_argument("--mode", choices=["normal", "drop", "corrupt", "html", "slow"], default="normal")
    p.add_argument("--sizes", default="24,8,3", help="파일 크기(MB) 쉼표 목록")
    args = p.parse_args()

    root = tempfile.mkdtemp(prefix="potoq-test-bundle-")
    bundle = make_bundle(root, [float(s) for s in args.sizes.split(",")], args.port)
    manifest = os.path.join(root, "bundle.json")
    with open(manifest, "w") as f:
        json.dump(bundle, f)

    tmp = "/data/local/tmp/potoq-bundle.json"
    adb(args.serial, "reverse", f"tcp:{args.port}", f"tcp:{args.port}")
    adb(args.serial, "push", manifest, tmp)
    adb(args.serial, "shell", f"run-as {PACKAGE} sh -c 'mkdir -p files/download-test && cp {tmp} files/download-test/bundle.json' && rm {tmp}")
    total = sum(f["compressedSize"] for f in bundle["files"])
    print(f"bundle {BUNDLE_ID}: {len(bundle['files'])} files, {total / 1e6:.1f} MB compressed, mode={args.mode}")
    print(f"serving {root} on 127.0.0.1:{args.port} (adb reverse set for {args.serial})")

    server = http.server.ThreadingHTTPServer(("127.0.0.1", args.port), make_handler(root, args.mode))
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()
        adb(args.serial, "shell", f"run-as {PACKAGE} rm -rf files/download-test", check=False)
        adb(args.serial, "reverse", "--remove", f"tcp:{args.port}", check=False)
        print("cleaned up bundle.json and adb reverse")


if __name__ == "__main__":
    main()
