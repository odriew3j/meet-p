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

| Condition | Video fps | Audio gaps | Chat OK | Reconnect time | Notes |
|---|---|---|---|---|---|
| Normal | | | | | |
| 200 ms delay | | | | | |
| 5% loss | | | | | |
| 15% loss | | | | | |
| 1 Mbit/s limit | | | | | |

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
