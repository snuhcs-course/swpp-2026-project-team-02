import json
import unittest
from datetime import datetime
from pathlib import Path

from schedule_adjuster.csv_io import parse_schedule_rows, render_schedule_csv
from schedule_adjuster.remaining_study import (RemainingSession, place_remaining_sessions,
                                               preview_remaining_placements, validate_remaining_destinations)
from study_availability import parse_availability_context

# Monday 2026/11/16 starts the plan; the week of 2026/11/23 is replaced by an empty week.
CONTEXT = parse_availability_context({
    "weekly_availability": {"monday": [{"start": "18:00", "duration_minutes": 120}],
                            "tuesday": [{"start": "18:00", "duration_minutes": 60}],
                            "wednesday": [{"start": "23:00", "duration_minutes": 120}]},
    "availability_overrides": {"2026/11/23": {}},
})
PREPARATION = datetime(2026, 11, 16, 0, 0)
EXAM = datetime(2026, 12, 1, 0, 0)
NOW = datetime(2026, 11, 16, 20, 30)


def row(schedule_id, start, end, topic=""):
    return {"schedule_id": schedule_id, "start_date": start, "end_date": end, "topic": topic}


ROWS = [
    row("study-1", "2026/11/16/18/00", "2026/11/16/19/00", "함수"),
    row("study-2", "2026/11/16/19/00", "2026/11/16/20/00", "차트"),
    row("external-3", "2026/11/17/18/00", "2026/11/17/18/30"),
    row("study-4", "2026/11/17/18/30", "2026/11/17/19/00", "함수"),
]


def entries(rows=ROWS):
    return parse_schedule_rows(rows)


def place(schedule, *instructions, now=NOW, replan_from=NOW, exam=EXAM, preparation=PREPARATION):
    return place_remaining_sessions(
        schedule, tuple(RemainingSession(*item) for item in instructions), availability=CONTEXT,
        preparation_start=preparation, exam_date=exam, replan_from=replan_from, now=now)


def as_rows(schedule):
    return {e.schedule_id: (e.start_datetime.strftime("%Y/%m/%d/%H/%M"),
                            e.end_datetime.strftime("%Y/%m/%d/%H/%M"), e.topic) for e in schedule}


class RemainingPlacementTests(unittest.TestCase):
    def test_preview_groups_consecutive_remainders_to_avoid_stranding_a_short_source(self):
        schedule = entries([
            row("study-1", "2026/11/15/09/00", "2026/11/15/09/30", "함수"),
            row("study-2", "2026/11/15/09/30", "2026/11/15/10/05", "차트"),
            row("study-3", "2026/11/15/10/05", "2026/11/15/10/40", "서식"),
            row("study-4", "2026/11/15/10/40", "2026/11/15/11/00", "매크로"),
        ])
        availability = parse_availability_context({"weekly_availability": {
            "monday": [{"start": "18:00", "duration_minutes": 100}],
            "tuesday": [{"start": "18:00", "duration_minutes": 60}],
        }})
        now = datetime(2026, 11, 16, 17)
        candidate, placements = preview_remaining_placements(
            schedule, tuple(zip(schedule, (28, 35, 35, 20))), availability=availability,
            preparation_start=datetime(2026, 11, 15), exam_date=datetime(2026, 11, 18),
            replan_from=now, now=now, first_new_study_id=5)

        self.assertEqual([item.source_schedule_id for item in placements],
                         ["study-1", "study-2", "study-3", "study-4"])
        self.assertEqual(as_rows(candidate), {
            "study-5": ("2026/11/16/18/00", "2026/11/16/18/28", "함수"),
            "study-6": ("2026/11/16/18/28", "2026/11/16/19/03", "차트"),
            "study-7": ("2026/11/17/18/00", "2026/11/17/18/35", "서식"),
            "study-8": ("2026/11/17/18/35", "2026/11/17/18/55", "매크로"),
        })

    def test_shared_remaining_study_cases(self):
        fixture = Path(__file__).with_name("fixtures") / "remaining_study_parity.json"
        cases = json.loads(fixture.read_text(encoding="utf-8"))["cases"]
        self.assertEqual(len(cases), 8)
        for case in cases:
            with self.subTest(case=case["name"]):
                schedule = parse_schedule_rows(case["rows"])
                before = render_schedule_csv(schedule)
                arguments = {
                    "availability": parse_availability_context({
                        key: case[key] for key in ("weekly_availability", "availability_overrides")
                    }),
                    **{key: datetime.strptime(case[key], "%Y/%m/%d/%H/%M")
                       for key in ("preparation_start", "exam_date", "replan_from", "now")},
                }
                instructions = tuple(RemainingSession(**item) for item in case["remaining_sessions"])
                if "expected_failure" in case:
                    with self.assertRaisesRegex(ValueError, case["expected_failure"]):
                        place_remaining_sessions(schedule, instructions, **arguments)
                else:
                    result = place_remaining_sessions(schedule, instructions, **arguments)
                    self.assertEqual(as_rows(result), as_rows(parse_schedule_rows(case["expected_rows"])))
                self.assertEqual(render_schedule_csv(schedule), before)

    def test_shared_confirmed_destination_cases(self):
        fixture = Path(__file__).with_name("fixtures") / "remaining_study_parity.json"
        cases = json.loads(fixture.read_text(encoding="utf-8"))["destination_cases"]
        self.assertEqual(len(cases), 10)
        for case in cases:
            with self.subTest(case=case["name"]):
                schedule = parse_schedule_rows(case["rows"])
                before = render_schedule_csv(schedule)
                arguments = {"availability": parse_availability_context({
                    key: case[key] for key in ("weekly_availability", "availability_overrides")}),
                    **{key: datetime.strptime(case[key], "%Y/%m/%d/%H/%M")
                       for key in ("preparation_start", "exam_date", "replan_from", "now")},
                    "confirm_outside_availability": case["confirm_outside_availability"]}
                instructions = tuple(RemainingSession(item["schedule_id"], item["remaining_minutes"],
                    item["replacement_schedule_id"], datetime.strptime(item["new_start_date"], "%Y/%m/%d/%H/%M"))
                    for item in case["remaining_sessions"])
                if "expected_code" in case:
                    with self.assertRaises(ValueError) as caught:
                        validate_remaining_destinations(schedule, instructions, **arguments)
                    self.assertEqual(getattr(caught.exception, "code", "INVALID_INPUT"), case["expected_code"])
                else:
                    result = validate_remaining_destinations(schedule, instructions, **arguments)
                    self.assertEqual(as_rows(result), as_rows(parse_schedule_rows(case["expected_rows"])))
                self.assertEqual(render_schedule_csv(schedule), before)

    def test_sources_are_replaced_and_unselected_rows_are_protected(self):
        result = as_rows(place(entries(), ("study-1", 60, "study-1"), ("study-4", 20, "study-5")))
        self.assertEqual(result, {
            "study-2": ("2026/11/16/19/00", "2026/11/16/20/00", "차트"),
            "external-3": ("2026/11/17/18/00", "2026/11/17/18/30", ""),
            # Wednesday's overnight window, after Tuesday's single hour is too short.
            "study-1": ("2026/11/18/23/00", "2026/11/19/00/00", "함수"),
            # The freed Tuesday 18:30 slot would leave this 20-minute remainder alone, so it joins study-1.
            "study-5": ("2026/11/19/00/00", "2026/11/19/00/20", "함수"),
        })

    def test_repeated_topics_keep_their_own_topic_without_same_topic_ordering(self):
        # A protected study row ending at 18:00 lets the short first remainder start a long session.
        rows = [row("study-1", "2026/11/16/18/00", "2026/11/16/18/30", "함수"),
                row("study-2", "2026/11/16/18/30", "2026/11/16/19/00", "함수"),
                row("study-3", "2026/11/16/17/30", "2026/11/16/18/00", "차트")]
        result = as_rows(place(entries(rows), ("study-2", 30, "study-2"), ("study-1", 10, "study-4"),
                               now=datetime(2026, 11, 16, 17, 0), replan_from=datetime(2026, 11, 16, 17, 0)))
        self.assertEqual(result, {"study-3": ("2026/11/16/17/30", "2026/11/16/18/00", "차트"),
                                  "study-4": ("2026/11/16/18/00", "2026/11/16/18/10", "함수"),
                                  "study-2": ("2026/11/16/18/10", "2026/11/16/18/40", "함수")})

    def test_original_chronological_order_decides_and_numeric_suffix_breaks_ties(self):
        # Identical intervals already overlap in the source; study-9 sorts before study-10 numerically.
        rows = [row("study-10", "2026/11/16/18/00", "2026/11/16/19/00", "늦은 번호"),
                row("study-9", "2026/11/16/18/00", "2026/11/16/19/00", "이른 번호")]
        early = datetime(2026, 11, 16, 19, 0)
        forward = place(entries(rows), ("study-10", 60, "study-10"), ("study-9", 60, "study-9"),
                        now=early, replan_from=early)
        backward = place(entries(rows), ("study-9", 60, "study-9"), ("study-10", 60, "study-10"),
                         now=early, replan_from=early)
        self.assertEqual(as_rows(forward), as_rows(backward))
        # Monday's window ends at 20:00, so the first hour-long fit is Tuesday.
        self.assertEqual(as_rows(forward)["study-9"][0], "2026/11/17/18/00")
        self.assertEqual(as_rows(forward)["study-10"][0], "2026/11/18/23/00")

    def test_lower_bound_is_the_latest_of_preparation_replan_from_and_next_minute(self):
        # The next minute after now (18:11) then moves to the next 5-minute mark.
        rows = [row("study-1", "2026/11/16/18/00", "2026/11/16/18/30", "함수")]
        cases = [
            (datetime(2026, 11, 16, 18, 10), datetime(2026, 11, 16, 18, 0), PREPARATION, "2026/11/16/18/15"),
            (datetime(2026, 11, 16, 17, 0), datetime(2026, 11, 16, 18, 20), PREPARATION, "2026/11/16/18/20"),
            (datetime(2026, 11, 16, 17, 0), datetime(2026, 11, 16, 17, 0), datetime(2026, 11, 16, 19, 0),
             "2026/11/16/19/00"),
        ]
        for now, replan_from, preparation, expected in cases:
            with self.subTest(expected=expected):
                result = place(entries(rows), ("study-1", 30, "study-1"), now=now, replan_from=replan_from,
                               preparation=preparation)
                self.assertEqual(as_rows(result)["study-1"][0], expected)

    def test_previous_day_overnight_window_is_used_after_midnight(self):
        after_midnight = datetime(2026, 11, 19, 0, 10)
        result = place(entries(), ("study-4", 30, "study-4"), now=after_midnight, replan_from=after_midnight)
        self.assertEqual(as_rows(result)["study-4"][:2], ("2026/11/19/00/15", "2026/11/19/00/45"))

    def test_empty_override_week_is_skipped_and_exam_end_is_inclusive(self):
        late = datetime(2026, 11, 19, 2, 0)
        result = place(entries(), ("study-2", 60, "study-2"), ("study-1", 60, "study-1"),
                       now=late, replan_from=late, exam=datetime(2026, 11, 30, 20, 0))
        rows = as_rows(result)
        self.assertEqual(rows["study-1"][:2], ("2026/11/30/18/00", "2026/11/30/19/00"))
        self.assertEqual(rows["study-2"][:2], ("2026/11/30/19/00", "2026/11/30/20/00"))

    def test_half_open_adjacency_to_protected_rows_is_allowed(self):
        rows = [row("external-1", "2026/11/17/18/00", "2026/11/17/18/30"),
                row("study-2", "2026/11/16/18/00", "2026/11/16/18/30", "함수")]
        tuesday = datetime(2026, 11, 17, 9, 0)
        result = as_rows(place(entries(rows), ("study-2", 30, "study-2"), now=tuesday, replan_from=tuesday))
        self.assertEqual(result["study-2"][:2], ("2026/11/17/18/30", "2026/11/17/19/00"))

    def test_existing_overlap_among_protected_rows_is_preserved(self):
        rows = [*ROWS, row("external-6", "2026/11/16/19/30", "2026/11/16/21/00")]
        result = as_rows(place(entries(rows), ("study-4", 30, "study-4")))
        self.assertEqual(result["study-2"], ("2026/11/16/19/00", "2026/11/16/20/00", "차트"))
        self.assertEqual(result["external-6"], ("2026/11/16/19/30", "2026/11/16/21/00", ""))
        self.assertEqual(result["study-4"][:2], ("2026/11/17/18/30", "2026/11/17/19/00"))

    def test_later_contribution_that_cannot_fit_rejects_the_whole_batch(self):
        schedule = entries()
        before = render_schedule_csv(schedule)
        # Only Wednesday 23:00 until the 00:20 exam remains; study-1 fits there, study-4 then does not.
        with self.assertRaisesRegex(ValueError, "NOT_ENOUGH_TIME") as raised:
            place(schedule, ("study-1", 60, "study-1"), ("study-4", 30, "study-4"),
                  now=datetime(2026, 11, 18, 0, 0), replan_from=datetime(2026, 11, 18, 0, 0),
                  exam=datetime(2026, 11, 19, 0, 20))
        self.assertIn("'study-4'", str(raised.exception))
        self.assertEqual(render_schedule_csv(schedule), before)

    def test_inconsistent_instructions_are_rejected(self):
        cases = {
            "empty": (),
            "unknown source": (("study-8", 10, "study-8"),),
            "external source": (("external-3", 10, "study-5"),),
            "duplicate source": (("study-1", 10, "study-5"), ("study-1", 10, "study-6")),
            "zero minutes": (("study-1", 0, "study-5"),),
            "more than scheduled": (("study-1", 61, "study-1"),),
            "kept ID with partial minutes": (("study-1", 20, "study-1"),),
            "fresh ID not above current": (("study-1", 20, "study-3"),),
            "fresh ID of another current row": (("study-1", 20, "study-2"),),
            "external replacement": (("study-1", 20, "external-9"),),
            "malformed replacement": (("study-1", 20, "study-x"),),
            "duplicate replacement": (("study-1", 20, "study-5"), ("study-4", 20, "study-5")),
        }
        for name, instructions in cases.items():
            with self.subTest(name), self.assertRaises(ValueError):
                place(entries(), *instructions)


DAILY = parse_availability_context({"weekly_availability": {
    day: [{"start": "18:00", "duration_minutes": 120}]
    for day in ("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")}})
HOUR_ROWS = [row(f"study-{number}", f"2026/11/{10 + (number - 1) // 2:02d}/{18 + (number - 1) % 2}/00",
                 f"2026/11/{10 + (number - 1) // 2:02d}/{19 + (number - 1) % 2}/00", f"주제 {number}")
             for number in range(1, 13)]
TODAY = datetime(2026, 11, 17, 17, 0)


def replan(count, exam, availability=DAILY):
    """Re-plan the first ``count`` hour-long rows, from the day after the last of them."""
    result = place_remaining_sessions(
        entries(HOUR_ROWS), tuple(RemainingSession(f"study-{n}", 60, f"study-{n}") for n in range(1, count + 1)),
        availability=availability, preparation_start=datetime(2026, 11, 10, 0, 0), exam_date=exam,
        replan_from=TODAY, now=TODAY)
    return {e.schedule_id: e.start_datetime.strftime("%m/%d %H:%M") for e in result
            if int(e.schedule_id.removeprefix("study-")) <= count}


class ReplanRecoveryTests(unittest.TestCase):
    def test_a_long_period_keeps_buffer_dates_free(self):
        # Fourteen usable dates: the buffer dates are 11/18, 11/22 and 11/26.
        placed = replan(3, datetime(2026, 12, 1, 0, 0))
        self.assertEqual(placed, {"study-1": "11/17 18:00", "study-2": "11/17 19:00", "study-3": "11/19 18:00"})

    def test_the_last_hour_before_the_exam_is_kept_while_everything_else_fits(self):
        # Six usable dates: 11/20 is a buffer date and 11/22 19:00 is the reserved tail.
        placed = replan(9, datetime(2026, 11, 23, 0, 0))
        self.assertEqual(list(placed.values()), [
            "11/17 18:00", "11/17 19:00", "11/18 18:00", "11/18 19:00", "11/19 18:00", "11/19 19:00",
            "11/21 18:00", "11/21 19:00", "11/22 18:00"])
        self.assertEqual([f"study-{n}" for n in range(1, 10)], list(placed))

    def test_buffer_dates_are_used_before_the_tail_when_the_full_reserve_does_not_fit(self):
        placed = replan(10, datetime(2026, 11, 23, 0, 0))
        self.assertEqual(sorted(placed.values()), [f"11/{day} {hour}:00" for day in range(17, 22)
                                                  for hour in (18, 19)])

    def test_a_tight_re_plan_uses_all_the_time_as_before(self):
        placed = replan(12, datetime(2026, 11, 23, 0, 0))
        self.assertEqual(sorted(placed.values()), [f"11/{day} {hour}:00" for day in range(17, 23)
                                                  for hour in (18, 19)])
        self.assertEqual(list(placed.values()), sorted(placed.values()))

    def test_a_short_period_keeps_no_buffer(self):
        # Five usable dates are below the threshold, so the earliest times are used.
        placed = replan(3, datetime(2026, 11, 22, 0, 0))
        self.assertEqual(list(placed.values()), ["11/17 18:00", "11/17 19:00", "11/18 18:00"])
        self.assertEqual(replan(5, datetime(2026, 11, 22, 0, 0))["study-5"], "11/19 18:00")

    def test_confirmed_destinations_may_use_reserved_time(self):
        schedule = entries(HOUR_ROWS[:2])
        result = validate_remaining_destinations(
            schedule, (RemainingSession("study-1", 60, "study-1", datetime(2026, 11, 18, 18, 0)),
                       RemainingSession("study-2", 60, "study-2", datetime(2026, 11, 22, 19, 0))),
            availability=DAILY, preparation_start=datetime(2026, 11, 10, 0, 0),
            exam_date=datetime(2026, 11, 23, 0, 0), replan_from=TODAY, now=TODAY)
        self.assertEqual(as_rows(result)["study-2"][:2], ("2026/11/22/19/00", "2026/11/22/20/00"))

    def test_preview_pieces_are_at_most_an_hour_and_avoid_the_reserve(self):
        availability = parse_availability_context({"weekly_availability": {
            day: [{"start": "18:00", "duration_minutes": 90}]
            for day in ("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")}})
        source = entries([row("study-1", "2026/11/16/18/00", "2026/11/16/20/30", "주제")])[0]
        _, placements = preview_remaining_placements(
            entries([row("study-1", "2026/11/16/18/00", "2026/11/16/20/30", "주제")]), ((source, 150),),
            availability=availability, preparation_start=datetime(2026, 11, 10, 0, 0),
            exam_date=datetime(2026, 12, 1, 0, 0), replan_from=TODAY, now=TODAY, first_new_study_id=2)
        pieces = [(item.entry.start_datetime, item.entry.end_datetime) for item in placements]
        self.assertEqual(sum(int((end - start).total_seconds() // 60) for start, end in pieces), 150)
        self.assertTrue(all(30 <= (end - start).total_seconds() / 60 <= 60 for start, end in pieces))
        self.assertTrue(all(item.entry.topic == "주제" and item.source_schedule_id == "study-1"
                            for item in placements))
        self.assertNotIn(datetime(2026, 11, 18).date(), {start.date() for start, _ in pieces})

    def test_preview_without_a_reserve_still_splits_into_long_pieces(self):
        availability = parse_availability_context({"weekly_availability": {
            day: [{"start": "18:00", "duration_minutes": 90}]
            for day in ("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")}})
        schedule = entries([row("study-1", "2026/11/16/18/00", "2026/11/16/20/30", "주제")])
        _, placements = preview_remaining_placements(
            schedule, ((schedule[0], 150),), availability=availability,
            preparation_start=datetime(2026, 11, 10, 0, 0), exam_date=datetime(2026, 11, 22, 0, 0),
            replan_from=TODAY, now=TODAY, first_new_study_id=2)
        self.assertEqual([int((item.entry.end_datetime - item.entry.start_datetime).total_seconds() // 60)
                          for item in placements], [90, 60])


if __name__ == "__main__":
    unittest.main()
