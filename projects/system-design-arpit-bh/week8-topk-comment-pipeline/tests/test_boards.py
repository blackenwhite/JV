import json
import unittest
from pathlib import Path

from topk.boards import read_board, top, write_boards

ROOT = Path(__file__).resolve().parents[1]


class DictStore:
    def __init__(self):
        self.data = {}

    def set(self, key, value):
        self.data[key] = value

    def get(self, key):
        return self.data.get(key)


def expected_boards():
    payload = json.loads((ROOT / "scenarios" / "expected.json").read_text())
    return {"5m": payload["5m"], "1h": payload["1h"]}


class BoardsTest(unittest.TestCase):
    # Writing the boards lets a later read return the 5-minute board.
    def test_write_then_read_returns_the_five_minute_board(self):
        store = DictStore()
        boards = expected_boards()
        write_boards(store, boards)
        self.assertEqual(read_board(store, "5m"), boards["5m"])

    # Writing the boards lets a later read return the hour board.
    def test_write_then_read_returns_the_hour_board(self):
        store = DictStore()
        boards = expected_boards()
        write_boards(store, boards)
        self.assertEqual(read_board(store, "1h"), boards["1h"])

    # A missing board key returns a null window end and empty rows.
    def test_missing_key_returns_empty_board(self):
        store = DictStore()
        self.assertEqual(
            read_board(store, "5m"),
            {"window_end": None, "rows": []},
        )

    # Writing the same boards twice leaves the same stored documents.
    def test_second_write_of_the_same_boards_keeps_the_same_documents(self):
        store = DictStore()
        boards = expected_boards()
        write_boards(store, boards)
        write_boards(store, boards)
        self.assertEqual(read_board(store, "5m"), boards["5m"])
        self.assertEqual(read_board(store, "1h"), boards["1h"])

    # The query returns the stored board and does not rank again.
    def test_query_returns_the_stored_five_minute_board(self):
        store = DictStore()
        boards = expected_boards()
        write_boards(store, boards)
        self.assertEqual(top(store, "5m"), boards["5m"])

    # The query reads the hour key when the window is 1h.
    def test_query_returns_the_stored_hour_board(self):
        store = DictStore()
        boards = expected_boards()
        write_boards(store, boards)
        self.assertEqual(top(store, "1h"), boards["1h"])
