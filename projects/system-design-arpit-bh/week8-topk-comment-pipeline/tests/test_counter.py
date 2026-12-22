import unittest

from topk.counter import counts_by_minute


class CounterTest(unittest.TestCase):
    # Two posts in the same UTC minute keep separate event counts.
    def test_two_posts_in_the_same_minute_keep_separate_counts(self):
        events = [
            {
                "event_id": "e1",
                "comment_id": "c1",
                "post_id": "p-000001",
                "created_at": "2026-12-21T10:32:01.000Z",
            },
            {
                "event_id": "e2",
                "comment_id": "c2",
                "post_id": "p-000002",
                "created_at": "2026-12-21T10:32:02.000Z",
            },
        ]
        self.assertEqual(
            counts_by_minute(events),
            {"202612211032": {"p-000001": 1, "p-000002": 1}},
        )

    # The same comment delivered twice in one minute counts as 2.
    def test_repeated_comment_id_counts_again(self):
        events = [
            {
                "event_id": "e1",
                "comment_id": "c-same",
                "post_id": "p-000001",
                "created_at": "2026-12-21T10:32:01.000Z",
            },
            {
                "event_id": "e2",
                "comment_id": "c-same",
                "post_id": "p-000001",
                "created_at": "2026-12-21T10:32:03.000Z",
            },
        ]
        self.assertEqual(
            counts_by_minute(events),
            {"202612211032": {"p-000001": 2}},
        )

    # Events from two UTC minutes stay in two separate minute maps.
    def test_events_from_two_minutes_stay_in_separate_buckets(self):
        events = [
            {
                "event_id": "e1",
                "comment_id": "c1",
                "post_id": "p-000001",
                "created_at": "2026-12-21T10:31:59.999Z",
            },
            {
                "event_id": "e2",
                "comment_id": "c2",
                "post_id": "p-000001",
                "created_at": "2026-12-21T10:32:00.000Z",
            },
        ]
        self.assertEqual(
            counts_by_minute(events),
            {
                "202612211031": {"p-000001": 1},
                "202612211032": {"p-000001": 1},
            },
        )
