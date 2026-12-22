import json
import unittest
from pathlib import Path

from topk.oracle import boards_from_events

ROOT = Path(__file__).resolve().parents[1]


def load_json(name):
    return json.loads((ROOT / "scenarios" / name).read_text())


class OracleTest(unittest.TestCase):
    # The frozen scenario produces the frozen 5-minute board, hour board, and late list.
    def test_frozen_scenario_matches_the_frozen_expected_boards(self):
        self.assertEqual(
            boards_from_events(load_json("check.json")),
            load_json("expected.json"),
        )

    # A repeated comment_id does not raise the post count.
    def test_repeated_comment_id_does_not_raise_the_count(self):
        rows = {
            row["post_id"]: row["count"]
            for row in boards_from_events(load_json("check.json"))["5m"]["rows"]
        }
        self.assertEqual(rows["p-000002"], 3)

    # A comment that arrives in the 5 seconds after its bucket ends still counts.
    def test_update_band_comment_is_inside_the_five_minute_count(self):
        rows = {
            row["post_id"]: row["count"]
            for row in boards_from_events(load_json("check.json"))["5m"]["rows"]
        }
        self.assertEqual(rows["p-000001"], 2)

    # A comment after allowed lateness is only on the late list.
    def test_too_late_comment_is_only_on_the_late_list(self):
        result = boards_from_events(load_json("check.json"))
        counted = {row["post_id"]: row["count"] for row in result["5m"]["rows"]}
        self.assertEqual(result["late_comment_ids"], ["c-late"])
        self.assertEqual(counted["p-000001"], 2)

    # The hour board keeps a comment that the 5-minute board leaves out.
    def test_hour_board_keeps_the_comment_outside_five_minutes(self):
        result = boards_from_events(load_json("check.json"))
        five = {row["post_id"]: row["count"] for row in result["5m"]["rows"]}
        hour = {row["post_id"]: row["count"] for row in result["1h"]["rows"]}
        self.assertEqual(five["p-000001"], 2)
        self.assertEqual(hour["p-000001"], 3)

    # No events returns empty boards and an empty late list.
    def test_no_events_return_empty_boards(self):
        self.assertEqual(
            boards_from_events([]),
            {
                "5m": {"window_end": None, "rows": []},
                "1h": {"window_end": None, "rows": []},
                "late_comment_ids": [],
            },
        )
