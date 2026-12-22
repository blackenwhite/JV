import unittest

from topk.counter import counts_by_bucket


class CounterTest(unittest.TestCase):
    # Two posts in the same 10-second bucket keep separate unique-comment counts.
    def test_two_posts_in_the_same_bucket_keep_separate_counts(self):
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
            counts_by_bucket(events),
            {"20261221103200": {"p-000001": 1, "p-000002": 1}},
        )

    # The same comment delivered twice counts once.
    def test_repeated_comment_id_counts_once(self):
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
            counts_by_bucket(events),
            {"20261221103200": {"p-000001": 1}},
        )

    # Two different comments on the same post in one bucket count as 2.
    def test_two_comments_on_the_same_post_count_as_two(self):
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
                "post_id": "p-000001",
                "created_at": "2026-12-21T10:32:03.000Z",
            },
        ]
        self.assertEqual(
            counts_by_bucket(events),
            {"20261221103200": {"p-000001": 2}},
        )

    # Events from two 10-second buckets stay in two separate bucket maps.
    def test_events_from_two_buckets_stay_in_separate_buckets(self):
        events = [
            {
                "event_id": "e1",
                "comment_id": "c1",
                "post_id": "p-000001",
                "created_at": "2026-12-21T10:32:09.999Z",
            },
            {
                "event_id": "e2",
                "comment_id": "c2",
                "post_id": "p-000001",
                "created_at": "2026-12-21T10:32:10.000Z",
            },
        ]
        self.assertEqual(
            counts_by_bucket(events),
            {
                "20261221103200": {"p-000001": 1},
                "20261221103210": {"p-000001": 1},
            },
        )
