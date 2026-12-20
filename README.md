# Meet-P

[![CI](https://github.com/odriew3j/meet-p/actions/workflows/ci.yml/badge.svg)](https://github.com/odriew3j/meet-p/actions/workflows/ci.yml)
[![CodeQL](https://github.com/odriew3j/meet-p/actions/workflows/codeql.yml/badge.svg)](https://github.com/odriew3j/meet-p/actions/workflows/codeql.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-green.svg)](LICENSE)

Client-server online meeting system for a Computer Networks course. Phase 1 (protocol and signaling core) is implemented: rooms, presence, chat, heartbeat, reconnect.

## Run

```bash
pip install -r requirements.txt
python -m meetp.server                       # ws://0.0.0.0:8765
python -m meetp.client ws://SERVER_IP:8765 ali   # empty room = random code
python -m meetp.client ws://SERVER_IP:8765 sara ROOMCODE
python -m pytest -q
docker build -t meet-p . && docker run -p 8765:8765 meet-p
```

Env vars: `MEETP_HOST`, `MEETP_PORT`, `MEETP_CAPACITY` (min 4).

## Architecture

| Layer | File | Responsibility |
|---|---|---|
| Protocol | `meetp/protocol.py` | JSON encode/decode, validation, room code normalization (F1.3) |
| Domain | `meetp/rooms.py` | Rooms, members, capacity, cleanup (F1.4, F1.5) |
| Transport | `meetp/server.py` | WebSocket lifecycle, command registry, rate limit, heartbeat (F7.2) |
| Client | `meetp/client.py` | Terminal client, backoff reconnect (F7.3) |

SOLID/patterns: SRP per layer; OCP via the `@handles` command registry; DIP because the domain never imports the transport; Repository (`RoomRegistry`).

## Transport choice (Phase 1)

Control and chat use WebSocket over TCP: small, ordered, reliable. Media (Phase 2) is planned over a UDP-style or WebRTC path through the server, because it is delay-sensitive and tolerates loss. Because all traffic goes through the server, no STUN/TURN/ICE is needed: clients only open outbound connections to a public server address.

## Message table

| Type | Direction | Fields |
|---|---|---|
| join | C→S | name, room (empty = generate), token |
| joined | S→C | room, members |
| member_joined / member_left | S→C | name |
| chat / chat | C→S / S→C | text / sender, text, ts |
| leave | C→S | |
| error | S→C | code, detail (invalid_input, name_taken, room_full, rate_limited, ...) |

## Roadmap

See `CONTRIBUTING.md` ideas: media relay/SFU, screen share, web client, Wireshark captures, tc netem tests, mobile app.

Docs: `docs/architecture.md`, `docs/media-model.md`, `docs/deployment.md` (HTTPS is required for camera/mic on other devices), `docs/test-plan.md`.

License: MIT.
