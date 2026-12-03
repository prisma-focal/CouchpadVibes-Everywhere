# CouchpadVibes wire protocol (v1)

Everything is UTF-8 text, one command per line, `\n` terminated.

## Discovery (UDP, port 47801)

Phone broadcasts:   `COUCHPAD_DISCOVER 1`
PC replies unicast: `COUCHPAD_SERVER 1 <tcpPort> <base64(pcName)>`

(The project used to be called Vibekeys. The server still answers `VIBEKEYS_DISCOVER` and
`VIBEKEYS 1` from app builds made before the rename, replying with the matching old words.)

## Session (TCP, port 47800)

```
phone -> COUCHPAD 1
pc    -> CHALLENGE <nonceHex>
phone -> AUTH <hex(HMAC-SHA256(key=PIN, msg=nonceHex))> <base64(deviceName)>
pc    -> OK <base64(pcName)>        | ERR pin | ERR locked
```

The PIN itself never travels over the network. After 8 wrong PINs from one
address, that address is locked out for 5 minutes.

If the first line on the TCP port is an HTTP request (`GET ...`), the server
answers with a small web page that lets the phone download `CouchpadVibes.apk`.

## Commands (phone -> PC, after OK)

| Command          | Meaning                                                        |
|------------------|----------------------------------------------------------------|
| `PING`           | keep-alive; PC answers `PONG`. Sent every 3 s.                 |
| `M dx dy`        | relative mouse move                                            |
| `B L\|R\|M\|X1\|X2 D\|U` | mouse button down/up                                   |
| `C L\|R\|M`      | click (down+up)                                                |
| `S dx dy`        | scroll, wheel units (120 = one notch). +dy = up, +dx = right   |
| `Z n`            | zoom (Ctrl + wheel), n in wheel units                          |
| `K vk D\|U`      | Windows virtual-key down/up                                    |
| `P vk mods`      | press vk with modifiers held. mods: 1=Ctrl 2=Shift 4=Alt 8=Win |
| `T base64`       | type Unicode text (layout independent). `\n` = Enter, `\t` = Tab |
| `R`              | release every key/button this session holds                    |

When a session ends (disconnect, timeout, Wi-Fi drop) the PC releases every key
and button that session was holding, so nothing stays stuck.
