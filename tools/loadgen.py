"""Synthetic load generator: N bots in one room send fake video/audio frames.

Use it to measure bandwidth for n participants (docs/media-model.md) and to
produce repeatable traffic for Wireshark captures.

    python tools/loadgen.py ws://127.0.0.1:8765 4 20
"""
import asyncio
import json
import os
import secrets
import sys
import time

from websockets.asyncio.client import connect

VIDEO_BYTES = 15_000  # About one 320x240 JPEG frame.
AUDIO_BYTES = 8_192   # One 4096-sample 16-bit audio chunk.


async def bot(url: str, room: str, name: str, seconds: int, stats: dict) -> None:
    async with connect(url, max_size=None) as ws:
        await ws.send(json.dumps({"type": "join", "name": name, "room": room,
                                  "token": secrets.token_hex(8)}))

        async def receive() -> None:
            async for message in ws:
                if isinstance(message, bytes):
                    stats["down"] += len(message)

        reader = asyncio.create_task(receive())
        end, frame = time.monotonic() + seconds, 0
        while time.monotonic() < end:  # 10 video frames/s, about 4 audio chunks/s.
            await ws.send(b"\x01" + os.urandom(VIDEO_BYTES))
            stats["up"] += VIDEO_BYTES + 1
            if frame % 5 in (0, 2):
                await ws.send(b"\x02" + os.urandom(AUDIO_BYTES))
                stats["up"] += AUDIO_BYTES + 1
            frame += 1
            await asyncio.sleep(0.1)
        await asyncio.sleep(1)  # Let the last frames arrive.
        reader.cancel()


async def main(url: str, count: int, seconds: int) -> None:
    room = "LOAD" + secrets.token_hex(2).upper()
    stats = {"up": 0, "down": 0}
    await asyncio.gather(*(bot(url, room, f"bot{i}", seconds, stats) for i in range(count)))
    mbit = lambda total: total * 8 / seconds / 1e6
    print(f"bots={count} duration={seconds}s")
    print(f"per client upload  : {mbit(stats['up'] / count):.2f} Mbit/s")
    print(f"per client download: {mbit(stats['down'] / count):.2f} Mbit/s")
    print(f"server in          : {mbit(stats['up']):.2f} Mbit/s")
    print(f"server out         : {mbit(stats['down']):.2f} Mbit/s")


if __name__ == "__main__":
    if len(sys.argv) != 4:
        sys.exit("usage: python tools/loadgen.py URL BOTS SECONDS")
    asyncio.run(main(sys.argv[1], int(sys.argv[2]), int(sys.argv[3])))
