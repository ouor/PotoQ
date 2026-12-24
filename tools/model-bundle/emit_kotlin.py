"""manifest.json → :core:download ModelManifest.files 붙여넣기용 Kotlin (ARCHITECTURE 2.8).

    uv run --project tools/model-bundle python -I tools/model-bundle/emit_kotlin.py [--org <github org>]

출력: models/potoq-models-v1.ModelManifest.kt.txt (코어 C 가 ModelManifest.kt 의 files 에 붙인다).
GitHub Releases 에셋 이름 = manifest 의 asset(폴더 구분자 '/' → '__', 끝에 .gz). 태그 models-v1.
"""
from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from potoq_bundle.common import BUNDLE_ID, REPO  # noqa: E402


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--org", default="<org>")
    ap.add_argument("--tag", default="models-v1")
    a = ap.parse_args()
    m = json.loads((REPO / "models" / f"{BUNDLE_ID}.manifest.json").read_text(encoding="utf-8"))
    lines = ["    val files: List<ModelFile> = listOf("]
    for f in m["files"]:
        if "asset" not in f:
            sys.exit("manifest has no gzip assets: run build_bundle.py --gzip")
        url = f"https://github.com/{a.org}/potoq/releases/download/{a.tag}/{f['asset']}"
        lines.append(
            f'        ModelFile("{f["path"]}", {f["size"]:_}L, "{f["sha256"]}", listOf("{url}"), '
            f'Compression.GZIP, {f["compressedSize"]:_}L, "{f["compressedSha256"]}"),'
        )
    lines.append("    )")
    te = m["textEmbed"]
    lines.append(f'    val textEmbed = TokenEmbedParams(u16Scale = {te["u16Scale"]!r}, u16ZeroPoint = {te["u16ZeroPoint"]})')
    lines.append(f'    // total {m["totalSize"]:_} B, compressed {m["totalCompressedSize"]:_} B')
    out = REPO / "models" / f"{BUNDLE_ID}.ModelManifest.kt.txt"
    out.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(out)


if __name__ == "__main__":
    main()
