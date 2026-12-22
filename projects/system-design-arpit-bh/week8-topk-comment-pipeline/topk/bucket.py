from datetime import datetime, timezone


class UnsupportedOperationError(RuntimeError):
    pass


def bucket_key(created_at: str) -> str:
    instant = datetime.fromisoformat(created_at.replace("Z", "+00:00"))
    utc = instant.astimezone(timezone.utc)
    floored_second = utc.second - (utc.second % 10)
    start = utc.replace(second=floored_second, microsecond=0)
    return start.strftime("%Y%m%d%H%M%S")
