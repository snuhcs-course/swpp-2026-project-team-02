"""웹 API payload와 기존 일정 도메인 계층 사이의 변환 서비스입니다."""
from __future__ import annotations

import csv
import io
import os
from dataclasses import replace
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any

from allocation_explanation import allocation_explanation, wire_rows
from license_planner.agent import PlanningAgent
from license_planner.csv_io import parse_busy_csv, parse_datetime, render_schedule_csv
from license_planner.models import PlanRequest
from license_planner.tools import check_initial_capacity
from assessment_service import get_public_questions, parse_assessment_results, partition_assessment, reassessment_topic_results
from license_planner.user_availability import (
    load_personal_availability, save_personal_availability,
)
from schedule_adjuster.agent import AdjustmentAgent
from schedule_adjuster.csv_io import parse_schedule_rows, render_schedule_csv as render_adjusted_csv
from schedule_adjuster.models import AdjustmentRequest, ScheduleEntry
from schedule_adjuster.availability import load_personal_availability as load_adjuster_availability
from schedule_adjuster.remaining_study import (
    SPLIT_PIECE_MINUTES, RemainingSession, place_remaining_sessions, preview_remaining_placements,
    validate_remaining_destinations,
)
from schedule_adjuster.reassessment import ReassessmentPreviewExpired
from schedule_adjuster.reassessment_agent import ReassessmentAgent, build_context, time_adjustment
from schedule_adjuster import reassessment_preview
from schedule_adjuster.schedule_logic import (
    CandidateChange, ManualMoveError, classify_schedule_id, move_study_entry, place_study_entry_manually,
    remove_external_entry, validate_final_candidate,
)
from schedule_adjuster.study_sessions import (MIN_STUDY_SESSION_MINUTES, keeps_study_sessions,
                                              shortened_study_sessions, study_sessions)
from study_availability import (
    EMPTY_WEEK, AvailabilityContext, context_payload, make_context, parse_availability_payload,
    parse_overrides,
)
from study_plan_store import (
    CONFLICT_MESSAGE, EXAM_DATE_FORMAT, PLAN_PREFIX, PlanConflictError, PlanSnapshot, StudyPlanStore,
    metadata_record, plan_fields, plan_revision,
)


BACKEND_ROOT = Path(__file__).resolve().parent
STUDY_PLAN_OUTPUT_DIR = Path(os.getenv("APP_STUDY_PLAN_DIR",
                                       BACKEND_ROOT / "license_planner" / "output"))
MISSING_STORED_EXAM_DATE = ("This saved plan has no stored exam date. "
                            "Create a new plan before adjusting study sessions.")
# The project's wire timestamps are Korea-local; Korea has no daylight saving time.
KOREA_TIMEZONE = timezone(timedelta(hours=9), "Asia/Seoul")
ADJUSTMENT_MODES = ("automatic", "manual", "remaining", "reassessment", "batch", "remaining_preview", "automatic_preview")
BATCH_FIELDS = {"mode", "schedule_csv_file", "base_revision", "moves", "additions", "deletions", "remaining",
                "exam_date", "weekly_availability", "availability_overrides", "keep_after_exam_ids",
                "busy_intervals", "preparation_start", "confirm_shortened_sessions"}
PREVIEW_FIELDS = {"mode", "schedule_csv_file", "base_revision", "sources", "replan_from", "first_new_study_id",
                  "exam_date", "weekly_availability", "availability_overrides", "busy_intervals",
                  "preparation_start"}
AUTOMATIC_PREVIEW_FIELDS = {"mode", "schedule_csv_file", "base_revision", "schedule_id", "busy_intervals"}
CONSENT_KEYS = {"confirm_outside_availability", "confirm_external_overlap"}
MISSING_BATCH_CONTEXT = ("This saved plan has no stored preparation period and study times. "
                         "Create a new plan before editing its sessions.")
EXAM_AFTER_TODAY = "exam_date: must be after today's date in Korea"
REMAINING_FIELDS = ("schedule_csv_file", "schedules", "weekly_availability", "availability_overrides",
                    "preparation_start", "exam_date", "replan_from", "remaining_sessions")
SINGLE_TARGET_FIELDS = ("schedule_id", "new_start_date", "confirm_outside_availability")
REMAINING_SESSION_KEYS = {"schedule_id", "remaining_minutes", "replacement_schedule_id"}
MISSING_STORED_CONTEXT = ("This saved plan has no stored preparation period and study times. "
                          "Create a new plan before re-planning remaining sessions.")
# Level 2 was the only supported certification before sidecars retained the ID.
LEGACY_PLAN_CERTIFICATION_ID = "computer_specialist_level_2"


def current_korea_minute() -> datetime:
    """Current Asia/Seoul wall-clock time truncated to the minute (naive, like wire timestamps)."""
    return datetime.now(KOREA_TIMEZONE).replace(tzinfo=None, second=0, microsecond=0)


def owner_plan_store(token: str) -> StudyPlanStore:
    """The plans one device token owns under the configured plan root."""
    return StudyPlanStore.for_owner(STUDY_PLAN_OUTPUT_DIR, token)


def _save_study_plan_csv(content: str, request: PlanRequest, store: StudyPlanStore) -> tuple[str, str]:
    identifier = store.create(
        content, request.exam_date, preparation_start=request.preparation_start,
        availability=request.weekly_availability, certification_id=request.certification_id)
    metadata = metadata_record(request.exam_date, request.preparation_start,
                               request.weekly_availability, request.certification_id)
    # A later read can see an intervening edit. Bind the revision to these generated bytes.
    return identifier, plan_revision(content.encode("utf-8"), metadata.encode("utf-8"))


def read_study_plan_csv(filename: str, store: StudyPlanStore) -> tuple[str, str]:
    return store.download(filename)


def delete_study_plan(filename: str, store: StudyPlanStore) -> None:
    store.delete(PLAN_PREFIX + filename)


def list_study_plans(schedule_csv_file: str | None, store: StudyPlanStore) -> dict[str, Any]:
    return {"plans": store.list_plans(schedule_csv_file)}


def _datetime(value: Any, field: str) -> datetime:
    """입력 값: API 날짜 문자열과 필드명
    출력 값: 검증된 datetime 객체
    기능: 일정 날짜를 내부 날짜 객체로 변환하고 오류에 필드명을 덧붙입니다.
    """
    if not isinstance(value, str):
        raise ValueError(f"{field} must use YYYY/MM/DD/HH/MM format")
    try:
        return parse_datetime(value)
    except ValueError as error:
        raise ValueError(f"{field}: {error}") from error


def _busy_csv(rows: list[dict[str, Any]]) -> str:
    """입력 값: 외부 일정 객체 목록
    출력 값: 기존 License Planner CSV 파서가 읽을 수 있는 문자열
    기능: API 일정 배열을 일정 CSV 형식으로 변환합니다.
    """
    output = io.StringIO(newline="")
    writer = csv.writer(output, lineterminator="\n")
    writer.writerow(("schedule_id", "start_date", "end_date", "topic"))
    for row in rows:
        if not isinstance(row, dict):
            raise ValueError("each busy_schedules item must be an object")
        writer.writerow((row.get("schedule_id", ""), row.get("start_date", ""),
                         row.get("end_date", ""), row.get("topic", "")))
    return output.getvalue()


def select_availability_context(payload: dict[str, Any], load_inherited) -> AvailabilityContext | None:
    """Choose the availability context one generation/adjustment request uses.

    An explicit non-null ``weekly_availability`` replaces both the inherited
    base and its week overrides.  Otherwise the inherited context (a plan's
    retained snapshot or the shared profile, from ``load_inherited``) is used.
    A supplied ``availability_overrides`` map replaces the selected override
    map; ``null`` is invalid.  Nothing is saved.
    """
    if "availability_overrides" in payload and payload["availability_overrides"] is None:
        raise ValueError("availability_overrides must be an object; omit it to keep inherited weeks")
    if payload.get("weekly_availability") is not None:
        base, nested = parse_availability_payload(payload["weekly_availability"])
        overrides = nested or ()
    else:
        inherited = load_inherited()
        if inherited is None and "availability_overrides" not in payload:
            return None
        base = inherited.base if inherited is not None else EMPTY_WEEK
        overrides = inherited.overrides if inherited is not None else ()
    if "availability_overrides" in payload:
        overrides = parse_overrides(payload["availability_overrides"])
    return make_context(base, overrides)


def _no_shared_profile() -> None:
    """The inherited context when the shared availability profile is disabled: none, without file access."""
    return None


def build_plan_request(payload: dict[str, Any], *, require_assessment: bool = False,
                       shared_availability: bool = True) -> PlanRequest:
    """입력 값: 학습 계획 API 요청 JSON 객체
    출력 값: 검증된 PlanRequest
    기능: JSON 요청 필드를 내부 계획 요청 객체로 변환합니다.
    공용 프로필을 끄면 요청에 담긴 가능 시간만 쓰고 프로필 파일을 읽지 않습니다.
    """
    if not isinstance(payload, dict):
        raise ValueError("request body must be a JSON object")
    scored_fields = {"problem_results", "problem_results_csv"} & payload.keys()
    assessment_fields = {"assessment_answers", "assessment_results"} & payload.keys()
    if "assessment_answers" in payload:
        raise ValueError("assessment_answers is no longer supported; submit the locally-scored assessment_results JSON")
    if len(assessment_fields) > 1:
        raise ValueError("provide assessment_results only")
    if scored_fields:
        raise ValueError("CSV/scored problem inputs are no longer supported; submit assessment_results JSON")
    assessment_items = ()
    if "assessment_results" in payload:
        certification_id = str(payload.get("certification_id", "computer_specialist_level_2"))
        submitted = parse_assessment_results(certification_id, payload["assessment_results"])
        # Results matching reviewed records keep their stored topics; only the rest need classification.
        problem_results, assessment_items = partition_assessment(certification_id, submitted)
    else:
        if require_assessment:
            raise ValueError("assessment_results is required")
        problem_results = ()
    busy = payload.get("busy_schedules") or []
    if not isinstance(busy, list):
        raise ValueError("busy_schedules must be an array or null")
    availability = select_availability_context(
        payload, load_personal_availability if shared_availability else _no_shared_profile)
    if availability is None or not availability.has_windows():
        raise ValueError(
            "weekly_availability is required. Enter at least one weekday and available time window."
        )
    if payload.get("preparation_start") is None:
        raise ValueError("preparation_start is required")
    if payload.get("exam_date") is None:
        raise ValueError("exam_date is required")
    preparation_start = _datetime(payload["preparation_start"], "preparation_start")
    exam_date = _datetime(payload["exam_date"], "exam_date")
    if preparation_start >= exam_date:
        raise ValueError("preparation_start must be before exam_date")
    return PlanRequest(
        self_assessment=payload.get("self_assessment"),
        problem_results=problem_results,
        preparation_start=preparation_start,
        exam_date=exam_date,
        assessment_items=assessment_items,
        busy_periods=parse_busy_csv(_busy_csv(busy)),
        certification_id=payload.get("certification_id", "computer_specialist_level_2"),
        study_days_per_week=payload.get("study_days_per_week", 5),
        weekly_availability=availability,
    )


def create_study_plan(payload: dict[str, Any], store: StudyPlanStore | None = None, *,
                      shared_availability: bool = True, now: datetime | None = None) -> dict[str, Any]:
    """입력 값: 학습 계획 API 요청 JSON 객체와 저장할 계획 저장소
    출력 값: 생성 CSV와 일정 행을 포함한 JSON 객체
    기능: JSON 요청을 검증하고 계획 Agent로 계획을 만듭니다.
    HTTP 요청은 기기 소유자 저장소를 넘기며, 생략하면 로컬 CLI용 기본 출력 폴더에 저장합니다.
    """
    request = build_plan_request(payload, require_assessment=True, shared_availability=shared_availability)
    if now is not None and request.preparation_start < now < request.exam_date:
        # 이미 지난 시간에는 공부를 배치하지 않습니다.
        request = replace(request, earliest_start=now + timedelta(minutes=1))
    if store is not None:
        store.check_owner_directory()  # 모델 호출 전에 잘못된 소유자 저장소를 거절합니다.
    check_initial_capacity(request)  # 모델 설정이나 호출 없이 0분 가용 시간을 거절합니다.
    tools, summary = PlanningAgent().run(request)
    if tools.schedule is None:
        raise RuntimeError("Agent did not generate a schedule")
    csv_text = render_schedule_csv(request.busy_periods, tools.schedule)
    target = store if store is not None else StudyPlanStore(STUDY_PLAN_OUTPUT_DIR)
    statistics = getattr(tools, "topic_statistics", ())
    explanation = allocation_explanation([], _csv_rows(csv_text), "generation",
        scores={item.topic: item.score_percent for item in statistics}, weighted=bool(statistics),
        constraints=["준비 기간과 시험일, 공부 가능 시간 및 제공된 바쁜 시간을 반영했어요."])
    csv_file, revision = _save_study_plan_csv(csv_text, request, target)
    return {"schedules": _csv_rows(csv_text), "schedule_csv": csv_text,
            "schedule_csv_file": csv_file,
            "schedule_csv_url": f"/api/v1/study-plans/{Path(csv_file).name}",
            "revision": revision,
            "agent_summary": summary, "allocation_explanation": explanation, "tool_calls": tools.trace.calls,
            "availability_snapshot": context_payload(request.weekly_availability, include_end=True)}


def _csv_rows(content: str) -> list[dict[str, str]]:
    """입력 값: 일정 CSV 문자열
    출력 값: 일정 행 객체 목록
    기능: 헤더 포함 CSV를 웹 응답용 객체 목록으로 바꿉니다.
    """
    return list(csv.DictReader(io.StringIO(content)))


def _adjustment_deadline(payload: dict[str, Any], snapshot: PlanSnapshot | None) -> datetime:
    """Return the exam deadline a study move must finish by.

    A saved plan's stored deadline is authoritative: a client may omit
    ``exam_date`` or repeat the stored value, but cannot replace it.  Saved
    plans created before deadlines were stored must be recreated.
    """
    if snapshot is None:
        if payload.get("exam_date") is None:
            raise ValueError("exam_date is required when rescheduling a study entry")
        return _datetime(payload["exam_date"], "exam_date")
    if snapshot.exam_date is None:
        raise ValueError(MISSING_STORED_EXAM_DATE)
    if "exam_date" in payload and _datetime(payload["exam_date"], "exam_date") != snapshot.exam_date:
        raise ValueError("exam_date: must match the selected plan's stored exam date")
    return snapshot.exam_date


def _adjustment_availability(payload: dict[str, Any], snapshot: PlanSnapshot | None,
                             shared_availability: bool) -> AvailabilityContext | None:
    """Select the context one adjustment uses without saving it.

    Explicit request context wins; otherwise the selected plan's retained
    context precedes the shared profile, which is never read when disabled.
    Explicit null or wholly empty supplied context is rejected instead of
    falling back.
    """
    if "weekly_availability" in payload and payload["weekly_availability"] is None:
        raise ValueError("weekly_availability must contain at least one study window")
    retained = snapshot.availability if snapshot is not None else None
    fallback = load_adjuster_availability if shared_availability else _no_shared_profile
    availability = select_availability_context(
        payload, lambda: retained if retained is not None else fallback())
    supplied = "weekly_availability" in payload or "availability_overrides" in payload
    if supplied and (availability is None or not availability.has_windows()):
        raise ValueError("weekly_availability must contain at least one study window")
    return availability


def _adjustment_mode(payload: dict[str, Any]) -> str:
    mode = payload.get("mode", "automatic")
    if mode not in ADJUSTMENT_MODES or not isinstance(mode, str):
        raise ValueError(f"mode must be one of: {', '.join(ADJUSTMENT_MODES)}")
    return mode


def _manual_preparation_start(payload: dict[str, Any], snapshot: PlanSnapshot, exam_date: datetime) -> datetime:
    """A retained preparation start, or a legacy plan's client-supplied lower bound (never stored)."""
    supplied = (_datetime(payload["preparation_start"], "preparation_start")
                if "preparation_start" in payload else None)
    if snapshot.preparation_start is not None:
        if supplied is not None and supplied != snapshot.preparation_start:
            raise ValueError("preparation_start: must match the selected plan's stored preparation start")
        return snapshot.preparation_start
    if supplied is None:
        raise ValueError("preparation_start is required to move a session in a plan without stored context")
    if supplied >= exam_date:
        raise ValueError("preparation_start must be before exam_date")
    return supplied


def _manual_summary(entry: ScheduleEntry) -> str:
    start, end = entry.start_datetime, entry.end_datetime
    next_day = "다음 날 " if end.date() != start.date() else ""
    return (f"선택한 공부 일정을 {start.month}월 {start.day}일 "
            f"{start:%H:%M}–{next_day}{end:%H:%M}로 옮겼어요.")


def _adjust_manually(payload: dict[str, Any], entries: tuple[ScheduleEntry, ...], target: ScheduleEntry,
                     store: StudyPlanStore, snapshot: PlanSnapshot | None,
                     shared_availability: bool) -> dict[str, Any]:
    """Move one study row to the chosen start without any model request."""
    exam_date = _adjustment_deadline(payload, snapshot)
    preparation_start = _manual_preparation_start(payload, snapshot, exam_date)
    availability = _adjustment_availability(payload, snapshot, shared_availability)
    moved = place_study_entry_manually(
        entries, target.schedule_id, _datetime(payload["new_start_date"], "new_start_date"),
        availability=availability, preparation_start=preparation_start, exam_date=exam_date,
        now=current_korea_minute(),
        confirm_outside_availability=payload.get("confirm_outside_availability", False),
        confirm_external_overlap=payload.get("confirm_external_overlap", False))
    csv_text = render_adjusted_csv(moved)
    revision = store.update(snapshot, csv_text)
    result = {"schedules": _csv_rows(csv_text), "schedule_csv": csv_text,
              **plan_fields(snapshot.identifier), "revision": revision,
              "action": "rescheduled_study", "target_schedule_id": target.schedule_id,
              "agent_summary": _manual_summary(next(e for e in moved if e.schedule_id == target.schedule_id)),
              "tool_calls": []}
    if snapshot.availability is not None:
        result["availability_snapshot"] = context_payload(snapshot.availability, include_end=True)
    return result


def _remaining_sessions(value: Any) -> tuple[RemainingSession, ...]:
    """Typed remaining-session instructions; semantic checks happen during placement."""
    if not isinstance(value, list) or not value:
        raise ValueError("remaining_sessions must be a non-empty array")
    sessions = []
    for item in value:
        if not isinstance(item, dict) or set(item) not in (REMAINING_SESSION_KEYS, REMAINING_SESSION_KEYS | {"new_start_date"}):
            raise ValueError("each remaining_sessions item must contain only schedule_id, "
                             "remaining_minutes, replacement_schedule_id and optional new_start_date")
        schedule_id, minutes, replacement = (item["schedule_id"], item["remaining_minutes"],
                                             item["replacement_schedule_id"])
        if not isinstance(schedule_id, str) or not isinstance(replacement, str):
            raise ValueError("remaining_sessions schedule IDs must be strings")
        if type(minutes) is not int:
            raise ValueError("remaining_sessions remaining_minutes must be a whole number")
        start = _datetime(item["new_start_date"], "new_start_date") if "new_start_date" in item else None
        sessions.append(RemainingSession(schedule_id, minutes, replacement, start))
    if any(s.new_start is not None for s in sessions) and any(s.new_start is None for s in sessions):
        raise ValueError("every remaining_sessions item must have new_start_date, or none may have it")
    return tuple(sessions)


def _remaining_summary(placed: list[ScheduleEntry]) -> str:
    minutes = sum(int((e.end_datetime - e.start_datetime).total_seconds() // 60) for e in placed)
    return f"남은 공부 {len(placed)}개, 총 {minutes}분을 다시 배치했어요."


def _adjust_remaining(payload: dict[str, Any], store: StudyPlanStore) -> dict[str, Any]:
    """Place every listed remainder in one selected stored plan without any model request."""
    for field in ("schedule_id", "new_start_date"):
        if field in payload:
            raise ValueError(f"{field} is not used when mode is remaining")
    for field in REMAINING_FIELDS:
        if payload.get(field) is None:
            raise ValueError(f"{field} is required when mode is remaining")
    entries = parse_schedule_rows(payload["schedules"])
    instructions = _remaining_sessions(payload["remaining_sessions"])
    destinations = instructions[0].new_start is not None
    if "confirm_outside_availability" in payload:
        if not destinations:
            raise ValueError("confirm_outside_availability is not used without remaining destinations")
        if not isinstance(payload["confirm_outside_availability"], bool):
            raise ValueError("confirm_outside_availability must be true or false")
    if not isinstance(payload["weekly_availability"], dict):
        raise ValueError("weekly_availability must be a JSON object keyed by weekday")
    supplied = select_availability_context(payload, lambda: None)
    preparation_start = _datetime(payload["preparation_start"], "preparation_start")
    exam_date = _datetime(payload["exam_date"], "exam_date")
    replan_from = _datetime(payload["replan_from"], "replan_from")
    snapshot = store.snapshot(payload["schedule_csv_file"])
    _require_current_rows(entries, snapshot)
    _require_retained_context(snapshot, MISSING_STORED_CONTEXT)
    if exam_date != snapshot.exam_date:
        raise ValueError("exam_date: must match the selected plan's stored exam date")
    if preparation_start != snapshot.preparation_start:
        raise ValueError("preparation_start: must match the selected plan's stored preparation start")
    if supplied != snapshot.availability:
        raise ValueError("weekly_availability and availability_overrides must match the selected plan's "
                         "stored study times")
    placement = validate_remaining_destinations if destinations else place_remaining_sessions
    options = {"confirm_outside_availability": payload.get("confirm_outside_availability", False)} if destinations else {}
    result_entries = placement(
        entries, instructions, availability=snapshot.availability, preparation_start=snapshot.preparation_start,
        exam_date=snapshot.exam_date, replan_from=replan_from, now=current_korea_minute(), **options)
    csv_text = render_adjusted_csv(result_entries)
    by_id = {row.schedule_id: row for row in snapshot.entries}
    explanation = allocation_explanation(wire_rows(snapshot.entries), _csv_rows(csv_text), "remaining_replan",
        sources=[(by_id[item.schedule_id], item.remaining_minutes) for item in instructions],
        constraints=["선택한 일정의 남은 분량을 시험일 전 공부 가능 시간에 다시 배치했어요."])
    revision = store.update(snapshot, csv_text)
    replacements = {instruction.replacement_schedule_id for instruction in instructions}
    placed = [e for e in result_entries if e.schedule_id in replacements]
    return {"schedules": _csv_rows(csv_text), "schedule_csv": csv_text, **plan_fields(snapshot.identifier),
            "revision": revision,
            "availability_snapshot": context_payload(snapshot.availability, include_end=True),
            "action": "replanned_remaining", "agent_summary": _remaining_summary(placed),
            "allocation_explanation": explanation, "tool_calls": []}


def _adjust_reassessment(payload: dict[str, Any], store: StudyPlanStore) -> dict[str, Any]:
    """Agent preview with progress; signed confirmation saves without a second model call."""
    fields = ("schedule_csv_file", "schedules", "weekly_availability", "availability_overrides",
              "preparation_start", "exam_date", "replan_from", "keep_schedule_ids",
              "first_new_study_id", "assessment_results", "commit")
    for field in fields:
        if payload.get(field) is None:
            raise ValueError(f"{field} is required when mode is reassessment")
    for field in (*SINGLE_TARGET_FIELDS, "remaining_sessions"):
        if field in payload:
            raise ValueError(f"{field} is not used when mode is reassessment")
    if type(payload["commit"]) is not bool:
        raise ValueError("commit must be true or false")
    if payload["commit"] != ("previewed_schedules" in payload):
        raise ValueError("previewed_schedules is required when commit is true and not used otherwise")
    if payload["commit"] != ("preview_token" in payload):
        raise ValueError("preview_token is required when commit is true and not used otherwise")
    previewed = parse_schedule_rows(payload["previewed_schedules"]) if payload["commit"] else None
    keep = payload["keep_schedule_ids"]
    if (not isinstance(keep, list) or not all(isinstance(key, str) for key in keep)
            or len(keep) != len(set(keep))):
        raise ValueError("keep_schedule_ids must be an array of distinct study IDs")
    if not isinstance(payload["first_new_study_id"], str):
        raise ValueError("first_new_study_id must be a string")
    if not isinstance(payload["weekly_availability"], dict):
        raise ValueError("weekly_availability must be a JSON object keyed by weekday")
    entries = parse_schedule_rows(payload["schedules"])
    supplied = select_availability_context(payload, lambda: None)
    start = _datetime(payload["preparation_start"], "preparation_start")
    exam = _datetime(payload["exam_date"], "exam_date")
    cutoff = _datetime(payload["replan_from"], "replan_from")
    snapshot = store.snapshot(payload["schedule_csv_file"])
    _require_current_rows(entries, snapshot)
    _require_retained_context(snapshot, MISSING_STORED_CONTEXT)
    if start != snapshot.preparation_start or exam != snapshot.exam_date or supplied != snapshot.availability:
        raise ValueError("preparation_start, exam_date and study times must match the selected plan's stored context")
    if cutoff >= exam:
        raise ValueError("replan_from must be before exam_date")
    certification_id = snapshot.certification_id or LEGACY_PLAN_CERTIFICATION_ID
    results = reassessment_topic_results(certification_id, payload["assessment_results"])
    from license_planner.catalog import get_certification
    passing_score = get_certification(certification_id).passing_score
    def context():
        value = build_context(snapshot.entries, set(keep), results, replan_from=cutoff,
                              now=current_korea_minute(), first_new_study_id=payload["first_new_study_id"],
                              reports=payload.get("study_reports", {}), passing_score=passing_score)
        value.update(certification_id=certification_id, preparation_start=payload["preparation_start"],
                     exam_date=payload["exam_date"], availability=context_payload(snapshot.availability, include_end=True),
                     plan_identifier=snapshot.identifier,
                     plan_metadata_digest=snapshot.metadata_digest.hex() if snapshot.metadata_digest else "")
        assessment = payload["assessment_results"]
        if "attempt_token" in assessment:
            value["issued_attempt_digest"] = reassessment_preview.digest({
                "token": assessment["attempt_token"],
                "answers": sorted((item["problem_id"], item["user_answer"]) for item in assessment["results"]),
            })
        return value
    agent_context = context()
    revision = None
    if previewed is not None:
        # Only an output signed after agent validation can be committed. Never ask
        # the model again on confirmation: another sample could differ.
        rows = _csv_rows(render_adjusted_csv(previewed))
        reassessment_preview.verify(payload["preview_token"], agent_context, rows)
        context()  # Recheck the clock immediately before the optimistic write.
        revised, summary, trace = previewed, "확인한 재평가 계획을 저장했어요.", []
        token = payload["preview_token"]
        csv_text = render_adjusted_csv(revised)
        explanation = allocation_explanation(wire_rows(snapshot.entries), _csv_rows(csv_text), "reassessment",
            context=agent_context, constraints=["이미 시작했거나 기록이 있는 보호 일정은 유지하고 기존 미래 시간대 안에서 조정했어요."])
        revision = store.update(snapshot, csv_text)
    else:
        revised, summary, trace = ReassessmentAgent().run(agent_context)
        # Agent latency may cross the start of a session; do not issue a stale preview.
        context()
        csv_text = render_adjusted_csv(revised)
        explanation = allocation_explanation(wire_rows(snapshot.entries), _csv_rows(csv_text), "reassessment",
            context=agent_context, constraints=["이미 시작했거나 기록이 있는 보호 일정은 유지하고 기존 미래 시간대 안에서 조정했어요."])
        token = reassessment_preview.issue(agent_context, _csv_rows(csv_text))
        # Show only facts we can establish from the input/output. The model's
        # free-form explanation remains in the proposal trace, not product copy.
        actual = sum(topic["actual_study_minutes"] or 0 for topic in agent_context["topics"])
        adjustment = time_adjustment(agent_context, revised)
        time_note = (f"모든 토픽이 {'고득점' if adjustment['score_group'] == 'all_high' else '저득점'}인 경우의 총시간 보존 예외로 "
                     f"남은 공부를 {adjustment['before_minutes']}분에서 {adjustment['after_minutes']}분으로 줄였어요. "
                     "기존 배정 시간대 밖에 새 공부를 추가하지 않았어요.") if adjustment else "기존 시간대와 총학습 시간은 유지돼요."
        summary = (f"학습 기록 {len(agent_context['study_reports'])}건(보고된 실제 학습 {actual}분)과 새 진단 결과를 "
                   f"에이전트에 전달해 남은 {agent_context['total_remaining_minutes']}분의 배분을 제안받았어요. " + time_note)
    adjustment = time_adjustment(agent_context, revised)
    return {**_edited_plan_fields(snapshot, snapshot.exam_date, snapshot.availability, csv_text,
                                 revision if revision is not None else snapshot.revision),
            "action": "reassessed" if payload["commit"] else "reassessment_preview",
            "preview_token": token, "agent_summary": summary, "allocation_explanation": explanation, "tool_calls": trace,
            **({"time_adjustment": adjustment} if adjustment else {})}


def _reject_unknown_fields(payload: dict[str, Any], allowed: set[str], mode: str) -> None:
    for field in sorted(set(payload) - allowed):
        raise ValueError(f"{field} is not used when mode is {mode}")
    for field, value in payload.items():
        if value is None:
            raise ValueError(f"{field} must not be null")


def _object_items(value: Any, field: str, required: set[str], optional: set[str] = frozenset()) -> list[dict]:
    if not isinstance(value, list):
        raise ValueError(f"{field} must be an array")
    for item in value:
        if not isinstance(item, dict) or not required <= item.keys() or not item.keys() <= required | optional:
            names = ", ".join(sorted(required)) + (f" and optional {', '.join(sorted(optional))}" if optional else "")
            raise ValueError(f"each {field} item must contain {names}")
        if any(item[key] is None for key in item):
            raise ValueError(f"{field} items must not contain null")
    return value


def _string_ids(value: Any, field: str, *, non_empty: bool = False) -> list[str]:
    if (not isinstance(value, list) or not all(isinstance(item, str) for item in value)
            or len(value) != len(set(value)) or (non_empty and not value)):
        raise ValueError(f"{field} must be an array of distinct schedule IDs")
    return value


def _consents(item: dict, field: str) -> dict[str, bool]:
    for key in CONSENT_KEYS & item.keys():
        if type(item[key]) is not bool:
            raise ValueError(f"{field} {key} must be true or false")
    return {key: item.get(key, False) for key in CONSENT_KEYS}


def _busy_intervals(payload: dict[str, Any]) -> tuple[tuple[datetime, datetime], ...]:
    intervals = []
    for item in _object_items(payload.get("busy_intervals", []), "busy_intervals", {"start_date", "end_date"}):
        start, end = _datetime(item["start_date"], "busy_intervals start_date"), _datetime(item["end_date"], "busy_intervals end_date")
        if end <= start:
            raise ValueError("busy_intervals end_date must be after start_date")
        intervals.append((start, end))
    return tuple(intervals)


def _proposed_exam_date(payload: dict[str, Any]) -> datetime | None:
    """A supplied exam date on a Korea-local date after today, or None when omitted."""
    if "exam_date" not in payload:
        return None
    exam_date = _datetime(payload["exam_date"], "exam_date")
    if exam_date.date() <= current_korea_minute().date():
        raise ValueError(EXAM_AFTER_TODAY)
    return exam_date


def _proposed_availability(payload: dict[str, Any]) -> AvailabilityContext | None:
    supplied = {"weekly_availability", "availability_overrides"} & payload.keys()
    if not supplied:
        return None
    if len(supplied) != 2:
        raise ValueError("weekly_availability and availability_overrides must be supplied together")
    if not isinstance(payload["weekly_availability"], dict):
        raise ValueError("weekly_availability must be a JSON object keyed by weekday")
    context = select_availability_context(payload, lambda: None)
    if context is None or not context.has_windows():
        raise ValueError("weekly_availability must contain at least one study window")
    return context


def _remaining_sources(value: Any, field: str) -> list[tuple[str, int]]:
    items = _object_items(value, field, {"schedule_id", "remaining_minutes"})
    if not items:
        raise ValueError(f"{field} must be a non-empty array")
    sources = []
    for item in items:
        if not isinstance(item["schedule_id"], str) or type(item["remaining_minutes"]) is not int:
            raise ValueError(f"{field} items need a string schedule_id and whole-number remaining_minutes")
        sources.append((item["schedule_id"], item["remaining_minutes"]))
    if len({schedule_id for schedule_id, _ in sources}) != len(sources):
        raise ValueError(f"{field} must name each source once")
    return sources


def _study_suffix(schedule_id: str) -> int:
    return int(schedule_id.removeprefix("study-"))


def _require_current_rows(entries: tuple[ScheduleEntry, ...], snapshot: PlanSnapshot) -> None:
    """Reject client rows that differ from the selected plan's rows, compared by schedule ID."""
    if {e.schedule_id: e for e in entries} != {e.schedule_id: e for e in snapshot.entries}:
        raise PlanConflictError(CONFLICT_MESSAGE)


def _require_retained_context(snapshot: PlanSnapshot, missing_context: str) -> None:
    """Require the exam date, preparation start and study times a plan keeps from creation."""
    if snapshot.exam_date is None or snapshot.preparation_start is None or snapshot.availability is None:
        raise ValueError(missing_context)


def _edit_snapshot(payload: dict[str, Any], store: StudyPlanStore, missing_context: str) -> PlanSnapshot:
    """The owned plan at ``base_revision`` with full retained context and the fixed preparation start."""
    if not isinstance(payload["schedule_csv_file"], str) or not isinstance(payload["base_revision"], str):
        raise ValueError("schedule_csv_file and base_revision must be strings")
    supplied_start = (_datetime(payload["preparation_start"], "preparation_start")
                      if "preparation_start" in payload else None)
    snapshot = store.snapshot(payload["schedule_csv_file"])
    if snapshot.revision != payload["base_revision"]:
        raise PlanConflictError(CONFLICT_MESSAGE)
    _require_retained_context(snapshot, missing_context)
    if supplied_start is not None and supplied_start != snapshot.preparation_start:
        raise ValueError("preparation_start: must match the selected plan's stored preparation start")
    return snapshot


def _current_sources(snapshot: PlanSnapshot, sources: list[tuple[str, int]], field: str
                     ) -> list[tuple[ScheduleEntry, int]]:
    rows = {entry.schedule_id: entry for entry in snapshot.entries}
    resolved = []
    for schedule_id, minutes in sources:
        source = rows.get(schedule_id)
        if source is None or source.schedule_type != "study" or classify_schedule_id(schedule_id) != "study":
            raise ValueError(f"{field}: {schedule_id!r} is not a current study session of the selected plan")
        duration = _minutes_of(source)
        if not 1 <= minutes <= duration:
            raise ValueError(f"{field}: remaining_minutes for {schedule_id!r} must be from 1 to its scheduled "
                             f"{duration} minutes")
        resolved.append((source, minutes))
    return resolved


def _minutes_of(entry: ScheduleEntry) -> int:
    return int((entry.end_datetime - entry.start_datetime).total_seconds() // 60)


def _highest_study_suffix(entries: tuple[ScheduleEntry, ...]) -> int:
    return max((_study_suffix(entry.schedule_id) for entry in entries
                if classify_schedule_id(entry.schedule_id) == "study"), default=0)


def _require_fresh(schedule_id: str, highest: int, field: str) -> None:
    if classify_schedule_id(schedule_id) != "study" or _study_suffix(schedule_id) <= highest:
        raise ValueError(f"{field}: {schedule_id!r} must be a new study-N ID numbered above every current "
                         "study session")


def _edited_plan_fields(snapshot: PlanSnapshot, exam_date: datetime, availability: AvailabilityContext,
                        csv_text: str, revision: str) -> dict[str, Any]:
    return {**plan_fields(snapshot.identifier), "revision": revision,
            "exam_date": exam_date.strftime(EXAM_DATE_FORMAT),
            "preparation_start": snapshot.preparation_start.strftime(EXAM_DATE_FORMAT),
            "availability_snapshot": context_payload(availability, include_end=True),
            "schedules": _csv_rows(csv_text), "schedule_csv": csv_text}


def _batch_summary(moves: int, additions: int, deletions: int, remaining: int, exam: bool, times: bool) -> str:
    parts = [(f"{moves}개를 옮기고", f"{moves}개를 옮겼어요") if moves else None,
             (f"{additions}개를 추가하고", f"{additions}개를 추가했어요") if additions else None,
             (f"{deletions}개를 삭제하고", f"{deletions}개를 삭제했어요") if deletions else None,
             (f"남은 공부 {remaining}개를 다시 배치하고", f"남은 공부 {remaining}개를 다시 배치했어요") if remaining else None,
             ("시험일을 바꾸고", "시험일을 바꿨어요") if exam else None,
             ("공부 시간을 바꾸고", "공부 시간을 바꿨어요") if times else None]
    parts = [part for part in parts if part is not None]
    if not parts:
        return "바뀐 내용 없이 저장된 계획을 유지했어요."
    text = " ".join([part[0] for part in parts[:-1]] + [parts[-1][1]]) + "."
    return ("일정 " + text) if moves or additions or deletions else text


def _shortened_session_fields(candidate, original, future_from):
    return [{"start_date": start.strftime(EXAM_DATE_FORMAT), "end_date": end.strftime(EXAM_DATE_FORMAT),
             "duration_minutes": (end - start) // timedelta(minutes=1)}
            for start, end in shortened_study_sessions(study_sessions(candidate), original, future_from)]


def _adjust_batch(payload: dict[str, Any], store: StudyPlanStore) -> dict[str, Any]:
    """Apply several confirmed edits to one saved plan together, or none, without any model request."""
    _reject_unknown_fields(payload, BATCH_FIELDS, "batch")
    for field in ("schedule_csv_file", "base_revision"):
        if field not in payload:
            raise ValueError(f"{field} is required when mode is batch")
    moves = _object_items(payload.get("moves", []), "moves", {"schedule_id", "new_start_date"},
                          CONSENT_KEYS | {"confirm_study_overlap_ids"})
    additions = _object_items(payload.get("additions", []), "additions",
                              {"schedule_id", "start_date", "end_date", "topic"}, CONSENT_KEYS)
    deletions = _string_ids(payload.get("deletions", []), "deletions")
    remaining = payload.get("remaining")
    if remaining is not None and (not isinstance(remaining, dict)
                                  or remaining.keys() != {"replan_from", "sources", "placements"}):
        raise ValueError("remaining must contain only replan_from, sources and placements")
    new_exam = _proposed_exam_date(payload)
    new_context = _proposed_availability(payload)
    if "keep_after_exam_ids" in payload and new_exam is None:
        raise ValueError("keep_after_exam_ids is only used with exam_date")
    keep = set(_string_ids(payload.get("keep_after_exam_ids", []), "keep_after_exam_ids"))
    busy = _busy_intervals(payload)
    confirmed_short = _object_items(payload.get("confirm_shortened_sessions", []), "confirm_shortened_sessions",
                                    {"start_date", "end_date", "duration_minutes"})
    if not (moves or additions or deletions or remaining is not None or new_exam is not None
            or new_context is not None):
        raise ValueError("a batch needs at least one move, addition, deletion, remaining block, exam_date "
                         "or study-time change")

    parsed_moves = []
    for item in moves:
        if not isinstance(item["schedule_id"], str):
            raise ValueError("moves schedule_id must be a string")
        overlap_ids = None
        if "confirm_study_overlap_ids" in item:
            overlap_ids = frozenset(_string_ids(item["confirm_study_overlap_ids"], "confirm_study_overlap_ids",
                                                non_empty=True))
        parsed_moves.append((item["schedule_id"], _datetime(item["new_start_date"], "new_start_date"),
                             _consents(item, "moves"), overlap_ids))
    parsed_additions = []
    for item in additions:
        if not isinstance(item["schedule_id"], str) or not isinstance(item["topic"], str) or not item["topic"].strip():
            raise ValueError("additions need a string schedule_id and a nonblank topic")
        start, end = _datetime(item["start_date"], "start_date"), _datetime(item["end_date"], "end_date")
        if end <= start:
            raise ValueError("additions end_date must be after start_date")
        parsed_additions.append((ScheduleEntry(item["schedule_id"], start, end, item["topic"]),
                                 _consents(item, "additions")))
    sources, placements, replan_from = [], [], None
    if remaining is not None:
        replan_from = _datetime(remaining["replan_from"], "replan_from")
        sources = _remaining_sources(remaining["sources"], "remaining sources")
        raw_placements = _object_items(remaining["placements"], "remaining placements",
                                       {"schedule_id", "source_schedule_id", "start_date", "end_date"}, CONSENT_KEYS)
        if not raw_placements:
            raise ValueError("remaining placements must be a non-empty array")
        for item in raw_placements:
            if not isinstance(item["schedule_id"], str) or not isinstance(item["source_schedule_id"], str):
                raise ValueError("remaining placements need string schedule IDs")
            start, end = _datetime(item["start_date"], "start_date"), _datetime(item["end_date"], "end_date")
            if end <= start:
                raise ValueError("remaining placements end_date must be after start_date")
            placements.append((item["schedule_id"], item["source_schedule_id"], start, end,
                               _consents(item, "remaining placements")))

    referenced = [move[0] for move in parsed_moves] + deletions + [source for source, _ in sources]
    if len(referenced) != len(set(referenced)):
        raise ValueError("a schedule ID can appear only once across moves, deletions and remaining sources")
    source_ids = {source for source, _ in sources}
    new_ids = [entry.schedule_id for entry, _ in parsed_additions] + [
        placement[0] for placement in placements if placement[0] != placement[1]]
    if len(new_ids) != len(set(new_ids)):
        raise ValueError("new schedule IDs must be distinct across additions and remaining placements")
    for placement in placements:
        if placement[1] not in source_ids:
            raise ValueError(f"remaining placements: {placement[1]!r} is not one of the remaining sources")

    snapshot = _edit_snapshot(payload, store, MISSING_BATCH_CONTEXT)
    rows = {entry.schedule_id: entry for entry in snapshot.entries}
    exam_date = new_exam if new_exam is not None else snapshot.exam_date
    availability = new_context if new_context is not None else snapshot.availability
    if exam_date <= snapshot.preparation_start:
        raise ValueError("exam_date: must be after the selected plan's preparation start")
    highest = _highest_study_suffix(snapshot.entries)
    for schedule_id, *_ in parsed_moves:
        if schedule_id not in rows or classify_schedule_id(schedule_id) != "study":
            raise ValueError(f"moves: {schedule_id!r} is not a current study session of the selected plan")
    for schedule_id in deletions:
        if schedule_id not in rows or classify_schedule_id(schedule_id) != "study":
            raise ValueError(f"deletions: {schedule_id!r} is not a current study session of the selected plan")
    for entry, _ in parsed_additions:
        _require_fresh(entry.schedule_id, highest, "additions")
    resolved_sources = dict((source.schedule_id, (source, minutes))
                            for source, minutes in _current_sources(snapshot, sources, "remaining sources"))
    for schedule_id, source_id, start, end, _ in placements:
        source, minutes = resolved_sources[source_id]
        own = [p for p in placements if p[1] == source_id]
        if schedule_id == source_id:
            if len(own) != 1 or minutes != _minutes_of(source):
                raise ValueError(f"remaining placements: {source_id!r} keeps its ID only as one placement of its "
                                 "full duration; use a new study ID for a shorter remainder")
        else:
            _require_fresh(schedule_id, highest, "remaining placements")
    for source_id, (source, minutes) in resolved_sources.items():
        own = [p for p in placements if p[1] == source_id]
        if sum(int((p[3] - p[2]).total_seconds() // 60) for p in own) != minutes:
            raise ValueError(f"remaining placements for {source_id!r} must add up to its {minutes} remaining minutes")
        if len(own) > 1 and any(p[3] - p[2] < timedelta(minutes=SPLIT_PIECE_MINUTES) for p in own):
            raise ValueError(f"remaining placements for {source_id!r} must each last at least "
                             f"{SPLIT_PIECE_MINUTES} minutes when a source is split")

    changed = {move[0] for move in parsed_moves} | set(deletions) | source_ids
    if new_exam is not None:
        beyond = [entry.schedule_id for entry in sorted(snapshot.entries, key=lambda e: e.start_datetime)
                  if entry.schedule_type == "study" and entry.schedule_id not in changed
                  and entry.end_datetime > new_exam]
        extra = sorted(keep - set(beyond))
        if extra:
            raise ValueError(f"keep_after_exam_ids: {extra[0]!r} is not an untouched study session ending after "
                             "exam_date")
        omitted = [schedule_id for schedule_id in beyond if schedule_id not in keep]
        if omitted:
            raise ManualMoveError("EXAM_BOUND_EXCEEDED", "This session would end after the new exam date. "
                                  "Keep it explicitly or move it.", omitted[0])

    changes = []
    for schedule_id, new_start, consents, overlap_ids in parsed_moves:
        source = rows[schedule_id]
        moved = ScheduleEntry(schedule_id, new_start, new_start + (source.end_datetime - source.start_datetime),
                              source.topic)
        changes.append(CandidateChange("move", moved, source, consents["confirm_outside_availability"],
                                       consents["confirm_external_overlap"], overlap_ids))
    for schedule_id, source_id, start, end, consents in placements:
        changes.append(CandidateChange("placement", ScheduleEntry(schedule_id, start, end,
                                                                  resolved_sources[source_id][0].topic),
                                       None, consents["confirm_outside_availability"],
                                       consents["confirm_external_overlap"]))
    for entry, consents in parsed_additions:
        changes.append(CandidateChange("addition", entry, None, consents["confirm_outside_availability"],
                                       consents["confirm_external_overlap"]))
    candidate = tuple([entry for entry in snapshot.entries if entry.schedule_id not in changed]
                      + [change.entry for change in changes])
    now = current_korea_minute()
    validate_final_candidate(candidate, tuple(changes), busy=busy, availability=availability,
                             preparation_start=snapshot.preparation_start, exam_date=exam_date,
                             now=now, replan_from=replan_from)
    if placements:
        if not keeps_study_sessions(candidate, {item[0] for item in placements}, snapshot.entries, None):
            raise ValueError(f"remaining placements must preserve continuous study sessions of at least "
                             f"{MIN_STUDY_SESSION_MINUTES} minutes")
    if parsed_moves or placements:
        shortened = _shortened_session_fields(candidate, snapshot.entries, now)
        if shortened and shortened != confirmed_short:
            raise ManualMoveError("SHORT_STUDY_SESSION_CONFIRMATION_REQUIRED",
                                  "Confirm the future study sessions that would be shorter than 30 minutes.")

    csv_text = render_adjusted_csv(candidate)
    exam_changed = exam_date != snapshot.exam_date
    times_changed = availability != snapshot.availability
    explanation = allocation_explanation(wire_rows(snapshot.entries), _csv_rows(csv_text),
        "study_time_change" if times_changed else "exam_change" if exam_changed else "batch_edit",
        sources=list(resolved_sources.values()),
        constraints=["변경한 시험일·공부 가능 시간과 기존 일정에 맞춰 확인한 변경만 적용했어요."])
    if exam_changed or times_changed:
        metadata = metadata_record(exam_date, snapshot.preparation_start, availability, snapshot.certification_id)
        revision = store.update_with_context(snapshot, csv_text, metadata)
    else:
        revision = store.update(snapshot, csv_text)
    return {**_edited_plan_fields(snapshot, exam_date, availability, csv_text, revision),
            "action": "edited_schedule",
            "agent_summary": _batch_summary(len(parsed_moves), len(parsed_additions), len(deletions), len(sources),
                                            exam_changed, times_changed),
            "allocation_explanation": explanation, "tool_calls": []}


def _preview_remaining(payload: dict[str, Any], store: StudyPlanStore) -> dict[str, Any]:
    """Propose remaining-work placements, splitting only when needed, without writing anything."""
    _reject_unknown_fields(payload, PREVIEW_FIELDS, "remaining_preview")
    for field in ("schedule_csv_file", "base_revision", "sources", "replan_from", "first_new_study_id"):
        if field not in payload:
            raise ValueError(f"{field} is required when mode is remaining_preview")
    sources = _remaining_sources(payload["sources"], "sources")
    replan_from = _datetime(payload["replan_from"], "replan_from")
    first_new = payload["first_new_study_id"]
    if not isinstance(first_new, str) or classify_schedule_id(first_new) != "study":
        raise ValueError("first_new_study_id must be a study-N ID")
    new_exam = _proposed_exam_date(payload)
    new_context = _proposed_availability(payload)
    busy = _busy_intervals(payload)
    snapshot = _edit_snapshot(payload, store, MISSING_STORED_CONTEXT)
    exam_date = new_exam if new_exam is not None else snapshot.exam_date
    availability = new_context if new_context is not None else snapshot.availability
    if exam_date <= snapshot.preparation_start:
        raise ValueError("exam_date: must be after the selected plan's preparation start")
    if replan_from >= exam_date:
        raise ValueError("replan_from must be before exam_date")
    resolved = _current_sources(snapshot, sources, "sources")
    _require_fresh(first_new, _highest_study_suffix(snapshot.entries), "first_new_study_id")
    now = current_korea_minute()
    placement_options = dict(availability=availability, preparation_start=snapshot.preparation_start,
                             exam_date=exam_date, replan_from=replan_from, now=now,
                             first_new_study_id=_study_suffix(first_new), busy_intervals=busy)
    try:
        proposed, placements = preview_remaining_placements(snapshot.entries, tuple(resolved), **placement_options)
    except ValueError as error:
        if not str(error).startswith("NOT_ENOUGH_TIME:"):
            raise
        proposed, placements = preview_remaining_placements(snapshot.entries, tuple(resolved),
                                                              **placement_options, allow_shortened_sessions=True)
    shortened = _shortened_session_fields(proposed, snapshot.entries, now)
    csv_text = render_adjusted_csv(proposed)
    total = sum(minutes for _, minutes in resolved)
    summary = (f"남은 공부 {len(resolved)}개, 총 {total}분을 일정 {len(placements)}개로 나눠 배치할 수 있어요."
               if len(placements) > len(resolved)
               else f"남은 공부 {len(resolved)}개, 총 {total}분을 다시 배치할 수 있어요.")
    explanation = allocation_explanation(wire_rows(snapshot.entries), _csv_rows(csv_text),
        "study_time_change" if availability != snapshot.availability else "exam_change" if exam_date != snapshot.exam_date else "remaining_replan",
        sources=resolved, constraints=["준비 시작일과 시험일, 공부 가능 시간, 기존 바쁜 시간을 지키며 배치했어요."])
    fmt = EXAM_DATE_FORMAT
    return {**_edited_plan_fields(snapshot, exam_date, availability, csv_text, snapshot.revision),
            "placements": [{"schedule_id": item.entry.schedule_id, "source_schedule_id": item.source_schedule_id,
                            "start_date": item.entry.start_datetime.strftime(fmt),
                            "end_date": item.entry.end_datetime.strftime(fmt), "topic": item.entry.topic}
                           for item in placements],
            "action": "remaining_preview", "shortened_sessions": shortened,
            "agent_summary": summary, "allocation_explanation": explanation, "tool_calls": []}


def _preview_automatic_move(payload: dict[str, Any], store: StudyPlanStore) -> dict[str, Any]:
    """Propose a move for one study row without saving or calling the model."""
    _reject_unknown_fields(payload, AUTOMATIC_PREVIEW_FIELDS, "automatic_preview")
    for field in ("schedule_csv_file", "base_revision", "schedule_id"):
        if field not in payload:
            raise ValueError(f"{field} is required when mode is automatic_preview")
    snapshot = _edit_snapshot(payload, store, MISSING_BATCH_CONTEXT)
    target_id = payload["schedule_id"]
    if not isinstance(target_id, str) or classify_schedule_id(target_id) != "study":
        raise ValueError("schedule_id must identify a saved study session")

    busy = _busy_intervals(payload)
    blockers = tuple(ScheduleEntry(f"external-preview-{index}", start, end)
                     for index, (start, end) in enumerate(busy, start=1))
    now = current_korea_minute()
    move_args = (snapshot.entries + blockers, target_id, snapshot.availability, snapshot.exam_date)
    move_options = dict(not_before=max(now, snapshot.preparation_start), now=now)
    try:
        proposed = move_study_entry(*move_args, **move_options)
    except ValueError as error:
        if not str(error).startswith("NOT_ENOUGH_TIME:"):
            raise
        proposed = move_study_entry(*move_args, **move_options, allow_shortened_sessions=True)
    proposed = proposed[:len(snapshot.entries)]
    target = next(row for row in proposed if row.schedule_id == target_id)
    source = next(row for row in snapshot.entries if row.schedule_id == target_id)
    validate_final_candidate(proposed, (CandidateChange("move", target, source, False, False),),
                             busy=busy, availability=snapshot.availability, preparation_start=snapshot.preparation_start,
                             exam_date=snapshot.exam_date, now=now)
    csv_text = render_adjusted_csv(proposed)
    return {**_edited_plan_fields(snapshot, snapshot.exam_date, snapshot.availability, csv_text, snapshot.revision),
            "action": "automatic_preview", "target_schedule_id": target_id,
            "move": {"schedule_id": target_id, "new_start_date": target.start_datetime.strftime(EXAM_DATE_FORMAT)},
            "shortened_sessions": _shortened_session_fields(proposed, snapshot.entries, now),
            "agent_summary": "이 시간으로 옮길 수 있어요. 확인하면 계획에 저장돼요.", "tool_calls": []}


# AI-assisted with Codex, 2026-10-17; execution verification pending.
def adjust_schedule(payload: dict[str, Any], store: StudyPlanStore, *,
                    shared_availability: bool = True) -> dict[str, Any]:
    """Adjust a snapshot and optionally update its existing generated file in ``store``.

    With ``shared_availability`` off, only request or retained plan context is used.
    """
    if not isinstance(payload, dict):
        raise ValueError("request body must be an object")
    mode = _adjustment_mode(payload)
    if mode == "batch":
        return _adjust_batch(payload, store)
    if mode == "remaining_preview":
        return _preview_remaining(payload, store)
    if mode == "automatic_preview":
        return _preview_automatic_move(payload, store)
    if "confirm_external_overlap" in payload:
        if mode != "manual" or not isinstance(payload["confirm_external_overlap"], bool):
            raise ValueError("confirm_external_overlap must be true or false and is only valid in manual mode")
    if mode == "remaining":
        return _adjust_remaining(payload, store)
    if mode == "reassessment":
        return _adjust_reassessment(payload, store)
    entries = parse_schedule_rows(payload.get("schedules"))
    target_id = payload.get("schedule_id")
    if not isinstance(target_id, str) or not target_id:
        raise ValueError("schedule_id must be a non-empty string")
    target = next((entry for entry in entries if entry.schedule_id == target_id), None)
    if target is None:
        raise ValueError("schedule_id must identify an entry in schedules")
    if mode == "manual":
        if "schedule_csv_file" not in payload:
            raise ValueError("schedule_csv_file is required for a manual move")
        if target.schedule_type != "study":
            raise ValueError("only study entries can be moved manually")
        if "new_start_date" not in payload:
            raise ValueError("new_start_date is required for a manual move")
        _datetime(payload["new_start_date"], "new_start_date")
        if not isinstance(payload.get("confirm_outside_availability", False), bool):
            raise ValueError("confirm_outside_availability must be true or false")
    snapshot = None
    if "schedule_csv_file" in payload:
        snapshot = store.snapshot(payload["schedule_csv_file"])
        _require_current_rows(entries, snapshot)
    if mode == "manual":
        return _adjust_manually(payload, entries, target, store, snapshot, shared_availability)
    exam_date = _adjustment_deadline(payload, snapshot) if target.schedule_type == "study" else None
    availability = _adjustment_availability(payload, snapshot, shared_availability)
    # Preflight constraints and guard agent output before any file mutation.
    now = current_korea_minute()
    expected = (move_study_entry(entries, target_id, availability, exam_date, now=now)
                if target.schedule_type == "study" else remove_external_entry(entries, target_id))
    expected_action = "rescheduled_study" if target.schedule_type == "study" else "cancelled_external"
    request = AdjustmentRequest(target_id, entries, availability, exam_date, now=now)
    tools, summary = AdjustmentAgent().adjust(request)
    if (tools.outcome is None or tools.outcome.schedule_id != target_id
            or tools.outcome.action != expected_action):
        raise RuntimeError("Agent did not apply the requested schedule adjustment")
    try:
        result_entries = parse_schedule_rows([
            {"schedule_id": e.schedule_id,
             "start_date": e.start_datetime.strftime("%Y/%m/%d/%H/%M"),
             "end_date": e.end_datetime.strftime("%Y/%m/%d/%H/%M"), "topic": e.topic}
            for e in tools.schedule
        ])
    except (ValueError, TypeError, AttributeError) as error:
        raise RuntimeError("Agent returned invalid schedule data") from error
    if {e.schedule_id: e for e in result_entries} != {e.schedule_id: e for e in expected}:
        raise RuntimeError("Agent adjustment violated schedule constraints")
    csv_text = render_adjusted_csv(result_entries)
    result = {"schedules": _csv_rows(csv_text), "schedule_csv": csv_text,
              "action": tools.outcome.action, "target_schedule_id": target_id,
              "agent_summary": summary, "tool_calls": tools.trace.calls}
    if snapshot is not None:
        result["revision"] = store.update(snapshot, csv_text)
        result.update(plan_fields(snapshot.identifier))
        if snapshot.availability is not None:
            result["availability_snapshot"] = context_payload(snapshot.availability, include_end=True)
    return result


def read_availability() -> dict[str, Any]:
    """입력 값: 없음
    출력 값: weekly_availability와 availability_overrides를 담은 JSON 객체
    기능: 공용 가능 시간 파일을 읽어(파일은 다시 쓰지 않음) 응답용 end를 덧붙여 반환합니다.
    """
    return context_payload(load_personal_availability(), include_end=True)


def write_availability(payload: dict[str, Any]) -> dict[str, Any]:
    """입력 값: 요일별 가능 시간 또는 weekly_availability/availability_overrides 래퍼
    출력 값: 저장된 가능 시간 JSON 객체
    기능: 가능 시간을 검증해 duration 형식으로 저장하고, overrides를 생략하면 기존 주별 시간을 유지합니다.
    """
    return context_payload(save_personal_availability(payload), include_end=True)
