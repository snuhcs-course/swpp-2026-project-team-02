"""Tests for the P9 plan-quality adjustments (buffer time, final review, long blocks)."""
import unittest
from collections import defaultdict
from dataclasses import replace
from datetime import datetime, timedelta

from license_planner.models import PlanRequest, ProblemResult, StudyBlock
from license_planner.plan_quality import (MAX_SESSION_MINUTES, MIN_DATES_FOR_BUFFER, add_final_review,
                                          final_window_dates, replan_reserves, split_long_blocks)
from license_planner.tools import PlannerTools
from license_planner.user_availability import parse_weekly_availability
from schedule_adjuster.models import ScheduleEntry
from schedule_adjuster.schedule_logic import move_study_entry


def workload(count, minutes=90, start=datetime(2026, 11, 9)):
    return [{"date": (start + timedelta(days=i)).strftime("%Y/%m/%d"), "minutes": minutes} for i in range(count)]


def three_week_request():
    """Mon/Wed/Fri 90 minutes and Sat 120 minutes for three weeks; topics scored 0%, 50% and 100%."""
    return PlanRequest(
        self_assessment=None,
        problem_results=(ProblemResult(1, "weak", 10, 0), ProblemResult(2, "middle", 10, 5),
                         ProblemResult(3, "strong", 10, 10)),
        preparation_start=datetime(2026, 11, 9), exam_date=datetime(2026, 11, 30, 9),
        weekly_availability=parse_weekly_availability({
            "monday": [{"start": "19:00", "duration_minutes": 90}],
            "wednesday": [{"start": "19:00", "duration_minutes": 90}],
            "friday": [{"start": "19:00", "duration_minutes": 90}],
            "saturday": [{"start": "10:00", "duration_minutes": 120}]}))


class BufferDaysTests(unittest.TestCase):
    def plan_six_days(self, topics, day_minutes, *, extra_saturday_window=None):
        windows = {day: [{"start": "09:00", "duration_minutes": day_minutes}]
                   for day in ("monday", "tuesday", "wednesday", "thursday", "friday", "saturday")}
        if extra_saturday_window is not None:
            windows["saturday"].append(extra_saturday_window)
        request = replace(three_week_request(), exam_date=datetime(2026, 11, 14, 23, 59),
                          problem_results=tuple(ProblemResult(i + 1, f"topic-{i}", 10, i) for i in range(topics)),
                          weekly_availability=parse_weekly_availability(windows))
        tools = PlannerTools(request)
        tools.analyze_exam_results()
        result = tools.build_study_schedule()
        self.assertIsInstance(result, dict, result)
        return tools, result

    def test_buffer_clears_the_whole_late_window_instead_of_leaving_one_minute(self):
        tools, result = self.plan_six_days(3, 90, extra_saturday_window={"start": "13:00", "duration_minutes": 61})
        self.assertLess(result["total_planned_minutes"], result["usable_minutes"])
        last_day = [block for block in tools.schedule if block.start_datetime.day == 14]
        self.assertTrue(last_day)
        self.assertEqual(last_day[-1].end_datetime, datetime(2026, 11, 14, 10, 30))
        self.assertTrue(all(block.end_datetime - block.start_datetime >= timedelta(minutes=15) for block in tools.schedule))
        entries = tuple(ScheduleEntry(b.schedule_id, b.start_datetime, b.end_datetime, b.topic) for b in tools.schedule)
        moved = move_study_entry(entries, entries[0].schedule_id, tools.request.weekly_availability, tools.request.exam_date)
        self.assertNotEqual(entries[0], moved[0])

    def test_tight_six_day_plan_keeps_all_minutes_and_all_topics(self):
        _, result = self.plan_six_days(8, 30)
        self.assertEqual(result["total_planned_minutes"], 180)
        self.assertEqual(len(result["topic_budget"]), 8)

    def test_short_plans_are_left_unchanged_by_the_planner(self):
        request = three_week_request()
        short = PlanRequest(self_assessment=None, problem_results=request.problem_results,
                            preparation_start=request.preparation_start,
                            exam_date=datetime(2026, 11, 14), weekly_availability=request.weekly_availability)
        tools = PlannerTools(short)
        tools.analyze_exam_results()
        result = tools.build_study_schedule()
        self.assertLess(len({b.start_datetime.date() for b in tools.schedule}), MIN_DATES_FOR_BUFFER)
        self.assertEqual(result["total_planned_minutes"], result["usable_minutes"])


class FinalReviewTests(unittest.TestCase):
    def test_final_window_holds_the_last_fifth_of_the_minutes(self):
        days = workload(10)
        self.assertEqual(final_window_dates(days), {days[-1]["date"], days[-2]["date"]})

    def test_review_keeps_topic_and_date_totals_and_ends_with_the_weakest(self):
        request = three_week_request()
        tools = PlannerTools(request)
        tools.analyze_exam_results()
        plan = [{"date": row["date"], "topic": topic, "minutes": row["minutes"] // 3}
                for row in workload(9) for topic in ("weak", "middle", "strong")]
        reviewed = add_final_review(plan, ["weak", "middle", "strong"], tools.topic_statistics)
        totals, dates, new_totals, new_dates = defaultdict(int), defaultdict(int), defaultdict(int), defaultdict(int)
        for row in plan:
            totals[row["topic"]] += row["minutes"]; dates[row["date"]] += row["minutes"]
        for row in reviewed:
            new_totals[row["topic"]] += row["minutes"]; new_dates[row["date"]] += row["minutes"]
        self.assertEqual(new_totals, totals)
        self.assertEqual(new_dates, dates)
        self.assertEqual(reviewed[-1]["topic"], "weak")


class LongBlockTests(unittest.TestCase):
    def test_long_blocks_split_into_equal_sessions_of_at_least_half_the_cap(self):
        start = datetime(2026, 11, 9, 10)
        blocks = [StudyBlock("study-1", start, start + timedelta(minutes=150), "weak"),
                  StudyBlock("study-2", start + timedelta(minutes=150), start + timedelta(minutes=190), "strong")]
        pieces = split_long_blocks(blocks)
        lengths = [int((b.end_datetime - b.start_datetime).total_seconds() // 60) for b in pieces]
        self.assertEqual(lengths, [50, 50, 50, 40])
        self.assertEqual([b.schedule_id for b in pieces], ["study-1", "study-2", "study-3", "study-4"])
        self.assertEqual(pieces[-1].end_datetime, blocks[-1].end_datetime)


class PlanQualityIntegrationTests(unittest.TestCase):
    def test_three_week_plan_keeps_buffer_reviews_the_weakest_last_and_can_move_a_missed_session(self):
        request = three_week_request()
        tools = PlannerTools(request)
        tools.analyze_exam_results()
        result = tools.build_study_schedule()
        self.assertIsInstance(result, dict, result)
        self.assertLess(result["total_planned_minutes"], result["usable_minutes"])
        self.assertTrue(all((b.end_datetime - b.start_datetime) <= timedelta(minutes=MAX_SESSION_MINUTES)
                            for b in tools.schedule))
        self.assertEqual(tools.schedule[-1].topic, "weak")
        entries = tuple(ScheduleEntry(b.schedule_id, b.start_datetime, b.end_datetime, b.topic)
                        for b in tools.schedule)
        first = entries[0]
        moved = move_study_entry(entries, first.schedule_id, request.weekly_availability, request.exam_date)
        target = next(e for e in moved if e.schedule_id == first.schedule_id)
        self.assertGreater(target.start_datetime, first.start_datetime)
        self.assertLessEqual(target.end_datetime, request.exam_date)


class ReplanReserveTests(unittest.TestCase):
    @staticmethod
    def evenings(days, start=datetime(2026, 11, 9)):
        return [(start + timedelta(days=i, hours=18), start + timedelta(days=i, hours=20)) for i in range(days)]

    def test_short_periods_and_short_free_time_reserve_nothing(self):
        self.assertEqual(replan_reserves(self.evenings(MIN_DATES_FOR_BUFFER - 1)), [(None, frozenset())])
        brief = [(start, start + timedelta(minutes=25)) for start, _ in self.evenings(10)]
        self.assertEqual(replan_reserves(brief), [(None, frozenset())])

    def test_a_long_period_reserves_the_tail_and_every_fourth_date_before_the_final_window(self):
        reserves = replan_reserves(self.evenings(14))
        self.assertEqual(reserves[-1], (None, frozenset()))
        (full_start, dates), (tail_start, none) = reserves[:2]
        self.assertEqual((full_start, tail_start), (datetime(2026, 11, 22, 19), datetime(2026, 11, 22, 19)))
        self.assertEqual(sorted(day.strftime("%m/%d") for day in dates), ["11/10", "11/14", "11/18"])
        self.assertEqual(none, frozenset())


if __name__ == "__main__":
    unittest.main()
