from datetime import datetime, timedelta, timezone

from topk.bucket import UnsupportedOperationError, bucket_key
from topk.counter import counts_by_bucket
from topk.rank import top_k
from topk.window import window_counts


def boards_from_events(events):
    kept = []
    late_comment_ids = []
    seen = set()
    max_seen = None
    for event in events:
        comment_id = event["comment_id"]
        if comment_id in seen:
            continue
        seen.add(comment_id)
        created_at = _parse(event["created_at"])
        if _is_late(created_at, max_seen):
            late_comment_ids.append(comment_id)
        else:
            kept.append(event)
        if max_seen is None or created_at > max_seen:
            max_seen = created_at
    if not kept:
        empty = {"window_end": None, "rows": []}
        return {"5m": empty, "1h": empty, "late_comment_ids": late_comment_ids}
    newest = max(_parse(event["created_at"]) for event in kept)
    window_end_key = bucket_key(newest.isoformat())
    counts = counts_by_bucket(kept)
    window_end = _bucket_end_iso(window_end_key)
    return {
        "5m": {
            "window_end": window_end,
            "rows": top_k(window_counts(counts, window_end_key, 30)),
        },
        "1h": {
            "window_end": window_end,
            "rows": top_k(window_counts(counts, window_end_key, 360)),
        },
        "late_comment_ids": late_comment_ids,
    }


def _parse(created_at):
    return datetime.fromisoformat(created_at.replace("Z", "+00:00")).astimezone(
        timezone.utc
    )


def _is_late(created_at, max_seen):
    if max_seen is None:
        return False
    watermark = max_seen - timedelta(seconds=5)
    bucket_start = datetime.strptime(
        bucket_key(created_at.isoformat()), "%Y%m%d%H%M%S"
    ).replace(tzinfo=timezone.utc)
    bucket_end = bucket_start + timedelta(seconds=10)
    return watermark >= bucket_end + timedelta(seconds=5)


def _bucket_end_iso(key):
    end = datetime.strptime(key, "%Y%m%d%H%M%S").replace(tzinfo=timezone.utc)
    end = end + timedelta(seconds=10)
    return end.strftime("%Y-%m-%dT%H:%M:%S.000Z")
