import pytest

from meetp.protocol import ProtocolError, normalize_room
from meetp.rooms import Member, RoomRegistry


def test_room_code_is_normalized():
    assert normalize_room(" ab ۱۲٣ ") == "AB123"
    assert len(normalize_room("")) == 6
    with pytest.raises(ProtocolError):
        normalize_room("سلام")


def test_duplicate_name_rejected_but_reconnect_allowed():
    registry = RoomRegistry()
    room, _ = registry.join("R1", Member("ali", "t1", None))
    with pytest.raises(ProtocolError):
        registry.join("R1", Member("ali", "other", None))
    _, old = registry.join("R1", Member("ali", "t1", None))
    assert old is not None and len(room.members) == 1


def test_room_full_and_cleanup():
    registry = RoomRegistry(capacity=4)
    members = [Member(f"u{i}", "t", None) for i in range(4)]
    for m in members:
        room, _ = registry.join("R1", m)
    with pytest.raises(ProtocolError):
        registry.join("R1", Member("late", "t", None))
    for m in members:
        registry.leave(room, m)
    assert len(registry) == 0
