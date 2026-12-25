"""models/potoq-models-v1.dist/SHA256SUMS: 릴리스에 함께 올리는 압축 에셋 해시 목록(2B-17).

    uv run --project tools/model-bundle python -I tools/model-bundle/write_sha256sums.py

내용은 dist 폴더에서 `sha256sum *.gz` 를 이름순(C 바이트 정렬)으로 돌린 출력과 같다: "<sha256>  <이름>\n" (LF).
앱 찾기 기능 화면의 해시(ModelManifest.bundle.source().sha256)는 이 파일의 SHA-256 이므로
`sha256sum SHA256SUMS` 와 같아야 한다(:core:download ReleaseSha256SumsTest 가 확인).
manifest 의 compressedSha256 과 디스크의 .gz 가 다르거나, manifest 에 없는 .gz 가 있으면 멈춘다. 내려받기·올리기 없음.
build_bundle.py --gzip 이 끝에 이것을 부른다.
"""
from __future__ import annotations

import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from potoq_bundle.common import BUNDLE_ID, REPO, sha256  # noqa: E402


def sums_text(entries: list[tuple[str, str]]) -> str:
    """(이름, sha256) → sha256sum 출력. 정렬은 LC_ALL=C 와 같은 UTF-8 바이트 순."""
    return "".join(f"{sha.lower()}  {name}\n" for name, sha in sorted(entries, key=lambda e: e[0].encode("utf-8")))


def write(manifest_path: Path, dist: Path) -> Path:
    m = json.loads(manifest_path.read_text(encoding="utf-8"))
    entries = []
    for f in m["files"]:
        if "asset" not in f:
            sys.exit("manifest has no gzip assets: run build_bundle.py --gzip")
        p = dist / f["asset"]
        if not p.is_file():
            sys.exit(f"missing asset {f['asset']}")
        actual = sha256(p)
        if actual != f["compressedSha256"]:
            sys.exit(f"asset {f['asset']} sha256 {actual} != manifest {f['compressedSha256']}")
        entries.append((f["asset"], actual))
    extra = sorted({p.name for p in dist.glob("*.gz")} - {name for name, _ in entries})
    if extra:
        sys.exit(f"assets not in manifest: {extra}")
    out = dist / "SHA256SUMS"
    out.write_bytes(sums_text(entries).encode("utf-8"))
    return out


def main() -> None:
    out = write(REPO / "models" / f"{BUNDLE_ID}.manifest.json", REPO / "models" / f"{BUNDLE_ID}.dist")
    print(f"{sha256(out)}  {out.name}")


if __name__ == "__main__":
    main()
