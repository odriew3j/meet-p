# Meet-P

[![CI](https://github.com/odriew3j/meet-p/actions/workflows/ci.yml/badge.svg)](https://github.com/odriew3j/meet-p/actions/workflows/ci.yml)
[![CodeQL](https://github.com/odriew3j/meet-p/actions/workflows/codeql.yml/badge.svg)](https://github.com/odriew3j/meet-p/actions/workflows/codeql.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-green.svg)](LICENSE)

Client-server online meeting system for a Computer Networks course. Users join a room by code, see and hear each other, chat and share their screen. All traffic, including media, goes through a server written for this project (Python, `asyncio` and `websockets`). The focus is the network side: application protocol, transport choices, connection management, basic security and traffic analysis.

Team (Group 1): Mohammad Mousavi (محمد موسوی), Sajjad Hashemi (سجاد هاشمی)

## Features

Rooms and presence, text chat, audio/video relay, mic/camera toggles, screen share (one sharer at a time), heartbeat, automatic reconnect, web client served by the server, optional HTTPS/WSS. See [docs/requirements-matrix.md](docs/requirements-matrix.md) for every requirement ID, its status and its test.

## Prerequisites

- Python 3.12 or newer
- A modern Chrome (recommended) or Edge on every client device
- Server and clients on the same network, port 8765/tcp allowed in the server's firewall

## Install

```bash
python -m venv .venv
.venv\Scripts\activate          # Linux/macOS: source .venv/bin/activate
pip install -r requirements.txt
python -m pytest -q             # optional: 10 tests should pass
```

## Run the server

```bash
python -m meetp.server
```

Configuration (environment variables):

| Variable | Default | Meaning |
|---|---|---|
| `MEETP_HOST` | `0.0.0.0` | listen address |
| `MEETP_PORT` | `8765` | listen port |
| `MEETP_CAPACITY` | `8` | maximum members per room (minimum 4) |
| `MEETP_TLS_CERT`, `MEETP_TLS_KEY` | unset | enable HTTPS/WSS |

Browsers allow camera and microphone only on HTTPS or `localhost`. For other devices use HTTPS: see [docs/deployment.md](docs/deployment.md) (mkcert for a LAN, Docker, or Caddy for a public server).

## Connect devices

1. Find the server's IP address (for example `192.168.1.10`).
2. On every device open `https://192.168.1.10:8765` (or `http://127.0.0.1:8765` on the server itself).
3. Enter a display name and a room code (empty creates a random code), then Join. Use "Copy invite link" to invite others.

Terminal client (text chat only): `python -m meetp.client wss://192.168.1.10:8765 ali ROOMCODE`.

## Manual test (instructor scenario)

3-4 users join, talk with audio/video, chat, toggle mic and camera, share the screen and stop it, one user leaves, one user loses the network and reconnects, joining with a duplicate name is rejected.

## Architecture

| Layer | File | Responsibility |
|---|---|---|
| Protocol | `meetp/protocol.py` | JSON encoding, validation, room code normalization |
| Domain | `meetp/rooms.py` | rooms, members, capacity, cleanup, reconnect replacement |
| Transport | `meetp/server.py` | WebSocket lifecycle, command registry, limits, heartbeat, media relay |
| Web client | `web/index.html` | UI, capture, playback, reconnect |
| Tools | `tools/loadgen.py` | synthetic clients for bandwidth measurement |

Diagrams (logical and physical map) are in [docs/architecture.md](docs/architecture.md). Design: SRP per layer, new message types with `@handles`, the domain does not import the transport, `RoomRegistry` is a repository.

## Transport choice

| Traffic | Channel | Reason |
|---|---|---|
| Control / signaling | JSON text frames, WebSocket over TCP | small, needs reliability and order |
| Chat | JSON text frames, WebSocket over TCP | small, needs reliability |
| Media | binary frames, WebSocket over TCP, through the server relay | works in browsers; loss causes stalls, see [docs/media-model.md](docs/media-model.md) |

## Why no STUN/TURN/ICE

STUN, TURN and ICE help two peers find a direct path through NAT. Here every client opens only an outbound TCP connection to one server with a known address, and the server forwards all signaling and media. Clients never need to reach each other, so there is no peer discovery or NAT traversal problem to solve.

## Protocol

Text messages are JSON objects with a `type` field.

| Type | Direction | Fields |
|---|---|---|
| `join` | client to server | `name`, `room` (empty = generate), `token` (client secret for reconnect) |
| `joined` | server to client | `room`, `members`, `states`, `sharer` |
| `member_joined`, `member_left` | server to all | `name` |
| `chat` | client to server | `text` |
| `chat` | server to all | `sender`, `text`, `ts` |
| `state` | client to server | `mic`, `cam` |
| `state` | server to all | `name`, `mic`, `cam` |
| `share_start`, `share_stop` | client to server | none |
| `share` | server to all | `name` (null when nobody shares) |
| `leave` | client to server | none |
| `error` | server to client | `code`, `detail` |

Error codes: `bad_message`, `invalid_input`, `name_taken`, `room_full`, `not_joined`, `unknown_type`, `rate_limited`, `share_busy`.

Binary frames (media): client to server `[kind][payload]`; server to others `[kind][nameLength][senderName][payload]`. Kind 1 is a JPEG video frame, kind 2 is 16 kHz mono 16-bit PCM audio.

Limits: name 32 characters, chat 2000 characters, 10 text messages per 5 s, 60 media frames per second, frame size 256 KB, first message within 10 s. Connection health: ping every 10 s, timeout 10 s.

## Network analysis

Captures, bad-network tests and results: [docs/test-plan.md](docs/test-plan.md). Generate repeatable traffic and measure bandwidth: `python tools/loadgen.py ws://127.0.0.1:8765 4 20`.

## Documentation

[Architecture](docs/architecture.md), [media model and bandwidth](docs/media-model.md), [deployment](docs/deployment.md), [test plan](docs/test-plan.md), [requirements](docs/requirements-matrix.md). Contributions: [CONTRIBUTING.md](CONTRIBUTING.md). Security: [SECURITY.md](SECURITY.md).

## Docker

```bash
docker build -t meet-p .
docker run -p 8765:8765 meet-p
```

## License

MIT, see [LICENSE](LICENSE).
