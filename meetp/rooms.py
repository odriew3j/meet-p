"""Domain layer: rooms and members. No networking code here (SRP, DIP)."""
from dataclasses import dataclass, field
from typing import Any

from .protocol import ProtocolError


@dataclass(eq=False)
class Member:
    name: str
    token: str  # Proves identity when the same client reconnects.
    connection: Any  # Opaque transport handle owned by the server layer.
    mic: bool = True  # Last reported media state, sent to late joiners.
    cam: bool = True


@dataclass
class Room:
    code: str
    members: dict[str, Member] = field(default_factory=dict)
    sharer: str | None = None  # Only one active screen share per room (F6.3).


class RoomRegistry:
    """Repository of active rooms (in memory)."""

    def __init__(self, capacity: int = 8) -> None:
        self.capacity = max(4, capacity)
        self._rooms: dict[str, Room] = {}

    def join(self, code: str, member: Member) -> tuple[Room, Member | None]:
        """Add a member; return the room and any stale session it replaced."""
        room = self._rooms.get(code) or Room(code)
        old = room.members.get(member.name)
        if old and old.token != member.token:
            raise ProtocolError("name_taken", "Name already used in this room")
        if not old and len(room.members) >= self.capacity:
            raise ProtocolError("room_full", "Room is full")
        room.members[member.name] = member
        self._rooms[code] = room
        return room, old

    def leave(self, room: Room, member: Member) -> bool:
        """Remove a member. False if a newer session already replaced it."""
        if room.members.get(member.name) is not member:
            return False
        del room.members[member.name]
        if not room.members:
            self._rooms.pop(room.code, None)  # Free empty rooms.
        return True

    def __len__(self) -> int:
        return len(self._rooms)
