"""Reserve usable recovery time for diagnosed plans when placement improves."""
from __future__ import annotations

from dataclasses import replace
from datetime import date, datetime, time, timedelta
from fractions import Fraction

from schedule_adjuster.models import ScheduleEntry
from schedule_adjuster.schedule_logic import move_study_entry
from schedule_adjuster.study_sessions import MIN_STUDY_SESSION, study_sessions

from .catalog import Certification
from .models import PlanRequest, StudyBlock, TopicStatistics
from .scheduler import PLACEMENT_STEP_MINUTES, generate_schedule, usable_segments_by_date
from .settings import EXTERNAL_SCHEDULE_ID_PREFIX
from .topic_budget import rebalance_topic_minutes, validate_topic_budget

FINAL_SHARE = 0.2
MIN_DATES_FOR_BUFFER = 6  # shorter plans keep using all usable time
BUFFER_EVERY = 4
MIN_REVIEW_MINUTES = 30
REVIEW_SESSION = 45
MAX_SESSION_MINUTES = 60
SHORT_BLOCK_MINUTES = 15
MAX_RECOVERY_CHECKS = 8


def final_window_dates(workload: list[dict]) -> set[str]:
    """Dates (from the end) that hold the last FINAL_SHARE of the workload."""
    total = sum(item["minutes"] for item in workload)
    chosen, acc = set(), 0
    for item in sorted(workload, key=lambda row: row["date"], reverse=True):
        if acc >= FINAL_SHARE * total:
            break
        chosen.add(item["date"])
        acc += item["minutes"]
    return chosen


def reserve_options(workload: list[dict], segments_by_day: dict[date, list[tuple[datetime, datetime]]]):
    """Yield (buffer_start, buffer_dates): the recovery time a plan keeps free.

    The tail of the last continuous interval, even across midnight, starts at
    buffer_start. buffer_dates are the dates kept free before the final window
    and may be empty.
    """
    segments = [segment for day in sorted(segments_by_day) for segment in segments_by_day[day]]
    start, end = segments[-1]
    for earlier_start, earlier_end in reversed(segments[:-1]):
        if earlier_end != start:
            break
        start = earlier_start
    tried = set()
    review_window_minutes = FINAL_SHARE * sum(item["minutes"] for item in workload)
    for duration in (timedelta(minutes=MAX_SESSION_MINUTES), MIN_STUDY_SESSION):
        buffer_start = end - duration
        if buffer_start - start < MIN_STUDY_SESSION:
            buffer_start = start
        # Reserve recovery time inside the final window without consuming the whole window.
        if buffer_start in tried or (end - buffer_start).total_seconds() / 60 >= review_window_minutes:
            continue
        tried.add(buffer_start)
        earlier = [item for item in workload if item["date"] < buffer_start.strftime("%Y/%m/%d")]
        final = final_window_dates(earlier)
        early = [item for item in earlier if item["date"] not in final]
        yield buffer_start, {item["date"] for back, item in enumerate(reversed(early)) if back % BUFFER_EVERY == 0}


def _buffered_workloads(workload: list[dict], segments_by_day: dict[date, list[tuple[datetime, datetime]]]):
    """Workloads that leave the reserved tail and, when there are any, the buffer dates free."""
    for buffer_start, buffers in reserve_options(workload, segments_by_day):
        late_only = []
        for item in workload:
            day = datetime.strptime(item["date"], "%Y/%m/%d").date()
            remaining = sum(int((min(right, buffer_start) - left).total_seconds() // 60)
                            for left, right in segments_by_day[day] if left < buffer_start)
            if remaining:
                late_only.append({**item, "minutes": remaining})
        if buffers:
            yield buffer_start, [item for item in late_only if item["date"] not in buffers]
        yield buffer_start, late_only


def replan_reserves(free: list[tuple[datetime, datetime]]) -> list[tuple[datetime | None, frozenset[date]]]:
    """Reserves a re-plan tries over its sorted free intervals: full, tail only, then none.

    Each item is (buffer_start, buffer_dates); (None, empty) reserves nothing.
    Only continuous free time of at least MIN_STUDY_SESSION counts, and fewer
    than MIN_DATES_FOR_BUFFER usable dates reserve nothing, as for new plans.
    """
    chains: list[list[datetime]] = []
    for start, end in free:
        if chains and start <= chains[-1][1]:
            chains[-1][1] = max(chains[-1][1], end)
        else:
            chains.append([start, end])
    segments_by_day: dict[date, list[tuple[datetime, datetime]]] = {}
    for start, end in chains:
        if end - start < MIN_STUDY_SESSION:
            continue
        while start < end:  # a kept chain contributes each minute to its own date
            midnight = datetime.combine(start.date() + timedelta(days=1), time())
            segments_by_day.setdefault(start.date(), []).append((start, min(end, midnight)))
            start = midnight
    workload = [{"date": day.strftime("%Y/%m/%d"), "minutes": sum(int((right - left).total_seconds() // 60)
                                                                for left, right in segments)}
                for day, segments in sorted(segments_by_day.items())]
    reserves: list[tuple[datetime | None, frozenset[date]]] = []
    if len(workload) >= MIN_DATES_FOR_BUFFER:
        for buffer_start, buffers in reserve_options(workload, segments_by_day):
            if buffers:
                reserves.append((buffer_start, frozenset(datetime.strptime(day, "%Y/%m/%d").date()
                                                         for day in buffers)))
            reserves.append((buffer_start, frozenset()))
    return [*reserves, (None, frozenset())]


def _study_entries(schedule: list[StudyBlock]) -> tuple[ScheduleEntry, ...]:
    return tuple(ScheduleEntry(row.schedule_id, row.start_datetime, row.end_datetime, row.topic) for row in schedule)


def _short_block_count(entries: tuple[ScheduleEntry, ...]) -> int:
    minimum = timedelta(minutes=SHORT_BLOCK_MINUTES)
    return sum(row.end_datetime - row.start_datetime < minimum for row in entries)


def _recovery_rate(study: tuple[ScheduleEntry, ...], busy: tuple[ScheduleEntry, ...],
                   request: PlanRequest, before: datetime) -> Fraction:
    """Check up to eight topics using the actual adjuster and the longest earlier row per topic."""
    representatives = {}
    for row in study:
        if row.end_datetime > before:
            continue
        current = representatives.get(row.topic)
        if current is None or row.end_datetime - row.start_datetime > current.end_datetime - current.start_datetime:
            representatives[row.topic] = row
    sample = list(representatives.values())[:MAX_RECOVERY_CHECKS]
    moved = 0
    entries = busy + study
    for row in sample:
        try:
            move_study_entry(entries, row.schedule_id, request.weekly_availability, request.exam_date)
        except ValueError:
            continue
        moved += 1
    return Fraction(moved, len(sample)) if sample else Fraction(0)


def improve_diagnosed_plan(request: PlanRequest, cert: Certification, statistics: tuple[TopicStatistics, ...],
                           workload: list[dict], baseline: tuple[list[StudyBlock], list[dict], dict[str, int]],
                           ) -> tuple[list[StudyBlock], list[dict], dict[str, int]]:
    """Keep a buffer only if it improves recovery without eroding study blocks."""
    baseline_schedule, _, baseline_budget = baseline
    # A plan with less than one full study session per topic on average is already tight.
    if sum(baseline_budget.values()) < len(baseline_budget) * MIN_REVIEW_MINUTES:
        return baseline
    baseline_entries = _study_entries(baseline_schedule)
    baseline_short = _short_block_count(baseline_entries)
    baseline_rate = Fraction(baseline_short, len(baseline_entries))
    minimum = {topic: min(minutes, SHORT_BLOCK_MINUTES) for topic, minutes in baseline_budget.items()}
    segments = usable_segments_by_date(request)
    busy = tuple(ScheduleEntry(f"{EXTERNAL_SCHEDULE_ID_PREFIX}-{row.schedule_id}", row.start_datetime,
                               row.end_datetime, row.topic) for row in request.busy_periods)
    weakest_first = [s.topic for s in sorted(statistics, key=lambda s: (s.score_percent, s.topic.casefold()))]
    baseline_recovery = {}
    for buffer_start, candidate_workload in _buffered_workloads(workload, segments):
        total = sum(row["minutes"] for row in candidate_workload)
        if total < sum(minimum.values()):
            continue
        plan, budget = rebalance_topic_minutes(statistics, candidate_workload, unit=PLACEMENT_STEP_MINUTES)
        if any(budget[topic] < minutes for topic, minutes in minimum.items()):
            continue
        validate_topic_budget(statistics, budget, total)
        review_options = []
        for duration in (REVIEW_SESSION, MIN_REVIEW_MINUTES, MAX_SESSION_MINUTES):
            reviewed = add_final_review(plan, weakest_first, statistics, duration)
            if reviewed != plan and reviewed not in review_options:
                review_options.append(reviewed)
        for candidate in (*review_options, plan):
            schedule = split_long_blocks(generate_schedule(request, cert, statistics, candidate, preserve_topic_order=True))
            study = _study_entries(schedule)
            short = _short_block_count(study)
            if short > baseline_short or Fraction(short, len(study)) > baseline_rate:
                continue
            if any(end - start < MIN_STUDY_SESSION for start, end in study_sessions(study)):
                continue
            if buffer_start not in baseline_recovery:
                baseline_recovery[buffer_start] = _recovery_rate(baseline_entries, busy, request, buffer_start)
            if _recovery_rate(study, busy, request, buffer_start) > baseline_recovery[buffer_start]:
                return schedule, candidate, budget
    return baseline


def _merge(rows: list[dict]) -> list[dict]:
    merged: list[dict] = []
    for row in rows:
        if row["minutes"] <= 0:
            continue
        if merged and merged[-1]["date"] == row["date"] and merged[-1]["topic"] == row["topic"]:
            merged[-1]["minutes"] += row["minutes"]
        else:
            merged.append(dict(row))
    return merged


def add_final_review(plan: list[dict], weakest_first: list[str], statistics,
                     review_minutes: int = REVIEW_SESSION) -> list[dict]:
    """Rotate the final window through the weakest topics, keeping every topic and date total.

    The final dates are split into sessions of about REVIEW_SESSION minutes,
    filled from the exam backwards with the weakest topic first. The earlier
    dates are re-packed with P10's own placement for the remaining budget.
    """
    per_date: dict[str, int] = {}
    totals: dict[str, int] = {}
    for row in plan:
        per_date[row["date"]] = per_date.get(row["date"], 0) + row["minutes"]
        totals[row["topic"]] = totals.get(row["topic"], 0) + row["minutes"]
    final = sorted(final_window_dates([{"date": d, "minutes": m} for d, m in per_date.items()]))
    final_minutes = sum(per_date[day] for day in final)
    order = [topic for topic in weakest_first if topic in totals]
    count = min(len(order), final_minutes // MIN_REVIEW_MINUTES)
    if count < 2 or len(final) == len(per_date):
        return plan
    # Split each final date into sessions of about REVIEW_SESSION minutes (never under the minimum),
    # in whole placement steps when every date total allows it.
    step = PLACEMENT_STEP_MINUTES if all(minutes % PLACEMENT_STEP_MINUTES == 0 for minutes in per_date.values()) else 1
    sessions = []
    for day in final:
        capacity = per_date[day]
        pieces = max(1, capacity // review_minutes)
        base, extra = divmod(capacity // step, pieces)
        sessions += [(day, (base + (1 if k < extra else 0)) * step) for k in range(pieces)]
    # Fill the sessions from the exam backwards, weakest topic first, so the
    # weakest topics are reviewed last, closest to the exam.
    review: dict[str, int] = {t: 0 for t in order}
    late = []
    k = 0
    for day, minutes in reversed(sessions):
        for _ in range(len(order)):  # next topic in rotation that still has minutes to give
            topic = order[k % len(order)]
            k += 1
            if review[topic] + minutes <= totals[topic] - step:
                break
        else:
            return plan
        review[topic] += minutes
        late.append({"date": day, "topic": topic, "minutes": minutes})
    late.reverse()
    early_budget = {t: totals[t] - review[t] for t in order}
    early_workload = [{"date": day, "minutes": minutes} for day, minutes in sorted(per_date.items()) if day not in final]
    early, _ = rebalance_topic_minutes(statistics, early_workload, budget=early_budget, unit=step)
    return _merge(early) + _merge(late)


def split_long_blocks(schedule: list, max_minutes: int = MAX_SESSION_MINUTES) -> list:
    """Split study blocks longer than max_minutes into equal back-to-back sessions.

    A missed 120-minute block then needs two 60-minute free slots instead of one
    120-minute slot; each piece stays at least max_minutes / 2 long.
    """
    pieces = []
    for block in schedule:
        minutes = int((block.end_datetime - block.start_datetime).total_seconds() // 60)
        count = -(-minutes // max_minutes) if minutes > max_minutes else 1
        start = block.start_datetime
        # Pieces keep whole placement steps when the block itself is a whole number of steps.
        step = PLACEMENT_STEP_MINUTES if minutes % PLACEMENT_STEP_MINUTES == 0 else 1
        base, extra = divmod(minutes // step, count)
        for k in range(count):
            end = start + timedelta(minutes=(base + (1 if k < extra else 0)) * step)
            pieces.append(replace(block, start_datetime=start, end_datetime=end if k < count - 1 else block.end_datetime))
            start = end
    prefix = schedule[0].schedule_id.rsplit("-", 1)[0] if schedule else "study"
    return [replace(block, schedule_id=f"{prefix}-{i}") for i, block in enumerate(pieces, start=1)]
