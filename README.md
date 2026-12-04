<p align="center">
  <img src="docs/images/hero.png" alt="VibeCouchpad: your phone as a keyboard and touchpad for Windows" width="100%">
</p>

<p align="center">
  <a href="LICENSE"><img alt="License: MIT" src="https://img.shields.io/badge/license-MIT-7C5CFF?style=flat-square"></a>
  <img alt="Android 8+" src="https://img.shields.io/badge/Android-8%2B-50D28C?style=flat-square&logo=android&logoColor=white">
  <img alt="Windows 10 / 11" src="https://img.shields.io/badge/Windows-10%20%7C%2011-4CC2FF?style=flat-square&logo=windows&logoColor=white">
  <img alt="Python 3.8+" src="https://img.shields.io/badge/server-Python%203.8%2B-FFA94D?style=flat-square&logo=python&logoColor=white">
  <img alt="No dependencies" src="https://img.shields.io/badge/dependencies-none-A09BB4?style=flat-square">
</p>

<p align="center">
  <b>Your Android phone becomes a wireless keyboard and touchpad for your Windows PC.</b><br>
  Made for the couch: the PC is on the TV, there's a gamepad in your hand, and you suddenly need to type a password.
</p>

<p align="center">
  <a href="#-get-started"><b>Get started</b></a> ·
  <a href="#-features"><b>Features</b></a> ·
  <a href="#-screenshots"><b>Screenshots</b></a> ·
  <a href="docs/GUIDE.md"><b>Full guide</b></a> ·
  <a href="#-faq"><b>FAQ</b></a>
</p>

---

## ✨ Features

|   |   |
|---|---|
| 🖐️ **A real touchpad** | Tap to click, two-finger scroll with momentum, pinch to zoom, tap-and-drag, three-finger swipes. Left and Right buttons you can actually hold. |
| ⌨️ **Type in any language** | Uses your phone's own keyboard, so swipe typing, voice typing, emoji and autocorrect all work. Text shows up on the PC as you type. |
| 🎹 **Full PC keyboard** | Esc, F1–F12, Ctrl / Alt / Win, arrows. Keys really go down and up, so shortcuts, held keys and games work. Turn the phone sideways for a full-width keyboard. |
| ⭐ **Saved PCs** | Every PC you connect to is remembered. Tap to connect, rename it, or put a *Connect to…* shortcut on your home screen. |
| 🔍 **Finds your PC by itself** | No IP addresses to type. Protected by a 6-digit PIN, and it reconnects on its own. |
| ⚡ **Shortcut strip** | Copy, Paste, Undo, Alt+Tab, Task View, Snip, Task Manager, volume, media keys and more, one tap away. |
| 🧺 **Stays out of the way** | The PC side lives in the system tray: minimize it and it sits next to the clock, and it can start with Windows. |
| 🪶 **Tiny and dependency-free** | A ~45 KB app with no libraries, and a single Python file on the PC with nothing to install. |

## 📸 Screenshots

<table>
  <tr>
    <td align="center" width="33%"><img src="docs/images/touchpad.png" alt="Touchpad screen" width="250"></td>
    <td align="center" width="33%"><img src="docs/images/connect.png" alt="Connect screen with saved PCs" width="250"></td>
    <td align="center" width="33%"><img src="docs/images/settings.png" alt="Settings screen" width="250"></td>
  </tr>
  <tr>
    <td align="center"><b>Touchpad</b><br><sub>Shortcut strip, typing box, pad and buttons</sub></td>
    <td align="center"><b>Saved PCs</b><br><sub>One tap to connect, or found on your Wi-Fi</sub></td>
    <td align="center"><b>Settings</b><br><sub>Speed, scrolling, gestures, haptics</sub></td>
  </tr>
</table>

<p align="center">
  <img src="docs/images/keyboard-landscape.png" alt="Full PC keyboard in landscape" width="88%"><br>
  <b>Full PC keyboard</b> · <sub>sideways for full width, keys keep their natural shape</sub>
</p>

<p align="center">
  <img src="docs/images/server.png" alt="The server window on the PC" width="440"><br>
  <b>The PC side</b> · <sub>shows the PIN and address, and gets through the firewall in one click</sub>
</p>

## 🚀 Get started

<p align="center">
  <a href="https://github.com/prisma-focal/VibeCouchpad/releases/latest/download/VibeCouchpad.apk"><img alt="Download the Android app" src="https://img.shields.io/badge/Download-Android%20app%20(APK)-7C5CFF?style=for-the-badge&logo=android&logoColor=white"></a>
  &nbsp;
  <a href="https://github.com/prisma-focal/VibeCouchpad/releases/latest/download/VibeCouchpadServer.pyw"><img alt="Download the Windows server" src="https://img.shields.io/badge/Download-Windows%20server-4CC2FF?style=for-the-badge&logo=windows&logoColor=white"></a>
</p>

**1. On the PC**: open **PowerShell** (Start menu → type *PowerShell*) and paste:

```powershell
irm https://github.com/prisma-focal/VibeCouchpad/releases/latest/download/install.ps1 | iex
```

The installer checks for Python (and offers to install it if it's missing), adds Start menu and desktop shortcuts and
an entry in **Settings → Apps** so you can uninstall it, then starts the server. No admin rights needed, and running
it again updates to the latest version. In the server window, click **Allow through firewall** once, and tick
**Start with Windows** if you want it always ready. Minimizing the window tucks it into the system tray.

<sub>Prefer doing it by hand? Install <a href="https://www.python.org/downloads/">Python 3.8+</a>, download
<a href="https://github.com/prisma-focal/VibeCouchpad/releases/latest/download/VibeCouchpadServer.pyw"><code>VibeCouchpadServer.pyw</code></a>
and double-click it. You can <a href="install.ps1">read the installer</a> before running it.</sub>

**2. On the phone**: download the
[**Android app**](https://github.com/prisma-focal/VibeCouchpad/releases/latest/download/VibeCouchpad.apk)
and open it (allow installing from your browser if asked).

<sub>Prefer to build it yourself? <code>powershell -ExecutionPolicy Bypass -File .\build-android.ps1</code> installs Java and
the Android SDK if needed (you accept Google's SDK license once), builds the APK and puts it next to the server, which
then offers it to phones at <code>http://&lt;PC address&gt;:47800</code>.</sub>

**3. On the phone**: open **VibeCouchpad**, tap your PC and type the PIN shown on the PC. That's it. 🛋️

> Running a gaming VM or a headless box? Run the server **inside the Windows machine you want to control**
> (the VM, not the host). Phone and PC just need to be on the same network.

## 🖐️ Gestures

| Do this on the pad | You get |
|---|---|
| Tap / two-finger tap / three-finger tap | Left / right / middle click |
| Two fingers up or down (flick to keep going) | Scroll |
| Pinch | Zoom (Ctrl + wheel) |
| Tap, then touch again and drag | Drag, select text |
| Three fingers up / down / sideways | Task View / desktop / previous app |

**Ctrl, Shift, Alt, Win** are sticky: tap once for the next key or click, double-tap to lock.
So *Ctrl* and then a tap on the pad is a Ctrl+click.

## ⚙️ How it works

```mermaid
flowchart LR
    A["📱 Android app"] -- "Wi-Fi · TCP 47800 (commands)<br/>UDP 47801 (auto-discovery)" --> B["🖥️ VibeCouchpad Server<br/>(Python, on the PC)"]
    B -- "Windows SendInput" --> C["🖱️ Mouse + ⌨️ keyboard"]
```

The app sends small text commands (move, click, key, text) and the server turns them into real input with
Windows' `SendInput`. If the connection drops, the PC releases every key and button, so nothing gets stuck.
The wire format is documented in [docs/PROTOCOL.md](docs/PROTOCOL.md).

## ❓ FAQ

<details>
<summary><b>The phone can't find my PC</b></summary>

Both need to be on the same network. Guest Wi-Fi and "AP isolation" block devices from seeing each other.
Click **Allow through firewall** in the server window. You can always type the address the server shows.
</details>

<details>
<summary><b>Is it secure?</b></summary>

Your PIN is never sent over the network. The phone proves it knows it with an HMAC-SHA256 challenge, and after
8 wrong PINs a device is blocked for 5 minutes. Keystrokes are <b>not encrypted</b> on the Wi-Fi (same as most
remote-keyboard apps), so use it on your home network, not on public Wi-Fi.
</details>

<details>
<summary><b>It doesn't work in some windows</b></summary>

Windows doesn't let normal apps control windows running as administrator (Task Manager, installers). Run the
server as administrator if you need that. Ctrl+Alt+Del and Win+L can't be sent by any app.
</details>

<details>
<summary><b>Does it work with Moonlight, Parsec or games?</b></summary>

Yes, the input is real Windows input. Apps that capture the mouse (game streaming clients, many games) get the
movement directly instead of the Windows cursor, which is usually what you want.
</details>

<details>
<summary><b>iPhone? Mac? Linux?</b></summary>

Not yet: it's Android → Windows today. The protocol is small and documented, so ports are very welcome.
</details>

More answers, every setting and the project layout are in the **[full guide](docs/GUIDE.md)**.

## 🤝 Contributing

Issues and pull requests are welcome. The code is deliberately plain: Java with no libraries on Android, and a
single standard-library Python file on Windows.

- Server end-to-end test: start the server, then run `python server/test_client.py`
- Screenshots in this README are rendered from the real app: see [tools/make_readme_images.py](tools/make_readme_images.py)

## 📄 License

[MIT](LICENSE): do what you like with it. If it saves your couch session, a ⭐ is appreciated.
