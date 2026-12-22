from datetime import datetime, timedelta, timezone

from topk.bucket import UnsupportedOperationError


def window_counts(counts, window_end, bucket_count):
    totals = {}
    end = datetime.strptime(window_end, "%Y%m%d%H%M%S").replace(tzinfo=timezone.utc)
    for i in range(bucket_count):
        key = (end - timedelta(seconds=10 * i)).strftime("%Y%m%d%H%M%S")
        for post_id, count in counts.get(key, {}).items():
            totals[post_id] = totals.get(post_id, 0) + count
    return totals
