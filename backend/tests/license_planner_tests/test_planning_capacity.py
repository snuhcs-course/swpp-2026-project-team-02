import copy
import itertools
import json
import unittest
from dataclasses import replace
from datetime import date, datetime, timedelta
from unittest.mock import patch

from license_planner.agent import PlanningAgent
from license_planner.catalog import get_certification
from license_planner.models import (
    AssessmentItem, BusyPeriod, InsufficientCapacityError, PlanRequest, ProblemResult,
)
from license_planner.scheduler import (
    MIN_STUDY_SESSION_MINUTES, PLACEMENT_STEP_MINUTES, available_minutes, generate_schedule, short_segment_minutes,
    summarize_topic_results, usable_minutes_by_date,
)
from license_planner.tools import PlannerTools, check_initial_capacity
from license_planner.user_availability import parse_weekly_availability

CERT = get_certification("computer_specialist_level_2")
BASICS, FUNCTIONS, CHARTS = CERT.topics[:3]
MONDAY = date(2026, 10, 19)


def at(day, hour, minute=0, second=0):
    return datetime(day.year, day.month, day.day, hour, minute, second)


def busy(schedule_id, start, end):
    return BusyPeriod(schedule_id, start, end, "외부 일정")


def make_request(*, start, exam, windows, busy_periods=(), questions=1, problem_results=()):
    items = tuple(AssessmentItem(problem_id, f"문항 {problem_id}", {"A": "가", "B": "나"}, "A", "B", False)
                  for problem_id in range(1, questions + 1))
    return PlanRequest(
        self_assessment="기본 기능은 사용해 보았습니다.",
        problem_results=tuple(problem_results),
        preparation_start=start,
        exam_date=exam,
        assessment_items=items,
        busy_periods=tuple(busy_periods),
        weekly_availability=parse_weekly_availability(windows),
    )


def capacity_request(capacity, **kwargs):
    """A Monday request whose only usable segment starts at 18:00 and lasts ``capacity`` minutes."""
    return make_request(start=at(MONDAY, 18), exam=at(MONDAY, 18) + timedelta(minutes=capacity),
                        windows={"monday": [{"start": "18:00", "end": "23:00"}]}, **kwargs)


# Every topic needs at least one placement step (5 minutes) of study.
STEP = PLACEMENT_STEP_MINUTES


def thirty_minute_request(**kwargs):
    return capacity_request(30, **kwargs)


def extra_topic_results(count, first_problem_id=100):
    """Reviewed results for ``count`` distinct internal topics outside the catalog."""
    return tuple(ProblemResult(first_problem_id + index, f"보충 주제 {index}", 1, 0) for index in range(count))


def mapping(*topics, questions=1):
    weights = [round(1 / len(topics), 4)] * len(topics)
    weights[0] = round(1 - sum(weights[1:]), 4)
    return [{"problem_id": problem_id,
             "topics": [{"topic": topic, "weight": weight} for topic, weight in zip(topics, weights)]}
            for problem_id in range(1, questions + 1)]


def minutes(*rows):
    return [{"date": day, "topic": topic, "minutes": amount} for day, topic, amount in rows]


def invalid_weight(weight):
    """A one-question mapping whose weights do not sum to 1, so analysis rejects it."""
    return [{"problem_id": 1, "topics": [{"topic": CHARTS, "weight": weight}]}]


CALL_IDS = itertools.count(1)


def model_reply(*calls, text=None):
    output = [{"type": "function_call", "call_id": f"call_{next(CALL_IDS)}", "name": name,
               "arguments": json.dumps(args, ensure_ascii=False)} for name, args in calls]
    if text is not None:
        output.append({"type": "message", "role": "assistant", "content": [{"type": "output_text", "text": text}]})
    return {"status": "completed", "output": output}


def run_agent(request, replies, max_steps=6):
    with patch.object(PlanningAgent, "_ask_model", side_effect=replies) as ask_model:
        agent = PlanningAgent(api_key="test-key", max_steps=max_steps)
        try:
            return agent.run(request), ask_model
        except Exception as error:
            error.ask_model = ask_model
            raise


class UsableCapacityTests(unittest.TestCase):
    def test_clipped_day_with_overlapping_busy_periods_uses_only_the_long_segment(self):
        request = make_request(
            start=at(MONDAY, 18, 30), exam=at(MONDAY, 20, 30),
            windows={"monday": [{"start": "18:00", "end": "21:00"}]},
            busy_periods=[busy("1", at(MONDAY, 18, 45), at(MONDAY, 19, 5)),
                          busy("2", at(MONDAY, 19), at(MONDAY, 19, 15))])
        stats = summarize_topic_results((ProblemResult(1, CHARTS, 1, 0),))

        self.assertEqual(available_minutes(request), 75)
        self.assertEqual(usable_minutes_by_date(request), {MONDAY: 75})
        self.assertEqual(short_segment_minutes(request), 15)
        blocks = generate_schedule(request, CERT, stats, minutes(("2026/10/19", CHARTS, 75)))
        self.assertEqual([(b.start_datetime, b.end_datetime) for b in blocks],
                         [(at(MONDAY, 19, 15), at(MONDAY, 20, 30))])
        with self.assertRaisesRegex(ValueError, "NOT_ENOUGH_TIME: 76 planned minutes exceed 75"):
            generate_schedule(request, CERT, stats, minutes(("2026/10/19", CHARTS, 76)))

    def test_time_before_the_earliest_start_is_not_usable(self):
        request = make_request(start=at(MONDAY, 0), exam=at(MONDAY + timedelta(days=1), 0),
                               windows={"monday": [{"start": "18:00", "end": "21:00"}]})

        self.assertEqual(usable_minutes_by_date(replace(request, earliest_start=at(MONDAY, 19, 7)))[MONDAY], 110)
        self.assertEqual(usable_minutes_by_date(replace(request, earliest_start=at(MONDAY, 17)))[MONDAY], 180)

    def test_nested_and_adjacent_busy_periods_are_subtracted_once(self):
        windows = {"monday": [{"start": "18:00", "end": "21:00"}]}
        nested = make_request(start=at(MONDAY, 0), exam=at(MONDAY, 23), windows=windows,
                              busy_periods=[busy("1", at(MONDAY, 18), at(MONDAY, 20)),
                                            busy("2", at(MONDAY, 18, 30), at(MONDAY, 19))])
        adjacent = make_request(start=at(MONDAY, 0), exam=at(MONDAY, 23), windows=windows,
                                busy_periods=[busy("1", at(MONDAY, 17), at(MONDAY, 18)),
                                              busy("2", at(MONDAY, 18), at(MONDAY, 19)),
                                              busy("3", at(MONDAY, 19), at(MONDAY, 20))])

        self.assertEqual(available_minutes(nested), 60)
        self.assertEqual(available_minutes(adjacent), 60)
        stats = summarize_topic_results((ProblemResult(1, CHARTS, 1, 0),))
        block, = generate_schedule(adjacent, CERT, stats, minutes(("2026/10/19", CHARTS, 60)))
        self.assertEqual((block.start_datetime, block.end_datetime), (at(MONDAY, 20), at(MONDAY, 21)))

    def test_disjoint_and_weekend_windows_count_only_dates_inside_the_period(self):
        windows = {"monday": [{"start": "18:00", "end": "19:00"}],
                   "saturday": [{"start": "10:00", "end": "12:00"}],
                   "sunday": [{"start": "09:00", "end": "09:30"}, {"start": "14:00", "end": "15:00"}]}
        request = make_request(start=at(date(2026, 10, 23), 0), exam=at(date(2026, 10, 26), 18, 30),
                               windows=windows)

        self.assertEqual(usable_minutes_by_date(request), {
            date(2026, 10, 23): 0, date(2026, 10, 24): 120, date(2026, 10, 25): 90, date(2026, 10, 26): 30})
        weekend_only = make_request(start=at(date(2026, 10, 24), 0), exam=at(date(2026, 10, 25), 23),
                                    windows={"monday": [{"start": "18:00", "end": "22:00"}]})
        self.assertEqual(available_minutes(weekend_only), 0)

    def test_fully_blocked_windows_and_sub_minute_pieces_have_no_capacity(self):
        blocked = make_request(start=at(MONDAY, 0), exam=at(MONDAY, 23),
                               windows={"monday": [{"start": "18:00", "end": "20:00"}]},
                               busy_periods=[busy("1", at(MONDAY, 17), at(MONDAY, 21))])
        sub_minute = make_request(start=at(MONDAY, 0), exam=at(MONDAY, 23),
                                  windows={"monday": [{"start": "18:00", "end": "18:01"}]},
                                  busy_periods=[busy("1", at(MONDAY, 18), at(MONDAY, 18, 0, 30))])
        stats = summarize_topic_results((ProblemResult(1, CHARTS, 1, 0),))

        for request in (blocked, sub_minute):
            with self.subTest(busy=request.busy_periods):
                self.assertEqual(available_minutes(request), 0)
                with self.assertRaisesRegex(ValueError, "NOT_ENOUGH_TIME"):
                    generate_schedule(request, CERT, stats, minutes(("2026/10/19", CHARTS, 1)))


def study_sessions(blocks):
    """Lengths in minutes of maximal runs of back-to-back study blocks."""
    runs = []
    for block in sorted(blocks, key=lambda item: item.start_datetime):
        if runs and runs[-1][1] == block.start_datetime:
            runs[-1][1] = block.end_datetime
        else:
            runs.append([block.start_datetime, block.end_datetime])
    return [int((end - start).total_seconds() // 60) for start, end in runs]


def diagnosed_tools(request):
    """Planner tools after a successful analysis of the request's reviewed results."""
    tools = PlannerTools(request)
    analysis = tools.call("analyze_exam_results", {})
    assert isinstance(analysis, dict), analysis
    return tools


class MinimumStudySessionTests(unittest.TestCase):
    REVIEWED = (ProblemResult(1, CHARTS, 1, 0), ProblemResult(2, BASICS, 1, 1))

    def build(self, *, start, exam, windows, busy_periods=()):
        tools = diagnosed_tools(make_request(start=start, exam=exam, windows=windows, busy_periods=busy_periods,
                                             questions=0, problem_results=self.REVIEWED))
        result = tools.call("build_study_schedule", {})
        self.assertIsInstance(result, dict, result)
        return result, tools.schedule

    def test_the_minimum_is_thirty_minutes(self):
        self.assertEqual(MIN_STUDY_SESSION_MINUTES, 30)

    def test_short_free_segment_stays_empty(self):
        result, blocks = self.build(start=at(MONDAY, 0), exam=at(MONDAY, 23),
                                    windows={"monday": [{"start": "19:00", "end": "21:00"}]},
                                    busy_periods=[busy("1", at(MONDAY, 19, 20), at(MONDAY, 19, 40))])

        self.assertEqual(result["total_planned_minutes"], 80)
        self.assertEqual(result["short_segment_minutes"], 20)
        self.assertTrue(all(at(MONDAY, 19, 40) <= b.start_datetime and b.end_datetime <= at(MONDAY, 21)
                            for b in blocks))
        self.assertEqual(study_sessions(blocks), [80])

    def test_short_topic_blocks_form_one_session(self):
        request = make_request(start=at(MONDAY, 18), exam=at(MONDAY, 18, 35),
                               windows={"monday": [{"start": "18:00", "end": "20:00"}]})
        stats = summarize_topic_results(self.REVIEWED)
        blocks = generate_schedule(request, CERT, stats, minutes(("2026/10/19", CHARTS, 20),
                                                                 ("2026/10/19", BASICS, 15)),
                                   preserve_topic_order=True)

        self.assertEqual([(b.topic, b.start_datetime, b.end_datetime) for b in blocks], [
            (CHARTS, at(MONDAY, 18), at(MONDAY, 18, 20)), (BASICS, at(MONDAY, 18, 20), at(MONDAY, 18, 35))])
        self.assertEqual(study_sessions(blocks), [35])

    def test_touching_windows_form_one_usable_segment(self):
        windows = {"monday": [{"start": "19:00", "end": "19:20"}, {"start": "19:20", "end": "20:00"}]}
        request = make_request(start=at(MONDAY, 0), exam=at(MONDAY, 23), windows=windows)
        self.assertEqual(usable_minutes_by_date(request), {MONDAY: 60})
        self.assertEqual(short_segment_minutes(request), 0)

        result, blocks = self.build(start=at(MONDAY, 0), exam=at(MONDAY, 23), windows=windows)
        self.assertEqual(result["total_planned_minutes"], 60)
        self.assertEqual(study_sessions(blocks), [60])

    def test_segment_across_midnight_is_measured_whole_and_split_by_date(self):
        tuesday = MONDAY + timedelta(days=1)
        windows = {"monday": [{"start": "23:45", "duration_minutes": 30}]}
        request = make_request(start=at(MONDAY, 0), exam=at(tuesday, 12), windows=windows)
        self.assertEqual(usable_minutes_by_date(request), {MONDAY: 15, tuesday: 15})

        result, blocks = self.build(start=at(MONDAY, 0), exam=at(tuesday, 12), windows=windows)
        self.assertEqual(result["daily_topic_minutes"][0]["date"], "2026/10/19")
        self.assertEqual(sum(row["minutes"] for row in result["daily_topic_minutes"]), 30)
        self.assertEqual(study_sessions(blocks), [30])

    def test_calendar_event_splits_a_window_into_two_long_sessions(self):
        result, blocks = self.build(start=at(MONDAY, 0), exam=at(MONDAY, 23),
                                    windows={"monday": [{"start": "19:00", "duration_minutes": 120}]},
                                    busy_periods=[busy("1", at(MONDAY, 20), at(MONDAY, 20, 30))])

        self.assertEqual(result["total_planned_minutes"], 90)
        self.assertEqual(study_sessions(blocks), [60, 30])
        self.assertFalse(any(b.start_datetime < at(MONDAY, 20, 30) and at(MONDAY, 20) < b.end_datetime
                             for b in blocks))

    def test_calendar_event_leaving_a_short_remainder_leaves_the_date_empty(self):
        next_monday = MONDAY + timedelta(days=7)
        result, blocks = self.build(start=at(MONDAY, 0), exam=at(next_monday, 23),
                                    windows={"monday": [{"start": "19:00", "duration_minutes": 120}]},
                                    busy_periods=[busy("1", at(MONDAY, 19), at(MONDAY, 20, 40))])

        self.assertEqual({row["date"] for row in result["daily_topic_minutes"]}, {"2026/10/26"})
        self.assertFalse(any(b.start_datetime.date() == MONDAY for b in blocks))
        self.assertEqual(study_sessions(blocks), [120])

    def test_free_time_only_in_short_segments_reports_the_session_minimum(self):
        request = make_request(start=at(MONDAY, 0), exam=at(MONDAY + timedelta(days=14), 0),
                               windows={"monday": [{"start": "18:00", "end": "18:20"}],
                                        "wednesday": [{"start": "19:00", "end": "19:20"}]})

        with self.assertRaisesRegex(InsufficientCapacityError,
                                    "시간이 0분이라 .*연속 30분 이상이어야 .*빈 시간 80분") as raised:
            run_agent(request, [])
        self.assertEqual(raised.exception.ask_model.call_count, 0)

    def test_summary_reports_minutes_left_out_of_short_segments(self):
        request = make_request(start=at(MONDAY, 0), exam=at(MONDAY, 23),
                               windows={"monday": [{"start": "18:00", "end": "21:00"}]},
                               busy_periods=[busy("1", at(MONDAY, 18, 20), at(MONDAY, 18, 40)),
                                             busy("2", at(MONDAY, 19, 40), at(MONDAY, 20, 40))])
        replies = [model_reply(("analyze_exam_results", {"problem_topics": mapping(CHARTS)}),
                               ("build_study_schedule", {}))]

        (tools, summary), _ = run_agent(request, replies, max_steps=1)

        self.assertEqual(study_sessions(tools.schedule), [60])
        self.assertEqual(summary, "1개 학습 주제에 학습 일정 1개, 총 60분을 배치했습니다. "
                                  "준비 기간의 공부 가능 시간은 총 60분입니다. "
                                  "입력한 시간 중 40분은 30분보다 짧게 끊긴 빈 시간이라 일정에서 제외했습니다.")
        self.assertNotIn("여유", summary)


class EffectiveWindowCapacityTests(unittest.TestCase):
    """Capacity and placement use the same date-specific absolute windows."""

    OVERNIGHT = {"monday": [{"start": "23:00", "duration_minutes": 90}]}

    def capacity(self, start, exam, windows, busy_periods=()):
        request = make_request(start=start, exam=exam, windows=windows, busy_periods=busy_periods)
        return {day: amount for day, amount in usable_minutes_by_date(request).items() if amount}

    def test_overnight_window_counts_each_minute_once(self):
        tuesday = MONDAY + timedelta(days=1)
        self.assertEqual(self.capacity(at(MONDAY, 0), at(MONDAY + timedelta(days=2), 0), self.OVERNIGHT),
                         {MONDAY: 60, tuesday: 30})

    def test_busy_interval_in_the_spill_is_subtracted_once(self):
        tuesday = MONDAY + timedelta(days=1)
        meeting = busy("7", at(tuesday, 0, 10), at(tuesday, 0, 20))
        # 23:00-00:10 is one 70-minute segment; the 00:20-00:30 remainder is too short to use.
        self.assertEqual(self.capacity(at(MONDAY, 0), at(tuesday, 12), self.OVERNIGHT, (meeting,)),
                         {MONDAY: 60, tuesday: 10})

    def test_preparation_start_and_exam_clip_the_spill(self):
        tuesday = MONDAY + timedelta(days=1)
        self.assertEqual(self.capacity(at(MONDAY, 23, 50), at(tuesday, 12), self.OVERNIGHT),
                         {MONDAY: 10, tuesday: 30})
        self.assertEqual(self.capacity(at(tuesday, 0, 10), at(tuesday, 12), self.OVERNIGHT), {})
        self.assertEqual(self.capacity(at(MONDAY, 0), at(tuesday, 0), self.OVERNIGHT), {MONDAY: 60})

    def test_overnight_allocation_is_placed_on_each_civil_date(self):
        tuesday = MONDAY + timedelta(days=1)
        meeting = busy("7", at(tuesday, 0, 10), at(tuesday, 0, 20))
        request = make_request(start=at(MONDAY, 0), exam=at(tuesday, 12), windows=self.OVERNIGHT,
                               busy_periods=(meeting,))
        stats = summarize_topic_results((ProblemResult(1, BASICS, 1, 0),))
        blocks = generate_schedule(request, CERT, stats, minutes(
            (MONDAY.strftime("%Y/%m/%d"), BASICS, 60), (tuesday.strftime("%Y/%m/%d"), BASICS, 10)))

        self.assertEqual([(block.start_datetime, block.end_datetime) for block in blocks], [
            (at(MONDAY, 23), at(tuesday, 0)),
            (at(tuesday, 0), at(tuesday, 0, 10)),
        ])
        self.assertEqual(available_minutes(request), 70)
        for day, amount in ((MONDAY, 61), (tuesday, 11)):
            with self.subTest(day=day), self.assertRaisesRegex(ValueError, "NOT_ENOUGH_TIME"):
                generate_schedule(request, CERT, stats, minutes((day.strftime("%Y/%m/%d"), BASICS, amount)))

    def test_each_week_uses_its_own_replacement(self):
        windows = {"weekly_availability": {"wednesday": [{"start": "19:00", "end": "20:00"}]},
                   "availability_overrides": {
                       "2026/11/23": {},
                       "2026/11/30": {"tuesday": [{"start": "20:00", "duration_minutes": 60}]}}}
        capacity = self.capacity(datetime(2026, 11, 16), datetime(2026, 12, 7, 23), windows)

        self.assertEqual(capacity, {date(2026, 11, 18): 60, date(2026, 12, 1): 60})

    def test_sunday_spill_follows_its_own_week_into_an_empty_week(self):
        windows = {"weekly_availability": {"sunday": [{"start": "23:00", "duration_minutes": 90}]},
                   "availability_overrides": {"2026/11/30": {}}}
        capacity = self.capacity(datetime(2026, 11, 29), datetime(2026, 12, 7, 23), windows)

        self.assertEqual(capacity, {date(2026, 11, 29): 60, date(2026, 11, 30): 30})

    def test_override_only_context_has_capacity(self):
        windows = {"weekly_availability": {},
                   "availability_overrides": {"2026/11/30": {"tuesday": [{"start": "20:00", "duration_minutes": 45}]}}}
        self.assertEqual(self.capacity(datetime(2026, 11, 16), datetime(2026, 12, 7), windows),
                         {date(2026, 12, 1): 45})


class InitialCapacityTests(unittest.TestCase):
    def test_question_inputs_require_only_one_usable_segment_before_topic_mapping(self):
        check_initial_capacity(thirty_minute_request(questions=5))

        no_minutes = make_request(start=at(MONDAY, 17), exam=at(MONDAY, 18),
                                  windows={"monday": [{"start": "18:00", "end": "20:00"}]})
        with self.assertRaisesRegex(InsufficientCapacityError,
                                    "NOT_ENOUGH_TIME: .*시간이 0분이라 학습 주제 1개에도"
                                    ".*공부 가능 시간을 늘리거나, 준비를 더 일찍 시작하거나, 시험일을 늦춰 주세요"):
            check_initial_capacity(no_minutes)

    def test_zero_capacity_stops_before_any_model_request(self):
        request = make_request(start=at(MONDAY, 17), exam=at(MONDAY, 18),
                               windows={"monday": [{"start": "18:00", "end": "20:00"}]})

        with self.assertRaises(InsufficientCapacityError) as raised:
            run_agent(request, [])
        self.assertEqual(raised.exception.ask_model.call_count, 0)

    def test_legacy_topic_results_use_their_exact_distinct_topics(self):
        results = (ProblemResult(1, CHARTS, 1, 0), ProblemResult(2, CHARTS, 1, 1), ProblemResult(3, BASICS, 1, 0),
                   *extra_topic_results(29))
        request = thirty_minute_request(questions=0, problem_results=results)

        with self.assertRaisesRegex(InsufficientCapacityError, "시간이 30분이라 진단된 학습 주제 31개에") as raised:
            run_agent(request, [])
        self.assertEqual(raised.exception.ask_model.call_count, 0)
        check_initial_capacity(capacity_request(31 * STEP, questions=0, problem_results=results))

    def test_mixed_input_uses_resolved_topics_as_a_lower_bound(self):
        resolved = (*(ProblemResult(problem_id, topic, 1, 0)
                      for problem_id, topic in ((11, CHARTS), (12, BASICS), (13, FUNCTIONS))),
                    *extra_topic_results(28))

        with self.assertRaisesRegex(InsufficientCapacityError,
                                    "시간이 30분이라 이미 확인된 학습 주제 31개에") as raised:
            run_agent(thirty_minute_request(problem_results=resolved), [])
        self.assertEqual(raised.exception.ask_model.call_count, 0)
        check_initial_capacity(capacity_request(31 * STEP, problem_results=resolved))

    def test_unresolved_question_overlapping_a_resolved_topic_needs_no_extra_minute(self):
        request = thirty_minute_request(problem_results=(ProblemResult(11, CHARTS, 1, 1),))
        check_initial_capacity(request)
        tools = PlannerTools(request)

        result = tools.call("analyze_exam_results", {"problem_topics": mapping(CHARTS)})

        self.assertIsInstance(result, dict, result)
        self.assertEqual(tools.build_topics(), [CHARTS])
        self.assertEqual((result["total_possible_score"], result["total_earned_score"]), (2, 1))

    def test_overlapping_result_partitions_are_rejected_before_the_model(self):
        request = thirty_minute_request(problem_results=(ProblemResult(1, CHARTS, 1, 0),))

        with self.assertRaisesRegex(ValueError, r"both topic-resolved and unresolved: \[1\]") as raised:
            run_agent(request, [])
        self.assertEqual(raised.exception.ask_model.call_count, 0)

    def test_no_result_fallback_uses_the_selected_catalog_topics(self):
        with self.assertRaisesRegex(InsufficientCapacityError, f"시간이 0분이라 진단된 학습 주제 {len(CERT.topics)}개에"):
            check_initial_capacity(capacity_request(20, questions=0))
        check_initial_capacity(capacity_request(len(CERT.topics) * STEP, questions=0))


class AnalyzedTopicCapacityTests(unittest.TestCase):
    def test_one_thirty_minute_segment_suffices_for_one_mapped_topic(self):
        tools = PlannerTools(thirty_minute_request())

        self.assertIsInstance(tools.call("analyze_exam_results", {"problem_topics": mapping(CHARTS)}), dict)
        result = tools.call("build_study_schedule", {"daily_topic_minutes": minutes(("2026/10/19", CHARTS, 1))})
        self.assertIsInstance(result, dict, result)
        self.assertEqual([(b.topic, b.start_datetime, b.end_datetime) for b in tools.schedule],
                         [(CHARTS, at(MONDAY, 18), at(MONDAY, 18, 30))])

    def test_more_mapped_topics_than_minutes_stops_at_analysis(self):
        known = extra_topic_results(29)
        for topics in ((CHARTS, BASICS), (CHARTS, BASICS, FUNCTIONS)):
            required = len(topics) + len(known)
            for capacity in ((required - 1) * STEP, required * STEP):
                tools = PlannerTools(capacity_request(capacity, problem_results=known))
                with self.subTest(topics=required, capacity=capacity):
                    if capacity < required * STEP:
                        with self.assertRaisesRegex(InsufficientCapacityError,
                                                    f"시간이 {capacity}분이라 .*학습 주제 {required}개에"):
                            tools.call("analyze_exam_results", {"problem_topics": mapping(*topics)})
                        with self.assertRaises(InsufficientCapacityError):
                            tools.call("build_study_schedule", {"daily_topic_minutes": minutes(
                                *(("2026/10/19", topic, 1) for topic in topics))})
                        self.assertIsNone(tools.schedule)
                    else:
                        self.assertIsInstance(tools.call("analyze_exam_results",
                                                         {"problem_topics": mapping(*topics)}), dict)

    def test_incomplete_mapping_is_an_ordinary_tool_error(self):
        tools = PlannerTools(thirty_minute_request(questions=2))

        result = tools.call("analyze_exam_results", {"problem_topics": mapping(CHARTS, BASICS)[:1]})

        self.assertRegex(result, r"^INVALID_TOOL_CALL: problem_topics must map every unresolved assessment problem "
                                 r"exactly once; missing=\[2\], extra=\[\]")
        self.assertFalse(tools.results_analyzed)

    def test_bundled_analysis_and_build_stop_before_the_build_runs(self):
        reply = model_reply(("analyze_exam_results", {"problem_topics": mapping(CHARTS, BASICS)}),
                            ("build_study_schedule", {"daily_topic_minutes": minutes(
                                ("2026/10/19", CHARTS, 1), ("2026/10/19", BASICS, 1))}))

        with self.assertRaisesRegex(InsufficientCapacityError, "학습 주제 31개에") as raised:
            # 29 known topics fit in 150 minutes, but the 31 analyzed topics need 155.
            run_agent(capacity_request(30 * STEP, problem_results=extra_topic_results(29)), [reply, reply])
        self.assertEqual(raised.exception.ask_model.call_count, 1)

    def test_oversized_diagnosed_proposal_is_ignored_and_the_usable_hour_is_filled(self):
        request = make_request(start=at(MONDAY, 18), exam=at(MONDAY, 19),
                               windows={"monday": [{"start": "18:00", "end": "20:00"}]})
        replies = [
            model_reply(("analyze_exam_results", {"problem_topics": mapping(CHARTS, BASICS)})),
            model_reply(("build_study_schedule", {"daily_topic_minutes": minutes(
                ("2026/10/19", CHARTS, 100), ("2026/10/19", BASICS, 50))})),
        ]

        (tools, _), ask_model = run_agent(request, replies)

        self.assertEqual(ask_model.call_count, 2)
        self.assertEqual(sum((b.end_datetime - b.start_datetime for b in tools.schedule), timedelta()),
                         timedelta(minutes=60))

    def test_only_legacy_model_context_lists_usable_minutes_by_date(self):
        windows = {"monday": [{"start": "18:00", "end": "20:00"}], "wednesday": [{"start": "18:00", "end": "20:00"}]}
        diagnosed = make_request(start=at(MONDAY, 18), exam=at(date(2026, 10, 21), 19), windows=windows)
        legacy = make_request(start=at(MONDAY, 18), exam=at(date(2026, 10, 21), 19), windows=windows, questions=0)
        replies = [model_reply(("analyze_exam_results", {"problem_topics": mapping(CHARTS)})),
                   model_reply(("build_study_schedule", {"daily_topic_minutes": minutes(("2026/10/19", CHARTS, 30))}))]

        (tools, _), ask_model = run_agent(diagnosed, replies)
        with self.assertRaisesRegex(RuntimeError, "without calling build_study_schedule") as raised:
            run_agent(legacy, [model_reply(text="stop")])

        def metadata(model):
            prompt = model.call_args_list[0].args[0][0]["content"]
            return json.loads(prompt.split("Input metadata: ", 1)[1])
        self.assertNotIn("usable_minutes_by_date", metadata(ask_model))
        self.assertEqual(sum((b.end_datetime - b.start_datetime for b in tools.schedule), timedelta()),
                         timedelta(minutes=180))
        self.assertEqual(metadata(raised.exception.ask_model)["usable_minutes_by_date"],
                         {"2026/10/19": 120, "2026/10/21": 60})


class TerminalBuildTests(unittest.TestCase):
    VALID_BUILD = ("build_study_schedule", {"daily_topic_minutes": minutes(("2026/10/19", CHARTS, 60))})

    def request(self):
        return make_request(start=at(MONDAY, 18), exam=at(date(2026, 10, 26), 18),
                            windows={"monday": [{"start": "18:00", "end": "20:00"}]})

    def test_bundled_analysis_and_build_succeed_within_one_request(self):
        reply = model_reply(("analyze_exam_results", {"problem_topics": mapping(CHARTS)}), self.VALID_BUILD)

        (tools, summary), ask_model = run_agent(self.request(), [reply], max_steps=1)

        self.assertEqual(ask_model.call_count, 1)
        self.assertEqual(len(tools.schedule), 1)
        self.assertEqual(summary, "1개 학습 주제에 학습 일정 1개, 총 120분을 배치했습니다. "
                                  "준비 기간의 공부 가능 시간은 총 120분입니다.")

    def test_build_on_the_last_permitted_request_is_returned(self):
        rejected = [model_reply(("analyze_exam_results", {"problem_topics": invalid_weight(weight)}))
                    for weight in (0.1, 0.2, 0.3, 0.4)]
        replies = [*rejected, model_reply(("analyze_exam_results", {"problem_topics": mapping(CHARTS)})),
                   model_reply(self.VALID_BUILD)]

        (tools, summary), ask_model = run_agent(self.request(), replies)

        self.assertEqual(ask_model.call_count, 6)
        self.assertEqual(len(tools.schedule), 1)
        self.assertTrue(summary)
        self.assertEqual(len(tools.trace.calls), 6)

    def test_calls_after_a_successful_build_are_not_executed(self):
        reply = model_reply(self.VALID_BUILD,
                            ("build_study_schedule", {"daily_topic_minutes": minutes(("2026/10/26", CHARTS, 500))}),
                            ("get_certification_profile", {"certification_id": "unknown"}))
        replies = [model_reply(("analyze_exam_results", {"problem_topics": mapping(CHARTS)})), reply]

        (tools, _), ask_model = run_agent(self.request(), replies)

        self.assertEqual(ask_model.call_count, 2)
        self.assertEqual([call["tool"] for call in tools.trace.calls],
                         ["analyze_exam_results", "build_study_schedule"])
        self.assertEqual(tools.schedule[0].start_datetime, at(MONDAY, 18))

    def test_text_claims_and_rejected_builds_are_not_success(self):
        analysis = model_reply(("analyze_exam_results", {"problem_topics": mapping(CHARTS)}))
        premature = model_reply(self.VALID_BUILD)
        cases = {
            "text only": [analysis, model_reply(text="일정을 만들었습니다.")],
            "rejected then text": [premature, model_reply(text="완료했습니다.")],
            "rejected on last request": [premature],
        }
        for label, replies in cases.items():
            with self.subTest(label), self.assertRaises(RuntimeError) as raised:
                run_agent(self.request(), replies, max_steps=len(replies))
            self.assertNotIsInstance(raised.exception, ValueError)


class RepeatedFailureTests(unittest.TestCase):
    def request(self):
        return make_request(start=at(MONDAY, 18), exam=at(date(2026, 10, 26), 18),
                            windows={"monday": [{"start": "18:00", "end": "20:00"}]})

    def analysis(self):
        return model_reply(("analyze_exam_results", {"problem_topics": mapping(CHARTS)}))

    def test_same_failure_with_reordered_keys_stops_before_another_request(self):
        first = {"problem_topics": [{"problem_id": 1, "topics": [{"topic": CHARTS, "weight": 0.5}]}]}
        reordered = {"problem_topics": [{"topics": [{"weight": 0.5, "topic": CHARTS}], "problem_id": 1}]}
        replies = [model_reply(("analyze_exam_results", first)), model_reply(("analyze_exam_results", reordered)),
                   self.analysis()]

        with self.assertRaisesRegex(RuntimeError, "unchanged failing analyze_exam_results call: INVALID_TOOL_CALL") as raised:
            run_agent(self.request(), replies)
        self.assertEqual(raised.exception.ask_model.call_count, 2)

    def test_identical_failures_in_one_response_stop_the_run(self):
        call = ("get_certification_profile", {"certification_id": "unknown"})

        with self.assertRaisesRegex(RuntimeError, "unchanged failing get_certification_profile") as raised:
            run_agent(self.request(), [model_reply(call, call), self.analysis()])
        self.assertEqual(raised.exception.ask_model.call_count, 1)

    def test_corrected_arguments_and_intervening_success_keep_the_run_going(self):
        failing = ("analyze_exam_results", {"problem_topics": invalid_weight(0.5)})
        replies = [model_reply(failing),
                   model_reply(("get_certification_profile", {"certification_id": CERT.certification_id})),
                   model_reply(failing),
                   model_reply(("analyze_exam_results", {"problem_topics": invalid_weight(0.4)})),
                   self.analysis(),
                   model_reply(TerminalBuildTests.VALID_BUILD)]

        (tools, _), ask_model = run_agent(self.request(), replies)

        self.assertEqual(ask_model.call_count, 6)
        self.assertEqual(len(tools.schedule), 1)


def run_recording_agent(request, replies, max_steps=6):
    """Run the agent and keep a copy of the contents and schemas sent with each model request."""
    sent = []

    def ask_model(input_items, tools):
        sent.append(copy.deepcopy({"input": input_items, "tools": tools}))
        return replies[len(sent) - 1]

    with patch.object(PlanningAgent, "_ask_model", side_effect=ask_model):
        agent = PlanningAgent(api_key="test-key", max_steps=max_steps)
        try:
            return agent.run(request), sent
        except Exception as error:
            error.sent = sent
            raise


def build_parameters(sent_request):
    build, = [tool for tool in sent_request["tools"] if tool["name"] == "build_study_schedule"]
    return build["parameters"]


def legacy_item_schema(sent_request):
    return build_parameters(sent_request)["properties"]["daily_topic_minutes"]["items"]["properties"]


def function_responses(sent_request):
    """Observations returned for the previous response's calls, keyed by the called tool name."""
    names = {item["call_id"]: item["name"] for item in sent_request["input"] if item.get("type") == "function_call"}
    trailing = []
    for item in reversed(sent_request["input"]):
        if item.get("type") != "function_call_output":
            break
        trailing.insert(0, item)
    return {names[item["call_id"]]: json.loads(item["output"]) for item in trailing}


class ProposalGuidanceTests(unittest.TestCase):
    MONDAY_WEDNESDAY = {"monday": [{"start": "18:00", "end": "20:00"}],
                        "wednesday": [{"start": "18:00", "end": "19:00"}]}
    USABLE = {"2026/10/19": 120, "2026/10/21": 60}

    def request(self, **kwargs):
        return make_request(start=at(MONDAY, 18), exam=at(date(2026, 10, 22), 18),
                            windows=self.MONDAY_WEDNESDAY, **kwargs)

    def test_analyzed_subset_guides_an_argument_free_build(self):
        mapped = [{"problem_id": 1, "topics": [{"topic": CHARTS, "weight": 1}]},
                  {"problem_id": 2, "topics": [{"topic": BASICS, "weight": 1}]},
                  {"problem_id": 3, "topics": [{"topic": CHARTS, "weight": 0.5}, {"topic": BASICS, "weight": 0.5}]}]
        replies = [model_reply(("analyze_exam_results", {"problem_topics": mapped})),
                   model_reply(("build_study_schedule", {}))]

        (tools, _), sent = run_recording_agent(self.request(questions=3), replies)

        for request in sent:
            self.assertEqual(build_parameters(request), {"type": "object", "properties": {}})
        guidance = function_responses(sent[1])["analyze_exam_results"]["build_requirements"]
        self.assertCountEqual(guidance["required_topics"], [CHARTS, BASICS])
        self.assertEqual(set(guidance), {"required_topics", "topic_allocation_owner"})
        self.assertEqual(guidance["topic_allocation_owner"], "backend")
        self.assertEqual({block.topic for block in tools.schedule}, {CHARTS, BASICS})
        self.assertEqual(sum((b.end_datetime - b.start_datetime for b in tools.schedule), timedelta()),
                         timedelta(minutes=sum(self.USABLE.values())))
        self.assertEqual([call["tool"] for call in tools.trace.calls],
                         ["analyze_exam_results", "build_study_schedule"])

    def test_legacy_topic_outside_the_catalog_stays_permitted_and_required(self):
        legacy = "엑셀 매크로"
        results = (ProblemResult(1, legacy, 1, 0), ProblemResult(2, CHARTS, 1, 1))
        omitted = ("build_study_schedule", {"daily_topic_minutes": minutes(("2026/10/19", CHARTS, 30))})
        replies = [model_reply(("analyze_exam_results", {})), model_reply(omitted)]

        (tools, _), sent = run_recording_agent(self.request(questions=0, problem_results=results), replies)

        self.assertEqual(len(sent), 2)
        self.assertCountEqual(function_responses(sent[1])["analyze_exam_results"]
                              ["build_requirements"]["required_topics"], [legacy, CHARTS])
        self.assertEqual({block.topic for block in tools.schedule}, {legacy, CHARTS})

    def test_bundled_build_with_a_mistranslated_topic_succeeds_in_one_request(self):
        bundled = model_reply(("analyze_exam_results", {"problem_topics": mapping(CHARTS, BASICS, questions=2)}),
                              ("build_study_schedule", {"daily_topic_minutes": minutes(
                                  ("2026/10/19", CHARTS, 30), ("2026/10/19", "스프레드시트 기초", 30))}))

        (tools, _), sent = run_recording_agent(self.request(questions=2), [bundled])

        self.assertEqual(len(sent), 1)
        self.assertEqual({block.topic for block in tools.schedule}, {CHARTS, BASICS})
        self.assertIsNone(tools.last_tool_error)

    def legacy_plan(self, *, skip=None, rename=None, day="2026/10/19", each=15):
        """A legacy proposal over every catalog topic, optionally with one omitted or misspelled topic."""
        rows = [(day if topic != CHARTS else "2026/10/19", topic, each) for topic in CERT.topics if topic != skip]
        if rename:
            rows.append(("2026/10/19", rename, each))
        return minutes(*rows)

    def test_legacy_short_final_session_is_rejected_and_can_be_corrected(self):
        request = make_request(start=at(MONDAY, 18), exam=at(MONDAY, 21), questions=0,
                               windows={"monday": [{"start": "18:00", "end": "19:00"},
                                                   {"start": "19:20", "end": "20:40"}]})
        replies = [model_reply(("analyze_exam_results", {})),
                   model_reply(("build_study_schedule", {"daily_topic_minutes": self.legacy_plan(each=10)})),
                   model_reply(("build_study_schedule", {"daily_topic_minutes": self.legacy_plan(each=12)}))]

        (tools, _), sent = run_recording_agent(request, replies)

        error = function_responses(sent[2])["build_study_schedule"]["result"]
        self.assertIn("SCHEDULE_ERROR: Proposed placement leaves a study session shorter than 30 minutes", error)
        self.assertNotIn("NOT_ENOUGH_TIME", error)
        self.assertEqual(tools.schedule[-1].end_datetime, at(MONDAY, 19, 56))

    def test_varied_invalid_legacy_proposals_can_be_corrected_on_the_last_request(self):
        proposals = [
            self.legacy_plan(skip=FUNCTIONS),
            self.legacy_plan(skip=FUNCTIONS, rename="함수과 데이터 관리"),
            self.legacy_plan(day="2026/10/20"),
            self.legacy_plan(each=20),
            self.legacy_plan(),
        ]
        replies = [model_reply(("analyze_exam_results", {})),
                   *(model_reply(("build_study_schedule", {"daily_topic_minutes": plan})) for plan in proposals)]

        (tools, summary), sent = run_recording_agent(self.request(questions=0), replies)

        self.assertEqual(len(sent), 6)
        errors = [function_responses(request)["build_study_schedule"]["result"] for request in sent[2:]]
        self.assertRegex(errors[0], r"missing=\['함수와 데이터 관리'\], extra=\[\]")
        self.assertRegex(errors[1], r"missing=\['함수와 데이터 관리'\], extra=\['함수과 데이터 관리'\]")
        self.assertRegex(errors[2], "exceed 0 available minutes on 2026-10-20")
        self.assertRegex(errors[3], "exceed 120 available minutes on 2026-10-19")
        for request in sent[1:]:
            self.assertEqual(set(legacy_item_schema(request)), {"date", "topic", "minutes"})
            self.assertEqual(legacy_item_schema(request)["date"]["enum"], list(self.USABLE))
        self.assertEqual(sum((b.end_datetime - b.start_datetime for b in tools.schedule), timedelta()),
                         timedelta(minutes=15 * len(CERT.topics)))
        self.assertTrue(summary.startswith(f"{len(CERT.topics)}개 학습 주제에"))

    def test_uncorrected_feasible_legacy_proposals_end_as_upstream_failures(self):
        varied = [minutes(("2026/10/19", CHARTS, 121 + extra)) for extra in range(5)]
        repeated = minutes(("2026/10/19", "차트 분석", 30))
        cases = {
            "varied": ([*varied], "exceeded max_steps=6", 6),
            "unchanged": ([repeated, repeated, varied[0]], "unchanged failing build_study_schedule call", 3),
        }
        for label, (plans, message, request_count) in cases.items():
            replies = [model_reply(("analyze_exam_results", {})),
                       *(model_reply(("build_study_schedule", {"daily_topic_minutes": plan})) for plan in plans)]
            with self.subTest(label), self.assertRaisesRegex(RuntimeError, message) as raised:
                run_recording_agent(self.request(questions=0), replies)
            self.assertNotIsInstance(raised.exception, InsufficientCapacityError)
            self.assertEqual(len(raised.exception.sent), request_count)

    def test_independent_insufficiency_still_stops_after_guided_analysis(self):
        request = capacity_request(30 * STEP, questions=3, problem_results=extra_topic_results(28))
        replies = [model_reply(("analyze_exam_results", {"problem_topics": mapping(BASICS, FUNCTIONS, CHARTS, questions=3)}))]

        with self.assertRaisesRegex(InsufficientCapacityError, "시간이 150분이라 .*학습 주제 31개에") as raised:
            run_recording_agent(request, replies)
        self.assertEqual(len(raised.exception.sent), 1)
        self.assertEqual(build_parameters(raised.exception.sent[0])["properties"], {})

    def test_diagnosed_build_without_availability_reports_the_missing_input(self):
        item = AssessmentItem(1, "문항 1", {"A": "가", "B": "나"}, "A", "B", False)
        request = PlanRequest(self_assessment="처음 공부합니다.", problem_results=(),
                              preparation_start=at(MONDAY, 18), exam_date=at(date(2026, 10, 22), 18),
                              assessment_items=(item,))
        replies = [model_reply(("analyze_exam_results", {"problem_topics": mapping(CHARTS)})),
                   model_reply(("build_study_schedule", {"daily_topic_minutes": minutes(("2026/10/19", CHARTS, 30))})),
                   model_reply(text="가능 시간을 입력해야 합니다.")]

        with self.assertRaisesRegex(RuntimeError, "weekly_availability is required") as raised:
            run_recording_agent(request, replies)
        sent = raised.exception.sent
        self.assertEqual(build_parameters(sent[1])["properties"], {})
        self.assertEqual(function_responses(sent[1])["analyze_exam_results"]["build_requirements"],
                         {"required_topics": [CHARTS], "topic_allocation_owner": "backend"})
        self.assertRegex(function_responses(sent[2])["build_study_schedule"]["result"],
                         "^SCHEDULE_ERROR: weekly_availability is required")
        self.assertNotIn("usable_minutes_by_date", sent[0]["input"][0]["content"])


if __name__ == "__main__":
    unittest.main()


class PlacementGridTests(unittest.TestCase):
    def test_diagnosed_rows_start_and_end_on_five_minute_marks(self):
        # Preparation starts at 18:07 and a busy event ends at 19:43, both off the grid.
        busy = (BusyPeriod("1", at(MONDAY, 19, 21), at(MONDAY, 19, 43), "외부 일정"),)
        request = make_request(start=at(MONDAY, 18, 7), exam=at(MONDAY + timedelta(days=3), 18),
                               windows={day: [{"start": "18:00", "end": "21:00"}]
                                        for day in ("monday", "tuesday", "wednesday")},
                               busy_periods=busy, questions=0,
                               problem_results=(ProblemResult(1, CHARTS, 1, 0), ProblemResult(2, BASICS, 1, 1)))
        tools = PlannerTools(request)
        tools.analyze_exam_results()
        result = tools.build_study_schedule()

        self.assertIsInstance(result, dict, result)
        # 18:10-19:20 and 19:45-21:00 on Monday, then two full evenings.
        self.assertEqual(usable_minutes_by_date(request)[MONDAY], 70 + 75)
        for block in tools.schedule:
            with self.subTest(block=block.schedule_id):
                self.assertEqual((block.start_datetime.minute % 5, block.end_datetime.minute % 5), (0, 0))
        self.assertTrue(all(minutes % 5 == 0 for minutes in result["topic_budget"].values()))
