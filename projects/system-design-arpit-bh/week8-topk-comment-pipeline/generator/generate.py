import argparse
import json
import random
import uuid
from datetime import datetime, timedelta, timezone
from pathlib import Path

POST_COUNT = 20


def kafka_key(event):
    return event["post_id"]


def check_events(path):
    return json.loads(Path(path).read_text())


def live_events(count, seed):
    rng = random.Random(seed)
    start = datetime(2026, 12, 21, 10, 32, 0, tzinfo=timezone.utc)
    events = []
    for i in range(count):
        created = start + timedelta(seconds=i)
        roll = rng.random()
        if roll < 0.05 and i > 0:
            created = created - timedelta(seconds=rng.randint(1, 4))
        elif roll < 0.08:
            created = created - timedelta(seconds=12)
        elif roll < 0.10:
            created = created - timedelta(seconds=20)
        post_n = 1 + int(rng.random() ** 2 * POST_COUNT)
        events.append({
            "event_id": str(uuid.UUID(int=rng.getrandbits(128))),
            "comment_id": "c-" + str(i),
            "post_id": "p-" + str(post_n).zfill(6),
            "user_id": "u-" + str(rng.randint(1, 50)).zfill(4),
            "created_at": created.strftime("%Y-%m-%dT%H:%M:%S.000Z"),
            "text_len": rng.randint(1, 140),
        })
    if count >= 2:
        events[1]["created_at"], events[0]["created_at"] = (
            events[0]["created_at"],
            events[1]["created_at"],
        )
    return events


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--mode", choices=["live", "check"], default="live")
    parser.add_argument("--scenario", default="scenarios/check.json")
    parser.add_argument("--count", type=int, default=100)
    parser.add_argument("--seed", type=int, default=1)
    args = parser.parse_args()

    if args.mode == "check":
        events = check_events(args.scenario)
    else:
        events = live_events(args.count, args.seed)

    # One "key<TAB>json" line per event, so a Kafka producer can read the key.
    for event in events:
        print(kafka_key(event) + "\t" + json.dumps(event))


if __name__ == "__main__":
    main()
