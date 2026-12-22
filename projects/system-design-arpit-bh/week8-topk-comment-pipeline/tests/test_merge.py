import unittest

from topk.merge import merge_local_boards
from topk.rank import top_k


class MergeTest(unittest.TestCase):
    # Two local boards merge into one global board, highest count first.
    def test_two_local_boards_merge_into_one_global_board(self):
        local_boards = [
            [
                {"post_id": "p-000001", "count": 5},
                {"post_id": "p-000003", "count": 2},
            ],
            [
                {"post_id": "p-000002", "count": 4},
                {"post_id": "p-000004", "count": 3},
            ],
        ]
        self.assertEqual(
            merge_local_boards(local_boards),
            [
                {"post_id": "p-000001", "count": 5},
                {"post_id": "p-000002", "count": 4},
                {"post_id": "p-000004", "count": 3},
                {"post_id": "p-000003", "count": 2},
            ],
        )

    # The same count across two local boards ranks the smaller post id first.
    def test_equal_counts_across_boards_rank_the_smaller_post_id_first(self):
        local_boards = [
            [{"post_id": "p-000010", "count": 5}],
            [{"post_id": "p-000002", "count": 5}],
        ]
        self.assertEqual(
            merge_local_boards(local_boards),
            [
                {"post_id": "p-000002", "count": 5},
                {"post_id": "p-000010", "count": 5},
            ],
        )

    # A post outside its task's local top k stays out of the merged board.
    def test_post_outside_local_top_k_stays_out_of_the_merged_board(self):
        task_a = {"p-000001": 5, "p-000002": 4, "p-000003": 3}
        task_b = {"p-000010": 2}
        local_boards = [top_k(task_a, k=2), top_k(task_b, k=2)]
        self.assertEqual(
            merge_local_boards(local_boards, k=2),
            [
                {"post_id": "p-000001", "count": 5},
                {"post_id": "p-000002", "count": 4},
            ],
        )

    # Merging each task's local top k matches ranking every post together.
    def test_merged_local_top_k_matches_ranking_every_post_together(self):
        task_a = {"p-000001": 5, "p-000003": 3, "p-000005": 1}
        task_b = {"p-000002": 4, "p-000004": 3, "p-000006": 2}
        all_counts = {**task_a, **task_b}
        local_boards = [top_k(task_a, k=2), top_k(task_b, k=2)]
        self.assertEqual(
            merge_local_boards(local_boards, k=2),
            top_k(all_counts, k=2),
        )

    # No local boards returns an empty list.
    def test_no_local_boards_return_an_empty_list(self):
        self.assertEqual(merge_local_boards([]), [])
