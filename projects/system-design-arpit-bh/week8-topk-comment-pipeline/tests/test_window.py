import unittest

from topk.window import window_counts


class WindowTest(unittest.TestCase):
    # The 5-minute window adds the newest closed bucket and the bucket 29 slots earlier.
    def test_five_minute_window_adds_the_last_thirty_closed_buckets(self):
        counts = {
            "20261221102720": {"p-000001": 2},
            "20261221103210": {"p-000001": 3, "p-000002": 1},
        }
        self.assertEqual(
            window_counts(counts, "20261221103210", 30),
            {"p-000001": 5, "p-000002": 1},
        )

    # The hour window adds a bucket that is inside 360 slots and outside 30 slots.
    def test_hour_window_adds_the_last_three_hundred_sixty_closed_buckets(self):
        counts = {
            "20261221102220": {"p-000001": 4},
            "20261221103210": {"p-000001": 1},
        }
        self.assertEqual(
            window_counts(counts, "20261221103210", 360),
            {"p-000001": 5},
        )
        self.assertEqual(
            window_counts(counts, "20261221103210", 30),
            {"p-000001": 1},
        )

    # An empty bucket still holds its place, so a bucket 31 slots back stays out of the 5-minute sum.
    def test_empty_bucket_keeps_an_older_bucket_outside_the_window(self):
        counts = {
            "20261221102710": {"p-000001": 9},
            "20261221102720": {"p-000001": 2},
            "20261221103210": {"p-000001": 1},
        }
        self.assertEqual(
            window_counts(counts, "20261221103210", 30),
            {"p-000001": 3},
        )

    # A bucket after window_end stays out of the sum.
    def test_bucket_after_window_end_stays_out(self):
        counts = {
            "20261221103210": {"p-000001": 1},
            "20261221103220": {"p-000001": 8},
        }
        self.assertEqual(
            window_counts(counts, "20261221103210", 30),
            {"p-000001": 1},
        )
