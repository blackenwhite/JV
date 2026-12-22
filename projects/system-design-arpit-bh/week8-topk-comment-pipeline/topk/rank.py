from topk.bucket import UnsupportedOperationError


def top_k(counts, k=10):
    ranked = sorted(counts.items(), key=lambda item: (-item[1], item[0]))
    return [{"post_id": post_id, "count": count} for post_id, count in ranked[:k]]
