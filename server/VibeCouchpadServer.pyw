#!/usr/bin/env python3
"""
VibeCouchpad: Server
Lets the VibeCouchpad Android app act as a keyboard and touchpad for this Windows PC over Wi-Fi.

Standard library only. Double-click to run (opens a window), or:
    python VibeCouchpadServer.pyw --nogui       run without a window, log to the console
    python VibeCouchpadServer.pyw --minimized   start with the window minimized
    python VibeCouchpadServer.pyw --demo        show the window with sample values (for screenshots)
See ../docs/PROTOCOL.md for the wire format.
"""
import base64
import ctypes
import hashlib
import hmac
import json
import os
import queue
import secrets
import socket
import struct
import subprocess
import sys
import threading
import time
import zlib
from ctypes import wintypes

APP = "VibeCouchpad"
VERSION = "1.3"
DEFAULT_PORT = 47800
DISCOVERY_PORT = 47801
MAX_FAILURES = 8
LOCKOUT_SECONDS = 300

HERE = os.path.dirname(os.path.abspath(__file__))
APK_PATH = os.path.join(HERE, "VibeCouchpad.apk")
CONF_DIR = os.path.join(os.environ.get("APPDATA") or HERE, APP)
CONF_FILE = os.path.join(CONF_DIR, "settings.json")
PC_NAME = socket.gethostname()


# ---------------------------------------------------------------------------
# Windows input injection (SendInput)
# ---------------------------------------------------------------------------

user32 = ctypes.WinDLL("user32", use_last_error=True)
ULONG_PTR = ctypes.c_size_t

INPUT_MOUSE, INPUT_KEYBOARD = 0, 1
MOUSEEVENTF_MOVE = 0x0001
MOUSEEVENTF_LEFTDOWN, MOUSEEVENTF_LEFTUP = 0x0002, 0x0004
MOUSEEVENTF_RIGHTDOWN, MOUSEEVENTF_RIGHTUP = 0x0008, 0x0010
MOUSEEVENTF_MIDDLEDOWN, MOUSEEVENTF_MIDDLEUP = 0x0020, 0x0040
MOUSEEVENTF_XDOWN, MOUSEEVENTF_XUP = 0x0080, 0x0100
MOUSEEVENTF_WHEEL, MOUSEEVENTF_HWHEEL = 0x0800, 0x1000
KEYEVENTF_EXTENDEDKEY, KEYEVENTF_KEYUP, KEYEVENTF_UNICODE = 0x0001, 0x0002, 0x0004

VK_TAB, VK_RETURN, VK_SHIFT, VK_CONTROL, VK_MENU, VK_LWIN = 0x09, 0x0D, 0x10, 0x11, 0x12, 0x5B
VK_LCONTROL, VK_RCONTROL = 0xA2, 0xA3
MOD_CTRL, MOD_SHIFT, MOD_ALT, MOD_WIN = 1, 2, 4, 8

EXTENDED_VKS = {
    0x21, 0x22, 0x23, 0x24, 0x25, 0x26, 0x27, 0x28,  # PgUp PgDn End Home, arrows
    0x2C, 0x2D, 0x2E,                                # PrtSc Ins Del
    0x5B, 0x5C, 0x5D,                                # LWin RWin Apps
    0x6F, 0x90, 0xA3, 0xA5,                          # Num/, NumLock, RCtrl, RAlt
    0xA6, 0xA7, 0xA8, 0xA9, 0xAA, 0xAB, 0xAC,        # browser keys
    0xAD, 0xAE, 0xAF, 0xB0, 0xB1, 0xB2, 0xB3,        # volume, media
}


class MOUSEINPUT(ctypes.Structure):
    _fields_ = [("dx", wintypes.LONG), ("dy", wintypes.LONG), ("mouseData", wintypes.DWORD),
                ("dwFlags", wintypes.DWORD), ("time", wintypes.DWORD), ("dwExtraInfo", ULONG_PTR)]


class KEYBDINPUT(ctypes.Structure):
    _fields_ = [("wVk", wintypes.WORD), ("wScan", wintypes.WORD), ("dwFlags", wintypes.DWORD),
                ("time", wintypes.DWORD), ("dwExtraInfo", ULONG_PTR)]


class HARDWAREINPUT(ctypes.Structure):
    _fields_ = [("uMsg", wintypes.DWORD), ("wParamL", wintypes.WORD), ("wParamH", wintypes.WORD)]


class _INPUTUNION(ctypes.Union):
    _fields_ = [("mi", MOUSEINPUT), ("ki", KEYBDINPUT), ("hi", HARDWAREINPUT)]


class INPUT(ctypes.Structure):
    _anonymous_ = ("u",)
    _fields_ = [("type", wintypes.DWORD), ("u", _INPUTUNION)]


user32.SendInput.argtypes = (wintypes.UINT, ctypes.POINTER(INPUT), ctypes.c_int)
user32.SendInput.restype = wintypes.UINT
user32.MapVirtualKeyW.argtypes = (wintypes.UINT, wintypes.UINT)
user32.MapVirtualKeyW.restype = wintypes.UINT


def _send(inputs):
    if not inputs:
        return
    arr = (INPUT * len(inputs))(*inputs)
    user32.SendInput(len(inputs), arr, ctypes.sizeof(INPUT))


def _mouse(flags, dx=0, dy=0, data=0):
    i = INPUT(type=INPUT_MOUSE)
    i.mi = MOUSEINPUT(dx, dy, data & 0xFFFFFFFF, flags, 0, 0)
    return i


def _key(vk, down):
    i = INPUT(type=INPUT_KEYBOARD)
    flags = 0 if down else KEYEVENTF_KEYUP
    if vk in EXTENDED_VKS:
        flags |= KEYEVENTF_EXTENDEDKEY
    i.ki = KEYBDINPUT(vk, user32.MapVirtualKeyW(vk, 0) & 0xFFFF, flags, 0, 0)
    return i


def _unicode(code_unit, down):
    i = INPUT(type=INPUT_KEYBOARD)
    i.ki = KEYBDINPUT(0, code_unit, KEYEVENTF_UNICODE | (0 if down else KEYEVENTF_KEYUP), 0, 0)
    return i


_BUTTONS = {
    "L": (MOUSEEVENTF_LEFTDOWN, MOUSEEVENTF_LEFTUP, 0),
    "R": (MOUSEEVENTF_RIGHTDOWN, MOUSEEVENTF_RIGHTUP, 0),
    "M": (MOUSEEVENTF_MIDDLEDOWN, MOUSEEVENTF_MIDDLEUP, 0),
    "X1": (MOUSEEVENTF_XDOWN, MOUSEEVENTF_XUP, 1),
    "X2": (MOUSEEVENTF_XDOWN, MOUSEEVENTF_XUP, 2),
}


def mouse_move(dx, dy):
    _send([_mouse(MOUSEEVENTF_MOVE, dx, dy)])


def mouse_button(b, down):
    spec = _BUTTONS.get(b)
    if spec:
        _send([_mouse(spec[0] if down else spec[1], data=spec[2])])


def wheel(delta, horizontal=False):
    if delta:
        _send([_mouse(MOUSEEVENTF_HWHEEL if horizontal else MOUSEEVENTF_WHEEL, data=delta)])


def zoom(delta, ctrl_held):
    if not delta:
        return
    seq = [_mouse(MOUSEEVENTF_WHEEL, data=delta)]
    if not ctrl_held:
        seq = [_key(VK_CONTROL, True)] + seq + [_key(VK_CONTROL, False)]
    _send(seq)


def key(vk, down):
    _send([_key(vk, down)])


def press(vk, mods):
    mod_vks = [v for bit, v in ((MOD_CTRL, VK_CONTROL), (MOD_SHIFT, VK_SHIFT), (MOD_ALT, VK_MENU), (MOD_WIN, VK_LWIN)) if mods & bit]
    seq = [_key(v, True) for v in mod_vks] + [_key(vk, True), _key(vk, False)] + [_key(v, False) for v in reversed(mod_vks)]
    _send(seq)


def type_text(text):
    seq = []
    for ch in text:
        if ch == "\r":
            continue
        if ch == "\n":
            seq += [_key(VK_RETURN, True), _key(VK_RETURN, False)]
        elif ch == "\t":
            seq += [_key(VK_TAB, True), _key(VK_TAB, False)]
        else:
            data = ch.encode("utf-16-le")
            for (unit,) in struct.iter_unpack("<H", data):
                seq += [_unicode(unit, True), _unicode(unit, False)]
    _send(seq)


# ---------------------------------------------------------------------------
# Settings
# ---------------------------------------------------------------------------

def new_pin():
    return f"{secrets.randbelow(1_000_000):06d}"


class Settings:
    def __init__(self):
        self.pin = ""
        self.port = DEFAULT_PORT
        self.load()

    def load(self):
        try:
            with open(CONF_FILE, "r", encoding="utf-8") as f:
                d = json.load(f)
            self.pin = str(d.get("pin", ""))
            self.port = int(d.get("port", DEFAULT_PORT))
        except (OSError, ValueError):
            pass
        if len(self.pin) != 6 or not self.pin.isdigit():
            self.pin = new_pin()
            self.save()

    def save(self):
        try:
            os.makedirs(CONF_DIR, exist_ok=True)
            with open(CONF_FILE, "w", encoding="utf-8") as f:
                json.dump({"pin": self.pin, "port": self.port}, f)
        except OSError:
            pass


RUN_KEY = r"Software\Microsoft\Windows\CurrentVersion\Run"


def pythonw_path():
    exe = sys.executable
    cand = os.path.join(os.path.dirname(exe), "pythonw.exe")
    return cand if os.path.exists(cand) else exe


def get_autostart():
    import winreg
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY) as k:
            winreg.QueryValueEx(k, APP)
            return True
    except OSError:
        return False


def set_autostart(on):
    import winreg
    with winreg.CreateKey(winreg.HKEY_CURRENT_USER, RUN_KEY) as k:
        if on:
            winreg.SetValueEx(k, APP, 0, winreg.REG_SZ, f'"{pythonw_path()}" "{os.path.abspath(__file__)}" --minimized')
        else:
            try:
                winreg.DeleteValue(k, APP)
            except OSError:
                pass


# ---------------------------------------------------------------------------
# Network server
# ---------------------------------------------------------------------------

def b64(s):
    return base64.b64encode(s.encode("utf-8")).decode("ascii")


def unb64(s, limit=40):
    try:
        return base64.b64decode(s).decode("utf-8", "replace")[:limit]
    except (ValueError, UnicodeError):
        return "Phone"


def compute_hmac(pin, nonce):
    return hmac.new(pin.encode("utf-8"), nonce.encode("utf-8"), hashlib.sha256).hexdigest()


class Session:
    """One authenticated phone. Remembers held keys/buttons so they're released on disconnect."""

    def __init__(self):
        self.keys_down = set()
        self.buttons_down = set()

    def handle(self, line):
        t = line.split(" ")
        cmd = t[0]
        try:
            if cmd == "M":
                mouse_move(int(t[1]), int(t[2]))
            elif cmd == "B":
                down = t[2] == "D"
                (self.buttons_down.add if down else self.buttons_down.discard)(t[1])
                mouse_button(t[1], down)
            elif cmd == "C":
                mouse_button(t[1], True)
                mouse_button(t[1], False)
            elif cmd == "S":
                dx, dy = int(t[1]), int(t[2])
                wheel(dy, False)
                wheel(dx, True)
            elif cmd == "Z":
                zoom(int(t[1]), bool(self.keys_down & {VK_CONTROL, VK_LCONTROL, VK_RCONTROL}))
            elif cmd == "K":
                vk = int(t[1])
                if 0 < vk < 255:
                    down = t[2] == "D"
                    (self.keys_down.add if down else self.keys_down.discard)(vk)
                    key(vk, down)
            elif cmd == "P":
                vk = int(t[1])
                if 0 < vk < 255:
                    press(vk, int(t[2]) if len(t) > 2 else 0)
            elif cmd == "T":
                if len(t) > 1:
                    type_text(base64.b64decode(t[1]).decode("utf-8", "replace"))
            elif cmd == "R":
                self.release_all()
        except (IndexError, ValueError):
            pass

    def release_all(self):
        for vk in list(self.keys_down):
            key(vk, False)
        self.keys_down.clear()
        for b in list(self.buttons_down):
            mouse_button(b, False)
        self.buttons_down.clear()


class Server:
    def __init__(self, settings, on_log, on_clients):
        self.settings = settings
        self.on_log = on_log
        self.on_clients = on_clients
        self.running = False
        self.failures = {}  # ip -> [count, last_time]
        self.clients = {}   # socket -> label
        self.lock = threading.Lock()
        self.tcp = None
        self.udp = None

    def start(self):
        self.running = True
        self.tcp = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        self.tcp.setsockopt(socket.SOL_SOCKET, socket.SO_EXCLUSIVEADDRUSE, 1)
        self.tcp.bind(("0.0.0.0", self.settings.port))
        self.tcp.listen(8)
        threading.Thread(target=self._accept_loop, daemon=True).start()
        self.on_log(f"Listening on TCP port {self.settings.port}")
        try:
            self.udp = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            self.udp.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            self.udp.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
            self.udp.bind(("0.0.0.0", DISCOVERY_PORT))
            threading.Thread(target=self._discovery_loop, daemon=True).start()
            self.on_log(f"Auto-discovery on UDP port {DISCOVERY_PORT}")
        except OSError as e:
            self.on_log(f"Auto-discovery unavailable ({e}). Type the PC's IP on the phone instead.")

    def stop(self):
        self.running = False
        for s in (self.tcp, self.udp):
            try:
                if s:
                    s.close()
            except OSError:
                pass
        self.disconnect_all()

    def disconnect_all(self):
        with self.lock:
            socks = list(self.clients)
        for s in socks:
            try:
                s.shutdown(socket.SHUT_RDWR)
            except OSError:
                pass
            try:
                s.close()
            except OSError:
                pass

    def _publish(self):
        with self.lock:
            labels = list(self.clients.values())
        self.on_clients(labels)

    def _accept_loop(self):
        while self.running:
            try:
                conn, addr = self.tcp.accept()
            except OSError:
                if not self.running:
                    return
                time.sleep(0.2)
                continue
            threading.Thread(target=self._handle, args=(conn, addr[0]), daemon=True).start()

    def _discovery_loop(self):
        while self.running:
            try:
                data, addr = self.udp.recvfrom(1024)
            except OSError:
                if not self.running:
                    return
                time.sleep(0.2)
                continue
            if data.strip().startswith(b"VIBECOUCHPAD_DISCOVER"):
                reply = f"VIBECOUCHPAD_SERVER 1 {self.settings.port} {b64(PC_NAME)}".encode()
                try:
                    self.udp.sendto(reply, addr)
                except OSError:
                    pass

    # -- lockout --
    def _locked(self, ip):
        with self.lock:
            f = self.failures.get(ip)
            if not f:
                return False
            if time.time() - f[1] > LOCKOUT_SECONDS:
                del self.failures[ip]
                return False
            return f[0] >= MAX_FAILURES

    def _fail(self, ip):
        with self.lock:
            f = self.failures.setdefault(ip, [0, 0.0])
            f[0] += 1
            f[1] = time.time()

    def _handle(self, conn, ip):
        session = None
        dev = "Phone"
        rf = None
        try:
            conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            conn.settimeout(8)
            rf = conn.makefile("rb")

            def readline():
                raw = rf.readline(65536)
                if not raw:
                    return None
                return raw.decode("utf-8", "replace").rstrip("\r\n")

            def send(s):
                conn.sendall((s + "\n").encode("utf-8"))

            first = readline()
            if first is None:
                return
            if first.startswith(("GET ", "HEAD ")):
                self._serve_http(first, readline, conn, ip)
                return
            if not first.startswith("VIBECOUCHPAD"):
                return
            if self._locked(ip):
                send("ERR locked")
                self.on_log(f"Rejected {ip}: too many wrong PINs (locked for 5 minutes)")
                return

            nonce = secrets.token_hex(16)
            send(f"CHALLENGE {nonce}")
            auth = readline()
            if auth is None:
                return
            p = auth.split(" ")
            if len(p) < 2 or p[0] != "AUTH" or not hmac.compare_digest(p[1].lower(), compute_hmac(self.settings.pin, nonce)):
                self._fail(ip)
                time.sleep(0.7)
                send("ERR pin")
                self.on_log(f"Wrong PIN from {ip}")
                return
            with self.lock:
                self.failures.pop(ip, None)
            dev = unb64(p[2]) if len(p) >= 3 else "Phone"
            send(f"OK {b64(PC_NAME)}")

            conn.settimeout(15)
            session = Session()
            with self.lock:
                self.clients[conn] = f"{dev} ({ip})"
            self._publish()
            self.on_log(f"Connected: {dev} ({ip})")

            while self.running:
                line = readline()
                if line is None:
                    break
                if line == "PING":
                    send("PONG")
                    continue
                session.handle(line)
        except (OSError, ValueError):
            pass
        except Exception as e:  # never let one phone kill the server
            self.on_log(f"Error with {ip}: {e!r}")
        finally:
            if session is not None:
                session.release_all()
                with self.lock:
                    self.clients.pop(conn, None)
                self._publish()
                self.on_log(f"Disconnected: {dev} ({ip})")
            try:
                if rf:
                    rf.close()
                conn.close()
            except OSError:
                pass

    def _serve_http(self, request_line, readline, conn, ip):
        while True:
            h = readline()
            if not h:
                break
        parts = request_line.split(" ")
        path = parts[1] if len(parts) > 1 else "/"
        head = request_line.startswith("HEAD ")
        have_apk = os.path.exists(APK_PATH)

        def respond(ctype, body, extra=""):
            hdr = (f"HTTP/1.1 200 OK\r\nContent-Type: {ctype}\r\nContent-Length: {len(body)}\r\n"
                   f"Cache-Control: no-store\r\n{extra}Connection: close\r\n\r\n").encode("ascii")
            conn.settimeout(60)
            conn.sendall(hdr if head else hdr + body)

        if path.lower().startswith("/vibecouchpad.apk") and have_apk:
            with open(APK_PATH, "rb") as f:
                body = f.read()
            respond("application/vnd.android.package-archive", body,
                    'Content-Disposition: attachment; filename="VibeCouchpad.apk"\r\n')
            if not head:
                self.on_log(f"Sent the Android app to {ip}")
            return

        import html
        if have_apk:
            main = ("<a class=b href='/VibeCouchpad.apk'>Download the Android app</a>"
                    "<p>Open the downloaded file. If Android asks, allow installing apps from this browser.</p>")
        else:
            main = ("<p>The app file <code>VibeCouchpad.apk</code> isn't next to the server yet. "
                    "Build it, then put it in the same folder as <code>VibeCouchpadServer.pyw</code>.</p>")
        page = ("<!doctype html><html><head><meta charset=utf-8>"
                "<meta name=viewport content='width=device-width,initial-scale=1'><title>VibeCouchpad</title>"
                "<style>body{font-family:system-ui,sans-serif;background:#14121c;color:#eee;padding:24px;line-height:1.5}"
                "a.b{display:block;background:#7c5cff;color:#fff;text-align:center;padding:18px;border-radius:14px;"
                "text-decoration:none;font-size:20px;margin:24px 0}code{background:#2a2638;padding:2px 6px;border-radius:6px}"
                "</style></head><body><h1>VibeCouchpad</h1>" + main +
                f"<p>Then open the app, pick <b>{html.escape(PC_NAME)}</b> and enter the PIN shown on the PC.</p>"
                "</body></html>")
        respond("text/html; charset=utf-8", page.encode("utf-8"))


# ---------------------------------------------------------------------------
# Helpers: addresses, firewall, icon
# ---------------------------------------------------------------------------

def local_addresses():
    """Best-effort list of this PC's LAN IPv4 addresses, most likely first."""
    found = []
    # The address used for the default route is almost always the Wi-Fi/Ethernet one.
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("10.255.255.255", 1))
        found.append(s.getsockname()[0])
        s.close()
    except OSError:
        pass
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            found.append(info[4][0])
    except OSError:
        pass
    out = []
    for ip in found:
        if ip.startswith(("127.", "169.254.", "0.")) or ip in out:
            continue
        out.append(ip)
    # Tailscale / CGNAT range last.
    out.sort(key=lambda ip: ip.startswith("100."))
    return out


NO_WINDOW = 0x08000000


def firewall_rule_exists():
    try:
        r = subprocess.run(["netsh", "advfirewall", "firewall", "show", "rule", f"name={APP} Server"],
                           capture_output=True, creationflags=NO_WINDOW, timeout=10)
        return r.returncode == 0
    except (OSError, subprocess.SubprocessError):
        return None


def add_firewall_rules(port):
    """Opens an elevated cmd (UAC prompt) that allows the server's ports through Windows Firewall."""
    progs = {sys.executable, pythonw_path()}
    cmds = [f'netsh advfirewall firewall delete rule name="{APP} Server"']
    for prog in progs:
        cmds.append(f'netsh advfirewall firewall add rule name="{APP} Server" dir=in action=allow '
                    f'program="{prog}" protocol=TCP localport={port} profile=any')
        cmds.append(f'netsh advfirewall firewall add rule name="{APP} Server" dir=in action=allow '
                    f'program="{prog}" protocol=UDP localport={DISCOVERY_PORT} profile=any')
    args = "/c " + " & ".join(cmds)
    rc = ctypes.windll.shell32.ShellExecuteW(None, "runas", "cmd.exe", args, None, 0)
    return rc > 32


def _png(width, height, rgba_rows):
    def chunk(tag, data):
        c = struct.pack(">I", len(data)) + tag + data
        return c + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)
    raw = b"".join(b"\x00" + bytes(r) for r in rgba_rows)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


def icon_png(size, live=False):
    """Draws the logo (violet tile, white touchpad + keys) with 4x supersampling."""
    ss = 4
    def in_round(x, y, rx, ry, rw, rh, rad):
        if x < rx or y < ry or x > rx + rw or y > ry + rh:
            return False
        cx = min(max(x, rx + rad), rx + rw - rad)
        cy = min(max(y, ry + rad), ry + rh - rad)
        return (x - cx) ** 2 + (y - cy) ** 2 <= rad * rad
    dot = (40, 200, 120) if live else (150, 140, 175)
    rows = []
    for py in range(size):
        row = []
        for px in range(size):
            acc = [0, 0, 0, 0]
            for sy in range(ss):
                for sx in range(ss):
                    x = (px + (sx + 0.5) / ss) / size
                    y = (py + (sy + 0.5) / ss) / size
                    col = None
                    if in_round(x, y, 0.03, 0.03, 0.94, 0.94, 0.22):
                        t = (x + y) / 2
                        col = (int(140 - 66 * t), int(110 - 66 * t), int(255 - 41 * t))
                        if in_round(x, y, 0.20, 0.17, 0.60, 0.36, 0.07):
                            col = dot if (x - 0.5) ** 2 + (y - 0.35) ** 2 <= 0.07 ** 2 else (245, 245, 250)
                        for i in range(4):
                            if in_round(x, y, 0.20 + i * 0.16, 0.60, 0.12, 0.10, 0.03):
                                col = (240, 240, 248)
                        if in_round(x, y, 0.30, 0.75, 0.40, 0.08, 0.03):
                            col = (240, 240, 248)
                    if col:
                        acc[0] += col[0]; acc[1] += col[1]; acc[2] += col[2]; acc[3] += 255
            n = ss * ss
            a = acc[3] // n
            if a:
                cov = acc[3] / 255
                row += [int(acc[0] / cov), int(acc[1] / cov), int(acc[2] / cov), a]
            else:
                row += [0, 0, 0, 0]
        rows.append(row)
    return _png(size, size, rows)


def write_ico(path, sizes=(16, 32, 48, 64, 128, 256), live=False):
    pngs = [icon_png(s, live) for s in sizes]
    out = struct.pack("<HHH", 0, 1, len(pngs))
    offset = 6 + 16 * len(pngs)
    for s, p in zip(sizes, pngs):
        out += struct.pack("<BBBBHHII", s % 256, s % 256, 0, 0, 1, 32, len(p), offset)
        offset += len(p)
    with open(path, "wb") as f:
        f.write(out + b"".join(pngs))


# ---------------------------------------------------------------------------
# System tray icon (plain Win32 through ctypes)
# ---------------------------------------------------------------------------

TRAY_CLASS = "VibeCouchpadTray"
WM_TRAY = 0x8001        # WM_APP + 1: mouse events on the tray icon
WM_TRAY_SHOW = 0x8002   # WM_APP + 2: a second launch asks the running copy to show its window
LRESULT = ctypes.c_ssize_t
WNDPROC = ctypes.WINFUNCTYPE(LRESULT, wintypes.HWND, wintypes.UINT, wintypes.WPARAM, wintypes.LPARAM)


class WNDCLASSW(ctypes.Structure):
    _fields_ = [("style", wintypes.UINT), ("lpfnWndProc", WNDPROC), ("cbClsExtra", ctypes.c_int),
                ("cbWndExtra", ctypes.c_int), ("hInstance", wintypes.HINSTANCE), ("hIcon", wintypes.HICON),
                ("hCursor", wintypes.HANDLE), ("hbrBackground", wintypes.HBRUSH), ("lpszMenuName", wintypes.LPCWSTR),
                ("lpszClassName", wintypes.LPCWSTR)]


class NOTIFYICONDATAW(ctypes.Structure):
    _fields_ = [("cbSize", wintypes.DWORD), ("hWnd", wintypes.HWND), ("uID", wintypes.UINT), ("uFlags", wintypes.UINT),
                ("uCallbackMessage", wintypes.UINT), ("hIcon", wintypes.HICON), ("szTip", wintypes.WCHAR * 128),
                ("dwState", wintypes.DWORD), ("dwStateMask", wintypes.DWORD), ("szInfo", wintypes.WCHAR * 256),
                ("uVersion", wintypes.UINT), ("szInfoTitle", wintypes.WCHAR * 64), ("dwInfoFlags", wintypes.DWORD),
                ("guidItem", ctypes.c_byte * 16), ("hBalloonIcon", wintypes.HICON)]


_tray_dlls = {}


def _tray_api():
    """user32/shell32/kernel32 with full prototypes (separate objects, so SendInput's setup is untouched)."""
    if _tray_dlls:
        return _tray_dlls["u"], _tray_dlls["s"], _tray_dlls["k"]
    u, s, k = ctypes.WinDLL("user32"), ctypes.WinDLL("shell32"), ctypes.WinDLL("kernel32")
    H, U, W, L, S = wintypes.HWND, wintypes.UINT, wintypes.WPARAM, wintypes.LPARAM, wintypes.LPCWSTR
    for fn, res, args in (
        (u.DefWindowProcW, LRESULT, [H, U, W, L]),
        (u.RegisterClassW, wintypes.ATOM, [ctypes.POINTER(WNDCLASSW)]),
        (u.CreateWindowExW, H, [wintypes.DWORD, S, S, wintypes.DWORD, ctypes.c_int, ctypes.c_int, ctypes.c_int,
                                ctypes.c_int, H, wintypes.HMENU, wintypes.HINSTANCE, wintypes.LPVOID]),
        (u.DestroyWindow, wintypes.BOOL, [H]),
        (u.PostMessageW, wintypes.BOOL, [H, U, W, L]),
        (u.PostQuitMessage, None, [ctypes.c_int]),
        (u.GetMessageW, wintypes.BOOL, [ctypes.POINTER(wintypes.MSG), H, U, U]),
        (u.TranslateMessage, wintypes.BOOL, [ctypes.POINTER(wintypes.MSG)]),
        (u.DispatchMessageW, LRESULT, [ctypes.POINTER(wintypes.MSG)]),
        (u.RegisterWindowMessageW, U, [S]),
        (u.FindWindowW, H, [S, S]),
        (u.LoadImageW, wintypes.HANDLE, [wintypes.HINSTANCE, S, U, ctypes.c_int, ctypes.c_int, U]),
        (u.LoadIconW, wintypes.HICON, [wintypes.HINSTANCE, wintypes.LPVOID]),
        (u.GetSystemMetrics, ctypes.c_int, [ctypes.c_int]),
        (u.CreatePopupMenu, wintypes.HMENU, []),
        (u.AppendMenuW, wintypes.BOOL, [wintypes.HMENU, U, ctypes.c_size_t, S]),
        (u.SetMenuDefaultItem, wintypes.BOOL, [wintypes.HMENU, U, U]),
        (u.TrackPopupMenu, ctypes.c_int, [wintypes.HMENU, U, ctypes.c_int, ctypes.c_int, ctypes.c_int, H, wintypes.LPVOID]),
        (u.DestroyMenu, wintypes.BOOL, [wintypes.HMENU]),
        (u.GetCursorPos, wintypes.BOOL, [ctypes.POINTER(wintypes.POINT)]),
        (u.SetForegroundWindow, wintypes.BOOL, [H]),
        (s.Shell_NotifyIconW, wintypes.BOOL, [wintypes.DWORD, ctypes.POINTER(NOTIFYICONDATAW)]),
        (k.GetModuleHandleW, wintypes.HMODULE, [S]),
    ):
        fn.restype, fn.argtypes = res, args
    _tray_dlls.update(u=u, s=s, k=k)
    return u, s, k


class Tray:
    """Notification-area icon on its own thread. Clicks come back as ("tray", "show" | "quit") events."""
    NIM_ADD, NIM_MODIFY, NIM_DELETE = 0, 1, 2
    MENU_OPEN, MENU_QUIT = 1, 2

    def __init__(self, events):
        self.events = events
        self.hwnd = None
        self.icons = {}
        self.live = False
        self.tip = f"{APP} · Waiting for a phone"
        self.ok = False
        self.ready = threading.Event()
        self._proc = WNDPROC(self._wndproc)  # keep a reference: Windows calls it
        threading.Thread(target=self._run, name="tray", daemon=True).start()

    def set_state(self, live, tip):
        self.live, self.tip = live, tip
        if self.ok:
            self._notify(self.NIM_MODIFY)

    def stop(self):
        if self.hwnd:
            _tray_api()[0].PostMessageW(self.hwnd, 0x0010, 0, 0)  # WM_CLOSE

    def _load_icons(self):
        u = _tray_api()[0]
        size = u.GetSystemMetrics(49) or 16  # SM_CXSMICON, already scaled for the screen's DPI
        for name, live in (("idle", False), ("live", True)):
            h = None
            try:
                os.makedirs(CONF_DIR, exist_ok=True)
                path = os.path.join(CONF_DIR, f"tray-{name}.ico")
                write_ico(path, sizes=(16, 20, 24, 32, 40, 48), live=live)
                h = u.LoadImageW(None, path, 1, size, size, 0x10)  # IMAGE_ICON, LR_LOADFROMFILE
            except OSError:
                pass
            self.icons[name] = h or u.LoadIconW(None, ctypes.c_void_p(32512))  # IDI_APPLICATION

    def _notify(self, action):
        nid = NOTIFYICONDATAW()
        nid.cbSize = ctypes.sizeof(NOTIFYICONDATAW)
        nid.hWnd = self.hwnd
        nid.uID = 1
        nid.uFlags = 0x1 | 0x2 | 0x4  # NIF_MESSAGE | NIF_ICON | NIF_TIP
        nid.uCallbackMessage = WM_TRAY
        nid.hIcon = self.icons.get("live" if self.live else "idle")
        nid.szTip = self.tip[:127]
        return bool(_tray_api()[1].Shell_NotifyIconW(action, ctypes.byref(nid)))

    def _menu(self, hwnd):
        u = _tray_api()[0]
        m = u.CreatePopupMenu()
        u.AppendMenuW(m, 0, self.MENU_OPEN, f"Open {APP}")
        u.AppendMenuW(m, 0x800, 0, None)  # MF_SEPARATOR
        u.AppendMenuW(m, 0, self.MENU_QUIT, "Quit (stops the server)")
        u.SetMenuDefaultItem(m, self.MENU_OPEN, 0)
        pt = wintypes.POINT()
        u.GetCursorPos(ctypes.byref(pt))
        u.SetForegroundWindow(hwnd)  # so the menu closes when you click elsewhere
        cmd = u.TrackPopupMenu(m, 0x100 | 0x80 | 0x2, pt.x, pt.y, 0, hwnd, None)  # RETURNCMD | NONOTIFY | RIGHTBUTTON
        u.PostMessageW(hwnd, 0, 0, 0)
        u.DestroyMenu(m)
        if cmd == self.MENU_OPEN:
            self.events.put(("tray", "show"))
        elif cmd == self.MENU_QUIT:
            self.events.put(("tray", "quit"))

    def _wndproc(self, hwnd, msg, wparam, lparam):
        u = _tray_api()[0]
        if msg == WM_TRAY:
            ev = lparam & 0xFFFF
            if ev == 0x0202:      # WM_LBUTTONUP: click shows the window
                self.events.put(("tray", "show"))
            elif ev == 0x0205:    # WM_RBUTTONUP: menu
                self._menu(hwnd)
            return 0
        if msg == WM_TRAY_SHOW:
            self.events.put(("tray", "show"))
            return 0
        if msg == self._taskbar_created and self.ok:  # Explorer restarted: put the icon back
            self._notify(self.NIM_ADD)
            return 0
        if msg == 0x0010:         # WM_CLOSE
            u.DestroyWindow(hwnd)
            return 0
        if msg == 0x0002:         # WM_DESTROY
            if self.ok:
                self._notify(self.NIM_DELETE)
            self.ok = False
            u.PostQuitMessage(0)
            return 0
        return u.DefWindowProcW(hwnd, msg, wparam, lparam)

    def _run(self):
        try:
            u, _, k = _tray_api()
            self._taskbar_created = u.RegisterWindowMessageW("TaskbarCreated")
            self._load_icons()
            hinst = k.GetModuleHandleW(None)
            wc = WNDCLASSW()
            wc.lpfnWndProc = self._proc
            wc.hInstance = hinst
            wc.lpszClassName = TRAY_CLASS
            if not u.RegisterClassW(ctypes.byref(wc)):
                return
            # A hidden top-level window (never shown) that receives the icon's messages.
            self.hwnd = u.CreateWindowExW(0, TRAY_CLASS, APP, 0, 0, 0, 0, 0, None, None, hinst, None)
            if not self.hwnd:
                return
            self.ok = self._notify(self.NIM_ADD)
        except (OSError, AttributeError, ValueError):
            self.ok = False
        finally:
            self.ready.set()
        if not self.hwnd:
            return
        msg = wintypes.MSG()
        while u.GetMessageW(ctypes.byref(msg), None, 0, 0) > 0:
            u.TranslateMessage(ctypes.byref(msg))
            u.DispatchMessageW(ctypes.byref(msg))


def show_running_instance():
    """Asks an already running server (maybe hidden in the tray) to show its window."""
    try:
        u = _tray_api()[0]
        h = u.FindWindowW(TRAY_CLASS, None)
        return bool(h) and bool(u.PostMessageW(h, WM_TRAY_SHOW, 0, 0))
    except (OSError, AttributeError):
        return False


# ---------------------------------------------------------------------------
# GUI
# ---------------------------------------------------------------------------

BG, CARD, FG, DIM, ACCENT, GOOD, WARN = "#18161f", "#242130", "#ebe8f5", "#a09bb4", "#7c5cff", "#50d28c", "#ffa94d"


def run_gui(start_minimized, demo=False):
    try:
        ctypes.windll.shcore.SetProcessDpiAwareness(1)
    except (AttributeError, OSError):
        pass
    import tkinter as tk
    from tkinter import font as tkfont

    events = queue.Queue()
    if demo:  # sample values only, nothing is opened on the network
        class DemoSettings:
            pin, port = "428913", DEFAULT_PORT
            def save(self):
                pass
        settings, pc_name, addresses = DemoSettings(), "LIVING-ROOM-PC", lambda: ["192.168.1.42"]
    else:
        settings, pc_name, addresses = Settings(), PC_NAME, local_addresses
    server = Server(settings, lambda m: events.put(("log", m)), lambda c: events.put(("clients", c)))

    root = tk.Tk()
    root.title(f"{APP} · Server")
    root.configure(bg=BG)
    try:  # dark title bar to match the window (Windows 10 20H1+; ignored elsewhere)
        root.update_idletasks()
        hwnd = ctypes.windll.user32.GetParent(root.winfo_id())
        ctypes.windll.dwmapi.DwmSetWindowAttribute(hwnd, 20, ctypes.byref(ctypes.c_int(1)), 4)
    except (AttributeError, OSError):
        pass
    tray = None
    if not demo:
        tray = Tray(events)
        tray.ready.wait(5)
    use_tray = bool(tray and tray.ok)

    icons = {}
    try:
        icons["idle"] = tk.PhotoImage(data=base64.b64encode(icon_png(48)).decode())
        icons["live"] = tk.PhotoImage(data=base64.b64encode(icon_png(48, live=True)).decode())
        root.iconphoto(True, icons["idle"])
    except tk.TclError:
        pass

    base = tkfont.nametofont("TkDefaultFont")
    base.configure(family="Segoe UI", size=10)
    f_small_bold = ("Segoe UI", 8, "bold")
    f_pin = ("Segoe UI", 30, "bold")

    scale = root.winfo_fpixels("1i") / 96.0
    wrap_px = int(440 * scale)
    root.minsize(int(480 * scale), int(560 * scale))
    outer = tk.Frame(root, bg=BG, padx=14, pady=14)
    outer.pack(fill="both", expand=True)

    head = tk.Frame(outer, bg=BG)
    head.pack(fill="x", pady=(0, 12))
    tk.Label(head, text="Vibe", bg=BG, fg=ACCENT, font=("Segoe UI", 17, "bold"), padx=0, bd=0).pack(side="left")
    tk.Label(head, text="Couchpad", bg=BG, fg=FG, font=("Segoe UI", 17, "bold"), padx=0, bd=0).pack(side="left")
    tk.Label(head, text=f"v{VERSION}", bg=BG, fg=DIM, font=("Segoe UI", 9)).pack(side="right", anchor="s", pady=(0, 4))

    def card(title):
        fr = tk.Frame(outer, bg=CARD, padx=14, pady=10)
        fr.pack(fill="x", pady=(0, 10))
        tk.Label(fr, text=title.upper(), bg=CARD, fg=DIM, font=f_small_bold).pack(anchor="w")
        return fr

    def label(parent, text="", fg=FG, font=None, **kw):
        l = tk.Label(parent, text=text, bg=CARD, fg=fg, justify="left", anchor="w", wraplength=wrap_px, **kw)
        if font:
            l.configure(font=font)
        l.pack(anchor="w", fill="x")
        return l

    def button(parent, text, cmd):
        return tk.Button(parent, text=text, command=cmd, bg=CARD, fg=FG, activebackground=ACCENT, activeforeground="white",
                         relief="solid", bd=1, highlightthickness=0, padx=10, pady=3, cursor="hand2")

    # Connect card
    c1 = card("Connect your phone")
    pin_row = tk.Frame(c1, bg=CARD)
    pin_row.pack(anchor="w", fill="x")
    tk.Label(pin_row, text="PIN", bg=CARD, fg=DIM, font=("Segoe UI", 14)).pack(side="left", padx=(0, 10))
    pin_label = tk.Label(pin_row, text="", bg=CARD, fg=FG, font=f_pin)
    pin_label.pack(side="left")

    def show_pin():
        pin_label.configure(text=f"{settings.pin[:3]} {settings.pin[3:]}")

    def regen_pin():
        settings.pin = new_pin()
        settings.save()
        show_pin()
        server.disconnect_all()
        events.put(("log", "New PIN made. Connected phones were disconnected."))

    button(pin_row, "New PIN", regen_pin).pack(side="left", padx=16)
    show_pin()
    label(c1, f"PC name: {pc_name}")
    addr_label = label(c1)
    hint_label = label(c1, fg=DIM, font=("Segoe UI", 9))

    def refresh_addresses():
        ips = addresses()
        if not ips:
            addr_label.configure(text="No network found. Connect this PC to Wi-Fi or Ethernet.")
            hint_label.configure(text="")
        else:
            addr_label.configure(text="Address: " + "   or   ".join(f"{ip}:{settings.port}" for ip in ips))
            if demo or os.path.exists(APK_PATH):
                hint_label.configure(text=f"No app on the phone yet? Open  http://{ips[0]}:{settings.port}  in the phone's browser to download it.")
            else:
                hint_label.configure(text="Phone and PC must be on the same Wi-Fi. The app finds this PC by itself.")
        root.after(15000, refresh_addresses)

    # Status card
    c2 = card("Status")
    status_label = label(c2, "Starting...", font=("Segoe UI", 11))
    fw_label = label(c2, "Firewall: checking...", fg=DIM, font=("Segoe UI", 9))
    row = tk.Frame(c2, bg=CARD)
    row.pack(anchor="w", pady=(6, 0))

    def check_firewall():
        if demo:
            events.put(("fw", True))
            return

        def work():
            ok = firewall_rule_exists()
            events.put(("fw", ok))
        threading.Thread(target=work, daemon=True).start()

    def fix_firewall():
        if add_firewall_rules(settings.port):
            events.put(("log", "Asked Windows to allow VibeCouchpad through the firewall."))
            root.after(4000, check_firewall)
        else:
            events.put(("log", "Firewall change was cancelled."))

    button(row, "Allow through firewall", fix_firewall).pack(side="left", padx=(0, 8))
    button(row, "Disconnect all", server.disconnect_all).pack(side="left")

    # Options card
    c3 = card("Options")
    auto_var = tk.BooleanVar(value=True if demo else get_autostart())

    def toggle_auto():
        if demo:
            return
        try:
            set_autostart(auto_var.get())
        except OSError as e:
            events.put(("log", f"Could not change autostart: {e}"))

    tk.Checkbutton(c3, text="Start with Windows (in the system tray)" if use_tray or demo else "Start with Windows (minimized)",
                   variable=auto_var, command=toggle_auto, bg=CARD, fg=FG,
                   selectcolor=BG, activebackground=CARD, activeforeground=FG, anchor="w").pack(anchor="w")
    if use_tray or demo:
        label(c3, "Minimize to tuck the window into the system tray, next to the clock. "
                  "Closing the window stops the server.", fg=DIM, font=("Segoe UI", 9))

    # Log
    tk.Label(outer, text="LOG", bg=BG, fg=DIM, font=f_small_bold).pack(anchor="w")
    log_box = tk.Text(outer, height=8, bg=CARD, fg=DIM, bd=0, highlightthickness=0, font=("Consolas", 9), wrap="word")
    log_box.pack(fill="both", expand=True)
    log_box.configure(state="disabled")

    def add_log(msg):
        log_box.configure(state="normal")
        log_box.insert("end", time.strftime("%H:%M:%S  ") + msg + "\n")
        if int(log_box.index("end-1c").split(".")[0]) > 500:
            log_box.delete("1.0", "100.0")
        log_box.see("end")
        log_box.configure(state="disabled")

    def pump():
        try:
            while True:
                kind, val = events.get_nowait()
                if kind == "log":
                    add_log(val)
                elif kind == "tray":
                    if val == "show":
                        show_window()
                    elif val == "quit":
                        on_close()
                        return
                elif kind == "clients":
                    if tray:
                        tray.set_state(bool(val), f"{APP} · " + ("Connected: " + ", ".join(val) if val else "Waiting for a phone"))
                    if val:
                        status_label.configure(text="Connected: " + ", ".join(val), fg=GOOD)
                        if "live" in icons:
                            root.iconphoto(True, icons["live"])
                    else:
                        status_label.configure(text="Waiting for a phone...", fg=FG)
                        if "idle" in icons:
                            root.iconphoto(True, icons["idle"])
                elif kind == "fw":
                    if val:
                        fw_label.configure(text="Firewall: allowed", fg=GOOD)
                    elif val is None:
                        fw_label.configure(text="Firewall: unknown", fg=DIM)
                    else:
                        fw_label.configure(text='Firewall: not set up yet. If the phone can\'t find or reach this PC, click "Allow through firewall".', fg=WARN)
        except queue.Empty:
            pass
        root.after(100, pump)

    try:
        if demo:
            for m in ("Listening on TCP port 47800", "Auto-discovery on UDP port 47801",
                      "Connected: Pixel 8 (192.168.1.57)"):
                events.put(("log", m))
            events.put(("clients", ["Pixel 8 (192.168.1.57)"]))
        else:
            server.start()
        status_label.configure(text="Waiting for a phone...")
    except OSError as e:
        status_label.configure(text=f"Port {settings.port} is busy. Is VibeCouchpad already running?", fg=WARN)
        add_log(f"Could not open port {settings.port}: {e}")

    refresh_addresses()
    check_firewall()
    pump()

    def show_window():
        root.deiconify()
        root.lift()
        root.attributes("-topmost", True)  # come to the front even when another app has focus
        root.after(300, lambda: root.attributes("-topmost", False))
        root.focus_force()

    def on_unmap(e):
        # Minimize button: hide the window (and its taskbar button) and keep only the tray icon.
        if e.widget is root and use_tray and root.state() == "iconic":
            root.after_idle(root.withdraw)

    def on_close():
        if tray:
            tray.stop()
        server.stop()
        root.destroy()

    root.bind("<Unmap>", on_unmap)
    root.protocol("WM_DELETE_WINDOW", on_close)
    if start_minimized:
        if use_tray:
            root.withdraw()
        else:
            root.iconify()
    root.mainloop()


def run_headless():
    settings = Settings()

    def log(m):
        print(time.strftime("%H:%M:%S  ") + m, flush=True)

    server = Server(settings, log, lambda c: log("Clients: " + (", ".join(c) or "none")))
    server.start()
    log(f"PC name {PC_NAME}, PIN {settings.pin}, addresses {', '.join(local_addresses())}")
    try:
        while True:
            time.sleep(1)
    except KeyboardInterrupt:
        server.stop()


def _single_instance():
    """Returns False if another copy is already running."""
    kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
    kernel32.CreateMutexW.restype = wintypes.HANDLE
    h = kernel32.CreateMutexW(None, False, "Local\\VibeCouchpadServerSingleton")
    globals()["_mutex_handle"] = h
    return ctypes.get_last_error() != 183  # ERROR_ALREADY_EXISTS


def main():
    args = sys.argv[1:]
    if args[:1] == ["--write-ico"] and len(args) == 2:
        write_ico(args[1])
        return
    if args[:1] == ["--print-pin"]:
        print(Settings().pin)
        return
    if "--nogui" in args:
        run_headless()
        return
    if "--demo" in args:
        run_gui(False, demo=True)
        return
    if not _single_instance():
        if not show_running_instance():
            ctypes.windll.user32.MessageBoxW(None, "VibeCouchpad Server is already running.\n"
                                             "Look for it in the taskbar or the system tray.", "VibeCouchpad", 0x40)
        return
    run_gui("--minimized" in args)


if __name__ == "__main__":
    main()
