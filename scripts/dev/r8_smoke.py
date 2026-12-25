"""R8 뒤 APK 의 시작·연결 스모크(코어 C, M4). 기기 없이, 이름으로 찾는 것들이 축소·난독화 뒤에도 그대로 있는지 본다.

  python -I scripts/dev/r8_smoke.py <app.apk>

검사:
  1. JNI: dex 에 남은 우리(app.potoq) native 메서드마다 우리 so(libpotoq_*.so)에 같은 클래스·이름의 Java_... 기호가 있다.
  2. 네이티브가 이름으로 찾는 클래스(FindClass)와 생성자·메서드(GetMethodID)가 dex 에 같은 이름·서명으로 있다.
  3. 매니페스트의 application·activity·service·receiver·provider 클래스가 dex 에 있다.
  4. Room @Database 마다 <이름>_Impl, WorkManager Worker(이름이 작업 DB 에 저장된다)가 원래 이름으로 있다.
도구: Android SDK build-tools(dexdump, aapt2), LLVM(llvm-nm). 네트워크를 쓰지 않는다.
"""
import os
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
SDK = Path(os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or Path.home() / "AppData/Local/Android/Sdk")


def tool(name: str) -> str:
    found = shutil.which(name)
    if found:
        return found
    for bt in sorted((SDK / "build-tools").glob("*"), reverse=True):
        for cand in (bt / f"{name}.exe", bt / name):
            if cand.is_file():
                return str(cand)
    sys.exit(f"도구가 없습니다: {name}")


def dex_classes(apk: Path, work: Path) -> dict:
    """클래스(`a.b.C`) -> {(메서드 이름, 서명): native 여부}."""
    with zipfile.ZipFile(apk) as z:
        dexes = [n for n in z.namelist() if re.fullmatch(r"classes\d*\.dex", n)]
        for n in dexes:
            z.extract(n, work)
    classes: dict = {}
    dexdump = tool("dexdump")
    for n in dexes:
        out = subprocess.run([dexdump, str(work / n)], capture_output=True, text=True, encoding="utf-8", errors="replace").stdout
        cls, cur = None, None
        for line in out.splitlines():
            s = line.strip()
            m = re.match(r"Class descriptor\s*:\s*'L(.+);'", s)
            if m:
                cls = m.group(1).replace("/", ".")
                classes.setdefault(cls, {})
                cur = None
                continue
            m = re.match(r"name\s*:\s*'(.+)'", s)
            if m:
                cur = [m.group(1), None]
                continue
            m = re.match(r"type\s*:\s*'(.+)'", s)
            if m and cur is not None and cur[1] is None:
                cur[1] = m.group(1)
                continue
            # dexdump 은 메서드마다 name → type → access 순으로 적는다. 필드도 같은 꼴이라 서명이 '(' 로 시작하는 것만 메서드.
            m = re.match(r"access\s*:\s*0x([0-9a-f]+)", s)
            if m and cls and cur is not None and cur[1] is not None:
                if cur[1].startswith("("):
                    classes[cls][(cur[0], cur[1])] = bool(int(m.group(1), 16) & 0x0100)
                cur = None
    return classes


def jni_demangle(symbol: str):
    """Java_a_b_C_m -> ('a.b.C', 'm'). 서명 붙은(__) 기호는 서명을 버린다."""
    body = symbol[len("Java_"):].split("__")[0]
    parts, cur, i = [], "", 0
    while i < len(body):
        c = body[i]
        if c == "_" and i + 1 < len(body) and body[i + 1] == "1":
            cur += "_"; i += 2
        elif c == "_" and i + 1 < len(body) and body[i + 1] == "0":
            cur += chr(int(body[i + 2:i + 6], 16)); i += 6
        elif c == "_":
            parts.append(cur); cur = ""; i += 1
        else:
            cur += c; i += 1
    parts.append(cur)
    return ".".join(parts[:-1]), parts[-1]


def jni_exports(apk: Path, work: Path) -> list:
    nm = shutil.which("llvm-nm") or sys.exit("llvm-nm 이 없습니다(LLVM)")
    out = []
    with zipfile.ZipFile(apk) as z:
        libs = [n for n in z.namelist() if re.match(r"lib/[^/]+/libpotoq_[^/]+\.so$", n)]
        for n in libs:
            z.extract(n, work)
            syms = subprocess.run([nm, "-D", "--defined-only", str(work / n)], capture_output=True, text=True).stdout
            out += [(n, s.split()[-1]) for s in syms.splitlines() if s.split() and s.split()[-1].startswith("Java_")]
    if not libs:
        sys.exit("APK 에 libpotoq_*.so 가 없습니다")
    return out


def native_lookups() -> list:
    """(클래스, 메서드 이름 또는 None, 서명 또는 None) — 네이티브 소스의 FindClass·GetMethodID."""
    found = []
    for src in list((REPO / "core/ml/src/main/cpp").glob("*.cpp")) + list((REPO / "core/ml/src/main/rust/src").glob("*.rs")):
        last = None
        for line in src.read_text(encoding="utf-8").splitlines():
            m = re.search(r'(?:FindClass|find_class)\("(app/potoq/[^"]+)"\)', line)
            if m:
                last = m.group(1).replace("/", ".")
                found.append((last, None, None))
            m = re.search(r'GetMethodID\(\w+, "([^"]+)", "([^"]+)"\)', line)
            if m and last:
                found.append((last, m.group(1), m.group(2)))
    return found


def manifest_classes(apk: Path) -> list:
    out = subprocess.run([tool("aapt2"), "dump", "xmltree", "--file", "AndroidManifest.xml", str(apk)],
                         capture_output=True, text=True, encoding="utf-8", errors="replace").stdout
    pkg = re.search(r'package="([^"]+)"', out)
    names, element = [], None
    for line in out.splitlines():
        m = re.match(r"\s*E: (\S+)", line)
        if m:
            element = m.group(1)
            continue
        m = re.search(r'A: http://schemas.android.com/apk/res/android:name\(0x[0-9a-f]+\)="([^"]+)"', line)
        if m and element in ("application", "activity", "service", "receiver", "provider"):
            n = m.group(1)
            if n.startswith(".") and pkg:
                n = pkg.group(1) + n
            names.append((element, n))
    return names


def kotlin_classes(pattern: str) -> list:
    """소스에서 [pattern] 이 붙은/상속한 클래스의 완전한 이름."""
    out = []
    for f in REPO.glob("**/src/main/kotlin/**/*.kt"):
        if "/build/" in f.as_posix():
            continue
        text = f.read_text(encoding="utf-8")
        if not re.search(pattern, text):
            continue
        pkg = re.search(r"^package\s+([\w.]+)", text, re.M)
        for m in re.finditer(pattern, text):
            out.append(f"{pkg.group(1)}.{m.group('name')}" if pkg else m.group("name"))
    return out


def main() -> int:
    apk = Path(sys.argv[1])
    problems, checked = [], 0
    with tempfile.TemporaryDirectory() as tmp:
        work = Path(tmp)
        classes = dex_classes(apk, work)
        exports = {jni_demangle(sym) for _, sym in jni_exports(apk, work)}
        unused = 0
        for cls, methods in classes.items():
            if not cls.startswith("app.potoq."):
                continue
            for (name, sig), native in methods.items():
                if native:
                    checked += 1
                    if (cls, name) not in exports:
                        problems.append(f"JNI {cls}.{name}{sig}: 남은 native 메서드에 맞는 Java_ 기호가 so 에 없음(이름이 바뀌었나?)")
        # 반대 방향(기호는 있는데 메서드가 없음)은 R8 이 안 쓰는 native 메서드를 지운 것이라 실행에 문제가 없다. 수만 알린다.
        for cls, method in exports:
            if not any(n == method and native for (n, _), native in classes.get(cls, {}).items()):
                unused += 1
        if unused:
            print(f"참고: 안 쓰여 R8 이 지운 native 메서드 {unused}개(so 기호만 남음)")
    for cls, method, sig in native_lookups():
        checked += 1
        if cls not in classes:
            problems.append(f"FindClass {cls}: dex 에 없음(이름이 바뀌었나?)")
        elif method and (method, sig) not in classes[cls]:
            problems.append(f"GetMethodID {cls}.{method}{sig}: dex 에 없음")
    for element, cls in manifest_classes(apk):
        checked += 1
        if cls not in classes:
            problems.append(f"매니페스트 {element} {cls}: dex 에 없음")
    dbs = kotlin_classes(r"@Database\((?:[^()]|\([^()]*\))*\)\s*(?:internal\s+)?abstract\s+class\s+(?P<name>\w+)")
    workers = kotlin_classes(r"class\s+(?P<name>\w+)\s*(?:@\w+\s*)*(?:@Inject\s*)?(?:@AssistedInject\s*)?(?:internal\s+)?(?:constructor\s*)?\([^{]*?\)\s*:\s*(?:CoroutineWorker|Worker|ListenableWorker)\(")
    for name in [d + "_Impl" for d in dbs] + workers:
        checked += 1
        if name not in classes:
            problems.append(f"이름으로 만드는 클래스 {name}: dex 에 없음(Room _Impl·Worker)")
    print(f"{apk.name}: dex 클래스 {len(classes)}, 확인 {checked}건 (Room {len(dbs)}, Worker {len(workers)})")
    for p in problems:
        print("FAIL " + p)
    print("OK" if not problems else f"실패 {len(problems)}건")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
