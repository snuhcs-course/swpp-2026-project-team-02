"""Correctness checks and before/after quality measures for replanning candidates.

The scorer works on wire-format schedule rows and plain scenario data, so it
can score any producer's result. It recomputes every window, overlap and
conservation rule itself and imports no planner, adjuster or API code.

Scenario input keys (all dates use the wire format ``YYYY/MM/DD/HH/MM``):
  mode                    "S1", "S2", "S3", "S4", "S5a" or "S5b"
  T                       the clock; no study row is in progress at T
  preparation_start, exam_date, weekly_availability, availability_overrides
                          the scenario's own constraints (after the change)
  initial                 the same exam_date, weekly_availability and
                          availability_overrides before the change
  busy                    extra busy intervals ({"start_date", "end_date"})
  sources                 [{"schedule_id", "remaining_minutes"}] re-placed rows
  revisable_ids           study rows a reassessment may re-split in place
  scores                  {topic: [earned, possible]} in force after the change
  lowered_topics          topics whose score the scenario lowered
  high_score_threshold    percent at or above which a topic counts as high
  min_session_minutes, min_piece_minutes
                          the continuous-session and reassessment-piece minimums

Outcome: the candidate rows, ``{"rows": [...]}``, or a failed request
``{"status": int, "store_unchanged": bool, ...}``.
"""
from collections import Counter
from datetime import datetime, timedelta
from statistics import median

FMT = "%Y/%m/%d/%H/%M"
DAYS = ("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")
FINAL_SHARE = 0.2
BUFFER_EVERY = 4
MIN_DATES_FOR_BUFFER = 6
TAIL_MINUTES = 60
CHECKS = ("C1", "C2", "C3", "C4", "C5")


def date(value):
    return value if isinstance(value, datetime) else datetime.strptime(value, FMT)


def span(row):
    return date(row["start_date"]), date(row["end_date"])


def minutes(a, b):
    return int((b - a).total_seconds() // 60)


def is_study(row):
    return row["schedule_id"].startswith("study-")


def is_external(row):
    return row["schedule_id"].startswith("external-")


def signature(row):
    return (row["schedule_id"], row["topic"], row["start_date"], row["end_date"])


def overlaps(a, b, c, d):
    return a < d and c < b


def windows(weekly, overrides, start, end):
    """Effective windows intersecting [start, end), keyed by origin date.

    A Monday-keyed override replaces that whole week, including with ``{}``.
    A window whose end is not after its start, or a window given by length,
    belongs to its origin date and may run past midnight.
    """
    origin = start.date() - timedelta(days=1)
    result = []
    while origin <= end.date():
        monday = origin - timedelta(days=origin.weekday())
        week = overrides.get(monday.strftime("%Y/%m/%d"), weekly)
        for window in week.get(DAYS[origin.weekday()], []):
            hour, minute = map(int, window["start"].split(":"))
            a = datetime.combine(origin, datetime.min.time()) + timedelta(hours=hour, minutes=minute)
            if "duration_minutes" in window:
                length = window["duration_minutes"]
            else:
                h, m = map(int, window["end"].split(":"))
                length = h * 60 + m - hour * 60 - minute
                if length <= 0:
                    length += 24 * 60
            b = a + timedelta(minutes=length)
            if a < end and b > start:
                result.append((a, b))
        origin += timedelta(days=1)
    return sorted(result)


def subtract(intervals, cuts):
    for c, d in cuts:
        remaining = []
        for a, b in intervals:
            if d <= a or c >= b:
                remaining.append((a, b))
                continue
            if a < c:
                remaining.append((a, c))
            if d < b:
                remaining.append((d, b))
        intervals = remaining
    return sorted(intervals)


def merge(intervals):
    """Join touching or overlapping intervals into continuous ones."""
    result = []
    for a, b in sorted(intervals):
        if result and a <= result[-1][1]:
            result[-1] = (result[-1][0], max(result[-1][1], b))
        else:
            result.append((a, b))
    return result


def busy_intervals(rows, data):
    busy = [span(r) for r in rows if is_external(r)]
    return busy + [(date(x["start_date"]), date(x["end_date"])) for x in data.get("busy", [])]


def free_time(weekly, overrides, start, end, busy):
    clipped = [(max(a, start), min(b, end)) for a, b in windows(weekly, overrides, start, end)]
    return subtract([(a, b) for a, b in clipped if a < b], busy)


def check_result(checks):
    return {k: {"count": len(v), "ids": v} for k, v in checks.items()}


def reserve(free, study_spans):
    """Report study time inside the recovery reserve of the usable future time.

    Usable stretches are continuous free time of at least 30 minutes. With at
    least six usable dates the reserve is the last 60 minutes of the last
    stretch plus buffer dates before the final window: the last usable date
    before it, then every fourth usable date counting back. The final window
    holds the last 20% of usable minutes. Reported as observed, not judged.
    """
    chains = [(a, b) for a, b in merge(free) if minutes(a, b) >= 30]
    by_day = Counter()
    for a, b in chains:
        while a < b:
            midnight = datetime.combine(a.date() + timedelta(days=1), datetime.min.time())
            by_day[a.date()] += minutes(a, min(b, midnight))
            a = midnight
    result = {"usable_dates": len(by_day), "applicable": len(by_day) >= MIN_DATES_FOR_BUFFER,
              "tail_study_minutes": None, "buffer_dates": None, "buffer_date_study_minutes": None}
    if not result["applicable"]:
        return result
    tail_start = max(chains[-1][1] - timedelta(minutes=TAIL_MINUTES), chains[-1][0])
    result["tail_study_minutes"] = sum(minutes(max(a, tail_start), b) for a, b in study_spans if b > tail_start)
    earlier = sorted(d for d in by_day if d < tail_start.date())
    total, acc, final = sum(by_day[d] for d in earlier), 0, set()
    for d in reversed(earlier):
        if acc >= FINAL_SHARE * total:
            break
        final.add(d)
        acc += by_day[d]
    early = [d for d in earlier if d not in final]
    buffers = {d for back, d in enumerate(reversed(early)) if back % BUFFER_EVERY == 0}
    result["buffer_dates"] = len(buffers)
    result["buffer_date_study_minutes"] = sum(minutes(a, b) for a, b in study_spans if a.date() in buffers)
    return result


def quality(rows, initial_rows, data, context, *, horizon_exam):
    """Future-plan measures over [T, horizon] for one set of rows and one availability context."""
    t, exam = date(data["T"]), date(context["exam_date"])
    clipped = []
    for r in rows:
        if not is_study(r):
            continue
        a, b = span(r)
        a, b = max(a, t), min(b, exam)
        if a < b:
            clipped.append((r, a, b))
    totals = Counter()
    for r, a, b in clipped:
        totals[r["topic"]] += minutes(a, b)
    total = sum(totals.values())
    scores = data.get("scores", {})
    raw = {k: v[0] / v[1] for k, v in scores.items() if v[1]}
    weights = {k: 2 - (v[0] + 1) / (v[1] + 2) for k, v in scores.items() if v[1]}
    inversions = sum(raw[x] < raw[y] and totals[x] < totals[y] for x in raw for y in raw)
    den = sum(weights.values())
    gap = 0.5 * sum(abs(totals[k] / total - weights[k] / den) for k in weights) if total and den else None
    lowered = data.get("lowered_topics", [])
    lowered_share = sum(totals[k] for k in lowered) / total if total and lowered else None
    sessions = merge([(a, b) for _, a, b in clipped])
    lengths = [minutes(a, b) for a, b in sessions]
    busy = busy_intervals(rows, data)
    free = free_time(context["weekly_availability"], context.get("availability_overrides", {}), t, exam, busy)
    usable = sum(minutes(a, b) for a, b in free)
    initial_future = [r for r in initial_rows if is_study(r) and span(r)[0] >= t]
    future = [r for r in rows if is_study(r) and span(r)[0] >= t]
    same = {signature(r) for r in initial_future} & {signature(r) for r in future}
    spans = [(a, b) for _, a, b in clipped]
    # Recovery room: rows ending before the final window (the last 20% of usable
    # minutes) are movable when another free gap after them, clear of every other
    # study row and before the exam, is as long as the row.
    needed, final_start = usable * FINAL_SHARE, t
    for a, b in reversed(free):
        if minutes(a, b) >= needed:
            final_start = b - timedelta(minutes=needed)
            break
        needed -= minutes(a, b)
    eligible = [(i, a, b) for i, (_, a, b) in enumerate(clipped) if b <= final_start]
    movable = 0
    for i, a, b in eligible:
        gaps = subtract(free, [s for j, s in enumerate(spans) if j != i])
        movable += any(minutes(max(x, b), y) >= minutes(a, b) for x, y in gaps if y > max(x, b))
    return {"horizon_exam": context["exam_date"],
            "Q1": {"M1a": inversions, "M1b": gap, "lowered_share": lowered_share},
            "Q2": {"sessions": len(lengths), "under_30_share": sum(n < 30 for n in lengths) / len(lengths) if lengths else None,
                   "median_minutes": median(lengths) if lengths else None, "rows": len(clipped)},
            "Q3": {"future_minutes": total, "usable_minutes": usable, "utilization": total / usable if usable else None,
                   "minutes_after_scenario_exam": sum(
                       minutes(max(span(r)[0], date(horizon_exam)), span(r)[1])
                       for r in rows if is_study(r) and span(r)[1] > date(horizon_exam))},
            "Q4": {"future_rows": len(initial_future), "unchanged_rows": len(same),
                   "unchanged_share": len(same) / len(initial_future) if initial_future else None,
                   "added": len({signature(r) for r in future} - same),
                   "removed": len({signature(r) for r in initial_future} - same)},
            "Q5": {"M5a": movable / len(eligible) if eligible else None, "eligible_rows": len(eligible),
                   "reserve": reserve(free, spans)}}


def score(initial_rows, scenario_input, outcome):
    """Score a candidate or a failed request; return check counts/IDs and before/after measures."""
    data = scenario_input
    checks = {name: [] for name in CHECKS}
    if isinstance(outcome, dict) and "status" in outcome:
        if outcome["status"] == 422 and not outcome.get("store_unchanged", False):
            checks["C5"].append("store")
        return {"checks": check_result(checks), "quality": None}
    rows = outcome["rows"] if isinstance(outcome, dict) else outcome
    mode = data["mode"]
    initial = {r["schedule_id"]: r for r in initial_rows}
    candidate = {r["schedule_id"]: r for r in rows}
    sources = {s["schedule_id"]: s["remaining_minutes"] for s in data.get("sources", [])}
    revisable_ids = set(data.get("revisable_ids", []))
    replaced = set(sources) | revisable_ids
    t, exam, prep = date(data["T"]), date(data["exam_date"]), date(data["preparation_start"])
    # C1: rows nobody asked to re-place keep their ID, topic and times.
    for key, row in initial.items():
        if key not in replaced and (key not in candidate or signature(row) != signature(candidate[key])):
            checks["C1"].append(key)
    # Placed rows: new study rows and re-used source or revisable IDs.
    placed = [r for r in rows if is_study(r) and (r["schedule_id"] not in initial or r["schedule_id"] in replaced)]
    study_rows = [r for r in rows if is_study(r)]
    busy = busy_intervals(rows, data)
    all_windows = windows(data["weekly_availability"], data.get("availability_overrides", {}), min(prep, t), exam)
    floor = max(prep, t if mode in ("S3", "S4") else t + timedelta(minutes=1))
    # C2: placement validity of every placed row.
    for row in placed:
        a, b = span(row)
        if (a < floor or b > exam or not any(x <= a and b <= y for x, y in all_windows)
                or any(overlaps(a, b, x, y) for x, y in busy)
                or any(other is not row and overlaps(a, b, *span(other)) for other in study_rows)):
            checks["C2"].append(row["schedule_id"])
    if mode in ("S1", "S2", "S5a"):
        expected, actual = Counter(), Counter()
        for key, remaining in sources.items():
            if key not in initial or remaining < 1 or remaining > minutes(*span(initial[key])):
                checks["C3"].append(key)
            else:
                expected[initial[key]["topic"]] += remaining
        for row in placed:
            actual[row["topic"]] += minutes(*span(row))
        checks["C3"].extend(sorted(k for k in expected.keys() | actual.keys() if expected[k] != actual[k]))
        for a, b in merge([span(r) for r in study_rows]):
            if minutes(a, b) < data.get("min_session_minutes", 30):
                checks["C4"].extend(sorted(r["schedule_id"] for r in placed
                                           if a <= span(r)[0] and span(r)[1] <= b))
    elif mode in ("S3", "S4"):
        threshold = data.get("high_score_threshold", 100)
        in_interval = Counter()
        for key in sorted(revisable_ids):
            a, b = span(initial[key])
            inside = sorted((span(r), r) for r in placed if a <= span(r)[0] and span(r)[1] <= b)
            in_interval.update(r["schedule_id"] for _, r in inside)
            pieces = [s for s, _ in inside]
            contiguous = all(x[1] == y[0] for x, y in zip(pieces, pieces[1:])) and (not pieces or pieces[0][0] == a)
            covered = sum(minutes(*p) for p in pieces)
            if mode == "S3" and (not contiguous or covered != minutes(a, b)):
                checks["C3"].append(key)
            if mode == "S4" and covered > minutes(a, b):
                checks["C3"].append(key)
            for (x, y), row in inside:
                if row["schedule_id"] not in initial and minutes(x, y) < min(data.get("min_piece_minutes", 15), minutes(a, b)):
                    checks["C4"].append(row["schedule_id"])
        # A placed row outside every revisable interval was moved or added.
        checks["C3"].extend(sorted(r["schedule_id"] for r in placed if r["schedule_id"] not in in_interval))
        after = Counter()
        for r in study_rows:
            if span(r)[0] >= t:
                after[r["topic"]] += minutes(*span(r))
        for topic, (earned, possible) in sorted(data.get("scores", {}).items()):
            if possible and earned * 100 < possible * threshold and after[topic] == 0:
                checks["C3"].append(f"topic:{topic}")
    elif mode == "S5b":
        checks["C3"].extend(sorted(set(candidate) - set(initial)))
    before = quality(initial_rows, initial_rows, data, data["initial"], horizon_exam=data["exam_date"])
    after = quality(rows, initial_rows, data, data, horizon_exam=data["exam_date"])
    if before["Q1"]["lowered_share"] is not None and after["Q1"]["lowered_share"] is not None:
        after["Q1"]["lowered_share_rose"] = after["Q1"]["lowered_share"] > before["Q1"]["lowered_share"]
    return {"checks": check_result(checks), "quality": {"before": before, "after": after}}
