"""Hand-made candidates for the replanning scorer's checks and quality measures."""
import ast
import copy
import unittest
from datetime import datetime
from pathlib import Path

from scenarios import replanning_scoring as scoring

EVERY_DAY = {day: [{"start": "19:00", "end": "21:00"}] for day in scoring.DAYS}


def row(schedule_id, start, end, topic="A"):
    return {"schedule_id": schedule_id, "start_date": f"2026/12/{start}", "end_date": f"2026/12/{end}", "topic": topic}


INITIAL = [
    row("study-1", "04/19/00", "04/20/00"),
    row("study-2", "07/19/00", "07/20/00"),
    row("study-3", "08/19/00", "08/20/00", "B"),
    row("external-1", "08/20/00", "08/21/00", "일정"),
    row("study-4", "09/19/00", "09/20/00"),
]


def scenario(mode="S1", **changes):
    base = {"mode": mode, "T": "2026/12/07/19/00", "preparation_start": "2026/12/01/00/00",
            "exam_date": "2026/12/11/12/00", "weekly_availability": EVERY_DAY, "availability_overrides": {},
            "initial": {"exam_date": "2026/12/11/12/00", "weekly_availability": EVERY_DAY, "availability_overrides": {}},
            "sources": [{"schedule_id": "study-2", "remaining_minutes": 60}],
            "scores": {"A": [2, 2], "B": [1, 2]}}
    return base | changes


def candidate(*placed, drop=("study-2",), replace=None):
    rows = [r for r in INITIAL if r["schedule_id"] not in drop]
    for key, value in (replace or {}).items():
        rows = [value if r["schedule_id"] == key else r for r in rows]
    return rows + list(placed)


def violations(result):
    return {k: v["count"] for k, v in result["checks"].items() if v["count"]}


def check(data, rows):
    return violations(scoring.score(INITIAL, data, rows))


class CorrectnessChecksTests(unittest.TestCase):
    def test_correct_candidate_has_no_violations(self):
        self.assertEqual(check(scenario(), candidate(row("study-5", "10/19/00", "10/20/00"))), {})

    def test_each_defect_trips_only_its_own_check(self):
        placed = row("study-5", "10/19/00", "10/20/00")
        cases = {
            "C1": (scenario(), candidate(placed, replace={"study-1": row("study-1", "04/19/30", "04/20/30")})),
            "C2 busy": (scenario(), candidate(row("study-5", "08/20/00", "08/21/00"))),
            "C2 window": (scenario(), candidate(row("study-5", "10/21/00", "10/22/00"))),
            "C2 exam": (scenario(), candidate(row("study-5", "11/19/00", "11/20/00"))),
            "C3 lost": (scenario(), candidate(row("study-5", "10/19/00", "10/19/30"))),
            "C3 duplicate": (scenario(), candidate(placed, row("study-6", "10/20/00", "10/20/30"))),
            "C4": (scenario(sources=[{"schedule_id": "study-2", "remaining_minutes": 20}]),
                   candidate(row("study-5", "10/19/00", "10/19/20"))),
        }
        for name, (data, rows) in cases.items():
            with self.subTest(name):
                self.assertEqual(check(data, rows), {name[:2]: 1})

    def test_failed_request_with_changed_store_breaks_atomicity(self):
        for unchanged, expected in ((True, {}), (False, {"C5": 1})):
            with self.subTest(unchanged=unchanged):
                outcome = {"status": 422, "code": "INVALID_INPUT", "store_unchanged": unchanged}
                self.assertEqual(violations(scoring.score(INITIAL, scenario(), outcome)), expected)

    def test_placed_row_before_floor_is_invalid_but_fresh_ids_are_allowed(self):
        self.assertEqual(check(scenario(), candidate(row("study-90", "07/19/00", "07/20/00"))), {"C2": 1})
        self.assertEqual(check(scenario(), candidate(row("study-90", "07/20/00", "07/21/00"))), {})

    def test_session_length_counts_adjacent_unchanged_study_time(self):
        data = scenario(sources=[{"schedule_id": "study-2", "remaining_minutes": 20}])
        # Placed 20 minutes joins the 60-minute study-4 row into one 80-minute session.
        self.assertEqual(check(data, candidate(row("study-5", "09/18/40", "09/19/00"))), {"C2": 1})
        self.assertEqual(check(data, candidate(row("study-5", "09/20/00", "09/20/20"))), {})

    def test_reused_source_row_is_scored_as_placed(self):
        self.assertEqual(check(scenario(), candidate(drop=(), replace={"study-2": row("study-2", "10/19/00", "10/20/00")})), {})

    def test_later_exam_must_not_change_any_row(self):
        data = scenario("S5b", sources=[])
        self.assertEqual(check(data, list(INITIAL)), {})
        self.assertEqual(check(data, INITIAL + [row("study-7", "10/19/00", "10/20/00")]), {"C3": 1})
        self.assertEqual(check(data, [r for r in INITIAL if r["schedule_id"] != "study-4"]), {"C1": 1})

    def test_candidate_from_another_producer_with_fresh_ids_is_scored_on_intervals(self):
        rows = candidate(row("study-77", "10/19/00", "10/19/30"), row("study-78", "10/19/30", "10/20/00"))
        self.assertEqual(check(scenario(), rows), {})


class WindowTests(unittest.TestCase):
    def test_overnight_window_carries_into_next_date(self):
        weekly = {"monday": [{"start": "22:00", "end": "02:00"}]}
        start, end = datetime(2026, 12, 8, 0, 0), datetime(2026, 12, 8, 6, 0)
        self.assertEqual(scoring.windows(weekly, {}, start, end),
                         [(datetime(2026, 12, 7, 22, 0), datetime(2026, 12, 8, 2, 0))])

    def test_candidate_inside_overnight_window_is_valid(self):
        weekly = {"monday": [{"start": "22:00", "end": "02:00"}]}
        data = scenario(weekly_availability=weekly, T="2026/12/07/19/00")
        night = row("study-5", "08/00/30", "08/01/30")
        self.assertEqual(check(data, candidate(night)), {})
        outside = row("study-6", "08/01/30", "08/02/30")
        self.assertEqual(check(data, candidate(outside)), {"C2": 1})

    def test_override_week_with_no_windows_removes_all_time(self):
        data = scenario(availability_overrides={"2026/12/07": {}})
        self.assertEqual(check(data, candidate(row("study-5", "10/19/00", "10/20/00"))), {"C2": 1})
        later = scenario(availability_overrides={"2026/12/14": {}})
        self.assertEqual(check(later, candidate(row("study-5", "10/19/00", "10/20/00"))), {})

    def test_length_windows_and_override_replacement(self):
        weekly = {"monday": [{"start": "19:00", "duration_minutes": 60}]}
        overrides = {"2026/12/07": {"tuesday": [{"start": "08:00", "duration_minutes": 30}]}}
        found = scoring.windows(weekly, overrides, datetime(2026, 12, 7), datetime(2026, 12, 15))
        self.assertEqual(found, [(datetime(2026, 12, 8, 8, 0), datetime(2026, 12, 8, 8, 30)),
                                 (datetime(2026, 12, 14, 19, 0), datetime(2026, 12, 14, 20, 0))])


class ReassessmentChecksTests(unittest.TestCase):
    def data(self, mode="S3", **changes):
        values = dict(sources=[], revisable_ids=["study-3", "study-4"], lowered_topics=["B"],
                      high_score_threshold=70, scores={"A": [2, 2], "B": [0, 2]}) | changes
        return scenario(mode, **values)

    def test_resplit_inside_each_interval_is_valid(self):
        rows = candidate(row("study-5", "09/19/00", "09/19/30", "B"), row("study-6", "09/19/30", "09/20/00"),
                         drop=("study-4",))
        self.assertEqual(check(self.data(), rows), {})

    def test_relocated_or_shortened_interval_is_a_conservation_violation(self):
        moved = candidate(row("study-5", "10/19/00", "10/20/00", "B"), drop=("study-4",))
        self.assertEqual(check(self.data(), moved), {"C3": 2})
        shortened = candidate(row("study-5", "09/19/00", "09/19/30", "B"), drop=("study-4",))
        self.assertEqual(check(self.data(), shortened), {"C3": 1})
        self.assertEqual(check(self.data("S4"), shortened), {})

    def test_piece_shorter_than_minimum_unless_interval_is_shorter(self):
        rows = candidate(row("study-5", "09/19/00", "09/19/10", "B"), row("study-6", "09/19/10", "09/20/00"),
                         drop=("study-4",))
        self.assertEqual(check(self.data(), rows), {"C4": 1})

    def test_total_may_fall_but_not_rise_when_everything_is_high(self):
        data = self.data("S4", scores={"A": [2, 2], "B": [2, 2]})
        self.assertEqual(check(data, candidate(drop=("study-4",), replace=None)), {})
        rows = candidate(row("study-5", "09/19/00", "09/20/30", "B"), drop=("study-4",))
        self.assertEqual(check(data, rows), {"C3": 1})

    def test_weak_topic_must_keep_future_time(self):
        self.assertEqual(check(self.data("S4"), candidate(drop=("study-2", "study-3"))), {"C1": 1, "C3": 1})


class QualityTests(unittest.TestCase):
    def test_session_count_and_share_under_thirty(self):
        data = scenario(sources=[{"schedule_id": "study-2", "remaining_minutes": 20}])
        quality = scoring.score(INITIAL, data, candidate(row("study-5", "10/19/00", "10/19/20")))["quality"]
        self.assertEqual((quality["before"]["Q2"]["sessions"], quality["before"]["Q2"]["under_30_share"]), (3, 0))
        after = quality["after"]["Q2"]
        self.assertEqual((after["sessions"], after["rows"], after["median_minutes"]), (3, 3, 60))
        self.assertAlmostEqual(after["under_30_share"], 1 / 3)

    def test_unchanged_share_after_a_known_move(self):
        quality = scoring.score(INITIAL, scenario(), candidate(row("study-5", "10/19/00", "10/20/00")))["quality"]
        q4 = quality["after"]["Q4"]
        self.assertEqual((q4["future_rows"], q4["unchanged_rows"], q4["added"], q4["removed"]), (3, 2, 1, 1))
        self.assertAlmostEqual(q4["unchanged_share"], 2 / 3)
        self.assertEqual(quality["before"]["Q4"]["unchanged_share"], 1)

    def test_lowered_topic_share_rises(self):
        data = scenario("S3", sources=[], revisable_ids=["study-3", "study-4"], lowered_topics=["B"],
                        high_score_threshold=70, scores={"A": [2, 2], "B": [0, 2]})
        rows = candidate(row("study-5", "09/19/00", "09/20/00", "B"), drop=("study-4",))
        result = scoring.score(INITIAL, data, rows)
        self.assertEqual(violations(result), {})
        q1 = result["quality"]
        self.assertAlmostEqual(q1["before"]["Q1"]["lowered_share"], 1 / 3)
        self.assertAlmostEqual(q1["after"]["Q1"]["lowered_share"], 2 / 3)
        self.assertTrue(q1["after"]["Q1"]["lowered_share_rose"])

    def test_one_weak_order_inversion_is_counted(self):
        data = scenario(scores={"A": [2, 2], "B": [1, 2]})
        quality = scoring.score(INITIAL, data, candidate(row("study-5", "10/19/00", "10/20/00")))["quality"]
        self.assertEqual(quality["before"]["Q1"]["M1a"], 1)
        self.assertEqual(quality["after"]["Q1"]["M1a"], 1)
        balanced = scenario(scores={"A": [2, 2], "B": [2, 2]})
        self.assertEqual(scoring.score(INITIAL, balanced, INITIAL)["quality"]["after"]["Q1"]["M1a"], 0)

    def test_earlier_exam_before_keeps_work_beyond_the_new_exam(self):
        data = scenario("S5a", exam_date="2026/12/08/21/00")
        data["sources"] = [{"schedule_id": "study-4", "remaining_minutes": 60}]
        rows = candidate(row("study-5", "08/20/00", "08/21/00"), drop=("study-4",))
        quality = scoring.score(INITIAL, data, rows)["quality"]
        self.assertEqual(quality["before"]["Q3"]["minutes_after_scenario_exam"], 60)
        self.assertEqual(quality["after"]["Q3"]["minutes_after_scenario_exam"], 0)

    def test_recovery_room_counts_movable_rows_before_the_final_window(self):
        quality = scoring.score(INITIAL, scenario(), candidate(row("study-5", "10/19/00", "10/20/00")))["quality"]
        q5 = quality["after"]["Q5"]
        self.assertIsNotNone(q5["M5a"])
        self.assertFalse(q5["reserve"]["applicable"])


class IndependenceTests(unittest.TestCase):
    def test_scorer_imports_no_producer_modules(self):
        source = Path(scoring.__file__).read_text(encoding="utf-8")
        imported = set()
        for node in ast.walk(ast.parse(source)):
            if isinstance(node, ast.Import):
                imported |= {a.name.split(".")[0] for a in node.names}
            elif isinstance(node, ast.ImportFrom):
                imported.add((node.module or "").split(".")[0])
        banned = {"schedule_adjuster", "license_planner", "api_service", "study_plan_store", "study_availability",
                  "assessment_service", "api_server", "test_support"}
        self.assertEqual(imported & banned, set())
        self.assertLessEqual(imported, {"collections", "datetime", "statistics"})

    def test_scoring_does_not_modify_its_inputs(self):
        initial, data = copy.deepcopy(INITIAL), scenario()
        rows = candidate(row("study-5", "10/19/00", "10/20/00"))
        scoring.score(initial, data, rows)
        self.assertEqual((initial, data), (INITIAL, scenario()))


if __name__ == "__main__":
    unittest.main()
