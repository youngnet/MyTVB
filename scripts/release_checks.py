"""本地和 CI 共用的发布检查。只向工作流输出经过校验的版本信息。"""
import hashlib
import json
import os
from pathlib import Path
import re
import sys
from xml.etree import ElementTree


def metadata(root):
    config = (root / "app/build.gradle.kts").read_text(encoding="utf-8")
    changelog = (root / "CHANGELOG.md").read_text(encoding="utf-8")
    version = re.search(r'^\s*versionName\s*=\s*"(\d+\.\d+\.\d+)"\s*$', config, re.M)
    first_heading = next((line for line in changelog.splitlines() if line.startswith("## ")), "")
    heading = re.match(r"^##\s+v(\S+)", first_heading)
    data = json.loads((root / "version.json").read_text(encoding="utf-8"))
    if not version or not heading or version[1] != heading[1] or version[1] != data.get("version"):
        raise ValueError("Gradle、更新日志首条、version.json 版本不一致")
    apk = f"MyTVB-v{version[1]}-release.apk"
    if data.get("apk") != apk:
        raise ValueError(f"期望 APK 名为 {apk}")
    return version[1], apk


def signed_metadata(root, repository=None):
    version, _ = metadata(root)
    data = json.loads((root / ".github/signed-apk.json").read_text(encoding="utf-8"))
    if repository and data.get("repository") != repository:
        raise ValueError("签名包清单与发布仓库不一致")
    if data.get("version") != version:
        raise ValueError("本地签名包与当前版本不一致")
    for key, length in (("source", 40), ("sha256", 64), ("certificate_sha256", 64)):
        if not isinstance(data.get(key), str) or not re.fullmatch(r"[0-9a-f]{%d}" % length, data[key]):
            raise ValueError(f"签名包清单字段无效 {key}")
    return data["source"], data["sha256"], data["certificate_sha256"]


def sha256(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(128 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def write_checksum(apk, name):
    if apk.name != name:
        raise ValueError("APK filename mismatch")
    # Git Bash defaults to a binary-mode star. Always produce the exact Android sidecar format.
    apk.with_name(name + ".sha256").write_bytes(f"{sha256(apk)}  {name}\n".encode("ascii"))


def verify_download(folder, name, local=None):
    apk = folder / name
    if not 1048576 <= apk.stat().st_size <= 1073741824:
        raise ValueError("APK length invalid")
    expected = (folder / (name + ".sha256")).read_text("ascii").rstrip("\r\n")
    digest = sha256(apk)
    if expected != f"{digest}  {name}" or (local and sha256(local) != digest):
        raise ValueError("APK checksum mismatch")


def report():
    suites = [ElementTree.parse(p).getroot() for p in Path("app/build/test-results/testDebugUnitTest").glob("TEST-*.xml")]
    def total(key):
        return sum(int(s.get(key, 0)) for s in suites)
    count = total("tests")
    failed = total("errors") + total("failures")
    skipped = total("skipped")
    print(f"JVM tests — passed {count - failed - skipped}, failed {failed}, skipped {skipped}")
    if count <= skipped or failed:
        sys.exit(1)


if __name__ == "__main__":
    if sys.argv[1:2] == ["checksum"]:
        _, name = metadata(Path.cwd())
        write_checksum(Path(sys.argv[2]), name)
    elif sys.argv[1:2] == ["verify-download"]:
        _, name = metadata(Path.cwd())
        verify_download(Path(sys.argv[2]), name, Path(sys.argv[3]) if len(sys.argv) > 3 and sys.argv[3] else None)
    elif sys.argv[1:] == ["signed-metadata"]:
        print(*signed_metadata(Path.cwd(), os.getenv("GITHUB_REPOSITORY")))
    elif sys.argv[1:] == ["report"]:
        report()
    else:
        version, apk = metadata(Path.cwd())
        if len(sys.argv) > 1:
            remote = json.loads(Path(sys.argv[1]).read_text(encoding="utf-8"))
            if remote.get("version") != version or remote.get("apk") != apk:
                sys.exit("远端版本或 APK 名不匹配")
        print(version, apk)
