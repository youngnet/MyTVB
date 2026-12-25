"""本地和 CI 共用的发布检查。只向工作流输出经过校验的版本信息。"""
import json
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
    if sys.argv[1:] == ["report"]:
        report()
    else:
        version, apk = metadata(Path.cwd())
        if len(sys.argv) > 1:
            remote = json.loads(Path(sys.argv[1]).read_text(encoding="utf-8"))
            if remote.get("version") != version or remote.get("apk") != apk:
                sys.exit("远端版本或 APK 名不匹配")
        print(version, apk)
