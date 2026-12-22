import unittest

from topk.bucket import bucket_key


class BucketTest(unittest.TestCase):
    # An event at the exact start of a 10-second UTC bucket belongs to that bucket.
    def test_start_of_bucket_belongs_to_that_bucket(self):
        self.assertEqual(bucket_key("2026-12-21T10:32:00.000Z"), "20261221103200")

    # An event in the last millisecond of a 10-second UTC bucket belongs to the bucket that is ending.
    def test_last_millisecond_belongs_to_the_bucket_that_is_ending(self):
        self.assertEqual(bucket_key("2026-12-21T10:32:09.999Z"), "20261221103200")

    # An event at the next 10-second boundary belongs to the next bucket.
    def test_next_boundary_belongs_to_the_next_bucket(self):
        self.assertEqual(bucket_key("2026-12-21T10:32:10.000Z"), "20261221103210")
