"""Ajudante de teste: lê a tela do emulador e toca em elementos pelo texto."""
import re
import subprocess
import sys
import time


def dump() -> str:
    subprocess.run(["adb", "shell", "uiautomator", "dump", "/sdcard/ui.xml"], capture_output=True)
    return subprocess.run(["adb", "shell", "cat", "/sdcard/ui.xml"], capture_output=True, text=True).stdout


def texts():
    x = dump()
    items = re.findall(r'(?:text|content-desc)="([^"]+)"', x)
    print("TELA:", " | ".join(i for i in items if i.strip()))


def tap(label: str) -> bool:
    for _ in range(12):
        x = dump()
        for m in re.finditer(r"<node [^>]*>", x):
            n = m.group(0)
            if f'text="{label}"' in n or f'content-desc="{label}"' in n:
                b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
                x1, y1, x2, y2 = map(int, b.groups())
                subprocess.run(["adb", "shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2)])
                print("TOQUEI:", label)
                time.sleep(1.5)
                return True
        # rola a tela para baixo e tenta de novo
        subprocess.run(["adb", "shell", "input", "swipe", "540", "1500", "540", "700", "300"])
        time.sleep(1)
    print("NAO ACHEI:", label)
    return False


if __name__ == "__main__":
    cmd = sys.argv[1]
    if cmd == "texts":
        texts()
    elif cmd == "tap":
        ok = tap(sys.argv[2])
        sys.exit(0 if ok else 0)
