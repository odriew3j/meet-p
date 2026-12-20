"""Terminal client with automatic reconnect (exponential backoff)."""
import asyncio
import secrets
import sys
import threading

from websockets.asyncio.client import connect
from websockets.exceptions import ConnectionClosed

from .protocol import decode, encode


def read_input(loop: asyncio.AbstractEventLoop, lines: asyncio.Queue[str]) -> None:
    for line in sys.stdin:
        loop.call_soon_threadsafe(lines.put_nowait, line.strip())
    loop.call_soon_threadsafe(lines.put_nowait, "/quit")


async def run(url: str, name: str, room: str) -> None:
    token = secrets.token_hex(16)
    lines: asyncio.Queue[str] = asyncio.Queue()
    threading.Thread(target=read_input, daemon=True,
                     args=(asyncio.get_running_loop(), lines)).start()

    async def send(ws) -> None:
        while (line := await lines.get()) != "/quit":
            if line:
                await ws.send(encode("chat", text=line))
        await ws.send(encode("leave"))

    async for ws in connect(url):  # The library applies the backoff.
        sender = None
        try:
            await ws.send(encode("join", name=name, room=room, token=token))
            async for raw in ws:
                event = decode(raw)
                print(event)
                if event["type"] == "joined":
                    room = event["room"]  # Rejoin the same (generated) room.
                    sender = asyncio.create_task(send(ws))
                elif event["type"] == "error" and sender is None:
                    return  # Join rejected: do not retry.
            if sender and sender.done() and not sender.exception():
                return  # User typed /quit.
        except ConnectionClosed:
            pass
        finally:
            if sender:
                sender.cancel()
        print("Disconnected, reconnecting...")


if __name__ == "__main__":
    if len(sys.argv) < 3:
        sys.exit("usage: python -m meetp.client URL NAME [ROOM]")
    asyncio.run(run(sys.argv[1], sys.argv[2], sys.argv[3] if len(sys.argv) > 3 else ""))
