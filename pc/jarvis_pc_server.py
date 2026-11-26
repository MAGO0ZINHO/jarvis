#!/usr/bin/env python3
"""
Servidor do Jarvis para o PC (feito para Windows).
Sem dependencias externas: precisa so do Python 3.8+.

Uso:  python jarvis_pc_server.py
Na primeira execucao ele cria o jarvis_config.json com o token de acesso.
"""
import ctypes
import json
import os
import platform
import secrets
import socket
import subprocess
import threading
import time
import unicodedata
import webbrowser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import sys

# Quando vira .exe (PyInstaller), salva a config ao lado do executável
if getattr(sys, "frozen", False):
    BASE = os.path.dirname(sys.executable)
else:
    BASE = os.path.dirname(os.path.abspath(__file__))
CONFIG_PATH = os.path.join(BASE, "jarvis_config.json")
IS_WIN = platform.system() == "Windows"

# nome falado -> comando/URI que o Windows entende com "start"
DEFAULT_APPS = {
    "chrome": "chrome",
    "navegador": "chrome",
    "edge": "msedge",
    "firefox": "firefox",
    "spotify": "spotify:",
    "discord": "discord:",
    "whatsapp": "whatsapp:",
    "steam": "steam://open/main",
    "bloco de notas": "notepad",
    "calculadora": "calc",
    "explorador de arquivos": "explorer",
    "arquivos": "explorer",
    "vs code": "code",
    "word": "winword",
    "excel": "excel",
    "powerpoint": "powerpnt",
    "configuracoes": "ms-settings:",
    "gerenciador de tarefas": "taskmgr",
    "terminal": "wt",
}

# Teclas virtuais do Windows
VK = {
    "mudo": 0xAD, "baixar": 0xAE, "subir": 0xAF,
    "proxima": 0xB0, "anterior": 0xB1, "play_pause": 0xB3,
}


def norm(s: str) -> str:
    s = unicodedata.normalize("NFD", s)
    return "".join(c for c in s if unicodedata.category(c) != "Mn").lower().strip()


def load_config() -> dict:
    cfg = {}
    if os.path.exists(CONFIG_PATH):
        with open(CONFIG_PATH, encoding="utf-8") as f:
            cfg = json.load(f)
    changed = False
    if "token" not in cfg:
        cfg["token"] = secrets.token_urlsafe(18); changed = True
    if "port" not in cfg:
        cfg["port"] = 8765; changed = True
    if "apps" not in cfg:
        cfg["apps"] = DEFAULT_APPS; changed = True
    if changed:
        with open(CONFIG_PATH, "w", encoding="utf-8") as f:
            json.dump(cfg, f, indent=2, ensure_ascii=False)
    return cfg


CFG = load_config()


def later(fn, delay=1.5):
    """Executa depois de responder ao celular (para desligar/suspender)."""
    threading.Timer(delay, fn).start()


def press(vk: int, times: int = 1):
    if not IS_WIN:
        raise RuntimeError("Controle de teclas so funciona no Windows")
    for _ in range(max(1, times)):
        ctypes.windll.user32.keybd_event(vk, 0, 0, 0)
        ctypes.windll.user32.keybd_event(vk, 0, 2, 0)
        time.sleep(0.02)


def start(target: str):
    if IS_WIN:
        # CREATE_NO_WINDOW = 0x08000000
        subprocess.Popen(["cmd", "/c", "start", "", target], creationflags=0x08000000)
    else:
        subprocess.Popen(["xdg-open", target])


def open_app(name: str) -> str:
    key = norm(name)
    apps = {norm(k): v for k, v in CFG["apps"].items()}
    target = apps.get(key)
    if target is None:
        for k, v in apps.items():
            if key in k or k in key:
                target = v
                break
    start(target or name)
    return f"Abrindo {name}"


def handle(action: str, args: dict) -> dict:
    if action == "abrir_app":
        return {"ok": True, "msg": open_app(args["nome"])}

    if action == "abrir_url":
        url = args["url"].strip()
        if not url.startswith(("http://", "https://")):
            url = "https://" + url
        webbrowser.open(url)
        return {"ok": True, "msg": f"Abrindo {url}"}

    if action == "desligar":
        subprocess.run(["shutdown", "/s", "/t", "10"])
        return {"ok": True, "msg": "Desligando em 10 segundos"}

    if action == "reiniciar":
        subprocess.run(["shutdown", "/r", "/t", "10"])
        return {"ok": True, "msg": "Reiniciando em 10 segundos"}

    if action == "cancelar_desligamento":
        subprocess.run(["shutdown", "/a"])
        return {"ok": True, "msg": "Desligamento cancelado"}

    if action == "suspender":
        later(lambda: subprocess.run(["rundll32.exe", "powrprof.dll,SetSuspendState", "0,1,0"]))
        return {"ok": True, "msg": "Suspendendo"}

    if action == "bloquear":
        ctypes.windll.user32.LockWorkStation()
        return {"ok": True, "msg": "Tela bloqueada"}

    if action == "volume":
        direcao = args.get("direcao", "subir")
        passos = int(args.get("passos", 5))
        press(VK[direcao], 1 if direcao == "mudo" else passos)
        return {"ok": True, "msg": f"Volume: {direcao}"}

    if action == "midia":
        tecla = args.get("tecla", "play_pause")
        press(VK[tecla])
        return {"ok": True, "msg": f"Midia: {tecla}"}

    if action == "listar_apps":
        return {"ok": True, "apps": sorted(CFG["apps"].keys())}

    raise ValueError(f"acao desconhecida: {action}")


class Handler(BaseHTTPRequestHandler):
    def _auth(self) -> bool:
        got = self.headers.get("Authorization", "").encode()
        want = f"Bearer {CFG['token']}".encode()
        return secrets.compare_digest(got, want)

    def _send(self, code: int, obj: dict):
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        if not self._auth():
            return self._send(401, {"ok": False, "erro": "token invalido"})
        if self.path == "/status":
            return self._send(200, {"ok": True, "host": socket.gethostname()})
        self._send(404, {"ok": False, "erro": "rota nao encontrada"})

    def do_POST(self):
        if not self._auth():
            return self._send(401, {"ok": False, "erro": "token invalido"})
        if self.path != "/command":
            return self._send(404, {"ok": False, "erro": "rota nao encontrada"})
        try:
            length = int(self.headers.get("Content-Length", 0))
            data = json.loads(self.rfile.read(length) or b"{}")
            action = data.get("action", "")
            print(f"> {action} {data.get('args')}")
            self._send(200, handle(action, data.get("args") or {}))
        except KeyError as e:
            self._send(400, {"ok": False, "erro": f"faltou o campo {e}"})
        except Exception as e:
            self._send(500, {"ok": False, "erro": str(e)})

    def log_message(self, fmt, *args):
        pass


def local_ip() -> str:
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("8.8.8.8", 80))
        return s.getsockname()[0]
    except OSError:
        return "127.0.0.1"
    finally:
        s.close()


if __name__ == "__main__":
    port = int(CFG["port"])
    print("=== Servidor Jarvis ===")
    print(f"IP do PC : {local_ip()}")
    print(f"Porta    : {port}")
    print(f"Token    : {CFG['token']}")
    print("Coloque esses dados no app Jarvis do celular.")
    print("MAC do PC: rode 'ipconfig /all' e veja o 'Endereco Fisico' da placa de rede com cabo.")
    ThreadingHTTPServer(("0.0.0.0", port), Handler).serve_forever()
