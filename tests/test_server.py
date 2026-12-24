"""Integration tests: a real server on an ephemeral port and real WebSocket clients."""
import asyncio
import contextlib
import json

import pytest
from websockets.asyncio.client import connect
from websockets.asyncio.server import serve
from websockets.exceptions import ConnectionClosed

from meetp.rooms import RoomRegistry
from meetp.server import SignalingServer


@contextlib.asynccontextmanager
async def running_server():
    app = SignalingServer(RoomRegistry())
    async with serve(app.handle, "127.0.0.1", 0, max_size=256 * 1024) as server:
        yield f"ws://127.0.0.1:{server.sockets[0].getsockname()[1]}"


async def join(url, name, token=None):
    ws = await connect(url)
    await ws.send(json.dumps({"type": "join", "name": name, "room": "R1",
                              "token": token or name}))
    return ws


async def wait_for(ws, kind):
    """Return the next text event of the given type, skipping all others."""
    while True:
        message = await asyncio.wait_for(ws.recv(), 3)
        if isinstance(message, str) and json.loads(message)["type"] == kind:
            return json.loads(message)


def test_duplicate_name_is_rejected():
    async def scenario():
        async with running_server() as url:
            first = await join(url, "ali")
            await wait_for(first, "joined")
            second = await join(url, "ali", token="other")
            assert (await wait_for(second, "error"))["code"] == "name_taken"
    asyncio.run(scenario())


def test_only_one_screen_share_at_a_time():
    async def scenario():
        async with running_server() as url:
            a, b = await join(url, "a"), await join(url, "b")
            await wait_for(b, "joined")
            await a.send(json.dumps({"type": "share_start"}))
            assert (await wait_for(b, "share"))["name"] == "a"
            await b.send(json.dumps({"type": "share_start"}))
            assert (await wait_for(b, "error"))["code"] == "share_busy"
            await a.send(json.dumps({"type": "share_stop"}))
            assert (await wait_for(b, "share"))["name"] is None
    asyncio.run(scenario())


def test_share_lock_released_when_sharer_disconnects():
    async def scenario():
        async with running_server() as url:
            a, b = await join(url, "a"), await join(url, "b")
            await wait_for(b, "joined")
            await a.send(json.dumps({"type": "share_start"}))
            await wait_for(b, "share")
            await a.close()
            assert (await wait_for(b, "member_left"))["name"] == "a"
            assert (await wait_for(b, "share"))["name"] is None
    asyncio.run(scenario())


def test_invalid_room_code_rejected():  # F1.3, F1.4
    async def scenario():
        async with running_server() as url:
            ws = await connect(url)
            await ws.send(json.dumps({"type": "join", "name": "a", "room": "سلام", "token": "t"}))
            assert (await wait_for(ws, "error"))["code"] == "invalid_input"
    asyncio.run(scenario())


def test_chat_length_cap_and_rate_limit():  # F5.2, basic security
    async def scenario():
        async with running_server() as url:
            a = await join(url, "a")
            await wait_for(a, "joined")
            await a.send(json.dumps({"type": "chat", "text": "x" * 2001}))
            assert (await wait_for(a, "error"))["code"] == "invalid_input"
            for _ in range(12):
                await a.send(json.dumps({"type": "chat", "text": "hi"}))
            assert (await wait_for(a, "error"))["code"] == "rate_limited"
    asyncio.run(scenario())


def test_oversized_frame_closes_connection():  # Basic security: size cap
    async def scenario():
        async with running_server() as url:
            a = await join(url, "a")
            await wait_for(a, "joined")
            await a.send(bytes([1]) + b"0" * (300 * 1024))
            with pytest.raises(ConnectionClosed):
                while True:
                    await asyncio.wait_for(a.recv(), 3)
    asyncio.run(scenario())


def test_media_is_relayed_with_sender_name():
    async def scenario():
        async with running_server() as url:
            a, b = await join(url, "ali"), await join(url, "bob")
            await wait_for(b, "joined")
            await a.send(bytes([1]) + b"abc")
            while True:
                frame = await asyncio.wait_for(b.recv(), 3)
                if isinstance(frame, bytes):
                    break
            assert frame == bytes([1, 3]) + b"ali" + b"abc"
    asyncio.run(scenario())
