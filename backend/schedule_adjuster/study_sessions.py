"""Continuous study sessions formed by back-to-back study rows.

A session is a maximal run of study rows in which each row ends exactly when
the next begins.  External rows are not study, so they end a run like any gap.
"""
from __future__ import annotations

from collections.abc import Iterable
from datetime import datetime, timedelta

from .models import ScheduleEntry

MIN_STUDY_SESSION_MINUTES = 30  # Shortest session an automatic placement may leave or create.
MIN_STUDY_SESSION = timedelta(minutes=MIN_STUDY_SESSION_MINUTES)
PLACEMENT_STEP_MINUTES = 5  # Rows the backend proposes start (and, for new plans, end) on 5-minute marks.


def floor_to_step(value: datetime) -> datetime:
    """The last whole PLACEMENT_STEP_MINUTES mark at or before ``value``."""
    return value.replace(minute=value.minute - value.minute % PLACEMENT_STEP_MINUTES, second=0, microsecond=0)


def ceil_to_step(value: datetime) -> datetime:
    """The first whole PLACEMENT_STEP_MINUTES mark at or after ``value`` (seconds count as later)."""
    floor = floor_to_step(value)
    return floor if floor == value else floor + timedelta(minutes=PLACEMENT_STEP_MINUTES)


def placement_start(value: datetime, entries: Iterable[ScheduleEntry]) -> datetime:
    """Snap an automatic start candidate forward to the placement grid.

    A start exactly at the end of a study row stays, so a placement can still
    continue an existing (possibly off-grid) session back to back; any other
    candidate moves to the next whole PLACEMENT_STEP_MINUTES mark.
    """
    if any(entry.schedule_type == "study" and entry.end_datetime == value for entry in entries):
        return value
    return ceil_to_step(value)


def study_sessions(entries: Iterable[ScheduleEntry]) -> list[tuple[datetime, datetime]]:
    """Return the (start, end) of every maximal back-to-back run of study rows, in time order."""
    runs: list[tuple[datetime, datetime]] = []
    for start, end in sorted((entry.start_datetime, entry.end_datetime)
                             for entry in entries if entry.schedule_type == "study"):
        if runs and start <= runs[-1][1]:
            runs[-1] = (runs[-1][0], max(runs[-1][1], end))
        else:
            runs.append((start, end))
    return runs


def session_containing(entries: Iterable[ScheduleEntry], row: ScheduleEntry) -> tuple[datetime, datetime]:
    """Return the session of ``entries`` that contains ``row``."""
    return next((start, end) for start, end in study_sessions(entries)
                if start <= row.start_datetime and row.end_datetime <= end)


def shortened_study_sessions(runs: Iterable[tuple[datetime, datetime]], original: Iterable[ScheduleEntry],
                             future_from: datetime) -> list[tuple[datetime, datetime]]:
    """Find future runs that fell below 30 minutes when part of a longer run was removed."""
    short_runs = [(start, end) for start, end in runs
                  if start >= future_from and end - start < MIN_STUDY_SESSION]
    if not short_runs:
        return []
    original_runs = study_sessions(original)
    return [(start, end) for start, end in short_runs
            if any(run_start <= start and end <= run_end and run_end - run_start >= MIN_STUDY_SESSION
                   for run_start, run_end in original_runs)]


def keeps_study_sessions(candidate: Iterable[ScheduleEntry], placed_ids: set[str],
                         original: Iterable[ScheduleEntry], future_from: datetime | None) -> bool:
    """Whether a candidate schedule keeps automatic placements in long-enough sessions.

    Every session holding a row in ``placed_ids`` must last at least
    ``MIN_STUDY_SESSION``.  When ``future_from`` is given, a session starting
    at or after it must not have been cut below the minimum by taking rows out
    of an original session that met it.  Earlier sessions are not checked.
    """
    candidate = tuple(candidate)
    placed = [(entry.start_datetime, entry.end_datetime) for entry in candidate if entry.schedule_id in placed_ids]
    runs = study_sessions(candidate)
    for start, end in runs:
        if end - start >= MIN_STUDY_SESSION:
            continue
        if any(start <= placed_start and placed_end <= end for placed_start, placed_end in placed):
            return False
    return future_from is None or not shortened_study_sessions(runs, original, future_from)


def next_placement_start(after: datetime, duration: timedelta,
                         entries: Iterable[ScheduleEntry]) -> datetime | None:
    """Find the next row end or a start that would finish just as study begins."""
    candidates = []
    end = after + duration
    for entry in entries:
        if entry.end_datetime > after:
            candidates.append(entry.end_datetime)
        if entry.schedule_type == "study" and entry.start_datetime > end:
            candidates.append(entry.start_datetime - duration)
    return min(candidates, default=None)
