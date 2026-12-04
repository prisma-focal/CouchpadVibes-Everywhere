# VibeCouchpad: full guide

[← Back to the README](../README.md)

Turn an Android phone into a **wireless keyboard and touchpad for a Windows PC**, over Wi-Fi.

- **Touchpad** with laptop gestures: tap to click, two-finger scroll with momentum, pinch to zoom,
  tap-and-drag, three-finger swipes, plus real Left / wheel / Right buttons you can hold.
- **Typing** with the phone's own keyboard: any language, emoji, swipe typing and voice typing.
  Text appears live on the PC, and autocorrections are applied there too.
- **Full PC keyboard** tab with Esc, F1–F12, Ctrl/Alt/Win/AltGr and arrows, with real key-down/up
  so held keys, combos and games work.
- **Shortcut strip**: Copy, Paste, Undo, Alt+Tab, Task View, Snip, Task Manager, volume, media, F-keys…
- **Sticky modifiers**: tap Ctrl and it applies to the next key or click. Double-tap to lock it.
- **Finds the PC by itself** on the Wi-Fi, protected by a 6-digit PIN. Reconnects automatically.
- **Saved PCs**: every PC you connect to is remembered. Tap to connect, rename it, or put a
  "Connect to …" shortcut on the home screen (also shown when you long-press the app icon).
- If the connection drops, the PC releases every key and button it was holding, so nothing stays stuck.

```
 Android app  ──Wi-Fi──►  VibeCouchpad Server (Windows)  ──SendInput──►  mouse + keyboard
   TCP 47800 (commands)   UDP 47801 (auto-discovery)
```

## Setup

### 1. PC: start the server

Easiest: paste this in PowerShell. It installs (or updates) the server with shortcuts and an uninstaller,
and offers to install Python if it's missing:

```powershell
irm https://github.com/prisma-focal/VibeCouchpad/releases/latest/download/install.ps1 | iex
```

Or double-click **`server\VibeCouchpadServer.pyw`**. It needs Python 3.8+ (from python.org) and nothing else.
Uninstall the installed version from **Settings → Apps → VibeCouchpad** (your PIN is kept in
`%APPDATA%\VibeCouchpad`).

The window shows the **PIN**, the PC's address and the connection status.
Click **Allow through firewall** once (Windows asks for admin approval) so the phone can reach it.
Tick **Start with Windows** if you want it always available (it starts hidden in the system tray).
Minimizing the window hides it in the system tray, next to the clock: click the tray icon to open it again,
or right-click it for *Open* and *Quit*. Closing the window stops the server. Starting the server again while
it's already running just brings up its window.

### 2. Build the Android app (once)

```powershell
powershell -ExecutionPolicy Bypass -File .\build-android.ps1
```

The first run downloads Java 17 and the Android SDK if they're missing and shows **Google's Android
SDK license, which you have to accept (type `y`)**. It then builds `dist\VibeCouchpad.apk` and copies it
next to the server. If a phone with USB debugging is plugged in, it installs the app on it.

You can also open the `android` folder in Android Studio and press Run.

### 3. Phone: install and connect

1. With the server running, open **`http://<PC address>:47800`** in the phone's browser (the server
   window shows the exact link) and tap **Download the Android app**. Open the file. If asked,
   allow installing apps from your browser.
2. Open **VibeCouchpad**. Your PC shows up under *PCs on this Wi-Fi*. Tap it and type the PIN.

## Using it

| On the touchpad            | Does                                  |
|----------------------------|---------------------------------------|
| Move one finger            | Move the pointer                      |
| Tap                        | Left click                            |
| Tap, then touch again and drag | Drag / select text (double-tap = double-click) |
| Two-finger tap             | Right click                           |
| Three-finger tap           | Middle click                          |
| Two-finger drag            | Scroll (flick to keep scrolling)      |
| Pinch                      | Zoom (Ctrl + wheel)                   |
| Three-finger swipe up / down | Task View / show desktop            |
| Three-finger swipe sideways | Switch to the previous app (Alt+Tab) |

- **Buttons under the pad** really hold while touched. Hold *Left* with one finger and move with another to drag.
  Drag up/down on the middle strip to scroll.
- **Typing box** ("Tap to type on the PC"): uses your phone keyboard. Backspace and Enter are sent as you'd expect.
  Turn off autocorrect in Settings for passwords, code or terminals.
- **Keyboard tab**: a full PC keyboard with keys kept at their natural shape. Turn the phone sideways
  and it fills the screen. In portrait, the touchpad stays above it when there's room.
- **Switching PCs**: tap the status at the top to open the connect screen. *Saved PCs* connect with one tap.
  Use ⋮ to rename one, add it to the home screen, or forget it.
- **Ctrl / Shift / Alt / Win** (strip or keyboard): tap = next key or click only, double-tap = locked, tap again = off.
  So *Ctrl* then a click on the touchpad is a Ctrl+click.
- **Settings (⚙)**: pointer speed and acceleration, scroll speed, natural scrolling, tap-to-click, momentum,
  gestures, vibration, keep screen on, autocorrect, forget this PC.

## Troubleshooting

- **Phone can't find the PC**: both must be on the same Wi-Fi (guest networks and "AP isolation" block this).
  Click *Allow through firewall* in the server. You can always type the address the server shows.
- **Wrong PIN / blocked**: the PIN is in the server window (*New PIN* makes a new one and disconnects phones).
  After 8 wrong PINs a phone is blocked for 5 minutes.
- **Nothing happens in some windows**: Windows doesn't let normal apps control windows running as
  administrator (Task Manager, installers). Run the server as administrator if you need that.
- **Games / remote-desktop clients** (e.g. Moonlight, Parsec) that capture the mouse receive the movement
  instead of the Windows cursor. That's expected.
- **Can't be sent**: Ctrl+Alt+Del and Win+L. Windows reserves them for the real keyboard.
- **Symbol keys on the Keyboard tab** (`; ' [ ] \ / = -` …) follow the PC's keyboard layout, like a real keyboard.
  Letters, digits and everything typed in the typing box come out right on any layout.

## Security

The PIN is never sent over the network. The phone proves it knows it with an HMAC-SHA256 challenge.
Keystrokes themselves are **not encrypted** on the Wi-Fi (same as most remote-keyboard apps), so use it on your
home network, not on public Wi-Fi. The server only accepts input from phones that passed the PIN check, and
only serves the app download page otherwise.

## Project layout

```
server/VibeCouchpadServer.pyw  Windows server (Python standard library only: sockets, ctypes SendInput, tkinter)
server/test_client.py           End-to-end test that acts as the phone (run with the server running)
android/                        Android app (Java, no third-party libraries, minSdk 26 / Android 8+)
  app/src/main/java/com/vibecouchpad/app/net/   Protocol, connection, discovery (plain Java)
  app/src/test/.../ScreenshotsTest.java          Renders the app screens to PNG (for the README)
  jvmtest/JvmProtoTest.java                      Runs the app's networking code on a PC against the live server
build-android.ps1               One-command APK build
docs/PROTOCOL.md                Wire protocol
tools/make_readme_images.py     Builds the README images (see the comments at the top)
```

Signing key: `android\keystore.properties` and the `.jks` file it names (both stay out of git). **Back them up.**
Updates of the app must be signed with the same key, or Android refuses to install them over the old version.
