"""初筛协程内的异常处理。只打印位置，命中项需人工确认，不能自动改写。"""
import re
from pathlib import Path

root = Path("app/src/main/java/com/mytvb")
for name in ("MainActivity", "SettingsFragment", "PlayerActivity", "MarmotLiveActivity"):
    file, = root.rglob(name + ".kt")
    lines = file.read_text(encoding="utf-8").splitlines()
    scopes = []
    for n, line in enumerate(lines):
        code = line.split("//")[0].rstrip()
        if not code:
            continue
        indent = len(code) - len(code.lstrip())
        while scopes and indent <= scopes[-1]:
            scopes.pop()
        if re.search(r"\bsuspend fun\b|\b(launch|async|withContext)\b.*\{", code):
            scopes.append(indent)
        if scopes and re.search(r"\brunCatching\b|\bcatch\s*\(.*:\s*(Exception|Throwable)\b", code):
            if "CancellationException" not in "\n".join(lines[max(n - 2, 0):n + 2]):
                print(f"{file.as_posix()}:{n+1}")
