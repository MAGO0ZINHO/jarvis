#!/usr/bin/env python3
"""
Jarvis PC - servidor próprio para controlar o computador pelo celular.

- Fica na bandeja do Windows (ícone perto do relógio) e inicia junto com o sistema
- O celular encontra o PC sozinho na rede (descoberta automática)
- Pareamento por PIN de 6 dígitos: não precisa digitar IP, token nem MAC
- Desligar, reiniciar, suspender, hibernar, bloquear, sair da conta, desligar a tela,
  desligamento agendado, mensagens na tela, abrir programas/sites, volume e mídia

Uso:  JarvisPC.exe   (ou: python jarvis_pc_server.py)
"""
import csv
import ctypes
import io
import json
import os
import platform
import secrets
import socket
import subprocess
import sys
import threading
import time
import unicodedata
import uuid
import webbrowser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

IS_WIN = platform.system() == "Windows"
NO_WINDOW = 0x08000000 if IS_WIN else 0
DISCOVERY_PORT = 8766

if getattr(sys, "frozen", False):
    BASE = os.path.dirname(sys.executable)
else:
    BASE = os.path.dirname(os.path.abspath(__file__))
CONFIG_PATH = os.path.join(BASE, "jarvis_config.json")

DEFAULT_APPS = {
    "chrome": "chrome", "navegador": "chrome", "edge": "msedge", "firefox": "firefox",
    "spotify": "spotify:", "discord": "discord:", "whatsapp": "whatsapp:",
    "steam": "steam://open/main", "bloco de notas": "notepad", "calculadora": "calc",
    "explorador de arquivos": "explorer", "arquivos": "explorer", "vs code": "code",
    "word": "winword", "excel": "excel", "powerpoint": "powerpnt",
    "configuracoes": "ms-settings:", "gerenciador de tarefas": "taskmgr", "terminal": "wt",
}

VK = {"mudo": 0xAD, "baixar": 0xAE, "subir": 0xAF, "proxima": 0xB0, "anterior": 0xB1, "play_pause": 0xB3}


# ---------------------------------------------------------------- config

def load_config() -> dict:
    cfg = {}
    if os.path.exists(CONFIG_PATH):
        with open(CONFIG_PATH, encoding="utf-8") as f:
            cfg = json.load(f)
    defaults = {
        "token": secrets.token_urlsafe(18),
        "pin": f"{secrets.randbelow(1_000_000):06d}",
        "port": 8765,
        "apps": DEFAULT_APPS,
    }
    changed = False
    for k, v in defaults.items():
        if k not in cfg:
            cfg[k] = v
            changed = True
    if changed:
        save_config(cfg)
    return cfg


def save_config(cfg: dict):
    with open(CONFIG_PATH, "w", encoding="utf-8") as f:
        json.dump(cfg, f, indent=2, ensure_ascii=False)


CFG = load_config()
PORT = int(CFG["port"])


# ---------------------------------------------------------------- rede

def local_ip() -> str:
    """IP do PC na rede local. Funciona mesmo sem internet."""
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("10.255.255.255", 1))  # não envia nada, só descobre a placa de rede usada
        ip = s.getsockname()[0]
        if not ip.startswith("127."):
            return ip
    except OSError:
        pass
    finally:
        s.close()
    try:
        for ip in socket.gethostbyname_ex(socket.gethostname())[2]:
            if ip.startswith(("192.168.", "10.", "172.")):
                return ip
    except OSError:
        pass
    return "127.0.0.1"


def all_ips() -> list:
    """Todos os IPs locais do PC (o principal primeiro)."""
    ips = []
    main_ip = local_ip()
    if not main_ip.startswith("127."):
        ips.append(main_ip)
    try:
        for ip in socket.gethostbyname_ex(socket.gethostname())[2]:
            if not ip.startswith("127.") and ip not in ips:
                ips.append(ip)
    except OSError:
        pass
    return ips or ["127.0.0.1"]


def allow_firewall():
    """Libera as portas do Jarvis no Firewall do Windows (pede permissão de administrador uma vez)."""
    if not IS_WIN:
        return
    rules = (
        'netsh advfirewall firewall delete rule name="Jarvis PC (TCP)" & '
        'netsh advfirewall firewall delete rule name="Jarvis PC (UDP)" & '
        f'netsh advfirewall firewall add rule name="Jarvis PC (TCP)" dir=in action=allow protocol=TCP localport={PORT} profile=any & '
        f'netsh advfirewall firewall add rule name="Jarvis PC (UDP)" dir=in action=allow protocol=UDP localport={DISCOVERY_PORT} profile=any'
    )
    ctypes.windll.shell32.ShellExecuteW(None, "runas", "cmd.exe", "/c " + rules, None, 0)


def get_macs() -> list:
    """MACs das placas de rede, com a Ethernet (cabo) primeiro - é a que acorda o PC."""
    macs = []
    if IS_WIN:
        try:
            out = subprocess.run(
                ["getmac", "/v", "/fo", "csv", "/nh"],
                capture_output=True, text=True, errors="ignore", creationflags=NO_WINDOW,
            ).stdout
            rows = list(csv.reader(io.StringIO(out)))
            rows.sort(key=lambda r: 0 if r and ("ethernet" in r[0].lower() or "ethernet" in r[1].lower()) else 1)
            for r in rows:
                if len(r) >= 3 and len(r[2]) == 17 and r[2].count("-") == 5:
                    mac = r[2].replace("-", ":").upper()
                    if mac not in macs:
                        macs.append(mac)
        except Exception:
            pass
    if not macs:
        n = uuid.getnode()
        macs.append(":".join(f"{(n >> s) & 0xFF:02X}" for s in range(40, -1, -8)))
    return macs


def discovery_loop():
    """Responde ao celular que procura PCs com Jarvis na rede."""
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    s.bind(("", DISCOVERY_PORT))
    while True:
        try:
            data, addr = s.recvfrom(1024)
            if data.strip() == b"JARVIS_DISCOVER":
                info = {"jarvis": 1, "name": socket.gethostname(), "ip": local_ip(), "ips": all_ips(), "port": PORT}
                s.sendto(json.dumps(info).encode("utf-8"), addr)
        except Exception:
            time.sleep(1)


WOL = {"last": 0.0}


def wol_listener(port: int):
    """Escuta o "pacote mágico" enquanto o PC está ligado, para o app testar se o sinal chega."""
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        s.bind(("", port))
    except OSError:
        return
    while True:
        try:
            data, _ = s.recvfrom(2048)
            if len(data) >= 102 and data[:6] == b"\xff" * 6:
                WOL["last"] = time.time()
        except Exception:
            time.sleep(1)


PREPARE_PS1 = r"""
$ErrorActionPreference = 'SilentlyContinue'
# Remove bloqueios criados pelo Windows quando o aviso do firewall foi fechado/cancelado
$prog = '__PROG__'
Get-NetFirewallApplicationFilter | Where-Object { $_.Program -ieq $prog -or $_.Program -like '*JarvisPC*' } |
  Get-NetFirewallRule | Where-Object { $_.Action -eq 'Block' } | Remove-NetFirewallRule
netsh advfirewall firewall delete rule name="Jarvis PC (programa)" | Out-Null
netsh advfirewall firewall add rule name="Jarvis PC (programa)" dir=in action=allow program="$prog" profile=any | Out-Null
# Firewall
netsh advfirewall firewall delete rule name="Jarvis PC (TCP)" | Out-Null
netsh advfirewall firewall delete rule name="Jarvis PC (UDP)" | Out-Null
netsh advfirewall firewall delete rule name="Jarvis PC (WOL)" | Out-Null
netsh advfirewall firewall add rule name="Jarvis PC (TCP)" dir=in action=allow protocol=TCP localport=__PORT__ profile=any | Out-Null
netsh advfirewall firewall add rule name="Jarvis PC (UDP)" dir=in action=allow protocol=UDP localport=8766 profile=any | Out-Null
netsh advfirewall firewall add rule name="Jarvis PC (WOL)" dir=in action=allow protocol=UDP localport=7,9 profile=any | Out-Null
# Placas de rede: permitir acordar o PC com o pacote mágico
foreach ($n in Get-NetAdapter -Physical) {
  Set-NetAdapterPowerManagement -Name $n.Name -WakeOnMagicPacket Enabled -NoRestart
  Set-NetAdapterAdvancedProperty -Name $n.Name -RegistryKeyword '*WakeOnMagicPacket' -RegistryValue 1 -NoRestart
  Set-NetAdapterAdvancedProperty -Name $n.Name -RegistryKeyword 'S5WakeOnLan' -RegistryValue 1 -NoRestart
  Set-NetAdapterAdvancedProperty -Name $n.Name -RegistryKeyword 'WakeOnLink' -RegistryValue 0 -NoRestart
  foreach ($k in '*EEE','EEELinkAdvertisement','EnableGreenEthernet','GigaLite','PowerSavingMode','AutoPowerSaveModeEnabled','*SelectiveSuspend') {
    Set-NetAdapterAdvancedProperty -Name $n.Name -RegistryKeyword $k -RegistryValue 0 -NoRestart
  }
  powercfg /deviceenablewake "$($n.InterfaceDescription)"
}
# Desligar a Inicialização Rápida (ela impede o Wake-on-LAN com o PC desligado)
reg add "HKLM\SYSTEM\CurrentControlSet\Control\Session Manager\Power" /v HiberbootEnabled /t REG_DWORD /d 0 /f | Out-Null
"""


def prepare_pc():
    """Firewall + placa de rede + Inicialização Rápida, numa única permissão de administrador."""
    if not IS_WIN:
        return
    path = os.path.join(os.environ.get("TEMP", BASE), "jarvis_preparar_pc.ps1")
    with open(path, "w", encoding="utf-8-sig") as f:
        prog = sys.executable if getattr(sys, "frozen", False) else sys.executable
        f.write(PREPARE_PS1.replace("__PORT__", str(PORT)).replace("__PROG__", prog))
    ctypes.windll.shell32.ShellExecuteW(
        None, "runas", "powershell.exe",
        f'-NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File "{path}"', None, 0,
    )
    notify("Preparando o PC: firewall e placa de rede configurados para ligar pelo celular.")


# ---------------------------------------------------------------- ações

def norm(s: str) -> str:
    s = unicodedata.normalize("NFD", s)
    return "".join(c for c in s if unicodedata.category(c) != "Mn").lower().strip()


def later(fn, delay=1.5):
    threading.Timer(delay, fn).start()


def run(*cmd):
    subprocess.run(list(cmd), creationflags=NO_WINDOW)


def press(vk: int, times: int = 1):
    for _ in range(max(1, times)):
        ctypes.windll.user32.keybd_event(vk, 0, 0, 0)
        ctypes.windll.user32.keybd_event(vk, 0, 2, 0)
        time.sleep(0.02)


def start(target: str):
    if IS_WIN:
        subprocess.Popen(["cmd", "/c", "start", "", target], creationflags=NO_WINDOW)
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


def show_message(text: str):
    # MB_ICONINFORMATION | MB_SYSTEMMODAL | MB_SETFOREGROUND
    threading.Thread(
        target=lambda: ctypes.windll.user32.MessageBoxW(0, text, "Jarvis", 0x40 | 0x1000 | 0x10000),
        daemon=True,
    ).start()


def uptime_minutes() -> int:
    if IS_WIN:
        return int(ctypes.windll.kernel32.GetTickCount64() // 60000)
    try:
        with open("/proc/uptime") as f:
            return int(float(f.read().split()[0]) // 60)
    except Exception:
        return 0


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
        run("shutdown", "/s", "/t", "5")
        return {"ok": True, "msg": "Desligando o computador"}
    if action == "reiniciar":
        run("shutdown", "/r", "/t", "5")
        return {"ok": True, "msg": "Reiniciando o computador"}
    if action == "desligar_em":
        minutos = max(1, int(args.get("minutos", 30)))
        run("shutdown", "/s", "/t", str(minutos * 60))
        return {"ok": True, "msg": f"O computador vai desligar em {minutos} minutos"}
    if action == "cancelar_desligamento":
        run("shutdown", "/a")
        return {"ok": True, "msg": "Desligamento cancelado"}
    if action == "suspender":
        later(lambda: run("rundll32.exe", "powrprof.dll,SetSuspendState", "0,1,0"))
        return {"ok": True, "msg": "Suspendendo o computador"}
    if action == "hibernar":
        later(lambda: run("shutdown", "/h"))
        return {"ok": True, "msg": "Hibernando o computador"}
    if action == "bloquear":
        ctypes.windll.user32.LockWorkStation()
        return {"ok": True, "msg": "Computador bloqueado"}
    if action == "sair_da_conta":
        later(lambda: run("shutdown", "/l"))
        return {"ok": True, "msg": "Saindo da conta"}
    if action == "desligar_tela":
        # WM_SYSCOMMAND / SC_MONITORPOWER / 2 = desligar
        later(lambda: ctypes.windll.user32.PostMessageW(0xFFFF, 0x0112, 0xF170, 2), 0.5)
        return {"ok": True, "msg": "Desligando a tela"}
    if action == "mensagem":
        show_message(args.get("texto", "Mensagem do Jarvis"))
        return {"ok": True, "msg": "Mensagem enviada"}
    if action == "volume":
        direcao = args.get("direcao", "subir")
        press(VK[direcao], 1 if direcao == "mudo" else int(args.get("passos", 5)))
        return {"ok": True, "msg": f"Volume: {direcao}"}
    if action == "midia":
        press(VK[args.get("tecla", "play_pause")])
        return {"ok": True, "msg": "Feito"}
    if action == "listar_apps":
        return {"ok": True, "apps": sorted(CFG["apps"].keys())}
    raise ValueError(f"ação desconhecida: {action}")


# ---------------------------------------------------------------- HTTP

FAILED_PINS = {"count": 0, "until": 0.0}


class Handler(BaseHTTPRequestHandler):
    def _auth(self) -> bool:
        got = self.headers.get("Authorization", "").encode()
        return secrets.compare_digest(got, f"Bearer {CFG['token']}".encode())

    def _send(self, code: int, obj: dict):
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _body(self) -> dict:
        length = int(self.headers.get("Content-Length", 0))
        return json.loads(self.rfile.read(length) or b"{}")

    def do_GET(self):
        if not self._auth():
            return self._send(401, {"ok": False, "erro": "não pareado"})
        if self.path == "/status":
            return self._send(200, {
                "ok": True, "name": socket.gethostname(), "uptime_min": uptime_minutes(), "macs": get_macs(),
                "wol_age": round(time.time() - WOL["last"], 1) if WOL["last"] else -1,
            })
        self._send(404, {"ok": False, "erro": "rota não encontrada"})

    def do_POST(self):
        try:
            if self.path == "/pair":
                return self._pair(self._body())
            if not self._auth():
                return self._send(401, {"ok": False, "erro": "não pareado"})
            if self.path != "/command":
                return self._send(404, {"ok": False, "erro": "rota não encontrada"})
            data = self._body()
            self._send(200, handle(data.get("action", ""), data.get("args") or {}))
        except KeyError as e:
            self._send(400, {"ok": False, "erro": f"faltou o campo {e}"})
        except Exception as e:
            self._send(500, {"ok": False, "erro": str(e)})

    def _pair(self, data: dict):
        now = time.time()
        if now < FAILED_PINS["until"]:
            return self._send(429, {"ok": False, "erro": "muitas tentativas, aguarde 1 minuto"})
        if secrets.compare_digest(str(data.get("pin", "")).encode(), CFG["pin"].encode()):
            FAILED_PINS["count"] = 0
            notify("Celular pareado com sucesso.")
            return self._send(200, {
                "ok": True, "token": CFG["token"], "name": socket.gethostname(), "macs": get_macs(),
            })
        FAILED_PINS["count"] += 1
        if FAILED_PINS["count"] >= 5:
            FAILED_PINS.update(count=0, until=now + 60)
        return self._send(403, {"ok": False, "erro": "PIN incorreto"})

    def log_message(self, fmt, *args):
        pass


# ---------------------------------------------------------------- Windows: inicialização e bandeja

RUN_KEY = r"Software\Microsoft\Windows\CurrentVersion\Run"


def autostart_command() -> str:
    if getattr(sys, "frozen", False):
        return f'"{sys.executable}"'
    pyw = os.path.join(os.path.dirname(sys.executable), "pythonw.exe")
    return f'"{pyw}" "{os.path.abspath(__file__)}"'


def autostart_enabled() -> bool:
    if not IS_WIN:
        return False
    import winreg
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY) as k:
            winreg.QueryValueEx(k, "JarvisPC")
            return True
    except OSError:
        return False


def set_autostart(enable: bool):
    if not IS_WIN:
        return
    import winreg
    with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY, 0, winreg.KEY_SET_VALUE) as k:
        if enable:
            winreg.SetValueEx(k, "JarvisPC", 0, winreg.REG_SZ, autostart_command())
        else:
            try:
                winreg.DeleteValue(k, "JarvisPC")
            except OSError:
                pass


TRAY = {"icon": None}


def notify(text: str):
    icon = TRAY["icon"]
    if icon is not None:
        try:
            icon.notify(text, "Jarvis PC")
        except Exception:
            pass
    print(text)


def new_pin(icon=None, item=None):
    CFG["pin"] = f"{secrets.randbelow(1_000_000):06d}"
    CFG["token"] = secrets.token_urlsafe(18)  # desconecta celulares antigos
    save_config(CFG)
    notify(f"Novo PIN de pareamento: {CFG['pin']}")


def run_tray() -> bool:
    try:
        import pystray
        from PIL import Image, ImageDraw
    except ImportError:
        return False

    img = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.ellipse((4, 4, 60, 60), outline=(79, 230, 236, 255), width=5)
    d.ellipse((22, 22, 42, 42), fill=(79, 230, 236, 255))

    def quit_app(icon, item):
        icon.stop()
        os._exit(0)

    menu = pystray.Menu(
        pystray.MenuItem(lambda i: f"PIN de pareamento: {CFG['pin']}", None, enabled=False),
        pystray.MenuItem(lambda i: f"{socket.gethostname()}  ·  porta {PORT}", None, enabled=False),
        pystray.MenuItem(lambda i: "IP: " + "  ou  ".join(all_ips()[:3]), None, enabled=False),
        pystray.Menu.SEPARATOR,
        pystray.MenuItem("Preparar PC para ligar pelo celular", lambda i, it: prepare_pc()),
        pystray.MenuItem("Liberar no Firewall (se der time out no celular)", lambda i, it: prepare_pc()),
        pystray.MenuItem("Gerar novo PIN (desconecta celulares)", new_pin),
        pystray.MenuItem("Iniciar com o Windows", lambda i, it: set_autostart(not autostart_enabled()),
                         checked=lambda it: autostart_enabled()),
        pystray.MenuItem("Abrir configuração (apps)", lambda i, it: os.startfile(CONFIG_PATH)),
        pystray.Menu.SEPARATOR,
        pystray.MenuItem("Sair", quit_app),
    )
    icon = pystray.Icon("JarvisPC", img, "Jarvis PC", menu)
    TRAY["icon"] = icon

    def setup(ic):
        ic.visible = True
        time.sleep(1)
        notify(f"Jarvis PC ativo. PIN de pareamento: {CFG['pin']}")

    icon.run(setup=setup)
    return True


# ---------------------------------------------------------------- main

def main():
    if IS_WIN and not CFG.get("autostart_set"):
        try:
            set_autostart(True)
        except Exception:
            pass
        CFG["autostart_set"] = True
        save_config(CFG)

    if IS_WIN and not CFG.get("prepared_v3"):
        try:
            prepare_pc()
        except Exception:
            pass
        CFG["prepared_v3"] = True
        save_config(CFG)

    server = ThreadingHTTPServer(("0.0.0.0", PORT), Handler)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    threading.Thread(target=discovery_loop, daemon=True).start()
    threading.Thread(target=wol_listener, args=(9,), daemon=True).start()
    threading.Thread(target=wol_listener, args=(7,), daemon=True).start()

    print("=== Jarvis PC ===")
    print(f"Computador : {socket.gethostname()}")
    print(f"IP / porta : {local_ip()}:{PORT}")
    print(f"PIN        : {CFG['pin']}   (digite no app para parear)")
    print(f"MAC        : {', '.join(get_macs())}")

    if IS_WIN and run_tray():
        return
    try:
        while True:
            time.sleep(3600)
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
