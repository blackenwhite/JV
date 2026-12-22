from topk.bucket import UnsupportedOperationError, bucket_key


def counts_by_bucket(events):
    counts = {}
    seen = set()
    for event in events:
        comment_id = event["comment_id"]
        if comment_id in seen:
            continue
        seen.add(comment_id)
        key = bucket_key(event["created_at"])
        post_id = event["post_id"]
        bucket = counts.setdefault(key, {})
        bucket[post_id] = bucket.get(post_id, 0) + 1
    return counts
