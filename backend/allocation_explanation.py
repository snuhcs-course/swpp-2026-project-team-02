"""User-facing allocation evidence computed from accepted schedules, never model prose.

All minute totals cover the complete study schedule (including protected history),
matching the Android allocation-comparison screen. This module makes no model call.
"""
from collections import defaultdict
from datetime import datetime
from math import isfinite

from schedule_adjuster.schedule_logic import classify_schedule_id

WIRE = "%Y/%m/%d/%H/%M"
SCOPE_NOTE = "과거 기록과 유지되는 완료 일정을 포함한 전체 학습 일정의 배정 시간을 비교해요."


def wire_rows(entries):
    return [{"schedule_id": row.schedule_id, "topic": row.topic,
             "start_date": row.start_datetime.strftime(WIRE), "end_date": row.end_datetime.strftime(WIRE)}
            for row in entries]


def topic_minutes(rows):
    totals = defaultdict(int)
    for row in rows:
        if classify_schedule_id(row["schedule_id"]) != "study":
            continue
        duration = (datetime.strptime(row["end_date"], WIRE) - datetime.strptime(row["start_date"], WIRE)).total_seconds()
        if duration <= 0 or duration % 60:
            raise ValueError("allocation evidence requires positive whole-minute study rows")
        totals[row["topic"]] += int(duration // 60)
    return dict(totals)


def _score(value):
    return round(float(value), 2) if isinstance(value, (int, float)) and not isinstance(value, bool) and isfinite(value) and 0 <= value <= 100 else None


def allocation_explanation(before, after, kind, *, scores=None, weighted=False, context=None,
                           sources=(), constraints=()):
    """Explain only verified inputs and deltas, retaining disappeared/zero-allocation topics.

    `sources` are the accepted (ScheduleEntry, remaining minutes) pairs, not a
    guessed completion rate. Reported/credited minutes exist only in reassessment context.
    """
    old, new = topic_minutes(before), topic_minutes(after)
    scores = scores or {}
    evidence = {item["topic"]: item for item in (context or {}).get("topics", [])}
    remaining, selected = defaultdict(int), defaultdict(int)
    for row, minutes in sources:
        remaining[row.topic] += minutes
        selected[row.topic] += int((row.end_datetime - row.start_datetime).total_seconds() // 60)
    protected = defaultdict(int)
    keep = set((context or {}).get("protected_schedule_ids", []))
    for row in before:
        if row["schedule_id"] in keep and classify_schedule_id(row["schedule_id"]) == "study":
            protected[row["topic"]] += int((datetime.strptime(row["end_date"], WIRE) - datetime.strptime(row["start_date"], WIRE)).total_seconds() // 60)
    topics = []
    for topic in sorted(set(old) | set(new) | set(scores) | set(evidence)):
        previous, planned = old.get(topic, 0), new.get(topic, 0)
        delta = planned - previous
        info = evidence.get(topic, {})
        score = _score(info.get("new_score_percent", scores.get(topic)))
        reasons = []
        if kind == "generation":
            if weighted and score is not None:
                reasons.append(f"진단 정답률 {score:g}%를 기준으로 취약도 가중치 {2 - score / 100:g}를 적용했어요. 주제별 최소 분량을 확보한 뒤 낮은 점수의 주제에 더 배분하는 규칙이에요.")
            elif score is not None:
                reasons.append(f"진단 정답률 {score:g}%와 사용 가능한 공부 시간을 입력으로 사용했어요.")
            else:
                reasons.append("확인된 주제별 진단 점수가 없어 점수에 따른 배분 이유는 제공하지 않아요.")
            reasons.append(f"실제로 배치된 이 주제의 일정 합계는 {planned}분이에요.")
        elif kind == "reassessment":
            if score is not None:
                reasons.append(f"새 진단 정답률 {score:g}%를 배분 입력으로 사용했어요.")
            threshold = (context or {}).get("high_score_threshold_percent")
            if score is not None and threshold is not None and score < threshold:
                reasons.append(f"진단 정답률이 취약 기준 {threshold:g}% 미만이어서 남은 공부에 반드시 포함되는 주제예요.")
            if info.get("review_only_reasons"):
                reasons.append("진단 점수는 높지만 남은 학습 비중이나 실제 학습 기록이 복습 조건에 해당해 복습 대상으로 포함했어요.")
            if info.get("has_study_reports"):
                reasons.append(f"기록된 실제 학습 {info['actual_study_minutes']}분과 완료로 인정된 계획 분량 {info['completed_planned_minutes']}분을 고려했어요.")
            if "unmet_planned_minutes" in info:
                reasons.append(f"계획 대비 아직 채우지 못한 학습량 {info['unmet_planned_minutes']}분을 입력으로 사용했어요. 이 값이 새 배정 시간과 같아야 하는 것은 아니에요.")
            if protected[topic]:
                reasons.append(f"이미 시작했거나 결과를 기록해 보호되는 일정 {protected[topic]}분은 유지했어요.")
            if delta > 0:
                reasons.append(f"진단·학습 기록을 반영한 검증된 제안에서 다른 주제와의 배분을 조정해 이 주제의 배정이 {delta}분 늘었어요.")
            elif delta < 0:
                reasons.append(f"진단·학습 기록을 반영한 검증된 제안에서 이 주제의 배정이 {-delta}분 줄었어요.")
            else:
                reasons.append("새 진단을 반영해도 이 주제의 전체 배정 시간은 같아요.")
        else:
            if topic in remaining:
                reasons.append(f"선택한 기존 일정 {selected[topic]}분 중 요청한 남은 학습량 {remaining[topic]}분을 다시 배치했어요.")
            if delta == 0:
                reasons.append("이 주제의 배정 분량은 유지하고, 변경 조건에 맞는 날짜와 시간에 배치했어요.")
            elif topic in remaining and delta == remaining[topic] - selected[topic]:
                reasons.append(f"선택한 기존 분량을 남은 학습량으로 대체한 결과 전체 배정이 {abs(delta)}분 {'늘었어요' if delta > 0 else '줄었어요'}.")
            else:
                reasons.append(f"검증된 일정 추가·삭제·대체 결과로 전체 배정이 {abs(delta)}분 {'늘었어요' if delta > 0 else '줄었어요'}.")
        topics.append({"topic": topic, "before_minutes": None if kind == "generation" else previous,
                       "after_minutes": planned, "delta_minutes": None if kind == "generation" else delta,
                       "diagnostic_percent": score,
                       "completed_minutes": info.get("completed_planned_minutes") if info.get("has_study_reports") else None,
                       "remaining_minutes": info.get("unmet_planned_minutes") if info else remaining.get(topic),
                       "reasons": reasons})
    return {"version": 1, "kind": kind, "reason_source": "verified_rules", "scope": "all_study_schedules",
            "scope_note": SCOPE_NOTE if kind != "generation" else "새로 생성한 학습 일정의 배정 시간이에요.",
            "before_total_minutes": None if kind == "generation" else sum(old.values()),
            "after_total_minutes": sum(new.values()), "topics": topics, "constraints": list(constraints)}
