import unittest

from topk.rank import top_k


class RankTest(unittest.TestCase):
    # A higher count ranks ahead of a lower count.
    def test_higher_count_ranks_first(self):
        counts = {"p-000001": 2, "p-000002": 5}
        self.assertEqual(
            top_k(counts),
            [
                {"post_id": "p-000002", "count": 5},
                {"post_id": "p-000001", "count": 2},
            ],
        )

    # The same count ranks the smaller post id first.
    def test_equal_counts_rank_the_smaller_post_id_first(self):
        counts = {"p-000010": 5, "p-000002": 5}
        self.assertEqual(
            top_k(counts),
            [
                {"post_id": "p-000002", "count": 5},
                {"post_id": "p-000010", "count": 5},
            ],
        )

    # The result keeps only the first k posts.
    def test_result_keeps_only_the_first_k(self):
        counts = {
            "p-000001": 1,
            "p-000002": 4,
            "p-000003": 3,
            "p-000004": 2,
        }
        self.assertEqual(
            top_k(counts, k=2),
            [
                {"post_id": "p-000002", "count": 4},
                {"post_id": "p-000003", "count": 3},
            ],
        )

    # Fewer posts than k returns the shorter list.
    def test_fewer_posts_than_k_returns_the_shorter_list(self):
        counts = {"p-000001": 2, "p-000002": 1}
        self.assertEqual(
            top_k(counts, k=10),
            [
                {"post_id": "p-000001", "count": 2},
                {"post_id": "p-000002", "count": 1},
            ],
        )

    # An empty count map returns an empty list.
    def test_empty_counts_return_an_empty_list(self):
        self.assertEqual(top_k({}), [])
