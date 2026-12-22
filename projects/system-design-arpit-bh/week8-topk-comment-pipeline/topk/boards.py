import json

from topk.bucket import UnsupportedOperationError


def write_boards(store, boards):
    store.set("top:5m", json.dumps(boards["5m"]))
    store.set("top:1h", json.dumps(boards["1h"]))


def read_board(store, window):
    raw = store.get("top:" + window)
    if raw is None:
        return {"window_end": None, "rows": []}
    return json.loads(raw)


def top(store, window):
    return read_board(store, window)
