"""
End-to-end test for VibeCouchpadServer: acts like the phone.
Run the server first (python VibeCouchpadServer.pyw --nogui), then: python test_client.py
It moves the mouse a little and back, scrolls 0, and types only into its own test window.
"""
import base64
import ctypes
import hashlib
import hmac
import json
import os
import socket
import subprocess
import sys
import time
from ctypes import wintypes

HOST, PORT = "127.0.0.1", 47800
here = os.path.dirname(os.path.abspath(__file__))
pin = json.load(open(os.path.join(os.environ["APPDATA"], "VibeCouchpad", "settings.json")))["pin"]
ok_count = 0


def check(name, cond, detail=""):
    global ok_count
    print(("PASS " if cond else "FAIL ") + name + (f"  ({detail})" if detail else ""))
    if not cond:
        sys.exit(1)
    ok_count += 1


def connect(p):
    s = socket.create_connection((HOST, PORT), timeout=5)
    f = s.makefile("rb")
    s.sendall(b"VIBECOUCHPAD 1\n")
    ch = f.readline().decode().strip().split(" ")
    assert ch[0] == "CHALLENGE", ch
    mac = hmac.new(p.encode(), ch[1].encode(), hashlib.sha256).hexdigest()
    s.sendall(f"AUTH {mac} {base64.b64encode(b'TestPhone').decode()}\n".encode())
    return s, f, f.readline().decode().strip()


# 1. discovery
u = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
u.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
u.settimeout(2)
u.sendto(b"VIBECOUCHPAD_DISCOVER 1", ("127.0.0.1", 47801))
data, addr = u.recvfrom(1024)
parts = data.decode().split(" ")
check("discovery reply", parts[0] == "VIBECOUCHPAD_SERVER" and parts[2] == str(PORT), data.decode())

# 2. wrong pin rejected
bad = "000000" if pin != "000000" else "111111"
s, f, resp = connect(bad)
check("wrong PIN rejected", resp == "ERR pin", resp)
s.close()

# 3. http page
s = socket.create_connection((HOST, PORT), timeout=5)
s.sendall(b"GET / HTTP/1.1\r\nHost: x\r\n\r\n")
page = b""
while True:
    chunk = s.recv(65536)
    if not chunk:
        break
    page += chunk
check("HTTP download page", page.startswith(b"HTTP/1.1 200") and b"VibeCouchpad" in page)
s.close()

# 4. good pin + ping
s, f, resp = connect(pin)
check("correct PIN accepted", resp.startswith("OK "), resp)
s.sendall(b"PING\n")
check("ping/pong", f.readline().decode().strip() == "PONG")

# 5. mouse move
user32 = ctypes.windll.user32
pt = wintypes.POINT()
user32.GetCursorPos(ctypes.byref(pt))
x0, y0 = pt.x, pt.y
dx = 40 if x0 < 500 else -40
s.sendall(f"M {dx} 0\n".encode())
s.sendall(b"PING\n"); f.readline()
time.sleep(0.15)
user32.GetCursorPos(ctypes.byref(pt))
moved = pt.x - x0
check("mouse moves", moved != 0 and (moved > 0) == (dx > 0), f"asked {dx}, cursor moved {moved}px")
s.sendall(f"M {-dx} 0\n".encode())
s.sendall(b"S 0 0\n")
s.sendall(b"PING\n"); f.readline()

# 6. typing into our own window (only if it can get focus)
script = r'''
import tkinter as tk, sys
r = tk.Tk(); r.title("VibeCouchpadTypeTest"); r.geometry("300x80+50+50"); r.attributes("-topmost", True)
e = tk.Entry(r); e.pack(fill="x"); e.focus_force()
def done(): print("TEXT=" + e.get().encode("unicode_escape").decode()); sys.stdout.flush(); r.destroy()
r.after(400, lambda: (r.lift(), r.focus_force(), e.focus_force())); r.after(3500, done); r.mainloop()
'''
proc = subprocess.Popen([sys.executable, "-c", script], stdout=subprocess.PIPE, text=True)
time.sleep(1.2)
title = ctypes.create_unicode_buffer(256)
user32.GetWindowTextW(user32.GetForegroundWindow(), title, 256)
if title.value == "VibeCouchpadTypeTest":
    text = "Olá 👋 vibe"
    s.sendall(f"T {base64.b64encode(text.encode()).decode()}\n".encode())
    s.sendall(b"P 65 2\n")         # Shift+A
    s.sendall(b"K 8 D\nK 8 U\n")   # Backspace (removes the A)
    s.sendall(b"P 66 0\n")         # b
    out = proc.communicate(timeout=10)[0]
    got = out.strip().split("TEXT=", 1)[-1].encode().decode("unicode_escape")
    check("unicode typing + keys", got == text + "b", repr(got))
else:
    proc.kill()
    print(f"SKIP typing test: test window didn't get focus (foreground is {title.value!r})")

# 7. held key released on disconnect
s.sendall(b"K 160 D\n")  # Left Shift down
s.sendall(b"PING\n"); f.readline()
time.sleep(0.1)
held = user32.GetAsyncKeyState(0xA0) & 0x8000
f.close()
s.close()
time.sleep(0.5)
released = not (user32.GetAsyncKeyState(0xA0) & 0x8000)
check("held key released on disconnect", released, f"was held={bool(held)}")

print(f"\nAll {ok_count} checks passed.")
