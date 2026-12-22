from topk.minute_bucket import minute_key


def counts_by_minute(events):
    counts = {}
    for event in events:
        minute = minute_key(event["created_at"])
        post_id = event["post_id"]
        bucket = counts.setdefault(minute, {})
        bucket[post_id] = bucket.get(post_id, 0) + 1
    return counts
