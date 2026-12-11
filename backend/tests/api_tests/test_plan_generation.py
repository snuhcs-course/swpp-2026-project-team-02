"""HTTP plan-generation outcomes with real tools, a scripted model and a temporary store."""
import contextlib
import copy
import csv
import io
import itertools
import json
import os
import tempfile
import threading
import unittest
from datetime import datetime
from http.server import ThreadingHTTPServer
from pathlib import Path
from unittest.mock import patch
from urllib.error import HTTPError
from urllib.request import Request, urlopen

import api_server
import api_service
from api_server import DEFAULT_API_CONFIG, make_handler
from assessment_service import _onboarding_selection
from license_planner.agent import PlanningAgent
from study_plan_store import StudyPlanStore
from test_support.device_tokens import bearer, owner_store
from test_support.question_banks import custom_question_variant

# Captured classifier traces, replayed with explicitly custom questions so they stay unresolved.
RECORDED = {case_id: {**case, "request": custom_question_variant(case["request"])}
            for case_id, case in json.loads((Path(__file__).with_name("fixtures") / "recorded_model_tool_calls.json")
                                            .read_text(encoding="utf-8")).items()}
SUCCESS_FIELDS = {"schedules", "schedule_csv", "schedule_csv_file", "schedule_csv_url", "agent_summary"}
CALL_IDS = itertools.count(1)
REAL_ASK_MODEL = PlanningAgent._ask_model
WIRE_DATETIME_FORMAT = "%Y/%m/%d/%H/%M"

def planned_minutes_by_date(schedules):
    days = {}
    for row in schedules:
        if row["schedule_id"].startswith("external-"):
            continue
        start = datetime.strptime(row["start_date"], WIRE_DATETIME_FORMAT)
        minutes = int((datetime.strptime(row["end_date"], WIRE_DATETIME_FORMAT) - start).total_seconds() // 60)
        days[start.strftime("%Y/%m/%d")] = days.get(start.strftime("%Y/%m/%d"), 0) + minutes
    return days


def model_reply(name, args):
    return {"status": "completed", "output": [{"type": "function_call", "call_id": f"call_{next(CALL_IDS)}",
                                               "name": name, "arguments": json.dumps(args, ensure_ascii=False)}]}


@contextlib.contextmanager
def missing_openrouter_key():
    """Run the real model seam with no OpenRouter key in the environment or local files; a legacy key stays set."""
    with tempfile.TemporaryDirectory() as temp, patch.dict(os.environ, {"GEMINI_API_KEY": "legacy-key"}), \
            patch("license_planner.settings.DOTENV_PATH", Path(temp) / ".env"), \
            patch.object(PlanningAgent, "_ask_model", REAL_ASK_MODEL):
        os.environ.pop("OPENROUTER_API_KEY", None)
        yield


class PlanGenerationHttpTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.plan_root = Path(self.temp.name)
        self.store = owner_store(self.plan_root).directory
        self.existing = self.store / "existing-plan.csv"
        self.existing.write_text("schedule_id,start_date,end_date,topic\n", encoding="utf-8")
        self.model_requests = 0
        self.replies = []

        def ask_model(agent, input_items, tools):
            self.model_requests += 1
            if not self.replies:
                raise AssertionError("unexpected model request")
            reply = self.replies.pop(0)
            if isinstance(reply, Exception):
                raise reply
            return reply

        def no_profile_access(*args, **kwargs):
            raise AssertionError("the saved availability profile must not be read")

        patches =[patch.object(api_service, "STUDY_PLAN_OUTPUT_DIR", self.plan_root),
                   patch.object(api_service, "load_personal_availability", no_profile_access),
                   patch.object(PlanningAgent, "_ask_model", ask_model)]
        for patcher in patches:
            patcher.start()
            self.addCleanup(patcher.stop)
        self.server = ThreadingHTTPServer(("127.0.0.1", 0), make_handler(DEFAULT_API_CONFIG))
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.addCleanup(self.server.server_close)
        self.addCleanup(self.server.shutdown)
        self.base = f"http://127.0.0.1:{self.server.server_port}/api/v1"

    def post(self, payload):
        request = Request(f"{self.base}/study-plans", data=json.dumps(payload).encode(),
                          headers={"Content-Type": "application/json", **bearer()}, method="POST")
        try:
            with urlopen(request, timeout=10) as response:
                return response.status, json.loads(response.read())
        except HTTPError as error:
            with error:
                return error.code, json.loads(error.read())

    def get(self, path):
        with urlopen(Request(f"{self.base}{path}", headers=bearer()), timeout=10) as response:
            return response.status, json.loads(response.read())

    def saved_files(self):
        return sorted(path.name for path in self.store.iterdir() if path != self.existing)

    def script(self, recorded):
        self.replies = [model_reply(call["name"], call["args"]) for call in recorded["model_tool_calls"]]

    def assert_infeasible(self, status, body, topics_phrase):
        self.assertEqual(status, 422, body)
        self.assertEqual(body["error"]["code"], "INVALID_INPUT")
        message = body["error"]["message"]
        self.assertRegex(message, f"^NOT_ENOUGH_TIME: .*{topics_phrase}")
        self.assertIn("공부 가능 시간을 늘리거나, 준비를 더 일찍 시작하거나, 시험일을 늦춰 주세요", message)
        self.assertFalse(SUCCESS_FIELDS & body.keys())
        self.assertEqual(self.saved_files(), [])
        self.assertEqual(self.existing.read_text(encoding="utf-8"), "schedule_id,start_date,end_date,topic\n")

    def test_zero_capacity_is_explained_without_provider_configuration(self):
        payload = copy.deepcopy(RECORDED["one_minute_with_three_assessed_topics"]["request"])
        payload["preparation_start"], payload["exam_date"] = "2026/10/19/17/00", "2026/10/19/18/00"

        with missing_openrouter_key():
            status, body = self.post(payload)

        self.assert_infeasible(status, body, "학습 주제 1개에도")
        self.assertEqual(self.model_requests, 0)

    def test_every_preparation_week_replaced_with_an_empty_week_is_not_enough_time(self):
        payload = copy.deepcopy(RECORDED["one_minute_with_three_assessed_topics"]["request"])
        payload.update({"preparation_start": "2026/11/16/00/00", "exam_date": "2026/11/29/23/00",
                        "weekly_availability": {"wednesday": [{"start": "19:00", "duration_minutes": 60}]},
                        "availability_overrides": {"2026/11/16": {}, "2026/11/23": {}}})

        status, body = self.post(payload)

        self.assert_infeasible(status, body, "학습 주제 1개에도")
        self.assertIn("0분", body["error"]["message"])
        self.assertEqual(self.model_requests, 0)
        self.assertEqual(self.saved_files(), [])

    def test_time_already_past_when_the_plan_is_made_is_not_planned(self):
        payload = copy.deepcopy(RECORDED["one_minute_with_three_assessed_topics"]["request"])
        payload.update({"preparation_start": "2026/11/16/00/00", "exam_date": "2026/11/19/00/00",
                        "weekly_availability": {"wednesday": [{"start": "19:00", "duration_minutes": 60}]}})
        payload.pop("availability_overrides", None)

        with patch.object(api_server, "current_korea_minute", lambda: datetime(2026, 11, 18, 19, 40)):
            status, body = self.post(payload)

        self.assert_infeasible(status, body, "학습 주제 1개에도")
        self.assertIn("15분", body["error"]["message"])
        self.assertEqual(self.model_requests, 0)

    def test_free_time_only_in_short_segments_stops_before_model_call(self):
        payload = copy.deepcopy(RECORDED["one_minute_with_three_assessed_topics"]["request"])
        payload["exam_date"] = "2026/10/19/18/20"

        status, body = self.post(payload)

        self.assert_infeasible(status, body, "학습 주제 1개에도")
        message = body["error"]["message"]
        self.assertIn("시간이 0분이라", message)
        self.assertIn("연속 30분 이상", message)
        self.assertIn("20분", message)
        self.assertEqual(self.model_requests, 0)

    def test_recorded_traces_end_at_the_first_build_and_are_saved(self):
        for key in ("topic_errors_then_build_on_last_request", "capacity_errors_then_build_on_last_request"):
            recorded = RECORDED[key]
            with self.subTest(key):
                for path in self.store.iterdir():
                    if path != self.existing:
                        path.unlink()
                self.model_requests = 0
                self.script(recorded)

                status, body = self.post(recorded["request"])

                self.assertEqual(status, 200, body)
                # Later recorded corrections are never requested: the first build ignores the proposal.
                self.assertEqual(self.model_requests, 3)
                self.assertEqual(len(self.replies), 3)
                self.assertEqual(len(body["tool_calls"]), 3)
                self.assertTrue(body["agent_summary"])
                explanation = body["allocation_explanation"]
                self.assertEqual(explanation["kind"], "generation")
                self.assertEqual(explanation["after_total_minutes"], sum(planned_minutes_by_date(body["schedules"]).values()))
                self.assertTrue(all(topic["reasons"] for topic in explanation["topics"]))
                csv_name = Path(body["schedule_csv_file"]).name
                metadata_name = Path(csv_name).stem + ".meta.json"
                self.assertEqual(self.saved_files(), sorted([csv_name, metadata_name]))
                metadata = json.loads((self.store / metadata_name).read_text(encoding="utf-8"))
                self.assertEqual({key: metadata[key] for key in ("version", "exam_date", "preparation_start")},
                                 {"version": 2, "exam_date": recorded["request"]["exam_date"],
                                  "preparation_start": recorded["request"]["preparation_start"]})
                self.assertEqual(metadata["certification_id"], "computer_specialist_level_2")
                stored_context = metadata["availability_snapshot"]
                returned_context = body["availability_snapshot"]
                for week in (stored_context["weekly_availability"],
                             *stored_context["availability_overrides"].values()):
                    self.assertTrue(all(set(window) == {"start", "duration_minutes"}
                                        for windows in week.values() for window in windows))
                self.assertEqual(returned_context["weekly_availability"].keys(),
                                 stored_context["weekly_availability"].keys())
                for day, windows in returned_context["weekly_availability"].items():
                    self.assertEqual([{k: w[k] for k in ("start", "duration_minutes")} for w in windows],
                                     stored_context["weekly_availability"][day])
                stored = (self.store / csv_name).read_text(encoding="utf-8")
                self.assertEqual(stored, body["schedule_csv"])
                self.assertEqual(list(csv.DictReader(io.StringIO(stored))), body["schedules"])
                external = {f"external-{row['schedule_id']}" for row in recorded["request"]["busy_schedules"]}
                self.assertEqual({row["schedule_id"] for row in body["schedules"]
                                  if row["schedule_id"].startswith("external-")}, external)

    def test_generated_revision_describes_its_rows_even_if_the_plan_is_already_edited(self):
        recorded = RECORDED["topic_errors_then_build_on_last_request"]
        self.script(recorded)
        original_create = StudyPlanStore.create
        revisions = {}

        def create_then_edit(store, content, *args, **kwargs):
            identifier = original_create(store, content, *args, **kwargs)
            snapshot = store.snapshot(identifier)
            revisions["generated"] = snapshot.revision
            edited = content.rstrip("\n") + " 수정\n"
            revisions["edited"] = store.update(snapshot, edited)
            return identifier

        with patch.object(StudyPlanStore, "create", create_then_edit):
            status, result = self.post(recorded["request"])
        self.assertEqual(status, 200, result)
        self.assertEqual(result["revision"], revisions["generated"])
        self.assertNotEqual(revisions["generated"], revisions["edited"])
        self.assertEqual(owner_store(self.plan_root).snapshot(result["schedule_csv_file"]).revision,
                         revisions["edited"])

    def test_shared_profile_context_is_captured_and_survives_later_profile_edits(self):
        from license_planner.user_availability import load_personal_availability, save_personal_availability
        recorded = RECORDED["topic_errors_then_build_on_last_request"]
        profile = Path(self.temp.name) / "profile.json"
        future_week = {"2027/01/04": {"friday": [{"start": "07:00", "duration_minutes": 30}]}}
        save_personal_availability({"weekly_availability": recorded["request"]["weekly_availability"],
                                    "availability_overrides": future_week}, profile)
        payload = copy.deepcopy(recorded["request"])
        del payload["weekly_availability"]
        self.script(recorded)
        with patch.object(api_service, "load_personal_availability", lambda: load_personal_availability(profile)):
            status, body = self.post(payload)
        self.assertEqual(status, 200, body)
        captured = body["availability_snapshot"]
        self.assertEqual(captured["availability_overrides"]["2027/01/04"]["friday"],
                         [{"start": "07:00", "duration_minutes": 30, "end": "07:30"}])

        save_personal_availability({"weekly_availability": {"sunday": [{"start": "10:00", "duration_minutes": 60}]},
                                    "availability_overrides": {}}, profile)
        status, listing = self.get("/study-plans")
        self.assertEqual(status, 200)
        listed = next(plan for plan in listing["plans"] if plan["schedule_csv_file"] == body["schedule_csv_file"])
        self.assertEqual(listed["availability_snapshot"], captured)

    def test_busy_schedule_is_excluded_from_study_blocks_over_http(self):
        """The JSON busy_schedules contract reaches the scheduler, not just the model prompt."""
        recorded = RECORDED["topic_errors_then_build_on_last_request"]
        payload = copy.deepcopy(recorded["request"])
        payload.update({
            "preparation_start": "2026/10/19/18/00",
            "exam_date": "2026/10/19/20/00",
            "weekly_availability": {"monday": [{"start": "18:00", "end": "20:00"}]},
            "busy_schedules": [{
                "schedule_id": "55",
                "start_date": "2026/10/19/18/00",
                "end_date": "2026/10/19/19/00",
                "topic": "고정 외부 일정",
            }],
        })
        profile, analysis = recorded["model_tool_calls"][:2]
        topics = ["스프레드시트 기본", "함수와 데이터 관리", "차트와 분석"]
        self.replies = [
            model_reply(profile["name"], profile["args"]),
            model_reply(analysis["name"], analysis["args"]),
            model_reply("build_study_schedule", {"daily_topic_minutes": [
                {"date": "2026/10/19", "topic": topic, "minutes": 20} for topic in topics
            ]}),
        ]

        sent_inputs = []
        scripted = PlanningAgent._ask_model

        def recording_ask_model(agent, input_items, tools):
            sent_inputs.append(json.dumps(input_items, ensure_ascii=False))
            return scripted(agent, input_items, tools)

        with patch.object(PlanningAgent, "_ask_model", recording_ask_model):
            status, body = self.post(payload)

        self.assertEqual(status, 200, body)
        self.assertEqual(self.model_requests, 3)
        busy = payload["busy_schedules"][0]
        for sent in sent_inputs:
            self.assertNotIn("busy_schedules", sent)
            self.assertNotIn(busy["topic"], sent)
            self.assertNotIn(busy["end_date"], sent)
        external = {"schedule_id": "external-55", "start_date": busy["start_date"],
                    "end_date": busy["end_date"], "topic": busy["topic"]}
        self.assertIn(external, body["schedules"])
        self.assertEqual(list(csv.DictReader(io.StringIO(body["schedule_csv"]))), body["schedules"])
        self.assertEqual((self.store / Path(body["schedule_csv_file"]).name).read_text(encoding="utf-8"),
                         body["schedule_csv"])
        busy_start = datetime.strptime(payload["busy_schedules"][0]["start_date"], WIRE_DATETIME_FORMAT)
        busy_end = datetime.strptime(payload["busy_schedules"][0]["end_date"], WIRE_DATETIME_FORMAT)
        study_rows = [row for row in body["schedules"] if row["schedule_id"].startswith("study-")]
        self.assertEqual(len(study_rows), 3)
        self.assertEqual(study_rows[0]["start_date"], "2026/10/19/19/00")
        for row in study_rows:
            start = datetime.strptime(row["start_date"], WIRE_DATETIME_FORMAT)
            end = datetime.strptime(row["end_date"], WIRE_DATETIME_FORMAT)
            self.assertFalse(start < busy_end and busy_start < end, row)

    def test_fully_busy_window_stops_before_model_call_over_http(self):
        """Calendar conflicts that remove all capacity retain the existing input-error recovery path."""
        payload = copy.deepcopy(RECORDED["one_minute_with_three_assessed_topics"]["request"])
        payload.update({
            "preparation_start": "2026/10/19/18/00",
            "exam_date": "2026/10/19/19/00",
            "weekly_availability": {"monday": [{"start": "18:00", "end": "19:00"}]},
            "busy_schedules": [{
                "schedule_id": "56",
                "start_date": "2026/10/19/18/00",
                "end_date": "2026/10/19/19/00",
                "topic": "고정 외부 일정",
            }],
        })

        status, body = self.post(payload)

        self.assertEqual(status, 422, body)
        self.assertEqual(body["error"]["code"], "INVALID_INPUT")
        self.assertIn("NOT_ENOUGH_TIME", body["error"]["message"])
        self.assertEqual(self.model_requests, 0)
        self.assertEqual(self.saved_files(), [])

    def test_unsaved_exam_metadata_returns_storage_error_without_a_plan(self):
        recorded = RECORDED["topic_errors_then_build_on_last_request"]
        self.script(recorded)
        real_replace = os.replace

        def fail_metadata(source, target):
            if str(target).endswith(".meta.json"):
                raise PermissionError("locked")
            return real_replace(source, target)

        with patch("study_plan_store.os.replace", fail_metadata):
            status, body = self.post(recorded["request"])

        self.assertEqual((status, body["error"]["code"]), (500, "STORAGE_ERROR"))
        self.assertFalse(SUCCESS_FIELDS & body.keys())
        self.assertEqual(self.saved_files(), [])

    def test_upstream_and_repeated_failures_are_not_reported_as_infeasible(self):
        request = RECORDED["topic_errors_then_build_on_last_request"]["request"]
        calls = RECORDED["topic_errors_then_build_on_last_request"]["model_tool_calls"]
        invalid = copy.deepcopy(calls[1]["args"])
        invalid["problem_topics"][0]["topics"][0]["weight"] = 0.5
        repeated = [model_reply(calls[1]["name"], invalid) for _ in range(3)]
        scenarios = {
            "provider error": [RuntimeError("OpenRouter request failed: rate limited (HTTP 429)")],
            "repeated failing analysis": [*repeated],
        }
        for label, replies in scenarios.items():
            with self.subTest(label):
                self.replies = replies
                status, body = self.post(request)
                self.assertEqual(status, 502, body)
                self.assertEqual(body["error"]["code"], "UPSTREAM_ERROR")
                self.assertNotIn("NOT_ENOUGH_TIME", body["error"]["message"])
                self.assertEqual(self.saved_files(), [])
        self.assertEqual(self.replies, repeated[2:])

        with missing_openrouter_key():
            status, body = self.post(request)
        self.assertEqual((status, body["error"]["code"]), (503, "UPSTREAM_ERROR"))
        self.assertEqual(self.saved_files(), [])

    def test_invalid_proposals_over_http_are_ignored_and_usable_time_is_filled(self):
        recorded = RECORDED["topic_errors_then_build_on_last_request"]
        profile, analysis = recorded["model_tool_calls"][:2]
        topics = ["스프레드시트 기본", "함수와 데이터 관리", "차트와 분석"]
        proposals = [
            [{"date": "2026/10/19", "topic": topics[0], "minutes": 60}],
            [{"date": "2026/10/19", "topic": topic, "minutes": 30} for topic in (topics[0], "함수과 데이터 관리", topics[2])],
            [{"date": "2026/10/20", "topic": topic, "minutes": 30} for topic in topics],
            [{"date": "2026/10/19", "topic": topic, "minutes": 50} for topic in topics],
        ]
        sent_tools = []
        self.replies = [model_reply(profile["name"], profile["args"]), model_reply(analysis["name"], analysis["args"]),
                        *(model_reply("build_study_schedule", {"daily_topic_minutes": plan}) for plan in proposals)]

        def recording_ask_model(agent, input_items, tools):
            sent_tools.append(tools)
            return self.replies.pop(0)

        with patch.object(PlanningAgent, "_ask_model", recording_ask_model):
            status, body = self.post(recorded["request"])

        self.assertEqual(status, 200, body)
        self.assertEqual((len(sent_tools), len(self.replies)), (3, 3))
        for tools in sent_tools:
            build = next(tool for tool in tools if tool["name"] == "build_study_schedule")
            self.assertEqual(build["parameters"]["properties"], {})
        self.assertEqual({row["topic"] for row in body["schedules"]}, set(topics))
        # The proposals are ignored; the backend plans the usable time minus P9 buffer time.
        self.assertEqual(planned_minutes_by_date(body["schedules"]),
                         {"2026/10/19": 120, "2026/10/21": 120, "2026/10/23": 120,
                          "2026/10/28": 120, "2026/10/30": 60})
        self.assertNotIn("여유 시간", body["agent_summary"])

    def test_complete_onboarding_selection_plans_every_reviewed_topic_over_http(self):
        status, bank = self.get("/certifications/computer_specialist_level_2/questions")
        self.assertEqual(status, 200, bank)
        computer_general = {"컴퓨터 시스템 활용", "인터넷 자료 활용", "컴퓨터 시스템 보호"}
        reviewed = {question["id"]: question["topic"]
                    for question in _onboarding_selection("computer_specialist_level_2")[1]}
        payload = copy.deepcopy(RECORDED["topic_errors_then_build_on_last_request"]["request"])
        payload["assessment_results"]["results"] = [
            {"problem_id": question["id"], "question": question["prompt"], "choices": question["choices"],
             "correct_answer": question["correct_answer"],
             "user_answer": question["correct_answer"] if reviewed[question["id"]] not in computer_general
             else next(key for key in question["choices"] if key != question["correct_answer"]),
             "is_correct": reviewed[question["id"]] not in computer_general,
             "possible_score": question["possible_score"]}
            for question in bank["questions"]]
        topics = list(dict.fromkeys(reviewed.values()))
        days = ("2026/10/19", "2026/10/21", "2026/10/23")
        self.replies = [model_reply("analyze_exam_results", {}),
                        model_reply("build_study_schedule", {"daily_minutes": [
                            {"date": day, "minutes": minutes}
                            for day, minutes in zip(days, (90, 90, 60))]})]

        status, body = self.post(payload)

        self.assertEqual(status, 200, body)
        self.assertEqual(len(bank["questions"]), 18)
        self.assertEqual(len(topics), 8)
        self.assertEqual({row["topic"] for row in body["schedules"]}, set(topics))
        # The model's 240-minute daily_minutes are ignored; the usable time minus P9 buffer time is planned.
        self.assertEqual(planned_minutes_by_date(body["schedules"]),
                         {"2026/10/19": 120, "2026/10/21": 120, "2026/10/23": 120,
                          "2026/10/28": 120, "2026/10/30": 60})
        self.assertEqual([call["tool"] for call in body["tool_calls"]],
                         ["analyze_exam_results", "build_study_schedule"])
        self.assertEqual(self.replies, [])
        self.assertEqual(len(self.saved_files()), 2)

    def test_professional_exam_selection_plans_its_subject_topics_over_http(self):
        certification_id = "real_estate_agent_first_exam"
        status, bank = self.get(f"/certifications/{certification_id}/questions")
        self.assertEqual(status, 200, bank)
        reviewed = {question["id"]: question["topic"] for question in _onboarding_selection(certification_id)[1]}
        weak = "부동산학개론"
        payload = copy.deepcopy(RECORDED["topic_errors_then_build_on_last_request"]["request"])
        payload["certification_id"] = certification_id
        payload["assessment_results"]["certification_id"] = certification_id
        payload["assessment_results"]["results"] = self.bank_results(
            bank["questions"], correct=lambda question: reviewed[question["id"]] != weak)
        days = ("2026/10/19", "2026/10/21", "2026/10/23")
        self.replies = [model_reply("analyze_exam_results", {}),
                        model_reply("build_study_schedule", {"daily_minutes": [
                            {"date": day, "minutes": minutes}
                            for day, minutes in zip(days, (90, 90, 60))]})]

        status, body = self.post(payload)

        self.assertEqual(status, 200, body)
        self.assertEqual({row["topic"] for row in body["schedules"]},
                         {"부동산학개론", "민법 및 민사특별법 중 부동산중개에 관련되는 규정"})
        self.assertEqual([call["tool"] for call in body["tool_calls"]],
                         ["analyze_exam_results", "build_study_schedule"])
        self.assertEqual(self.replies, [])

    def bank_results(self, questions, *, correct=lambda question: True):
        return [{"problem_id": question["id"], "question": question["prompt"],
                 "choices": {**question["choices"], "UNKNOWN": "모르겠음"},
                 "correct_answer": question["correct_answer"],
                 "user_answer": question["correct_answer"] if correct(question) else "UNKNOWN",
                 "is_correct": correct(question), "possible_score": question["possible_score"]}
                for question in questions]

    def test_original_five_over_http_use_reviewed_topics_without_classification(self):
        _, bank = self.get("/certifications/computer_specialist_level_2/questions")
        payload = copy.deepcopy(RECORDED["topic_errors_then_build_on_last_request"]["request"])
        payload["assessment_results"]["results"] = self.bank_results(bank["questions"][:5],
                                                                     correct=lambda question: question["id"] != 4)
        topics = ["스프레드시트 기본", "함수와 데이터 관리", "차트와 분석"]
        self.replies = [model_reply("analyze_exam_results", {}),
                        model_reply("build_study_schedule", {"daily_topic_minutes": [
                            {"date": "2026/10/19", "topic": topic, "minutes": 30} for topic in topics]})]

        status, body = self.post(payload)

        self.assertEqual(status, 200, body)
        self.assertEqual(body["tool_calls"][0], {"tool": "analyze_exam_results", "arguments": {}})
        self.assertEqual({row["topic"] for row in body["schedules"]}, set(topics))
        self.assertEqual((self.model_requests, self.replies), (2, []))

    def test_mixed_reviewed_and_custom_questions_over_http_classify_only_the_custom_question(self):
        _, bank = self.get("/certifications/computer_specialist_level_2/questions")
        payload = copy.deepcopy(RECORDED["topic_errors_then_build_on_last_request"]["request"])
        custom = {"problem_id": 501, "question": "사용자 정의 보안 문항", "choices": {"A": "가", "B": "나"},
                  "correct_answer": "A", "user_answer": "B", "is_correct": False, "possible_score": 1}
        payload["assessment_results"]["results"] = [*self.bank_results(bank["questions"][12:14]), custom]
        rejected_remap = [{"problem_id": 13, "topics": [{"topic": "컴퓨터 시스템 보호", "weight": 1}]}]
        mapping = [{"problem_id": 501, "topics": [{"topic": "컴퓨터 시스템 보호", "weight": 1}]}]
        sent = []
        scripted = PlanningAgent._ask_model
        self.replies = [model_reply("analyze_exam_results", {"problem_topics": rejected_remap}),
                        model_reply("analyze_exam_results", {"problem_topics": mapping}),
                        model_reply("build_study_schedule", {"daily_topic_minutes": [
                            {"date": "2026/10/19", "topic": "컴퓨터 시스템 보호", "minutes": 60}]})]

        def recording_ask_model(agent, input_items, tools):
            sent.append(copy.deepcopy(input_items))
            return scripted(agent, input_items, tools)

        with patch.object(PlanningAgent, "_ask_model", recording_ask_model):
            status, body = self.post(payload)

        self.assertEqual(status, 200, body)
        metadata = json.loads(sent[0][0]["content"].split("Input metadata: ", 1)[1])
        self.assertEqual([row["problem_id"] for row in metadata["assessment_results"]], [501])
        self.assertEqual((metadata["submitted_question_count"], metadata["reviewed_question_count"]), (3, 2))
        analysis = json.loads(sent[2][-1]["output"])["result"]
        self.assertEqual((analysis["total_possible_score"], analysis["total_earned_score"]), (3, 2))
        self.assertEqual({row["topic"] for row in body["schedules"]}, {"컴퓨터 시스템 보호"})
        self.assertEqual(len(self.saved_files()), 2)

    def test_missing_configured_selection_fails_without_model_classification(self):
        from test_support.question_banks import level_2_bank, temporary_question_bank

        document = level_2_bank()
        del document["onboarding_question_ids"]
        payload = copy.deepcopy(RECORDED["topic_errors_then_build_on_last_request"]["request"])
        with temporary_question_bank(document):
            status, body = self.post(payload)

        self.assertEqual((status, body["error"]["code"]), (500, "INTERNAL_ERROR"), body)
        self.assertEqual((self.model_requests, self.saved_files()), (0, []))


if __name__ == "__main__":
    unittest.main()
