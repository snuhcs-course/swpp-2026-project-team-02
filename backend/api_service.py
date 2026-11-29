"""웹 API payload와 기존 일정 도메인 계층 사이의 변환 서비스입니다."""
from __future__ import annotations

import csv
import io
import os
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any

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
from schedule_adjuster.remaining_study import RemainingSession, place_remaining_sessions, validate_remaining_destinations
from schedule_adjuster.reassessment import ReassessmentPreviewExpired
from schedule_adjuster.reassessment_agent import ReassessmentAgent, build_context, time_adjustment
from schedule_adjuster import reassessment_preview
from schedule_adjuster.schedule_logic import move_study_entry, place_study_entry_manually, remove_external_entry
from study_availability import (
    EMPTY_WEEK, AvailabilityContext, context_payload, make_context, parse_availability_payload,
    parse_overrides,
)
from study_plan_store import PLAN_PREFIX, PlanSnapshot, StudyPlanStore, PlanConflictError, plan_fields


BACKEND_ROOT = Path(__file__).resolve().parent
STUDY_PLAN_OUTPUT_DIR = Path(os.getenv("APP_STUDY_PLAN_DIR",
                                       BACKEND_ROOT / "license_planner" / "output"))
MISSING_STORED_EXAM_DATE = ("This saved plan has no stored exam date. "
                            "Create a new plan before adjusting study sessions.")
# The project's wire timestamps are Korea-local; Korea has no daylight saving time.
KOREA_TIMEZONE = timezone(timedelta(hours=9), "Asia/Seoul")
ADJUSTMENT_MODES = ("automatic", "manual", "remaining", "reassessment")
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


def _save_study_plan_csv(content: str, request: PlanRequest, store: StudyPlanStore) -> str:
    return store.create(
        content, request.exam_date, preparation_start=request.preparation_start,
        availability=request.weekly_availability, certification_id=request.certification_id)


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
                      shared_availability: bool = True) -> dict[str, Any]:
    """입력 값: 학습 계획 API 요청 JSON 객체와 저장할 계획 저장소
    출력 값: 생성 CSV와 일정 행을 포함한 JSON 객체
    기능: JSON 요청을 검증하고 계획 Agent로 계획을 만듭니다.
    HTTP 요청은 기기 소유자 저장소를 넘기며, 생략하면 로컬 CLI용 기본 출력 폴더에 저장합니다.
    """
    request = build_plan_request(payload, require_assessment=True, shared_availability=shared_availability)
    if store is not None:
        store.check_owner_directory()  # 모델 호출 전에 잘못된 소유자 저장소를 거절합니다.
    check_initial_capacity(request)  # 모델 설정이나 호출 없이 0분 가용 시간을 거절합니다.
    tools, summary = PlanningAgent().run(request)
    if tools.schedule is None:
        raise RuntimeError("Agent did not generate a schedule")
    csv_text = render_schedule_csv(request.busy_periods, tools.schedule)
    csv_file = _save_study_plan_csv(
        csv_text, request, store if store is not None else StudyPlanStore(STUDY_PLAN_OUTPUT_DIR))
    return {"schedules": _csv_rows(csv_text), "schedule_csv": csv_text,
            "schedule_csv_file": csv_file,
            "schedule_csv_url": f"/api/v1/study-plans/{Path(csv_file).name}",
            "agent_summary": summary, "tool_calls": tools.trace.calls,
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
        raise ValueError("mode must be automatic, manual, remaining or reassessment")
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
    store.update(snapshot, csv_text)
    result = {"schedules": _csv_rows(csv_text), "schedule_csv": csv_text,
              **plan_fields(snapshot.identifier),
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
    if {e.schedule_id: e for e in entries} != {e.schedule_id: e for e in snapshot.entries}:
        raise PlanConflictError("The selected plan has changed. Reload it before adjusting.")
    if snapshot.exam_date is None or snapshot.preparation_start is None or snapshot.availability is None:
        raise ValueError(MISSING_STORED_CONTEXT)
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
    store.update(snapshot, csv_text)
    replacements = {instruction.replacement_schedule_id for instruction in instructions}
    placed = [e for e in result_entries if e.schedule_id in replacements]
    return {"schedules": _csv_rows(csv_text), "schedule_csv": csv_text, **plan_fields(snapshot.identifier),
            "availability_snapshot": context_payload(snapshot.availability, include_end=True),
            "action": "replanned_remaining", "agent_summary": _remaining_summary(placed), "tool_calls": []}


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
    if {row.schedule_id: row for row in entries} != {row.schedule_id: row for row in snapshot.entries}:
        raise PlanConflictError("The selected plan has changed. Reload it before adjusting.")
    if snapshot.exam_date is None or snapshot.preparation_start is None or snapshot.availability is None:
        raise ValueError(MISSING_STORED_CONTEXT)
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
        return value
    agent_context = context()
    if previewed is not None:
        # Only an output signed after agent validation can be committed. Never ask
        # the model again on confirmation: another sample could differ.
        rows = _csv_rows(render_adjusted_csv(previewed))
        reassessment_preview.verify(payload["preview_token"], agent_context, rows)
        context()  # Recheck the clock immediately before the optimistic write.
        revised, summary, trace = previewed, "확인한 재평가 계획을 저장했어요.", []
        token = payload["preview_token"]
        csv_text = render_adjusted_csv(revised)
        store.update(snapshot, csv_text)
    else:
        revised, summary, trace = ReassessmentAgent().run(agent_context)
        # Agent latency may cross the start of a session; do not issue a stale preview.
        context()
        csv_text = render_adjusted_csv(revised)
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
    return {"schedules": _csv_rows(csv_text), "schedule_csv": csv_text, **plan_fields(snapshot.identifier),
            "availability_snapshot": context_payload(snapshot.availability, include_end=True),
            "action": "reassessed" if payload["commit"] else "reassessment_preview",
            "preview_token": token, "agent_summary": summary, "tool_calls": trace,
            **({"time_adjustment": adjustment} if adjustment else {})}


# AI-assisted with Codex, 2026-10-17; execution verification pending.
def adjust_schedule(payload: dict[str, Any], store: StudyPlanStore, *,
                    shared_availability: bool = True) -> dict[str, Any]:
    """Adjust a snapshot and optionally update its existing generated file in ``store``.

    With ``shared_availability`` off, only request or retained plan context is used.
    """
    if not isinstance(payload, dict):
        raise ValueError("request body must be an object")
    mode = _adjustment_mode(payload)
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
        if {e.schedule_id: e for e in entries} != {e.schedule_id: e for e in snapshot.entries}:
            raise PlanConflictError("The selected plan has changed. Reload it before adjusting.")
    if mode == "manual":
        return _adjust_manually(payload, entries, target, store, snapshot, shared_availability)
    exam_date = _adjustment_deadline(payload, snapshot) if target.schedule_type == "study" else None
    availability = _adjustment_availability(payload, snapshot, shared_availability)
    # Preflight constraints and guard agent output before any file mutation.
    expected = (move_study_entry(entries, target_id, availability, exam_date)
                if target.schedule_type == "study" else remove_external_entry(entries, target_id))
    expected_action = "rescheduled_study" if target.schedule_type == "study" else "cancelled_external"
    request = AdjustmentRequest(target_id, entries, availability, exam_date)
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
        store.update(snapshot, csv_text)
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
