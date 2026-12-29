# Media model: server relay (Phase 2)

Every client sends its media only to the server; the server forwards it to the other members of the room.

Binary WebSocket frames (TCP):

- Client to server: `[kind][payload]`, kind 1 = JPEG video frame, kind 2 = 16 kHz mono Int16 PCM audio.
- Server to client: `[kind][nameLen][senderName][payload]`.

## Bandwidth for n participants

Let `U` be one client's upstream rate: video about 10 fps x 15 KB = 150 KB/s, audio 32 KB/s, so `U` is about 182 KB/s (about 1.5 Mbit/s).

Measured on 2026-12-29 with `tools/loadgen.py`-style synthetic clients (4 bots, 10 s, local server): per-client upload **1.44 Mbit/s**, per-client download **4.32 Mbit/s**, server in **5.75 Mbit/s**, server out **17.27 Mbit/s** — within 4% of the formulas below.

| Quantity | Formula | n = 4 |
|---|---|---|
| Client upload | U | 1.5 Mbit/s |
| Client download | (n-1) U | 4.4 Mbit/s |
| Server in | n U | 5.8 Mbit/s |
| Server out | n (n-1) U | 17.5 Mbit/s |

Server output grows with n squared. An SFU reduces it by sending lower-quality layers; a Mesh would make each client upload (n-1) U; an MCU makes the server mix, so each client downloads one stream.

## Why TCP for media here

It is simple and works in the browser, but a lost packet stalls later frames (head-of-line blocking), which a UDP-based design avoids. Comparing the two under `tc netem` or Clumsy is a good Phase 3 experiment.
