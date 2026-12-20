"""Signaling server: connection lifecycle and command dispatch."""
import asyncio
import logging
import os
import ssl
import time
from collections import deque
from http import HTTPStatus
from pathlib import Path
from collections.abc import Awaitable, Callable
from typing import Any

from websockets.asyncio.server import ServerConnection, broadcast, serve
from websockets.exceptions import ConnectionClosed

from .protocol import (MAX_CHAT, MAX_NAME, ProtocolError, decode, encode,
                       normalize_room, text_field)
from .rooms import Member, Room, RoomRegistry

WEB_INDEX = Path(__file__).resolve().parent.parent / "web" / "index.html"
Handler = Callable[[Room, Member, dict[str, Any]], Awaitable[None]]
HANDLERS: dict[str, Handler] = {}


def handles(kind: str) -> Callable[[Handler], Handler]:
    """Register a command: new message types need no dispatcher change (OCP)."""
    def register(handler: Handler) -> Handler:
        HANDLERS[kind] = handler
        return handler
    return register


def send_to_room(room: Room, message: str) -> None:
    broadcast([m.connection for m in room.members.values()], message)


@handles("chat")
async def chat(room: Room, member: Member, message: dict[str, Any]) -> None:
    text = text_field(message, "text", MAX_CHAT)
    send_to_room(room, encode("chat", sender=member.name, text=text, ts=time.time()))


@handles("state")
async def state(room: Room, member: Member, message: dict[str, Any]) -> None:
    """Broadcast mic/camera status so every tile can show it (F4.2)."""
    mic, cam = bool(message.get("mic")), bool(message.get("cam"))
    member.mic, member.cam = mic, cam
    send_to_room(room, encode("state", name=member.name, mic=mic, cam=cam))


@handles("share_start")
async def share_start(room: Room, member: Member, message: dict[str, Any]) -> None:
    if room.sharer not in (None, member.name):
        raise ProtocolError("share_busy", f"{room.sharer} is already sharing")
    room.sharer = member.name
    send_to_room(room, encode("share", name=member.name))


@handles("share_stop")
async def share_stop(room: Room, member: Member, message: dict[str, Any]) -> None:
    if room.sharer == member.name:
        room.sharer = None
        send_to_room(room, encode("share", name=None))


@handles("leave")
async def leave(room: Room, member: Member, message: dict[str, Any]) -> None:
    await member.connection.close()


class SignalingServer:
    def __init__(self, registry: RoomRegistry) -> None:
        self.registry = registry

    @staticmethod
    def _relay_media(room: Room, member: Member, raw: bytes) -> None:
        """Relay model: [kind 1=video 2=audio][payload] -> [kind][len][sender][payload]."""
        if len(raw) < 2 or raw[0] not in (1, 2):
            return
        name = member.name.encode()
        frame = bytes([raw[0], len(name)]) + name + raw[1:]
        broadcast([m.connection for m in room.members.values() if m is not member], frame)

    async def _join(self, ws: ServerConnection) -> tuple[Room, Member]:
        message = decode(await asyncio.wait_for(ws.recv(), timeout=10))
        if message["type"] != "join":
            raise ProtocolError("not_joined", "First message must be 'join'")
        member = Member(text_field(message, "name", MAX_NAME),
                        text_field(message, "token", 64), ws)
        room, old = self.registry.join(normalize_room(message.get("room")), member)
        if old:  # Reconnect: drop the stale socket without blocking.
            old.connection.transport.abort()
        await ws.send(encode("joined", room=room.code, members=list(room.members),
                             states={n: [m.mic, m.cam] for n, m in room.members.items()},
                             sharer=room.sharer))
        send_to_room(room, encode("member_joined", name=member.name))
        return room, member

    async def handle(self, ws: ServerConnection) -> None:
        room: Room | None = None
        member: Member | None = None
        recent: deque[float] = deque(maxlen=10)  # Rate limit: 10 msg / 5 s.
        media: deque[float] = deque(maxlen=60)  # Media limit: 60 frames / s.
        try:
            room, member = await self._join(ws)
            async for raw in ws:
                if isinstance(raw, bytes):  # Media goes through the server (F3.1).
                    now = time.monotonic()
                    if len(media) < media.maxlen or now - media[0] >= 1:
                        media.append(now)
                        self._relay_media(room, member, raw)  # Else: drop frame.
                    continue
                try:
                    now = time.monotonic()
                    if len(recent) == recent.maxlen and now - recent[0] < 5:
                        raise ProtocolError("rate_limited", "Too many messages")
                    recent.append(now)
                    message = decode(raw)
                    handler = HANDLERS.get(message["type"])
                    if handler is None:
                        raise ProtocolError("unknown_type", "Unknown message type")
                    await handler(room, member, message)
                except ProtocolError as error:
                    await ws.send(encode("error", code=error.code, detail=str(error)))
        except ProtocolError as error:  # Join rejected.
            await ws.send(encode("error", code=error.code, detail=str(error)))
        except (ConnectionClosed, TimeoutError):
            pass
        finally:
            # Also covers crashes: the heartbeat closes dead connections.
            if room and member and self.registry.leave(room, member):
                send_to_room(room, encode("member_left", name=member.name))
                if room.sharer == member.name:  # Release the share lock.
                    room.sharer = None
                    send_to_room(room, encode("share", name=None))
                logging.info("%s left %s", member.name, room.code)


async def serve_index(connection: ServerConnection, request):
    """Serve the web client over plain HTTP on the same port."""
    if request.headers.get("Upgrade", "").lower() == "websocket":
        return None
    response = connection.respond(HTTPStatus.OK, WEB_INDEX.read_text(encoding="utf-8"))
    del response.headers["Content-Type"]
    response.headers["Content-Type"] = "text/html; charset=utf-8"
    return response


def build_tls() -> ssl.SSLContext | None:
    """Enable HTTPS/WSS when MEETP_TLS_CERT and MEETP_TLS_KEY are set.

    Browsers only allow camera and microphone on HTTPS (or localhost).
    """
    cert, key = os.getenv("MEETP_TLS_CERT"), os.getenv("MEETP_TLS_KEY")
    if not (cert and key):
        return None
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.load_cert_chain(cert, key)
    return context


async def main() -> None:
    logging.basicConfig(level=logging.INFO)
    app = SignalingServer(RoomRegistry(int(os.getenv("MEETP_CAPACITY", "8"))))
    host = os.getenv("MEETP_HOST", "0.0.0.0")
    port = int(os.getenv("MEETP_PORT", "8765"))
    async with serve(app.handle, host, port, ping_interval=10, ping_timeout=10,
                     max_size=256 * 1024, process_request=serve_index,
                     ssl=build_tls()) as server:
        await server.serve_forever()


if __name__ == "__main__":
    asyncio.run(main())
