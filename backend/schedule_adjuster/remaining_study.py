"""Deterministic whole-batch placement of remaining study minutes.

Every instructed source row is removed first, then each contribution is placed
as one whole session in the earliest free effective study window, in the
sources' original chronological order.  Like a new plan, a long enough period
keeps its recovery time free when the remainders still fit; otherwise they use
it.  The result is either a complete new schedule or a ``ValueError``; nothing
is partially applied.
"""
from __future__ import annotations

from dataclasses import dataclass
from collections.abc import Callable
from datetime import date, datetime, time, timedelta
from typing import Any

from license_planner.plan_quality import MAX_SESSION_MINUTES, replan_reserves
from study_availability import AvailabilityContext

from .models import ScheduleEntry
from .schedule_logic import ManualMoveError, classify_schedule_id, fits_one_window, intervals_overlap
from .settings import STUDY_ID_PREFIX
from .study_sessions import (MIN_STUDY_SESSION_MINUTES, PLACEMENT_STEP_MINUTES, floor_to_step, keeps_study_sessions,
                             next_placement_start, placement_start, study_sessions)

NEXT_MINUTE = timedelta(minutes=1)
Reserve = tuple[datetime | None, frozenset[date]]  # (reserved tail start, reserved buffer dates)


@dataclass(frozen=True)
class RemainingSession:
    """One source study row and the whole minutes it still needs."""
    schedule_id: str
    remaining_minutes: int
    replacement_schedule_id: str
    new_start: datetime | None = None


def _suffix(schedule_id: str) -> int:
    return int(schedule_id.removeprefix(STUDY_ID_PREFIX))


def _validated_sources(schedule: tuple[ScheduleEntry, ...],
                       instructions: tuple[RemainingSession, ...]) -> list[tuple[ScheduleEntry, RemainingSession]]:
    """Pair each instruction with its source row, rejecting any inconsistent instruction."""
    if not instructions:
        raise ValueError("remaining_sessions must contain at least one session")
    rows = {entry.schedule_id: entry for entry in schedule}
    highest_study = max((_suffix(entry.schedule_id) for entry in schedule if entry.schedule_type == "study"),
                        default=0)
    sources, replacements, pairs = set(), set(), []
    for instruction in instructions:
        source = rows.get(instruction.schedule_id)
        if source is None:
            raise ValueError(f"remaining_sessions: {instruction.schedule_id!r} is not in schedules")
        if source.schedule_type != "study":
            raise ValueError(f"remaining_sessions: {instruction.schedule_id!r} is not a study session")
        if instruction.schedule_id in sources:
            raise ValueError(f"remaining_sessions: {instruction.schedule_id!r} is listed more than once")
        duration = int((source.end_datetime - source.start_datetime).total_seconds() // 60)
        if not 0 < instruction.remaining_minutes <= duration:
            raise ValueError(f"remaining_sessions: remaining_minutes for {instruction.schedule_id!r} "
                             f"must be from 1 to its scheduled {duration} minutes")
        replacement = instruction.replacement_schedule_id
        if replacement in replacements:
            raise ValueError(f"remaining_sessions: replacement_schedule_id {replacement!r} is used more than once")
        if replacement == instruction.schedule_id:
            if instruction.remaining_minutes != duration:
                raise ValueError(f"remaining_sessions: {replacement!r} keeps its ID only with its full "
                                 f"{duration} minutes; use a new study ID for a shorter remainder")
        elif (classify_schedule_id(replacement) != "study" or replacement in rows
              or _suffix(replacement) <= highest_study):
            raise ValueError(f"remaining_sessions: replacement_schedule_id {replacement!r} must be a new "
                             f"study-N ID numbered above every current study session")
        sources.add(instruction.schedule_id)
        replacements.add(replacement)
        pairs.append((source, instruction))
    pairs.sort(key=lambda pair: (pair[0].start_datetime, pair[0].end_datetime, _suffix(pair[0].schedule_id)))
    return pairs


def _earliest_fit(lower_bound: datetime, duration: timedelta, busy: list[ScheduleEntry],
                  availability: AvailabilityContext, exam_date: datetime,
                  accept: Callable[[datetime], bool] | None = None) -> datetime | None:
    """Earliest start at or after ``lower_bound`` whose whole interval lies in one window before the exam.

    After rejecting a free start, try the next row end or a start immediately
    before a study row. Candidates are snapped to the placement grid unless
    they continue a study row back to back.
    """
    day = lower_bound.date()
    while datetime.combine(day, time()) < exam_date:
        for window_start, window_end in availability.windows_for(day):
            window_end = min(window_end, exam_date)
            start = placement_start(max(lower_bound, window_start), busy)
            while start + duration <= window_end:
                conflict = next((entry for entry in busy if intervals_overlap(
                    start, start + duration, entry.start_datetime, entry.end_datetime)), None)
                if conflict is not None:
                    # Any start before this busy row's end would still overlap it.
                    start = placement_start(conflict.end_datetime, busy)
                    continue
                if accept is None or accept(start):
                    return start
                next_start = next_placement_start(start, duration, busy)
                if next_start is None:
                    break
                start = placement_start(next_start, busy)
        day += timedelta(days=1)
    return None


def _clear_of_reserve(start: datetime, end: datetime, reserve: Reserve) -> bool:
    """Whether a placement avoids the reserved tail and buffer dates."""
    buffer_start, buffer_dates = reserve
    return (buffer_start is None or end <= buffer_start) and not buffer_dates & {start.date(), (end - NEXT_MINUTE).date()}


def _reserves(busy: list[ScheduleEntry], lower_bound: datetime, availability: AvailabilityContext,
              exam_date: datetime) -> list[Reserve]:
    """Recovery time to try keeping free, fullest first and ending with none, over the re-plan period."""
    return replan_reserves(sorted(_free_segments(lower_bound, busy, availability, exam_date)))


def _first_that_fits(place: Callable[[Reserve], Any],
                     reserves: list[Reserve]) -> Any:
    """Run ``place`` with each reserve in turn; the last one is the plain placement whose error stands."""
    for reserve in reserves[:-1]:
        try:
            return place(reserve)
        except ValueError as error:
            if not str(error).startswith("NOT_ENOUGH_TIME:"):
                raise
    return place(reserves[-1])


def place_remaining_sessions(schedule: tuple[ScheduleEntry, ...], instructions: tuple[RemainingSession, ...], *,
                             availability: AvailabilityContext, preparation_start: datetime,
                             exam_date: datetime, replan_from: datetime,
                             now: datetime) -> tuple[ScheduleEntry, ...]:
    """Return the complete schedule with every instructed source replaced by its placed remainder.

    Unselected rows are kept unchanged and act as busy time.  Each remainder
    keeps its source topic and starts no earlier than the latest of the
    preparation start, ``replan_from`` and the minute after ``now``.  Every
    placed remainder must sit in a study session of at least the minimum
    length, and once the last remainder is placed no future session may have
    been cut below the minimum by removing the sources.
    """
    pairs = _validated_sources(schedule, instructions)
    selected = {source.schedule_id for source, _ in pairs}
    kept = [entry for entry in schedule if entry.schedule_id not in selected]
    lower_bound = max(preparation_start, replan_from, now + NEXT_MINUTE)

    def place(reserve: Reserve) -> tuple[ScheduleEntry, ...]:
        candidate = list(kept)
        placed_ids: set[str] = set()
        for index, (source, instruction) in enumerate(pairs):
            duration = timedelta(minutes=instruction.remaining_minutes)
            replacement_id = instruction.replacement_schedule_id
            placed_ids.add(replacement_id)
            future_from = now if index == len(pairs) - 1 else None

            def keeps_sessions(start: datetime) -> bool:
                row = ScheduleEntry(replacement_id, start, start + duration, source.topic)
                return (_clear_of_reserve(start, start + duration, reserve)
                        and keeps_study_sessions((*candidate, row), placed_ids, schedule, future_from))

            start = _earliest_fit(lower_bound, duration, candidate, availability, exam_date, accept=keeps_sessions)
            if start is None:
                raise ValueError(
                    f"NOT_ENOUGH_TIME: {instruction.remaining_minutes} remaining minutes of "
                    f"{source.schedule_id!r} do not fit as one session in a free study window before the "
                    "exam date when sessions are placed in their original order. Nothing was changed.")
            candidate.append(ScheduleEntry(instruction.replacement_schedule_id, start, start + duration,
                                           source.topic))
        return tuple(candidate)

    return _first_that_fits(place, _reserves(kept, lower_bound, availability, exam_date))


def validate_remaining_destinations(schedule: tuple[ScheduleEntry, ...], instructions: tuple[RemainingSession, ...], *,
                                    availability: AvailabilityContext, preparation_start: datetime,
                                    exam_date: datetime, replan_from: datetime, now: datetime,
                                    confirm_outside_availability: bool = False) -> tuple[ScheduleEntry, ...]:
    """Validate a complete confirmed batch without searching or changing protected rows."""
    pairs = _validated_sources(schedule, instructions)
    selected = {source.schedule_id for source, _ in pairs}
    candidate = [entry for entry in schedule if entry.schedule_id not in selected]
    for source, instruction in pairs:
        start = instruction.new_start
        if start is None:
            raise ValueError("every remaining_sessions item must have new_start_date")
        end = start + timedelta(minutes=instruction.remaining_minutes)
        if start < now + NEXT_MINUTE:
            raise ManualMoveError("MANUAL_MOVE_IN_PAST", "The chosen start time has already passed.")
        if start < preparation_start:
            raise ManualMoveError("BEFORE_PREPARATION_START", "The chosen start time is before the preparation period.")
        if start < replan_from:
            raise ValueError("new_start_date must not be before replan_from")
        if end > exam_date:
            raise ManualMoveError("EXAM_BOUND_EXCEEDED", "The moved session would end after the exam date.")
        overlaps = [entry for entry in candidate if intervals_overlap(start, end, entry.start_datetime, entry.end_datetime)]
        if any(entry.schedule_type == "study" for entry in overlaps):
            raise ManualMoveError("STUDY_SESSION_OVERLAP", "The chosen time overlaps another study session.")
        if overlaps:
            raise ManualMoveError("EXTERNAL_EVENT_OVERLAP", "The chosen time overlaps an external calendar event.")
        if not confirm_outside_availability and not fits_one_window(start, end, availability):
            raise ManualMoveError("OUTSIDE_STUDY_WINDOWS",
                                  "The chosen time is outside the study windows. Confirm this one-time exception.")
        candidate.append(ScheduleEntry(instruction.replacement_schedule_id, start, end, source.topic))
    return tuple(candidate)


SPLIT_PIECE_MINUTES = MIN_STUDY_SESSION_MINUTES
SPLIT_SOURCE_MINUTES = 2 * SPLIT_PIECE_MINUTES  # Shorter sources are always placed whole.


@dataclass(frozen=True)
class RemainingPlacement:
    """One proposed placement of part or all of a source's remaining minutes."""
    entry: ScheduleEntry
    source_schedule_id: str


def _on_grid(start: datetime, end: datetime, busy: list[ScheduleEntry]):
    """The part of a free interval from its snapped start to the last grid mark (or a study row start)."""
    start = placement_start(start, busy)
    if not any(entry.schedule_type == "study" and entry.start_datetime == end for entry in busy):
        end = floor_to_step(end)
    if start < end:
        yield start, end


def _free_segments(lower_bound: datetime, busy: list[ScheduleEntry], availability: AvailabilityContext,
                   exam_date: datetime):
    """Yield free (start, end) intervals inside the effective windows, in time order, before the exam."""
    first_day = lower_bound.date()
    day = first_day
    while datetime.combine(day, time()) < exam_date:
        for window_start, window_end in availability.windows_for(day):
            # Include a carry-over on the first day only. Later carry-overs
            # were already processed in full on their start date.
            if day != first_day and window_start.date() < day:
                continue
            start, end = max(lower_bound, window_start), min(window_end, exam_date)
            for entry in sorted(busy, key=lambda item: item.start_datetime):
                if start >= end:
                    break
                if intervals_overlap(start, end, entry.start_datetime, entry.end_datetime):
                    if entry.start_datetime > start:
                        yield from _on_grid(start, entry.start_datetime, busy)
                    start = max(start, entry.end_datetime)
            if start < end:
                yield from _on_grid(start, end, busy)
        day += timedelta(days=1)


def _reachable_totals(previous: bytearray, capacity: int, piece: int = SPLIT_PIECE_MINUTES) -> bytearray:
    """Add a window that can be skipped or used for any length from ``piece`` to capacity (in one unit)."""
    reachable = previous[:]
    reachable_choices = 0
    for total in range(piece, len(previous)):
        reachable_choices += previous[total - piece]
        expired = total - capacity - 1
        if expired >= 0:
            reachable_choices -= previous[expired]
        if reachable_choices:
            reachable[total] = 1
    return reachable


def _unreserved(segments, reserve: Reserve):
    """Free intervals cut to the time a reserve leaves open, then to pieces of at most MAX_SESSION_MINUTES."""
    buffer_start, buffer_dates = reserve
    limit = timedelta(minutes=MAX_SESSION_MINUTES)
    for start, end in segments:
        if buffer_start is not None:
            end = min(end, buffer_start)
        if start >= end or buffer_dates & {start.date(), (end - NEXT_MINUTE).date()}:
            continue
        while buffer_start is not None and end - start > limit:
            yield start, start + limit
            start += limit
        yield start, end


def _split_placement(minutes: int, lower_bound: datetime, busy: list[ScheduleEntry],
                     availability: AvailabilityContext, exam_date: datetime,
                     reserve: Reserve = (None, frozenset())) -> list[tuple[datetime, datetime]] | None:
    """Use the earliest set of windows that can fit the exact workload.

    A workload of whole placement steps is split into pieces of whole steps;
    any other workload keeps minute pieces.  With a reserve the pieces avoid it
    and are at most MAX_SESSION_MINUTES long.
    """
    unit = PLACEMENT_STEP_MINUTES if minutes % PLACEMENT_STEP_MINUTES == 0 else 1
    units, smallest = minutes // unit, -(-SPLIT_PIECE_MINUTES // unit)
    empty = bytearray(units + 1)
    empty[0] = 1
    reachable = empty
    windows = []
    for start, end in _unreserved(_free_segments(lower_bound, busy, availability, exam_date), reserve):
        capacity = int((end - start).total_seconds() // 60) // unit
        if capacity < smallest:
            continue
        windows.append((start, capacity))
        reachable = _reachable_totals(reachable, capacity, smallest)
        if reachable[units]:
            break
    else:
        return None

    # For each window, know what the later windows can still hold before committing to a piece.
    suffix = [empty]
    for _, capacity in reversed(windows[1:]):
        suffix.append(_reachable_totals(suffix[-1], capacity, smallest))
    pieces = []
    remaining = units
    for (start, capacity), later in zip(windows, reversed(suffix)):
        piece = next((size for size in range(min(capacity, remaining), smallest - 1, -1)
                      if later[remaining - size]), 0)
        if not piece:
            continue
        pieces.append((start, start + timedelta(minutes=piece * unit)))
        remaining -= piece
        if remaining == 0:
            break
    return pieces


def _place_consecutive_sources(pairs: list[tuple[ScheduleEntry, int]], kept: list[ScheduleEntry],
                               free_segments: list[tuple[datetime, datetime]], reserve: Reserve,
                               first_new_study_id: int) -> list[RemainingPlacement] | None:
    """Find a placement of whole sources in order, grouping adjacent sources into sessions."""
    tail, _ = reserve
    windows = [(start, min(end, tail) if tail is not None else end) for start, end in free_segments]
    windows = [(start, end) for start, end in windows
               if start < end and _clear_of_reserve(start, end, reserve)]
    durations = [timedelta(minutes=minutes) for _, minutes in pairs]
    if sum(durations, timedelta()) > sum((end - start for start, end in windows), timedelta()):
        return None

    minimum = timedelta(minutes=MIN_STUDY_SESSION_MINUTES)
    retained_sessions = study_sessions(kept)
    before = {end: end - start for start, end in retained_sessions}
    after = {start: end - start for start, end in retained_sessions}
    empty = timedelta()
    # Work backwards so a group is only offered if later windows can place the rest.
    reachable = {len(pairs)}
    choices: list[dict[int, tuple[int, datetime]]] = []
    for start, end in reversed(windows):
        groups = {}
        for first in range(len(pairs)):
            length = timedelta()
            for last in range(first, len(pairs)):
                length += durations[last]
                finish = start + length
                if finish > end:
                    break
                next_source = last + 1
                if next_source not in reachable:
                    continue
                if length + before.get(start, empty) + after.get(finish, empty) >= minimum:
                    groups[first] = (next_source, start)
                else:
                    # A short group can also join a retained session on its right.
                    latest_start = end - length
                    if (length + after.get(end, empty) >= minimum
                            and placement_start(latest_start, kept) == latest_start):
                        groups[first] = (next_source, latest_start)
        reachable.update(groups)
        choices.append(groups)

    if 0 not in reachable:
        return None
    placements = []
    first = 0
    for groups in reversed(choices):
        if first not in groups:
            continue
        next_source, start = groups[first]
        for index in range(first, next_source):
            source, _ = pairs[index]
            end = start + durations[index]
            row = ScheduleEntry(f"{STUDY_ID_PREFIX}{first_new_study_id + len(placements)}",
                                start, end, source.topic)
            placements.append(RemainingPlacement(row, source.schedule_id))
            start = end
        first = next_source
    return placements


def preview_remaining_placements(schedule: tuple[ScheduleEntry, ...],
                                 sources: tuple[tuple[ScheduleEntry, int], ...], *,
                                 availability: AvailabilityContext, preparation_start: datetime,
                                 exam_date: datetime, replan_from: datetime, now: datetime,
                                 first_new_study_id: int,
                                 busy_intervals: tuple[tuple[datetime, datetime], ...] = (),
                                 allow_shortened_sessions: bool = False,
                                 ) -> tuple[tuple[ScheduleEntry, ...], tuple[RemainingPlacement, ...]]:
    """Propose placements for each source's remaining minutes without saving anything.

    Sources go in original order.  Each is placed whole at the earliest fit
    that keeps the minimum study session rule; a source of at least 60
    minutes that has no whole fit is split into the earliest pieces of at
    least 30 minutes.  Every placement takes a fresh consecutive study ID.
    A long enough period first keeps its recovery time free (see
    ``place_remaining_sessions``) and then splits into pieces of at most
    60 minutes; if that does not fit, the same placement runs without them.
    If those passes fail, try placing whole sources in consecutive groups.
    ``sources`` are already validated study rows of ``schedule`` with their
    remaining minutes.  Returns the full proposed schedule and the placements.
    """
    pairs = sorted(sources, key=lambda pair: (pair[0].start_datetime, pair[0].end_datetime,
                                              _suffix(pair[0].schedule_id)))
    selected = {source.schedule_id for source, _ in pairs}
    kept = [entry for entry in schedule if entry.schedule_id not in selected]
    busy_rows = [ScheduleEntry(f"external-busy-{index}", start, end)
                 for index, (start, end) in enumerate(busy_intervals, start=1)]
    lower_bound = max(preparation_start, replan_from, now + NEXT_MINUTE)

    def place(reserve: Reserve) -> tuple[list[ScheduleEntry], list[RemainingPlacement]]:
        candidate = list(kept)
        next_id = first_new_study_id
        placements: list[RemainingPlacement] = []
        for index, (source, minutes) in enumerate(pairs):
            duration = timedelta(minutes=minutes)
            row_id = f"{STUDY_ID_PREFIX}{next_id}"
            future_from = now if index == len(pairs) - 1 and not allow_shortened_sessions else None
            busy = [*candidate, *busy_rows]

            def keeps_sessions(start: datetime) -> bool:
                row = ScheduleEntry(row_id, start, start + duration, source.topic)
                return (_clear_of_reserve(start, start + duration, reserve)
                        and keeps_study_sessions((*candidate, row), {row_id}, schedule, future_from))

            start = _earliest_fit(lower_bound, duration, busy, availability, exam_date, accept=keeps_sessions)
            if start is not None:
                intervals = [(start, start + duration)]
            elif minutes >= SPLIT_SOURCE_MINUTES:
                intervals = _split_placement(minutes, lower_bound, busy, availability, exam_date, reserve)
            else:
                intervals = None
            if intervals is None:
                raise ValueError(
                    f"NOT_ENOUGH_TIME: {minutes} remaining minutes of {source.schedule_id!r} do not fit in free "
                    "study windows before the exam date. Nothing was changed.")
            for piece_start, piece_end in intervals:
                row = ScheduleEntry(f"{STUDY_ID_PREFIX}{next_id}", piece_start, piece_end, source.topic)
                next_id += 1
                candidate.append(row)
                placements.append(RemainingPlacement(row, source.schedule_id))
        future_from = None if allow_shortened_sessions else now
        if not keeps_study_sessions(candidate, {item.entry.schedule_id for item in placements}, schedule,
                                    future_from):
            raise ValueError(f"NOT_ENOUGH_TIME: The proposed placements would leave a future study session shorter "
                             f"than {MIN_STUDY_SESSION_MINUTES} minutes. Nothing was changed.")
        return candidate, placements

    busy = [*kept, *busy_rows]
    reserves = _reserves(busy, lower_bound, availability, exam_date)
    try:
        candidate, placements = _first_that_fits(place, reserves)
    except ValueError as error:
        if not str(error).startswith("NOT_ENOUGH_TIME:") or len(pairs) < 2:
            raise
        free_segments = sorted(_free_segments(lower_bound, busy, availability, exam_date))
        future_from = None if allow_shortened_sessions else now
        for reserve in reserves:
            grouped = _place_consecutive_sources(pairs, kept, free_segments, reserve, first_new_study_id)
            if grouped is None:
                continue
            candidate = [*kept, *(item.entry for item in grouped)]
            if keeps_study_sessions(candidate, {item.entry.schedule_id for item in grouped}, schedule, future_from):
                placements = grouped
                break
        else:
            raise
    placements.sort(key=lambda item: (item.entry.start_datetime, _suffix(item.entry.schedule_id)))
    return tuple(candidate), tuple(placements)
