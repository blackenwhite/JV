from topk.bucket import UnsupportedOperationError
from topk.rank import top_k


def merge_local_boards(local_boards, k=10):
    counts = {}
    for board in local_boards:
        for row in board:
            counts[row["post_id"]] = row["count"]
    return top_k(counts, k)
