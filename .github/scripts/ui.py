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


def screen():
    out = subprocess.run(["adb", "shell", "wm", "size"], capture_output=True, text=True).stdout
    m = re.search(r"(\d+)x(\d+)", out)
    return (int(m.group(1)), int(m.group(2))) if m else (1080, 1920)


def scroll():
    w, h = screen()
    subprocess.run(["adb", "shell", "input", "swipe", str(w // 2), str(int(h * 0.7)), str(w // 2), str(int(h * 0.35)), "400"])


def type_text(t: str):
    subprocess.run(["adb", "shell", "input", "text", t.replace(" ", "%s")])
    time.sleep(0.5)
    subprocess.run(["adb", "shell", "input", "keyevent", "111"])  # fecha o teclado


def tap(label: str) -> bool:
    for _ in range(12):
        x = dump()
        nodes = [m.group(0) for m in re.finditer(r"<node [^>]*>", x)]
        # prefere o botão com descrição (ícones da barra) e depois o texto
        nodes = [n for n in nodes if f'content-desc="{label}"' in n] + [n for n in nodes if f'text="{label}"' in n]
        for n in nodes:
            if True:
                b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
                x1, y1, x2, y2 = map(int, b.groups())
                subprocess.run(["adb", "shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2)])
                print("TOQUEI:", label)
                time.sleep(1.5)
                return True
        scroll()
        time.sleep(1)
    print("NAO ACHEI:", label)
    return False


if __name__ == "__main__":
    cmd = sys.argv[1]
    if cmd == "texts":
        texts()
    elif cmd == "tap":
        tap(sys.argv[2])
    elif cmd == "type":
        type_text(sys.argv[2])
    elif cmd == "shot":
        # Captura a tela, reduz e imprime em pedaços pequenos (para ler no log)
        import base64, io
        from PIL import Image
        png = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout
        img = Image.open(io.BytesIO(png)).convert("RGB")
        img.thumbnail((360, 800))
        buf = io.BytesIO()
        img.save(buf, "JPEG", quality=70)
        b = base64.b64encode(buf.getvalue()).decode()
        for i in range(0, len(b), 3000):
            print(f"SHOT {sys.argv[2]} {i // 3000:03d} {b[i:i + 3000]}")
    elif cmd == "size":
        print("TAMANHO DA TELA:", screen())
