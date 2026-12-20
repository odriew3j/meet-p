"""Application-layer protocol: JSON messages over WebSocket (TCP)."""
import json
import re
import secrets
import string
from typing import Any

MAX_NAME = 32
MAX_CHAT = 2000
_ALPHABET = string.ascii_uppercase + string.digits
# Map Persian and Arabic-Indic digits to Latin digits.
_DIGITS = str.maketrans("۰۱۲۳۴۵۶۷۸۹٠١٢٣٤٥٦٧٨٩", "0123456789" * 2)


class ProtocolError(Exception):
    """A client request that violates the protocol."""

    def __init__(self, code: str, detail: str) -> None:
        super().__init__(detail)
        self.code = code


def encode(kind: str, **payload: Any) -> str:
    return json.dumps({"type": kind, **payload}, ensure_ascii=False)


def decode(raw: str | bytes) -> dict[str, Any]:
    try:
        message = json.loads(raw)
    except (ValueError, RecursionError):
        raise ProtocolError("bad_message", "Invalid JSON") from None
    if not isinstance(message, dict) or not isinstance(message.get("type"), str):
        raise ProtocolError("bad_message", "Missing message type")
    return message


def text_field(message: dict[str, Any], key: str, limit: int) -> str:
    value = message.get(key)
    if not isinstance(value, str) or not value.strip() or len(value) > limit:
        raise ProtocolError("invalid_input", f"'{key}' must be 1-{limit} characters")
    return value.strip()


def normalize_room(code: object) -> str:
    """Normalize a room code; an empty code generates a random one."""
    if not isinstance(code, str):
        raise ProtocolError("invalid_input", "Room code must be text")
    clean = re.sub(r"\s+", "", code).translate(_DIGITS).upper()
    if not clean:
        return "".join(secrets.choice(_ALPHABET) for _ in range(6))
    if not re.fullmatch(r"[A-Z0-9]{1,32}", clean):
        raise ProtocolError("invalid_input", "Room code: Latin letters and digits only")
    return clean
