"""Serve repeatable calendar-edit and reassessment data through the real local API."""

from __future__ import annotations

import argparse
from contextlib import ExitStack, contextmanager
from datetime import datetime, timedelta
from pathlib import Path
from threading import Event, Lock
from types import SimpleNamespace
from unittest.mock import patch

import api_server
import api_service
from assessment_service import get_reassessment_questions
from license_planner.models import StudyBlock, ToolTrace
from license_planner.catalog import get_certification
from schedule_adjuster import reassessment_agent, reassessment_preview
from test_support.admission import roomy_admission
from test_support.fixed_live_e2e_server import WIRE_FORMAT, parse_wire_minute, running_server
from test_support.reassessment_agent import ScriptedReassessmentAgent


CERTIFICATION_ID = "computer_specialist_level_2"


def fixture_rows(case: str, now: datetime, topics: list[str], second_plan: bool):
    today = now.replace(hour=0, minute=0, second=0, microsecond=0)

    def at(day: int, hour: int, minute: int = 0):
        return today + timedelta(days=day, hours=hour, minutes=minute)

    if case == "professional-exam":
        study = [(at(day, 19), 90, topics[0]) for day in range(1, 7)]
        duration = 90 // (len(topics) - 1)
        study.extend((at(7, 19) + timedelta(minutes=duration * index), duration, topic)
                     for index, topic in enumerate(topics[1:]))
        external = None
    elif case == "calendar":
        sessions = ([(0, 19, 0, 60), (1, 19, 0, 30)] if second_plan else
                    [(0, 19, 0, 60), (1, 18, 0, 30), (1, 19, 30, 30)])
        study = [(at(day, hour, minute), duration, topics[index])
                 for index, (day, hour, minute, duration) in enumerate(sessions)]
        external = None if second_plan else (at(0, 15), at(0, 16))
    else:
        study = [(at(0, 13), 30, topics[0]), (at(0, 18), 30, topics[0]),
                 (at(0, 19), 30, topics[0])]
        study.extend((at(day, 19), 55, topic) for day, topic in enumerate(topics, start=1))
        study.append((at(len(topics) + 1, 19), 55, topics[-1]))
        external = (at(0, 17), at(0, 18))

    blocks = [StudyBlock(f"study-{index}", start, start + timedelta(minutes=duration), topic)
              for index, (start, duration, topic) in enumerate(study, start=1)]
    busy = [] if external is None else [{
        "schedule_id": "9001",
        "start_date": external[0].strftime(WIRE_FORMAT),
        "end_date": external[1].strftime(WIRE_FORMAT),
        "topic": "기기 확인용 외부 일정",
    }]
    return blocks, busy


def forbidden_provider(*args, **kwargs):
    raise AssertionError("The device-pass fixture is offline")


class DevicePassReassessmentAgent(ScriptedReassessmentAgent):
    def run(self, context):
        if context["score_group"] != "all_high":
            return super().run(context)

        review_topics = {topic["topic"] for topic in context["topics"] if topic["review_only_reasons"]}
        intervals = context["revisable_intervals"]
        allocations = []
        reviews = []
        seen = set()
        for interval in intervals:
            topic = interval["topic"]
            minutes = interval["minutes"]
            if topic in review_topics:
                # Shorten the first review interval and leave a second interval of that topic empty.
                minutes = min(minutes, 27) if topic not in seen else 0
                if minutes:
                    reviews.append({"topic": topic, "minutes": minutes, "reason": "기기 확인용 복습"})
                    seen.add(topic)
            pieces = [{"topic": topic, "minutes": minutes}] if minutes else []
            allocations.append({"schedule_id": interval["schedule_id"], "pieces": pieces})
        reason = "기기 확인용 고득점 복습"
        proposal = {"allocations": allocations, "rationale": reason}
        if reviews:
            proposal["review_sessions"] = reviews
        revised = reassessment_agent.validate_proposal(reassessment_agent.reduction_context(context), proposal)
        return revised, reason, [{"tool": "propose_reassessment", "arguments": proposal}]


@contextmanager
def device_pass_server(case: str, now: datetime, *, port: int = 0,
                       request_log: Path | None = None, preview_ttl: int = 900,
                       certification_id: str = CERTIFICATION_ID):
    actual_topics = {question["topic"] for question in get_reassessment_questions(certification_id)["questions"]}
    topics = list(get_certification(certification_id).topics) if case == "professional-exam" else sorted(actual_topics)
    if set(topics) != actual_topics:
        raise ValueError("fixture topics do not match reassessment questions")
    original_create = api_server.create_study_plan
    original_adjust = api_server.adjust_schedule
    creation_lock = Lock()
    created = {}
    with running_server(port=port, planning="scripted", now=now, request_log=request_log,
                        admission=roomy_admission()) as server, ExitStack() as patches:
        conflict_switch = server.storage_dir / "reject-next-second-plan-batch"

        def create_plan(payload, store, **options):
            # Preserve the app's ordinary creation response and per-device ownership.
            if case == "professional-exam" and payload.get("certification_id") != certification_id:
                raise ValueError("certification_id does not match the fixture")
            with creation_lock:
                owner_plans = created.setdefault(store.directory, [])
                blocks, busy = fixture_rows(case, now, topics, len(owner_plans) % 2 == 1)

                class FixturePlanningAgent:
                    def run(self, request):
                        if any(block.start_datetime < request.preparation_start or
                               block.end_datetime > request.exam_date for block in blocks):
                            raise ValueError("The fixture rows must fit inside the preparation period")
                        return SimpleNamespace(schedule=blocks, trace=ToolTrace()), "기기 확인용 계획"

                request = payload | {"busy_schedules": [*(payload.get("busy_schedules") or []), *busy]}
                with patch.object(api_service, "PlanningAgent", FixturePlanningAgent):
                    result = original_create(request, store, **options)
                owner_plans.append(result["schedule_csv_file"])
                return result

        def adjust_schedule(payload, store, **options):
            with creation_lock:
                owner_plans = created.get(store.directory, [])
                second_plan = len(owner_plans) >= 2 and payload.get("schedule_csv_file") == owner_plans[1]
                if case == "calendar" and payload.get("mode") == "batch" and second_plan:
                    try:
                        conflict_switch.unlink()
                    except FileNotFoundError:
                        pass
                    else:
                        # Exercise the real stale-revision path before any row is written.
                        payload = payload | {"base_revision": "0" * 64}
            return original_adjust(payload, store, **options)

        patches.enter_context(patch.object(api_server, "create_study_plan", create_plan))
        patches.enter_context(patch.object(api_server, "adjust_schedule", adjust_schedule))
        patches.enter_context(patch.object(api_service, "ReassessmentAgent", DevicePassReassessmentAgent))
        patches.enter_context(patch.object(reassessment_preview, "PREVIEW_TTL_SECONDS", preview_ttl))
        patches.enter_context(patch.multiple(reassessment_agent, create_response=forbidden_provider,
                                             load_api_key=forbidden_provider, load_model=forbidden_provider))
        yield server


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("case", choices=("calendar", "reassessment", "professional-exam"))
    parser.add_argument("--certification-id", default=CERTIFICATION_ID)
    parser.add_argument("--now", type=parse_wire_minute, required=True)
    parser.add_argument("--port", type=int, default=8000)
    parser.add_argument("--request-log", type=Path)
    parser.add_argument("--preview-ttl", type=int, default=900, metavar="SECONDS")
    args = parser.parse_args()
    if args.preview_ttl < 1:
        parser.error("--preview-ttl must be at least one second")
    if args.case == "professional-exam" and args.certification_id not in ("real_estate_agent_first_exam", "housing_manager_assistant_first_exam"):
        parser.error("professional-exam requires a supported professional certification")
    with device_pass_server(args.case, args.now, port=args.port, request_log=args.request_log,
                            preview_ttl=args.preview_ttl, certification_id=args.certification_id) as server:
        print(f"API: {server.api_base_url}\nTemporary storage: {server.storage_dir}", flush=True)
        if args.case == "calendar":
            print(f"Arm the second plan's next batch with: touch "
                  f"{server.storage_dir / 'reject-next-second-plan-batch'}", flush=True)
        try:
            Event().wait()
        except KeyboardInterrupt:
            pass


if __name__ == "__main__":
    main()
