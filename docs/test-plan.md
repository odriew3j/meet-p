# Test plan and network analysis (Phase 3)

## Acceptance scenario (instructor)

Join 3-4 users, then audio/video, chat, mic/camera toggle, screen share and stop, one user leaves, one user loses network and reconnects, duplicate-name join is rejected.

## Wireshark captures (save `.pcap` files in `captures/`)

Capture on the real network interface (Wi-Fi or Ethernet), not on loopback, with the server on another device. Display filter: `tcp.port == 8765`.

| # | Scenario | What to show | Useful filters |
|---|---|---|---|
| 1 | Signaling connection | TCP handshake, HTTP Upgrade (101), `join`/`joined` text frames | `http`, `websocket.opcode == 1` |
| 2 | Media stream | binary frames, sizes about 15 KB (video) and 8 KB (audio), rate per second | `websocket.opcode == 2`, Statistics > I/O Graphs |
| 3 | Disconnect/reconnect | FIN/RST, ping/pong, client retries with backoff, new handshake | `tcp.flags.fin == 1 or tcp.flags.reset == 1`, `websocket.opcode == 9 or websocket.opcode == 10` |

Use the measured media rate to replace the estimate in `media-model.md`.

## Bad network tests

Linux server or router (replace `eth0`):

```bash
sudo tc qdisc add dev eth0 root netem delay 200ms 50ms loss 5%
sudo tc qdisc change dev eth0 root netem loss 15%
sudo tc qdisc replace dev eth0 root tbf rate 1mbit burst 32kbit latency 400ms
sudo tc qdisc del dev eth0 root
```

Windows: use Clumsy (filter `tcp.DstPort == 8765 or tcp.SrcPort == 8765`) with lag, drop and throttle.

## Results table (fill in)

Measured 2026-12-29 (two synthetic clients, 5 s of 10 fps video + audio, chat sent at t=0).
Delay and rate limits were applied by a forwarding proxy between client and server;
packet loss could not be injected in that environment, so loss rows are analysis, not measurement.

| Condition | Video fps | Audio gaps | Chat OK | Reconnect time | Notes |
|---|---|---|---|---|---|
| Normal | 9.8 | none (20/20 chunks) | yes, 3 ms | - | baseline |
| 200 ms delay | 9.8 | none (20/20) | yes, 207 ms | - | delay shifts everything, fps unchanged |
| 5% loss | not measured | - | - | - | TCP retransmits: loss becomes delay, see below |
| 15% loss | not measured | - | - | - | same, stronger head-of-line blocking |
| 1 Mbit/s limit | 8.4 | some (17/20) | yes, 191 ms | - | below the 1.44 Mbit/s upload need |
| 512 kbit/s limit | 3.6 | many (8/20) | yes, 370 ms | - | queueing delay grows, frames arrive late |

Captures in `captures/`: `1-signaling.pcap` (TCP handshake, HTTP Upgrade 101, join/chat/share frames),
`2-media.pcap` (4 clients, binary media frames, ~12 MB), `3-disconnect-reconnect.pcap`
(ping/pong, abrupt drop, rejoin with the same token).

Expected effect to explain in the report: TCP retransmits lost packets, so loss turns into added delay (head-of-line blocking) and the video freezes instead of dropping frames.

## Security checks (basic)

| Check | Expected |
|---|---|
| Invalid room code (Persian letters) | `invalid_input` |
| Duplicate name in a room | `name_taken` |
| Room over capacity | `room_full` |
| Chat longer than 2000 characters | `invalid_input` |
| More than 10 text messages in 5 s | `rate_limited` |
| Chat containing `<img src=x onerror=alert(1)>` | shown as text, no alert |
| Frame larger than 256 KB | connection closed |
