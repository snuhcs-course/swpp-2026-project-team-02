"""Model-chosen reassessment allocations, with strict schedule preservation guards."""
from __future__ import annotations

from collections import defaultdict
import copy
from datetime import datetime, timedelta
import json
import math
import re

from openrouter_client import create_response, decode_call, function_output, parse_reply, usage_record
from .csv_io import parse_schedule_rows
from .models import ScheduleEntry
from .reassessment import ReassessmentPreviewExpired
from .settings import DATETIME_FORMAT, load_api_key, load_model
from .reassessment_placement import place
from .study_sessions import PLACEMENT_STEP_MINUTES

REVIEW_POLICY_VERSION = "homogeneous-agent-budgets-v7"

SYSTEM_PROMPT = """You revise the remaining topics of an existing study plan using actual progress and new diagnostic scores.
Choose the allocation yourself; do not mechanically repeat a fixed score-weight formula.
Use each topic's existing planned workload, completed planned work, actual study minutes, unmet planned work,
currently revisable minutes and new score together. Unreported past time is NOT completed study.
A mastered topic with completed work usually needs less review; a newly weak topic can need more time even
when its previous target was met. Explain the tradeoff using these data in Korean.
Every topic below high_score_threshold_percent on the new diagnostic must receive some remaining study.
Do not omit a low-scoring topic because its original sessions were in the past or completed.
BALANCED ADDITIONAL STUDY: declare weak_topic_allocations for EVERY topic below the high-score threshold,
with its final future minutes, your topic-specific review_minutes estimate, and a Korean reason connecting diagnostic score, reported study
(null means UNKNOWN, never zero), credited completed work and ORIGINAL revisable minutes.
Do not put all released time into topics that had zero future minutes while leaving other equally weak
topics unchanged. Reserve their original future work when there is enough extra time, then spread gains.
Let E = sum(final weak-topic minutes) - sum(original weak-topic revisable minutes), and N = weak-topic count.
When E>0, EACH weak-topic gain (final minus original) must cover at least MAX(its review_minutes,15).
The backend checks physical feasibility in the existing intervals (including one review-sized continuous run).
ONLY if the full minimum proposal is proven physically impossible may its minimum be replaced by 15 minutes;
model arithmetic errors or search limits do NOT authorize that fallback. If even 15 cannot fit, revise the proposal.
For N>=2, EACH gain must also be <=max(its effective minimum,ceil(3*E/(2*N))).
This is a concentration guard, NOT a formula choosing budgets: choose the actual
amounts within the range using score severity, evidence of study without improvement and original workload.
Substantial reported study with a low score can call for corrective practice; low or unknown study with
a low score calls for covering unlearned material. Do not treat smaller unmet work as automatic low priority.
If there is no net additional weak-topic time (E<=0), retain low-score coverage and explain scarce capacity.
PREFER propose_topic_budgets: choose topic totals and review estimates; the backend places your chosen
totals exactly. This avoids manual interval arithmetic without replacing your budget decisions.
GRID: when placement_step_minutes is 5, every topic_minutes budget, review_sessions minutes,
weak_topic_allocations minutes and review_minutes, and every hand-written piece MUST be a multiple of 5,
because each new study row starts and ends on a 5-minute mark. Gains, reductions and the 15-minute floor
follow the same grid. When placement_step_minutes is 1 (an interval is off the grid), whole minutes are allowed.
EXCEPTION: ONLY topics scoring >= high_score_threshold_percent can have review_only_reasons.
The server computes that threshold as min(certification_passing_score + 10, 100).
For these high-scoring topics, review-only applies when >=95% of original planned time is still revisable,
OR explicitly reported actual study totals <=10 minutes. Missing reports are unknown, not zero study.
For EVERY such topic, choose its own useful review duration and explain it in review_sessions. Do not
use a fixed duration for all topics: consider the topic, workload, diagnostic score and study reports.
Allocate MAX(your declared duration, 15 minutes) as exactly one continuous review with no extra sessions.
If original revisable minutes exceed 15, strictly reduce them. Smaller remainders may reach the 15-minute floor.
When original remainder is zero, choose one new review session if explicitly low reported study triggers
the rule. A topic without an original planned workload does not trigger the 95% rule.
These are authored sample questions: do not declare mastery/숙달 or predict passing from a sample score.
Only revise the supplied revisable_schedule_ids. Cover each original interval exactly; never move, remove,
extend or add time. Keep protected rows and reports untouched. Choose a small number of useful pieces per
interval, each at least 15 whole minutes. An original interval shorter than 15 minutes must stay indivisible.
TIME EXCEPTION: the default remains EXACT conservation. Only when every topic is high-scoring OR every
topic is low-scoring and exact conservation prevents an otherwise valid smaller proposal, the backend can
allow REDUCTION within the ORIGINAL intervals. If time_preservation_mode is allow_reduction, interval tails
or whole intervals may be empty. Never increase total time or add/move an interval. Mixed scores cannot
use this exception. All other review, coverage, report and session constraints still apply.
ALL-HIGH: reduction is available immediately. Do NOT fill the original total by increasing another
high-scoring topic. Non-review-only topics may not exceed their original revisable minutes; zero stays
zero. Choose useful review amounts and leave released time empty, even if one topic has no review-only
reason. No need to prove that another high-scoring topic cannot absorb the surplus.
ALL-LOW: the ALL-HIGH zero-stays-zero rule does NOT apply. EVERY low-scoring topic, INCLUDING topics
with ORIGINAL revisable_minutes=0 or completed past sessions, MUST receive positive future study.
Reserve at least one valid session (normally 15 minutes) for EACH such topic by taking time from other
topics. This is reassignment inside existing intervals, NOT adding a new interval or increasing total time.
Include all topics in weak_topic_allocations with positive minutes and positive review_minutes.
Do not repeat the original allocation if it leaves any low-scoring topic at zero.
WIRE FORMAT: use the exact ASCII topic_id supplied alongside each topic, never invent a spelling or alias.
For propose_topic_budgets use topic_minutes as an array of {topic,minutes}, exactly once per topic.
Use those same IDs in review_sessions and weak_topic_allocations. Review-only budgets MUST equal
MAX(the declared review minutes,15). Weak-topic declared minutes MUST equal their budget.
Sum budgets before submitting: never exceed total_remaining_minutes. All-low normally retains that total;
if a smaller proposal is necessary, explain the reduction. Prefer budgets over hand-written interval pieces.
Use only the provided topic names. Call propose_reassessment with one entry for EVERY revisable interval.
RULE 3: A topic scoring >= high_score_threshold_percent WITHOUT review_only_reasons has NO per-topic
reduction limit or review floor: you may reduce its future allocation all the way to ZERO, even at scores
below 100%. Do not preserve its old allocation merely because neither review-only condition applies.
Decide its remaining allocation from the diagnostic, progress and other study needs. Do not infer
learning or exam readiness from time alone. Never invent reports, scores or timestamps.
If the tool rejects your proposal, correct it. Never return an unvalidated plan as prose."""

TOOL = {"name": "propose_reassessment", "description": "Validate and propose an allocation without saving anything.",
        "parameters": {"type": "object", "required": ["allocations", "rationale"], "additionalProperties": False,
            "properties": {"rationale": {"type": "string"}, "allocations": {"type": "array", "items": {
                "type": "object", "required": ["schedule_id", "pieces"], "additionalProperties": False,
                "properties": {"schedule_id": {"type": "string"}, "pieces": {"type": "array", "items": {
                    "type": "object", "required": ["topic", "minutes"], "additionalProperties": False,
                    "properties": {"topic": {"type": "string"}, "minutes": {"type": "integer"}}}}}}}}}}


def wire(row):
    return {"schedule_id": row.schedule_id, "start_date": row.start_datetime.strftime(DATETIME_FORMAT),
            "end_date": row.end_datetime.strftime(DATETIME_FORMAT), "topic": row.topic}


def duration(row):
    return int((row.end_datetime - row.start_datetime).total_seconds() // 60)


def build_context(schedule, keep, results, *, replan_from, now, first_new_study_id, reports, passing_score):
    if type(passing_score) not in (int, float) or not math.isfinite(passing_score) or not 0 <= passing_score <= 100:
        raise ValueError("certification passing_score must be configured between 0 and 100")
    high_score_threshold = min(passing_score + 10, 100)
    by_id = {r.schedule_id: r for r in schedule}
    if any(key not in by_id or by_id[key].schedule_type != "study" or by_id[key].start_datetime < replan_from for key in keep):
        raise ValueError("keep_schedule_ids must identify future study rows in schedules")
    highest = max((int(r.schedule_id[6:]) for r in schedule if r.schedule_type == "study"), default=0)
    if not isinstance(first_new_study_id, str) or not re.fullmatch(r"study-([1-9][0-9]*)", first_new_study_id) or int(first_new_study_id[6:]) <= highest:
        raise ValueError("first_new_study_id must be numbered above every current study row")
    if not isinstance(reports, dict):
        raise ValueError("study_reports must be an object keyed by current study ID")
    for key, report in reports.items():
        if key not in by_id or by_id[key].schedule_type != "study" or not isinstance(report, dict) or set(report) != {"status", "actual_minutes"}:
            raise ValueError("study_reports must identify current study rows and contain status/actual_minutes")
        status, actual = report["status"], report["actual_minutes"]
        if status not in ("done", "partly", "missed") or type(actual) is not int or not 0 <= actual <= 2147483647 or (actual == 0) != (status == "missed"):
            raise ValueError("invalid study report status or actual_minutes")
        if by_id[key].start_datetime >= replan_from and key not in keep:
            raise ValueError("every reported future study row must be protected by keep_schedule_ids")
    revisable = sorted((r for r in schedule if r.schedule_type == "study" and r.schedule_id not in keep and r.start_datetime >= replan_from),
                       key=lambda r: (r.start_datetime, r.schedule_id))
    if any(r.start_datetime < now for r in revisable):
        raise ReassessmentPreviewExpired("A study session has started. Preview the plan again.")
    if not revisable:
        raise ValueError("NOTHING_TO_REVISE: no future unreported study sessions")
    scores = defaultdict(lambda: [0.0, 0.0])
    for topic, possible, correct in results:
        scores[topic][0] += possible
        scores[topic][1] += possible if correct else 0
    required = sum(earned * 100 < possible * high_score_threshold for possible, earned in scores.values())
    if sum(max(1, duration(r) // 15) for r in revisable) < required:
        raise ValueError("NOT_ENOUGH_TIME: intervals cannot cover weak topics without short sessions")
    topics = []
    for topic in sorted(scores):
        rows = [r for r in schedule if r.schedule_type == "study" and r.topic == topic]
        planned = sum(map(duration, rows))
        actual = credited = 0
        for row in rows:
            report = reports.get(row.schedule_id)
            if report:
                actual += report["actual_minutes"]
                credited += duration(row) if report["status"] == "done" else min(duration(row), report["actual_minutes"])
        possible, earned = scores[topic]
        remaining = sum(duration(r) for r in revisable if r.topic == topic)
        has_reports = any(r.schedule_id in reports for r in rows)
        review_reasons = []
        high_score = earned * 100 >= possible * high_score_threshold
        if high_score and planned > 0 and remaining * 100 >= planned * 95:
            review_reasons.append("at_least_95_percent_remaining")
        if high_score and has_reports and actual <= 10:
            review_reasons.append("reported_actual_at_most_10_minutes")
        topics.append({"topic": topic, "new_score_percent": earned / possible * 100,
                       "planned_minutes": planned, "actual_study_minutes": actual if has_reports else None,
                       "completed_planned_minutes": credited, "unmet_planned_minutes": max(0, planned - credited),
                       "revisable_minutes": remaining, "has_study_reports": has_reports,
                       "review_only_reasons": review_reasons})
    required_names = [t["topic"] for t in topics if t["new_score_percent"] < high_score_threshold or t["review_only_reasons"]]
    high_count = sum(t["new_score_percent"] >= high_score_threshold for t in topics)
    score_group = "all_high" if high_count == len(topics) else "all_low" if high_count == 0 else "mixed"
    total_remaining = sum(map(duration, revisable))
    # New rows start and end on 5-minute marks when every revisable interval does.
    step = PLACEMENT_STEP_MINUTES if all(r.start_datetime.minute % PLACEMENT_STEP_MINUTES == 0
                                         and r.end_datetime.minute % PLACEMENT_STEP_MINUTES == 0
                                         for r in revisable) else 1
    capacity = sum((((t["revisable_minutes"] - 1) // step) * step if t["revisable_minutes"] > 15 else 15 if t["revisable_minutes"] else total_remaining)
                   if t["review_only_reasons"] else total_remaining for t in topics)
    conservation_conflict = capacity < total_remaining
    if conservation_conflict and score_group == "mixed":
        raise ValueError("NOT_ENOUGH_TIME: review reductions cannot preserve the total remaining time; no eligible topic can absorb released minutes")
    if sum(max(1, duration(r) // 15) for r in revisable) < len(required_names):
        raise ValueError("NOT_ENOUGH_TIME: intervals cannot cover required reviews without short sessions")
    revisable_ids = {r.schedule_id for r in revisable}
    return {"schedules": [wire(r) for r in schedule], "revisable_schedule_ids": [r.schedule_id for r in revisable],
            "revisable_intervals": [wire(r) | {"minutes": duration(r)} for r in revisable],
            "required_topic_names": required_names,
            "review_policy_version": REVIEW_POLICY_VERSION,
            "score_group": score_group, "time_preservation_mode": "exact", "placement_step_minutes": step,
            "time_exception_required": conservation_conflict or score_group == "all_high",
            "weak_addition_policy": {"fallback_minimum_minutes": 15, "minimum_source": "agent_review_minutes",
                                     "maximum_equal_share_fraction": 1.5, "original_weak_minutes": sum(t["revisable_minutes"] for t in topics if t["new_score_percent"] < high_score_threshold)},
            "certification_passing_score": passing_score, "high_score_threshold_percent": high_score_threshold,
            "protected_schedule_ids": [r.schedule_id for r in schedule if r.schedule_id not in revisable_ids],
            "replan_from": replan_from.strftime(DATETIME_FORMAT), "first_new_study_id": first_new_study_id,
            "study_reports": reports, "topics": topics, "total_remaining_minutes": sum(map(duration, revisable))}


def validate_proposal(context, proposal, *, validation_info=None):
    allow_reduction = context.get("time_preservation_mode") == "allow_reduction" and context.get("score_group") in ("all_high", "all_low")
    review_topics = {t["topic"]: t for t in context["topics"] if t["review_only_reasons"]}
    weak_topics = {t["topic"]: t for t in context["topics"] if t["new_score_percent"] < context["high_score_threshold_percent"]}
    expected_keys = {"allocations", "rationale"} | ({"review_sessions"} if review_topics else set()) | ({"weak_topic_allocations"} if weak_topics else set())
    if not isinstance(proposal, dict) or set(proposal) != expected_keys:
        raise ValueError(f"provide exactly these fields: {sorted(expected_keys)}")
    rationale = proposal["rationale"]
    if not isinstance(rationale, str) or not rationale.strip() or len(rationale) > 4000:
        raise ValueError("provide a nonempty rationale up to 4000 characters")
    allocations = proposal["allocations"]
    if not isinstance(allocations, list) or len(allocations) != len(context["revisable_schedule_ids"]):
        raise ValueError("cover every revisable interval exactly once")
    by_id = {}
    for item in allocations:
        if not isinstance(item, dict) or set(item) != {"schedule_id", "pieces"} or not isinstance(item["schedule_id"], str) or item["schedule_id"] in by_id:
            raise ValueError("invalid or duplicate allocation ID")
        by_id[item["schedule_id"]] = item["pieces"]
    if set(by_id) != set(context["revisable_schedule_ids"]):
        raise ValueError(f"cover only revisable IDs; missing={sorted(set(context['revisable_schedule_ids'])-set(by_id))}")
    topics = {t["topic"] for t in context["topics"]}
    source = parse_schedule_rows(context["schedules"])
    next_id = int(context["first_new_study_id"][6:])
    revised = []
    for row in source:
        if row.schedule_id not in by_id:
            revised.append(row)
            continue
        pieces = by_id[row.schedule_id]
        if not isinstance(pieces, list) or (not pieces and not allow_reduction):
            raise ValueError("each interval needs at least one piece")
        normalized = []
        for piece in pieces:
            if not isinstance(piece, dict) or set(piece) != {"topic", "minutes"} or not isinstance(piece["topic"], str) or piece["topic"] not in topics or type(piece["minutes"]) is not int or piece["minutes"] <= 0:
                raise ValueError("pieces need a known topic and positive whole minutes")
            if normalized and normalized[-1]["topic"] == piece["topic"]:
                normalized[-1]["minutes"] += piece["minutes"]
            else:
                normalized.append(dict(piece))
        allocated_minutes = sum(p["minutes"] for p in normalized)
        if allocated_minutes > duration(row) or (not allow_reduction and allocated_minutes != duration(row)):
            raise ValueError(f"{row.schedule_id}: expected {duration(row)} minutes, got {sum(p['minutes'] for p in normalized)}; preserve every interval exactly")
        if any(p["minutes"] < min(15, duration(row)) for p in normalized):
            raise ValueError("new pieces must be at least 15 minutes; keep an existing shorter interval indivisible")
        step = context.get("placement_step_minutes", 1)
        boundary = row.start_datetime
        for piece in normalized:
            boundary += timedelta(minutes=piece["minutes"])
            if boundary != row.end_datetime and boundary.minute % step:
                raise ValueError(f"{row.schedule_id}: piece boundaries must fall on {step}-minute marks; "
                                 f"use piece minutes that are multiples of {step}")
        if len(normalized) == 1 and normalized[0]["topic"] == row.topic and allocated_minutes == duration(row):
            revised.append(row)
        else:
            cursor = row.start_datetime
            for piece in normalized:
                end = cursor + timedelta(minutes=piece["minutes"])
                revised.append(ScheduleEntry(f"study-{next_id}", cursor, end, piece["topic"]))
                cursor = end
                next_id += 1
    allocated_topics = {r.topic for r in revised if r.schedule_id not in context["protected_schedule_ids"]}
    missing = [t["topic"] for t in context["topics"] if t["new_score_percent"] < context["high_score_threshold_percent"] and t["topic"] not in allocated_topics]
    if missing:
        raise ValueError(f"missing weak topics {missing}; give EACH some future study, taking minutes from other topics without changing interval totals")
    if review_topics:
        validate_reviews(context, proposal["review_sessions"], review_topics, revised)
    if context.get("score_group") == "all_high":
        amounts = defaultdict(int)
        for row in revised:
            if row.schedule_id not in context["protected_schedule_ids"]:
                amounts[row.topic] += duration(row)
        for topic in context["topics"]:
            if not topic["review_only_reasons"] and amounts[topic["topic"]] > topic["revisable_minutes"]:
                raise ValueError(f"{topic['topic']}: all-high topics cannot absorb released time; cap={topic['revisable_minutes']}, proposed={amounts[topic['topic']]}; reduce total instead")
    if weak_topics:
        decision = validate_weak_additions(context, proposal, weak_topics, revised)
        if validation_info is not None:
            validation_info["weak_additions"] = decision
    return tuple(sorted(revised, key=lambda r: (r.start_datetime, r.end_datetime, r.schedule_id)))


def _off_grid(step, *minutes):
    return step > 1 and any(type(n) is int and n % step for n in minutes)


def weak_declarations(declarations, topics, step=1):
    if not isinstance(declarations, list) or len(declarations) != len(topics):
        raise ValueError("declare weak_topic_allocations for every weak topic")
    seen = {}
    for item in declarations:
        if (not isinstance(item, dict) or set(item) != {"topic", "minutes", "review_minutes", "reason"}
                or not isinstance(item["topic"], str) or item["topic"] not in topics or item["topic"] in seen
                or type(item["minutes"]) is not int or item["minutes"] < 1
                or type(item["review_minutes"]) is not int or item["review_minutes"] < 1
                or not isinstance(item["reason"], str) or not item["reason"].strip() or len(item["reason"]) > 2000):
            raise ValueError("weak declarations need unique topics, final minutes, positive review_minutes and individual reasons using score, reports and original remainder")
        if _off_grid(step, item["minutes"], item["review_minutes"]):
            raise ValueError(f"{item['topic']}: weak_topic_allocations minutes and review_minutes must be multiples of {step}")
        seen[item["topic"]] = item
    return seen


def effective_weak_minimums(context, proposal, topics, declarations):
    step = context.get("placement_step_minutes", 1)
    reviews = declared_reviews(proposal.get("review_sessions", []), {t["topic"]: t for t in context["topics"] if t["review_only_reasons"]}, step)
    names = [t["topic"] for t in context["topics"]]
    total = context["total_remaining_minutes"]

    def feasible(minimums):
        lower = [topics[t]["revisable_minutes"] + minimums[t] if t in topics else reviews.get(t, 0) for t in names]
        upper = [reviews.get(t, total) for t in names]
        return place(context["revisable_intervals"], names, lower, upper, single=reviews, review_runs=minimums,
                     allow_unused=context.get("time_preservation_mode") == "allow_reduction", step=step)

    full = {t: max(15, declarations[t]["review_minutes"]) for t in topics}
    if feasible(full) is not None:
        return {"minimums": full, "fallback": False, "reason": "full review-sized minima fit existing intervals and total time"}
    fallback = {t: 15 for t in topics}
    if feasible(fallback) is None:
        raise ValueError("NOT_ENOUGH_TIME: neither proposed weak reviews nor 15-minute additions fit; change other budget choices without moving protected time")
    return {"minimums": fallback, "fallback": True, "reason": "exhaustive physical placement proved full review minima impossible; 15-minute additions fit"}


def validate_weak_additions(context, proposal, topics, revised):
    declarations = weak_declarations(proposal["weak_topic_allocations"], topics, context.get("placement_step_minutes", 1))
    amounts = defaultdict(int)
    for row in revised:
        if row.schedule_id not in context["protected_schedule_ids"]:
            amounts[row.topic] += duration(row)
    if any(declarations[t]["minutes"] != amounts[t] for t in topics):
        raise ValueError("weak_topic_allocations minutes must match the actual future allocation exactly")
    count = len(topics)
    extra = sum(amounts[t] - topics[t]["revisable_minutes"] for t in topics)
    if extra > 0:
        decision = effective_weak_minimums(context, proposal, topics, declarations)
        minimums = decision["minimums"]
        maximum = (3*extra + 2*count-1) // (2*count) if count >= 2 else extra
        bad = [f"{t}: original={topics[t]['revisable_minutes']}, proposed={amounts[t]}, gain={amounts[t]-topics[t]['revisable_minutes']}"
               for t in topics if not minimums[t] <= amounts[t] - topics[t]["revisable_minutes"] <= max(minimums[t], maximum)]
        if bad:
            raise ValueError(f"spread weak-topic additions: E={extra}, N={count}, minimums={minimums}, maximum=max(minimum,{maximum}), fallback={decision['fallback']}; " + "; ".join(bad))
        for topic, minimum in minimums.items():
            rows = sorted((r for r in revised if r.topic == topic and r.schedule_id not in context["protected_schedule_ids"]), key=lambda r: r.start_datetime)
            previous, run, longest = None, 0, 0
            for row in rows:
                run = run + duration(row) if previous == row.start_datetime else duration(row)
                longest = max(longest, run)
                previous = row.end_datetime
            if longest < minimum:
                raise ValueError(f"{topic}: actual allocation needs one continuous review of at least {minimum} minutes; this is an invalid proposal, not physical impossibility")
        return decision | {"extra_minutes": extra}
    return {"minimums": {}, "fallback": False, "extra_minutes": extra, "reason": "no net extra weak-topic time"}


def declared_reviews(reviews, topics, step=1):
    if not isinstance(reviews, list) or len(reviews) != len(topics):
        raise ValueError("declare exactly one review_sessions entry for every review-only topic")
    seen = {}
    for review in reviews:
        if (not isinstance(review, dict) or set(review) != {"topic", "minutes", "reason"}
                or not isinstance(review["topic"], str) or review["topic"] not in topics or review["topic"] in seen
                or type(review["minutes"]) is not int or review["minutes"] <= 0
                or not isinstance(review["reason"], str) or not review["reason"].strip() or len(review["reason"]) > 2000):
            raise ValueError("reviews need a unique review-only topic, positive whole minutes and an explanatory reason")
        if _off_grid(step, review["minutes"]):
            raise ValueError(f"{review['topic']}: review minutes must be a multiple of {step}")
        topic, amount = review["topic"], max(review["minutes"], 15)
        seen[topic] = amount
        original = topics[topic]["revisable_minutes"]
        if original > 15 and amount >= original:
            raise ValueError(f"{topic}: one review must reduce the original {original} remaining minutes")
    return seen


def validate_reviews(context, reviews, topics, revised):
    for topic, amount in declared_reviews(reviews, topics, context.get("placement_step_minutes", 1)).items():
        rows = sorted((r for r in revised if r.topic == topic and r.schedule_id not in context["protected_schedule_ids"]), key=lambda r: r.start_datetime)
        if (not rows or sum(duration(r) for r in rows) != amount
                or any(a.end_datetime != b.start_datetime for a, b in zip(rows, rows[1:]))):
            raise ValueError(f"{topic}: allocate exactly one continuous review of the declared {amount} minutes")


def materialize_budgets(context, proposal):
    names = [t["topic"] for t in context["topics"]]
    budgets = proposal.get("topic_minutes")
    if (not isinstance(budgets, dict) or set(budgets) != set(names)
            or any(type(n) is not int or n < 0 for n in budgets.values())
            or sum(budgets.values()) > context["total_remaining_minutes"]
            or (context.get("time_preservation_mode") != "allow_reduction" and sum(budgets.values()) != context["total_remaining_minutes"])):
        rule = "not exceed" if context.get("time_preservation_mode") == "allow_reduction" else "equal"
        raise ValueError(f"topic_minutes must cover exact topic IDs once, use nonnegative whole minutes and {rule} {context['total_remaining_minutes']}; check topic spellings and arithmetic")
    step = context.get("placement_step_minutes", 1)
    if _off_grid(step, *budgets.values()):
        raise ValueError(f"topic_minutes must be multiples of {step}: new study rows start and end on {step}-minute marks")
    high = {t["topic"]: t for t in context["topics"] if t["review_only_reasons"]}
    reviews = declared_reviews(proposal.get("review_sessions", []), high, step)
    if any(budgets[t] != n for t, n in reviews.items()):
        raise ValueError("high-score topic budgets must equal their declared review duration (minimum 15)")
    weak = {t["topic"]: t for t in context["topics"] if t["new_score_percent"] < context["high_score_threshold_percent"]}
    minimums = {}
    if weak:
        omitted = [t for t in weak if budgets[t] <= 0]
        if omitted:
            raise ValueError(f"low-scoring topics {omitted} have ZERO future minutes. Original remainder 0 does NOT mean prohibited or completed. Assign EACH a valid session (normally >=15 minutes), taking minutes from other topics; do not increase the total. Include positive weak_topic_allocations and review_minutes for ALL weak topics.")
        declarations = weak_declarations(proposal.get("weak_topic_allocations"), weak, step)
        if any(budgets[t] != declarations[t]["minutes"] for t in weak):
            raise ValueError("weak declarations must equal topic_minutes")
        if sum(budgets[t]-weak[t]["revisable_minutes"] for t in weak) > 0:
            minimums = effective_weak_minimums(context, proposal, weak, declarations)["minimums"]
    allocations = place(context["revisable_intervals"], names, [budgets[t] for t in names], [budgets[t] for t in names],
                        single=reviews, review_runs=minimums, allow_unused=context.get("time_preservation_mode") == "allow_reduction",
                        step=step)
    if allocations is None:
        raise ValueError("chosen exact budgets cannot be placed in existing intervals with 15-minute pieces; revise budgets; this does not itself authorize a shorter review minimum")
    result = dict(proposal)
    del result["topic_minutes"]
    result["allocations"] = allocations
    return result


def reduction_context(context):
    if context.get("score_group") not in ("all_high", "all_low"):
        raise ValueError("time reduction exception is only available for homogeneous scores")
    return context | {"time_preservation_mode": "allow_reduction"}


def decode_topic_ids(proposal, names):
    """Decode explicit wire IDs, retaining exact-name compatibility for older captures.

    Never guess aliases, repair arithmetic or change any agent-chosen budget.
    """
    proposal = copy.deepcopy(proposal)
    mapping = {f"t{i+1}": name for i, name in enumerate(names)}
    def topic(value):
        if not isinstance(value, str):
            raise ValueError("topic must be an explicit string ID")
        if value in mapping:
            return mapping[value]
        if value in names:
            return value
        raise ValueError(f"unknown topic ID {value!r}; use {mapping}")
    budgets = proposal.get("topic_minutes")
    if isinstance(budgets, list):
        decoded = {}
        for item in budgets:
            if not isinstance(item, dict) or set(item) != {"topic", "minutes"}:
                raise ValueError("topic_minutes entries need exactly topic and minutes")
            name = topic(item["topic"])
            if name in decoded:
                raise ValueError(f"duplicate topic budget: {name}")
            decoded[name] = item["minutes"]
        proposal["topic_minutes"] = decoded
    elif isinstance(budgets, dict):
        decoded = {}
        for key, value in budgets.items():
            name = topic(key)
            if name in decoded:
                raise ValueError(f"duplicate topic budget: {name}")
            decoded[name] = value
        proposal["topic_minutes"] = decoded
    for key in ("review_sessions", "weak_topic_allocations"):
        if not isinstance(proposal.get(key, []), list):
            raise ValueError(f"{key} must be a list")
        for item in proposal.get(key, []):
            if not isinstance(item, dict):
                raise ValueError(f"{key} entries must be objects")
            item["topic"] = topic(item.get("topic"))
    if not isinstance(proposal.get("allocations", []), list):
        raise ValueError("allocations must be a list")
    for interval in proposal.get("allocations", []):
        if not isinstance(interval, dict) or not isinstance(interval.get("pieces", []), list):
            raise ValueError("intervals need a list of pieces")
        for piece in interval.get("pieces", []):
            if not isinstance(piece, dict):
                raise ValueError("pieces must be objects")
            piece["topic"] = topic(piece.get("topic"))
    return proposal


def proposed_total(proposal):
    if isinstance(proposal.get("topic_minutes"), dict):
        amounts = list(proposal["topic_minutes"].values())
    elif isinstance(proposal.get("allocations"), list):
        amounts = []
        for row in proposal["allocations"]:
            if not isinstance(row, dict) or not isinstance(row.get("pieces"), list):
                return None
            amounts.extend(p.get("minutes") if isinstance(p, dict) else None for p in row["pieces"])
    else:
        return None
    return sum(amounts) if all(type(n) is int and n >= 0 for n in amounts) else None


def time_adjustment(context, revised):
    before = context["total_remaining_minutes"]
    after = sum(duration(r) for r in revised if r.schedule_id not in context["protected_schedule_ids"])
    if after == before:
        return None
    if after > before or context.get("score_group") not in ("all_high", "all_low"):
        raise ValueError("unauthorized reassessment total-time change")
    return {"mode": "homogeneous_reduction", "score_group": context["score_group"],
            "before_minutes": before, "after_minutes": after,
            "threshold_percent": context["high_score_threshold_percent"],
            "reason": "exact_conservation_conflicts_with_homogeneous_proposal"}


class ReassessmentAgent:
    def __init__(self):
        self.api_request_count = 0
        self.usage_records = []
        self.model = None
        self.validation_errors = []

    def run(self, context):
        active = reduction_context(context) if context.get("time_exception_required") else context
        names = [t["topic"] for t in context["topics"]]
        topic_ids = {name: f"t{i+1}" for i, name in enumerate(names)}
        # Keep the full context for placement, validation and preview signatures only.
        model_context = {key: active[key] for key in (
            "total_remaining_minutes", "revisable_schedule_ids", "required_topic_names",
            "weak_addition_policy", "certification_passing_score", "high_score_threshold_percent",
            "score_group", "time_preservation_mode", "placement_step_minutes",
        )}
        model_context["topics"] = [topic | {"topic_id": topic_ids[topic["topic"]]} for topic in active["topics"]]
        model_context["revisable_intervals"] = [
            {key: interval[key] for key in ("schedule_id", "topic", "minutes")}
            for interval in active["revisable_intervals"]
        ]
        history = [{"role": "user", "content": json.dumps(model_context, ensure_ascii=False)}]
        seen, trace = set(), []
        key = load_api_key()
        self.model = load_model()
        tool = copy.deepcopy(TOOL)
        item = tool["parameters"]["properties"]["allocations"]["items"]["properties"]
        item["schedule_id"]["enum"] = context["revisable_schedule_ids"]
        item["pieces"]["items"]["properties"]["topic"]["enum"] = list(topic_ids.values())
        review_topics = [t["topic"] for t in context["topics"] if t["review_only_reasons"]]
        if review_topics:
            tool["parameters"]["required"].append("review_sessions")
            tool["parameters"]["properties"]["review_sessions"] = {"type": "array", "items": {
                "type": "object", "required": ["topic", "minutes", "reason"], "additionalProperties": False,
                "properties": {"topic": {"type": "string", "enum": [topic_ids[t] for t in review_topics]}, "minutes": {"type": "integer", "minimum": 1},
                               "reason": {"type": "string"}}}}
        weak_topics = [t["topic"] for t in context["topics"] if t["new_score_percent"] < context["high_score_threshold_percent"]]
        if weak_topics:
            tool["parameters"]["required"].append("weak_topic_allocations")
            tool["parameters"]["properties"]["weak_topic_allocations"] = {"type": "array", "items": {
                "type": "object", "required": ["topic", "minutes", "review_minutes", "reason"], "additionalProperties": False,
                "properties": {"topic": {"type": "string", "enum": [topic_ids[t] for t in weak_topics]}, "minutes": {"type": "integer", "minimum": 1},
                               "review_minutes": {"type": "integer", "minimum": 1},
                               "reason": {"type": "string"}}}}
        budget_tool = copy.deepcopy(tool)
        budget_tool["name"] = "propose_topic_budgets"
        budget_tool["description"] = "Choose all topic budgets; backend places them exactly without choosing their amounts. Preferred."
        params = budget_tool["parameters"]
        params["required"] = [k if k != "allocations" else "topic_minutes" for k in params["required"]]
        del params["properties"]["allocations"]
        params["properties"]["topic_minutes"] = {"type": "array", "items": {
            "type": "object", "additionalProperties": False, "required": ["topic", "minutes"],
            "properties": {"topic": {"type": "string", "enum": list(topic_ids.values())},
                           "minutes": {"type": "integer", "minimum": 0}}}}
        tools = [budget_tool, tool]
        for _ in range(4):
            self.api_request_count += 1
            response = create_response(key, instructions=SYSTEM_PROMPT, input_items=history, tools=tools,
                                       reasoning_effort="low", max_output_tokens=16384, model=self.model)
            self.usage_records.append(usage_record(response))
            output, calls, _ = parse_reply(response)
            history.extend(output)
            if not calls:
                raise RuntimeError("Reassessment agent did not propose an allocation")
            for call in calls:
                call_id, name, proposal = decode_call(call, [t["name"] for t in tools], seen)
                try:
                    proposal = decode_topic_ids(proposal, names)
                    allocation = materialize_budgets(active, proposal) if name == "propose_topic_budgets" else proposal
                    info = {}
                    rows = validate_proposal(active, allocation, validation_info=info)
                except ValueError as error:
                    self.validation_errors.append(str(error))
                    total = proposed_total(proposal)
                    if (context.get("score_group") in ("all_high", "all_low") and total is not None
                            and 0 <= total < context["total_remaining_minutes"] and active is context):
                        try:
                            relaxed = reduction_context(context)
                            allocation = materialize_budgets(relaxed, proposal) if name == "propose_topic_budgets" else proposal
                            info = {}
                            rows = validate_proposal(relaxed, allocation, validation_info=info)
                            active = relaxed
                        except ValueError as reduction_error:
                            history.append(function_output(call_id, {"error": str(error), "reduction_exception_error": str(reduction_error),
                                "hint": "A smaller total is allowed for these homogeneous scores if all other rules pass. Fix the specific error; do not pad the total."}))
                            continue
                    else:
                        history.append(function_output(call_id, {"error": str(error)}))
                        continue
                info["time_adjustment"] = time_adjustment(context, rows)
                trace.append({"tool": name, "arguments": proposal, "validated_allocation": allocation, "validation": info})
                return rows, proposal["rationale"], trace
        raise RuntimeError("Reassessment agent exhausted its proposal validation attempts: " + "; ".join(self.validation_errors))
