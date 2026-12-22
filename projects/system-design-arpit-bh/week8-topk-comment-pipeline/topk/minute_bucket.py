from datetime import datetime, timezone


class UnsupportedOperationError(RuntimeError):
    pass


def minute_key(created_at: str) -> str:
    instant = datetime.fromisoformat(created_at.replace("Z", "+00:00"))
    utc = instant.astimezone(timezone.utc)
    return utc.strftime("%Y%m%d%H%M")
