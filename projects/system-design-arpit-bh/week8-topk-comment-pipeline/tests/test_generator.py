import json
import unittest
from pathlib import Path

from generator.generate import check_events, kafka_key, live_events

SCENARIO = Path(__file__).resolve().parent.parent / "scenarios" / "check.json"


class GeneratorTest(unittest.TestCase):
    # The Kafka key of an event is its post_id.
    def test_kafka_key_is_the_post_id(self):
        self.assertEqual("p-000002", kafka_key({"post_id": "p-000002"}))

    # Check mode publishes the scenario events in file order.
    def test_check_events_keep_file_order(self):
        expected = [event["event_id"] for event in json.loads(SCENARIO.read_text())]
        actual = [event["event_id"] for event in check_events(SCENARIO)]
        self.assertEqual(expected, actual)

    # A live event has exactly the fields of the event schema.
    def test_live_events_have_the_schema_fields(self):
        event = live_events(1, seed=1)[0]
        self.assertEqual(
            {"event_id", "comment_id", "post_id", "user_id", "created_at", "text_len"},
            set(event),
        )

    # Live traffic contains at least one event that is older than the one before it.
    def test_live_events_include_out_of_order_times(self):
        times = [event["created_at"] for event in live_events(50, seed=1)]
        self.assertNotEqual(sorted(times), times)


if __name__ == "__main__":
    unittest.main()
