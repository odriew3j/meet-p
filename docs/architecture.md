# Architecture

## Logical map

```mermaid
flowchart LR
  subgraph Client["Browser client (web/index.html)"]
    UI[UI + tiles] --> WSC[WebSocket client]
    CAP[getUserMedia / getDisplayMedia] --> UI
  end
  subgraph Server["Server (meetp/)"]
    HTTP[HTTP: serves index.html] --- WSS[WebSocket endpoint]
    WSS --> DISP[Command dispatcher @handles]
    DISP --> REG[RoomRegistry / Room / Member]
    WSS --> RELAY[Media relay]
  end
  WSC -- "control + chat: JSON text frames (TCP)" --> WSS
  WSC -- "media: binary frames (TCP)" --> RELAY
```

Three traffic types:

| Traffic | Channel | Why |
|---|---|---|
| Control / signaling | JSON text frame over WebSocket (TCP) | small, needs reliability and order |
| Chat | JSON text frame over WebSocket (TCP) | small, needs reliability |
| Media | binary frame over WebSocket (TCP) through the server relay | simple and works in browsers; trade-off in `media-model.md` |

## Physical map (test environment, example addresses)

```mermaid
flowchart LR
  S["Server PC 192.168.1.10 : 8765/tcp"] --- SW((LAN switch / Wi-Fi))
  SW --- A["Client A 192.168.1.11"]
  SW --- B["Client B 192.168.1.12"]
  SW --- C["Client C 192.168.1.13"]
```

## Flows

1. **Join:** client opens a WebSocket, sends `join`; the server validates, registers the member, answers `joined` and announces `member_joined`.
2. **Media:** the client sends `[kind][payload]`; the server prefixes the sender name and forwards to the other members only.
3. **Leave or drop:** `leave` closes cleanly; a dead connection is found by ping/pong (10 s interval, 10 s timeout); both end in `member_left` and, if needed, release of the share lock.
4. **Reconnect:** the client retries with exponential backoff and the same token, so the server replaces the stale session instead of rejecting the name.

## Why no STUN/TURN/ICE

STUN, TURN and ICE help two peers find a direct path through NAT. Here every client only opens an outbound TCP connection to one server with a known address, and the server forwards all traffic, so clients never need to reach each other directly and NAT traversal is not needed.

## Design notes

- SRP: protocol, domain and transport are separate modules.
- OCP: new message types are added with `@handles("type")`.
- DIP: the domain (`rooms.py`) does not import the transport.
- Repository: `RoomRegistry`. Command registry: `HANDLERS`.
