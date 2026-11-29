"""P9 plan-quality adjustments for diagnosed plans (Iteration 5).

Three changes on top of the P10 topic split, all keeping every topic's total
and the weak-topic order. They apply when the plan has at least
MIN_DATES_FOR_BUFFER study dates; shorter plans keep using all usable time.

1. Buffer days: the end of the last study date, the last date before the final review
   window and every BUFFER_EVERY-th date counting back from it are left empty,
   so a missed session has a later free slot to move to.
2. Final review: the dates holding the last FINAL_SHARE of the study minutes
   rotate through the weakest topics, the weakest last, in sessions of about
   REVIEW_SESSION minutes, instead of finishing one topic's contiguous block.
3. Session cap: blocks longer than MAX_SESSION_MINUTES are split into equal
   back-to-back sessions so that a missed one fits a buffer day.
"""
from __future__ import annotations

from .topic_budget import rebalance_topic_minutes

FINAL_SHARE = 0.2
MIN_DATES_FOR_BUFFER = 6  # shorter plans keep using all usable time
BUFFER_EVERY = 4
MIN_REVIEW_MINUTES = 30
REVIEW_SESSION = 45
MAX_SESSION_MINUTES = 60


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


def reserve_buffer_days(workload: list[dict], minimum_total: int) -> list[dict]:
    """Leave buffer dates empty so a missed session has somewhere to go.

    The adjuster moves a missed session only after the last session of the
    same topic, so the end of the last study date (MAX_SESSION_MINUTES, or the
    whole date when it is short) stays free: it lies after every review session. Earlier buffers are the last date before
    the final window and every BUFFER_EVERY-th date counting back from it.
    """
    ordered = sorted(workload, key=lambda row: row["date"])
    if len(ordered) < 3:
        return workload
    last = ordered[-1]
    rest = ordered[:-1]
    final = final_window_dates(rest)
    early = [item for item in rest if item["date"] not in final]
    buffers = {item["date"] for back, item in enumerate(reversed(early)) if back % BUFFER_EVERY == 0}
    kept = [item for item in rest if item["date"] not in buffers]
    # Keep the last MAX_SESSION_MINUTES of the last date free (the whole date when it is short),
    # so the final day still holds review and a missed session still fits after it.
    if last["minutes"] - MAX_SESSION_MINUTES >= MIN_REVIEW_MINUTES:
        kept.append({**last, "minutes": last["minutes"] - MAX_SESSION_MINUTES})
    if sum(item["minutes"] for item in kept) < minimum_total or not kept:
        return workload  # too little time: keep the original workload
    return kept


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


def add_final_review(plan: list[dict], weakest_first: list[str], statistics) -> list[dict]:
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
    # Split each final date into sessions of about REVIEW_SESSION minutes (never under the minimum).
    sessions = []
    for day in final:
        capacity = per_date[day]
        pieces = max(1, capacity // REVIEW_SESSION)
        base, extra = divmod(capacity, pieces)
        sessions += [(day, base + (1 if k < extra else 0)) for k in range(pieces)]
    # Fill the sessions from the exam backwards, weakest topic first, so the
    # weakest topics are reviewed last, closest to the exam.
    review: dict[str, int] = {t: 0 for t in order}
    late = []
    k = 0
    for day, minutes in reversed(sessions):
        for _ in range(len(order)):  # next topic in rotation that still has minutes to give
            topic = order[k % len(order)]
            k += 1
            if review[topic] + minutes <= totals[topic] - 1:
                break
        else:
            return plan
        review[topic] += minutes
        late.append({"date": day, "topic": topic, "minutes": minutes})
    late.reverse()
    early_budget = {t: totals[t] - review[t] for t in order}
    early_workload = [{"date": day, "minutes": minutes} for day, minutes in sorted(per_date.items()) if day not in final]
    early, _ = rebalance_topic_minutes(statistics, early_workload, budget=early_budget)
    return _merge(early) + _merge(late)


def split_long_blocks(schedule: list, max_minutes: int = MAX_SESSION_MINUTES) -> list:
    """Split study blocks longer than max_minutes into equal back-to-back sessions.

    A missed 120-minute block then needs two 60-minute free slots instead of one
    120-minute slot; each piece stays at least max_minutes / 2 long.
    """
    from dataclasses import replace
    from datetime import timedelta
    pieces = []
    for block in schedule:
        minutes = int((block.end_datetime - block.start_datetime).total_seconds() // 60)
        count = -(-minutes // max_minutes) if minutes > max_minutes else 1
        start = block.start_datetime
        base, extra = divmod(minutes, count)
        for k in range(count):
            end = start + timedelta(minutes=base + (1 if k < extra else 0))
            pieces.append(replace(block, start_datetime=start, end_datetime=end if k < count - 1 else block.end_datetime))
            start = end
    prefix = schedule[0].schedule_id.rsplit("-", 1)[0] if schedule else "study"
    return [replace(block, schedule_id=f"{prefix}-{i}") for i, block in enumerate(pieces, start=1)]
