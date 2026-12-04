"""Deterministic score-based budgets within caller-supplied daily totals.

Callers supply each date's total: the usable entered minutes for diagnosed plans.
This module splits those minutes across topics using reviewed/validated diagnostic
scores. No dates, availability or readiness levels are invented here.
"""
from __future__ import annotations

from collections import defaultdict
from bisect import bisect_right
from fractions import Fraction
from functools import lru_cache
from itertools import accumulate
import math

from .models import TopicStatistics

POLICY_VERSION = "diagnostic-linear-v1"
PLACEMENT_POLICY_VERSION = "contiguous-topic-blocks-v3"  # v3: whole 5-minute steps
SHORT_BLOCK_TARGET = 15  # Soft cost only, never a minimum allowed duration.
SPREAD_MINUTES = 60  # A topic budget this large should reach at least two dates when possible.
EXACT_ORDER_LIMIT = 10  # Bound exponential work for arbitrary internal catalogs.
REPAIR_STEP_LIMIT = 32


def _smooth_boundaries(rows, topics, short_target=SHORT_BLOCK_TARGET):
    """Bounded 2x2 minute exchanges; preserve both daily totals and topic budgets.

    Only accept a strict improvement in (short chunks, chunk count). No minimum
    length is imposed: unavoidable small budgets/windows remain valid.
    """
    days = {}
    for row in rows:
        days.setdefault(row["date"], {})[row["topic"]] = row["minutes"]
    dates = list(days)
    rank = {topic: i for i, topic in enumerate(topics)}

    def cost(values):
        return sum(0 < x < short_target for x in values), sum(x > 0 for x in values)

    for _ in range(REPAIR_STEP_LIMIT):
        short, blocks = cost([m for day in days.values() for m in day.values()])
        best = None
        for ai, a in enumerate(dates):
            for topic, small in list(days[a].items()):
                if not 0 < small < short_target:
                    continue
                for other, donor_a in list(days[a].items()):
                    if other == topic or donor_a <= 0:
                        continue
                    for bi, b in enumerate(dates):
                        donor_b = days[b].get(topic, 0)
                        if a == b or donor_b <= 0:
                            continue
                        receiver = days[b].get(other, 0)
                        before = cost((small, donor_a, donor_b, receiver))
                        deltas = {1, short_target, short_target-small,
                                  short_target-receiver, donor_a, donor_b,
                                  donor_a-short_target, donor_b-short_target}
                        for delta in sorted(deltas):
                            if not 0 < delta <= min(donor_a, donor_b):
                                continue
                            after = cost((small+delta, donor_a-delta, donor_b-delta, receiver+delta))
                            candidate = (short+after[0]-before[0], blocks+after[1]-before[1],
                                         delta, ai, rank[topic], bi, rank[other])
                            if candidate[:2] < (short, blocks) and (best is None or candidate < best):
                                best = candidate
        if best is None:
            break
        _, _, delta, ai, ti, bi, ui = best
        a, b, topic, other = dates[ai], dates[bi], topics[ti], topics[ui]
        days[a][topic] += delta
        days[a][other] -= delta
        days[b][topic] -= delta
        days[b][other] = days[b].get(other, 0) + delta
    return [{"date": day, "topic": topic, "minutes": minutes}
            for day, values in days.items() for topic, minutes in values.items() if minutes]


def _scores(statistics: tuple[TopicStatistics, ...]) -> dict[str, Fraction]:
    scores: dict[str, Fraction] = {}
    for item in statistics:
        if item.topic in scores:
            raise ValueError("duplicate topic statistics")
        if not math.isfinite(item.score_percent) or not 0 <= item.score_percent <= 100:
            raise ValueError("topic score must be finite and between 0 and 100")
        scores[item.topic] = Fraction(str(item.score_percent))
    if not scores:
        raise ValueError("diagnostic topic statistics are required")
    return scores


def _apportion(total: int, weights: dict[str, Fraction], order: dict[str, int]) -> dict[str, int]:
    """Largest remainder, with an explicit stable tie order and exact sums."""
    denominator = sum(weights.values())
    if denominator <= 0:
        if total == 0:
            return {topic: 0 for topic in weights}
        raise ValueError("positive allocation weights are required")
    quotas = {topic: total * weight / denominator for topic, weight in weights.items()}
    minutes = {topic: int(quota) for topic, quota in quotas.items()}
    left = total - sum(minutes.values())
    priority = sorted(weights, key=lambda topic: (-(quotas[topic] - minutes[topic]), order[topic]))
    for topic in priority[:left]:
        minutes[topic] += 1
    return minutes


def calculate_topic_budget(statistics: tuple[TopicStatistics, ...], total_minutes: int,
                           unit: int = 1) -> dict[str, int]:
    """Reserve one unit per topic; split the rest by 2 - score/100 in whole units.

    A 0% topic has weight 2, a 100% topic weight 1. Equal-score topics differ
    by at most one unit after integer rounding. Lower scores never receive
    fewer minutes; small budgets can produce unavoidable integer ties. With a
    unit above one minute, total_minutes must be a whole number of units and
    every topic receives whole units.
    """
    if unit != 1:
        _require_units(unit, total_minutes)
        scaled = calculate_topic_budget(statistics, total_minutes // unit)
        budget = {topic: minutes * unit for topic, minutes in scaled.items()}
        validate_topic_budget(statistics, budget, total_minutes)
        return budget
    scores = _scores(statistics)
    if isinstance(total_minutes, bool) or not isinstance(total_minutes, int) or total_minutes < len(scores):
        raise ValueError("NOT_ENOUGH_TIME: total minutes must cover every assessed topic")
    topics = sorted(scores, key=lambda topic: (scores[topic], topic.casefold(), topic))
    order = {topic: index for index, topic in enumerate(topics)}
    weights = {topic: Fraction(2) - scores[topic] / 100 for topic in topics}
    allocated = _apportion(total_minutes - len(topics), weights, order)
    budget = {topic: allocated[topic] + 1 for topic in topics}
    validate_topic_budget(statistics, budget, total_minutes)
    return budget


def validate_topic_budget(statistics: tuple[TopicStatistics, ...], budget: dict[str, int], total_minutes: int) -> None:
    """Check conservation, coverage, positivity and complete weak-topic order."""
    scores = _scores(statistics)
    if set(budget) != set(scores) or any(isinstance(m, bool) or not isinstance(m, int) or m < 1 for m in budget.values()):
        raise ValueError("topic budget must cover every assessed topic with positive integer minutes")
    if sum(budget.values()) != total_minutes:
        raise ValueError("topic budget must preserve total study minutes")
    for weaker, score in scores.items():
        if any(score < other and budget[weaker] < budget[stronger] for stronger, other in scores.items()):
            raise ValueError("topic budget violates weak-topic order")


def _require_units(unit: int, *minutes: int) -> None:
    if isinstance(unit, bool) or not isinstance(unit, int) or unit < 1:
        raise ValueError("placement unit must be a positive integer")
    if any(value % unit for value in minutes):
        raise ValueError(f"minutes must be whole multiples of the {unit}-minute placement unit")


def rebalance_topic_minutes(statistics: tuple[TopicStatistics, ...], daily_plan: list[dict],
                            budget: dict[str, int] | None = None, *,
                            unit: int = 1) -> tuple[list[dict], dict[str, int]]:
    """Rebalance in whole ``unit``-minute steps; see _rebalance_units for the policy.

    Every date total and given budget must be a whole number of units. The
    algorithm runs unchanged on unit counts (short-chunk target included), so
    each returned date-topic amount and budget is a multiple of ``unit``.
    """
    if unit == 1:
        return _rebalance_units(statistics, daily_plan, budget)
    _require_units(unit, *(row["minutes"] for row in daily_plan), *(budget or {}).values())
    rows, scaled = _rebalance_units(
        statistics, [{**row, "minutes": row["minutes"] // unit} for row in daily_plan],
        None if budget is None else {topic: minutes // unit for topic, minutes in budget.items()},
        short_target=-(-SHORT_BLOCK_TARGET // unit), spread_minimum=-(-SPREAD_MINUTES // unit))
    return ([{**row, "minutes": row["minutes"] * unit} for row in rows],
            {topic: minutes * unit for topic, minutes in scaled.items()})


def _rebalance_units(statistics: tuple[TopicStatistics, ...], daily_plan: list[dict],
                     budget: dict[str, int] | None = None, *,
                     short_target: int = SHORT_BLOCK_TARGET,
                     spread_minimum: int = SPREAD_MINUTES) -> tuple[list[dict], dict[str, int]]:
    """Preserve every proposed date's total while meeting exact global budgets.

    The caller validates the original plan before rebalancing, and runs the
    result through normal availability/busy-calendar placement afterwards.
    Pack each topic's budget contiguously across the selected study dates.
    A bounded subset dynamic program chooses the topic order with the fewest
    short chunks, then the fewest topics of at least SPREAD_MINUTES left on a
    single date, then fewest chunks, then weakest-first deterministic ties.
    This optimizes the contiguous-topic family, then bounded pairwise exchanges
    reduce short tails while preserving both daily and topic totals. Neither
    stage claims a globally optimal solution over all possible schedules.
    Physical busy-window cuts are still handled by the normal scheduler.
    """
    daily_totals: dict[str, int] = defaultdict(int)
    for item in daily_plan:
        daily_totals[item["date"]] += item["minutes"]
    total = sum(daily_totals.values())
    if budget is None:
        budget = calculate_topic_budget(statistics, total)
    budget = {topic: minutes for topic, minutes in budget.items() if minutes > 0}
    topics = list(budget)
    amounts = list(budget.values())
    days = sorted(daily_totals)
    ends = list(accumulate(daily_totals[day] for day in days))

    def chunk_cost(start, amount):
        end = start + amount
        index = bisect_right(ends, start)
        short = blocks = 0
        while start < end:
            right = min(end, ends[index])
            short += right - start < short_target
            blocks += 1
            start = right
            index += 1
        # A topic with a spread-worthy budget packed into one date is studied on a single day.
        single = int(amount >= spread_minimum and blocks == 1)
        return short, single, blocks

    if len(topics) <= EXACT_ORDER_LIMIT:
        positions = [0] * (1 << len(topics))
        for mask in range(1, len(positions)):
            bit = mask & -mask
            positions[mask] = positions[mask ^ bit] + amounts[bit.bit_length() - 1]

        @lru_cache(None)
        def best(mask):
            if mask == len(positions) - 1:
                return 0, 0, 0, ()
            choices = []
            for i, amount in enumerate(amounts):
                if not mask & (1 << i):
                    short, single, blocks = chunk_cost(positions[mask], amount)
                    later_short, later_single, later_blocks, later_order = best(mask | (1 << i))
                    choices.append((short + later_short, single + later_single, blocks + later_blocks,
                                    (i,) + later_order))
            return min(choices)

        order = best(0)[3]
    else:
        order = tuple(range(len(topics)))
    normalized = []
    cursor = day_index = 0
    for i in order:
        left = amounts[i]
        while left:
            minutes = min(left, ends[day_index] - cursor)
            normalized.append({"date": days[day_index], "topic": topics[i], "minutes": minutes})
            left -= minutes
            cursor += minutes
            if cursor == ends[day_index]:
                day_index += 1
    return _smooth_boundaries(normalized, topics, short_target), budget
