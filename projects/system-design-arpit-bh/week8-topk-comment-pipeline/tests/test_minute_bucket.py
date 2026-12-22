import unittest

from topk.minute_bucket import minute_key


class MinuteBucketTest(unittest.TestCase):
    # An event at the exact start of a UTC minute belongs to that minute.
    def test_start_of_minute_belongs_to_that_minute(self):
        self.assertEqual(minute_key("2026-12-21T10:32:00.000Z"), "202612211032")

    # An event in the last millisecond of a UTC minute belongs to the minute that is ending.
    def test_last_millisecond_belongs_to_the_minute_that_is_ending(self):
        self.assertEqual(minute_key("2026-12-21T10:31:59.999Z"), "202612211031")
