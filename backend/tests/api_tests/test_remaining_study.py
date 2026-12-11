"""Remaining-work re-planning over the real HTTP handler with temporary plan storage."""
import copy
import json
import tempfile
import threading
import unittest
from datetime import datetime
from http.server import ThreadingHTTPServer
from pathlib import Path
from unittest.mock import patch
from urllib.error import HTTPError
from urllib.parse import quote
from urllib.request import Request, urlopen

import api_service
from api_server import DEFAULT_API_CONFIG, make_handler
from schedule_adjuster.csv_io import parse_schedule_rows, render_schedule_csv
from study_availability import parse_availability_context
from study_plan_store import StudyPlanStore
from test_support.admission import roomy_admission
from test_support.device_tokens import bearer, owner_store
from tests.api_tests import test_plan_updates as batch_tests

PREPARATION = datetime(2026, 11, 16, 0, 0)
EXAM = datetime(2026, 12, 7, 0, 0)
FROZEN_NOW = datetime(2026, 11, 16, 20, 30)
WEEKLY = {"monday": [{"start": "18:00", "duration_minutes": 120}],
          "tuesday": [{"start": "18:00", "duration_minutes": 60}],
          "wednesday": [{"start": "18:00", "duration_minutes": 60}]}
OVERRIDES = {"2026/11/23": {}}
TOPIC = "함수와 데이터 관리"
ROWS = [
    {"schedule_id": "study-1", "start_date": "2026/11/16/18/00", "end_date": "2026/11/16/19/00", "topic": TOPIC},
    {"schedule_id": "study-2", "start_date": "2026/11/16/19/00", "end_date": "2026/11/16/20/00", "topic": "차트"},
    {"schedule_id": "external-3", "start_date": "2026/11/17/18/00", "end_date": "2026/11/17/18/30", "topic": ""},
    {"schedule_id": "study-4", "start_date": "2026/11/17/18/30", "end_date": "2026/11/17/19/00", "topic": TOPIC},
    {"schedule_id": "study-6", "start_date": "2026/11/18/18/00", "end_date": "2026/11/18/19/00",
     "topic": "데이터베이스"},
]
INSTRUCTIONS = [{"schedule_id": "study-1", "remaining_minutes": 60, "replacement_schedule_id": "study-1"},
                {"schedule_id": "study-4", "remaining_minutes": 10, "replacement_schedule_id": "study-7"}]
EXPECTED = {
    "study-2": ROWS[1], "external-3": ROWS[2], "study-6": ROWS[4],
    # The hour waits for the week after the empty week; the 10-minute remainder is too short to stand alone in
    # Tuesday's freed half hour, so it extends that hour into one 70-minute session.
    "study-7": {"schedule_id": "study-7", "start_date": "2026/11/30/19/00", "end_date": "2026/11/30/19/10",
                "topic": TOPIC},
    "study-1": {"schedule_id": "study-1", "start_date": "2026/11/30/18/00", "end_date": "2026/11/30/19/00",
                "topic": TOPIC},
}


class ProviderUsed(AssertionError):
    pass


def forbidden(*args, **kwargs):
    raise ProviderUsed("remaining mode must not construct an agent or read the shared profile")


class RemainingStudyApiTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.plan_root = Path(self.temp.name) / "plans"
        self.profile = Path(self.temp.name) / "profile.json"
        self.profile.write_text(json.dumps({"friday": [{"start": "09:00", "duration_minutes": 60}]}),
                                encoding="utf-8")
        context = parse_availability_context({"weekly_availability": WEEKLY, "availability_overrides": OVERRIDES})
        self.csv = render_schedule_csv(parse_schedule_rows(ROWS))
        self.store = owner_store(self.plan_root)
        self.root = self.store.directory
        self.plan = self.store.create(self.csv, EXAM, preparation_start=PREPARATION, availability=context)
        self.other = self.store.create(self.csv, EXAM, preparation_start=PREPARATION, availability=context)
        for name in ("AdjustmentAgent", "PlanningAgent", "load_adjuster_availability"):
            self.patch(name, forbidden)
        self.patch("STUDY_PLAN_OUTPUT_DIR", self.plan_root)
        self.patch("current_korea_minute", lambda: FROZEN_NOW)
        self.start_server()
        self.before = self.files()

    def patch(self, name, value):
        patcher = patch.object(api_service, name, value)
        patcher.start()
        self.addCleanup(patcher.stop)

    def start_server(self):
        handler = make_handler(DEFAULT_API_CONFIG, roomy_admission())
        handler.log_message = lambda *args: None
        server = ThreadingHTTPServer(("127.0.0.1", 0), handler)
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        self.addCleanup(lambda: (server.shutdown(), server.server_close(), thread.join(timeout=3)))
        self.server = server

    def call(self, path, payload=None):
        data = None if payload is None else json.dumps(payload).encode()
        request = Request(f"http://127.0.0.1:{self.server.server_port}/api/v1{path}", data=data,
                          headers={"Content-Type": "application/json", **bearer()})
        try:
            response = urlopen(request, timeout=10)
        except HTTPError as error:
            response = error
        with response:
            return response.status, json.loads(response.read().decode())

    def files(self):
        return {path.name: path.read_bytes() for path in self.root.iterdir()} | {"profile": self.profile.read_bytes()}

    def csv_name(self, identifier):
        return identifier.rsplit("/", 1)[1]

    def payload(self, **fields):
        return {"mode": "remaining", "schedule_csv_file": self.plan, "schedules": copy.deepcopy(ROWS),
                "weekly_availability": copy.deepcopy(WEEKLY), "availability_overrides": copy.deepcopy(OVERRIDES),
                "preparation_start": "2026/11/16/00/00", "exam_date": "2026/12/07/00/00",
                "replan_from": "2026/11/16/20/31", "remaining_sessions": copy.deepcopy(INSTRUCTIONS), **fields}

    def assert_rejected(self, payload, status, code):
        response_status, result = self.call("/schedules/adjust", payload)
        self.assertEqual((response_status, result["error"]["code"]), (status, code), result)
        self.assertEqual(self.files(), self.before)
        return result

    def assert_only_selected_csv_changed(self, identifier):
        name = self.csv_name(identifier)
        after = self.files()
        self.assertEqual({k: v for k, v in after.items() if k != name},
                         {k: v for k, v in self.before.items() if k != name})

    def test_complete_batch_is_saved_once_and_read_back_after_restart(self):
        with patch.object(StudyPlanStore, "update", autospec=True, side_effect=StudyPlanStore.update) as update:
            status, result = self.call("/schedules/adjust", self.payload())
        self.assertEqual(status, 200, result)
        self.assertEqual(update.call_count, 1)
        self.assertEqual({row["schedule_id"]: row for row in result["schedules"]}, EXPECTED)
        self.assertEqual((result["action"], result["tool_calls"]), ("replanned_remaining", []))
        self.assertEqual(result["agent_summary"], "남은 공부 2개, 총 70분을 다시 배치했어요.")
        self.assertEqual(result["schedule_csv_file"], self.plan)
        self.assertEqual(result["schedule_csv_url"], f"/api/v1/study-plans/{self.csv_name(self.plan)}")
        self.assertEqual(result["availability_snapshot"]["availability_overrides"]["2026/11/23"]["monday"], [])
        self.assertNotIn("target_schedule_id", result)
        self.assert_only_selected_csv_changed(self.plan)

        # A fresh store and server see the same rows; another valid request continues from them.
        self.store = StudyPlanStore(self.root)
        self.start_server()
        status, listing = self.call("/study-plans?schedule_csv_file=" + quote(self.plan, safe=""))
        self.assertEqual(status, 200)
        self.assertEqual(listing["plans"][0]["schedules"], result["schedules"])
        self.assertEqual(self.store.download(self.csv_name(self.plan))[0], result["schedule_csv"])
        self.before = self.files()
        status, second = self.call("/schedules/adjust", self.payload(
            schedules=result["schedules"],
            remaining_sessions=[{"schedule_id": "study-7", "remaining_minutes": 10,
                                 "replacement_schedule_id": "study-7"}]))
        self.assertEqual(status, 200, second)
        self.assertEqual(next(r for r in second["schedules"] if r["schedule_id"] == "study-7")["start_date"],
                         "2026/11/30/19/00")
        self.assert_only_selected_csv_changed(self.plan)

    def test_automatic_and_manual_requests_keep_their_contracts(self):
        status, result = self.call("/schedules/adjust", {
            "mode": "manual", "schedule_csv_file": self.plan, "schedule_id": "study-6",
            "schedules": copy.deepcopy(ROWS), "new_start_date": "2026/11/24/18/00",
            "confirm_outside_availability": True})
        self.assertEqual(status, 200, result)
        self.assertEqual((result["action"], result["target_schedule_id"]), ("rescheduled_study", "study-6"))
        # Without a mode the request is still automatic, which needs a model and a single target.
        result = self.assert_rejected_after_reset({"schedule_csv_file": self.other, "schedules": copy.deepcopy(ROWS),
                                                   "remaining_sessions": copy.deepcopy(INSTRUCTIONS)})
        self.assertIn("schedule_id", result["error"]["message"])

    def assert_rejected_after_reset(self, payload):
        self.before = self.files()
        return self.assert_rejected(payload, 422, "INVALID_INPUT")

    def test_malformed_mode_specific_fields_are_invalid_input(self):
        variants = {}
        for field in ("schedule_csv_file", "schedules", "weekly_availability", "availability_overrides",
                      "preparation_start", "exam_date", "replan_from", "remaining_sessions"):
            variants[f"missing {field}"] = {k: v for k, v in self.payload().items() if k != field}
            variants[f"null {field}"] = self.payload(**{field: None})
        for field, value in (("schedule_id", "study-1"), ("new_start_date", "2026/11/24/18/00"),
                             ("confirm_outside_availability", False), ("schedule_id", None)):
            variants[f"single-target {field}={value}"] = self.payload(**{field: value})

        def session(**fields):
            return self.payload(remaining_sessions=[{**INSTRUCTIONS[0], **fields}])
        variants |= {
            "empty instructions": self.payload(remaining_sessions=[]),
            "instructions object": self.payload(remaining_sessions={"study-1": 60}),
            "instruction not object": self.payload(remaining_sessions=["study-1"]),
            "extra instruction key": session(status="missed"),
            "missing instruction key": self.payload(remaining_sessions=[{"schedule_id": "study-1",
                                                                         "remaining_minutes": 60}]),
            "boolean minutes": session(remaining_minutes=True),
            "fractional minutes": session(remaining_minutes=59.5),
            "integral float minutes": session(remaining_minutes=60.0),
            "string minutes": session(remaining_minutes="60"),
            "zero minutes": session(remaining_minutes=0),
            "negative minutes": session(remaining_minutes=-10),
            "more minutes than scheduled": session(remaining_minutes=61),
            "numeric source ID": session(schedule_id=1),
            "unknown source": session(schedule_id="study-9", replacement_schedule_id="study-9"),
            "external source": session(schedule_id="external-3", replacement_schedule_id="study-7"),
            "duplicate source": self.payload(remaining_sessions=[
                {**INSTRUCTIONS[1]}, {**INSTRUCTIONS[1], "replacement_schedule_id": "study-8"}]),
            "kept ID with shorter remainder": session(remaining_minutes=20),
            "fresh ID below current": session(remaining_minutes=20, replacement_schedule_id="study-5"),
            "fresh ID equal to another current row": session(remaining_minutes=20, replacement_schedule_id="study-6"),
            "replacement is an external ID": session(remaining_minutes=20, replacement_schedule_id="external-8"),
            "duplicate replacement": self.payload(remaining_sessions=[
                {**INSTRUCTIONS[0], "remaining_minutes": 20, "replacement_schedule_id": "study-7"},
                INSTRUCTIONS[1]]),
            "malformed replan_from": self.payload(replan_from="2026/11/16 20:31"),
            "mismatched exam date": self.payload(exam_date="2026/12/08/00/00"),
            "mismatched preparation start": self.payload(preparation_start="2026/11/15/00/00"),
            "mismatched base week": self.payload(weekly_availability={"monday": [
                {"start": "18:00", "duration_minutes": 60}]}),
            "mismatched override weeks": self.payload(availability_overrides={}),
            "invalid identifier": self.payload(schedule_csv_file="../study_plan_x.csv"),
            "unknown mode": self.payload(mode="remaining_all"),
        }
        for name, payload in variants.items():
            with self.subTest(name):
                self.assert_rejected(payload, 422, "INVALID_INPUT")

    def test_semantically_equal_context_in_another_form_is_accepted(self):
        reordered = {"wednesday": [{"start": "18:00", "end": "19:00"}],
                     "tuesday": [{"start": "18:00", "duration_minutes": 60, "end": "19:00"}],
                     "monday": [{"start": "18:00", "end": "20:00"}]}
        empty_week = {day: [] for day in ("monday", "tuesday", "wednesday", "thursday", "friday",
                                          "saturday", "sunday")}
        status, result = self.call("/schedules/adjust", self.payload(
            weekly_availability=reordered, availability_overrides={"2026/11/23": empty_week}))
        self.assertEqual(status, 200, result)

    def test_plans_without_full_retained_context_need_recreation(self):
        exam_only = self.store.create(self.csv, EXAM)
        csv_only = self.store.create(self.csv)
        self.before = self.files()
        for identifier in (exam_only, csv_only):
            with self.subTest(identifier=identifier):
                result = self.assert_rejected(self.payload(schedule_csv_file=identifier), 422, "INVALID_INPUT")
                self.assertIn("Create a new plan", result["error"]["message"])

    def test_damaged_metadata_is_a_storage_error(self):
        metadata = self.root / (Path(self.csv_name(self.plan)).stem + ".meta.json")
        metadata.write_text("{\"version\": 2}", encoding="utf-8")
        self.before = self.files()
        self.assert_rejected(self.payload(), 500, "STORAGE_ERROR")

    def test_no_whole_fit_rejects_the_batch_after_an_earlier_fit(self):
        # study-1 fits Wednesday 12/2; study-6 has no free window left before the 12/7 exam.
        result = self.assert_rejected(self.payload(
            replan_from="2026/12/02/00/00",
            remaining_sessions=[INSTRUCTIONS[0], {"schedule_id": "study-6", "remaining_minutes": 60,
                                                  "replacement_schedule_id": "study-6"}]),
            422, "INVALID_INPUT")
        self.assertIn("NOT_ENOUGH_TIME", result["error"]["message"])
        self.assertIn("'study-6'", result["error"]["message"])

    def test_stale_rows_missing_plan_and_changes_before_commit(self):
        stale = self.payload()
        stale["schedules"][1]["topic"] = "changed"
        self.assert_rejected(stale, 409, "PLAN_CONFLICT")
        self.assert_rejected(self.payload(
            schedule_csv_file="license_planner/output/study_plan_20990101T000000_deadbeef.csv"), 404, "PLAN_NOT_FOUND")

        original = api_service.place_remaining_sessions
        csv_path = self.root / self.csv_name(self.plan)
        metadata = self.root / (Path(self.csv_name(self.plan)).stem + ".meta.json")
        for changed in (csv_path, metadata):
            with self.subTest(changed=changed.name):
                newer = changed.read_bytes() + b"\n"

                def change_then_place(*args, **kwargs):
                    changed.write_bytes(newer)
                    return original(*args, **kwargs)
                with patch.object(api_service, "place_remaining_sessions", change_then_place):
                    status, result = self.call("/schedules/adjust", self.payload())
                self.assertEqual((status, result["error"]["code"]), (409, "PLAN_CONFLICT"))
                self.assertEqual(changed.read_bytes(), newer)
                changed.write_bytes(self.before[changed.name])
        self.assertEqual(self.files(), self.before)

    def test_failed_atomic_replace_preserves_the_plan(self):
        with patch("study_plan_store.os.replace", side_effect=PermissionError("locked")):
            self.assert_rejected(self.payload(), 500, "STORAGE_ERROR")
        self.assertEqual(list(self.root.glob("*.tmp")), [])


    def confirmed_payload(self, starts=("2026/11/17/10/00", "2026/11/17/11/00"), **fields):
        payload = self.payload(confirm_outside_availability=True, **fields)
        for item, start in zip(payload["remaining_sessions"], starts):
            item["new_start_date"] = start
        return payload

    def test_confirmed_destinations_are_exact_and_touching_is_allowed(self):
        payload = self.confirmed_payload()
        with patch.object(api_service, "place_remaining_sessions", side_effect=AssertionError("must not search")), \
                patch.object(StudyPlanStore, "update", autospec=True, side_effect=StudyPlanStore.update) as update:
            status, result = self.call("/schedules/adjust", payload)
        self.assertEqual(status, 200, result)
        self.assertEqual(update.call_count, 1)
        rows = {row["schedule_id"]: row for row in result["schedules"]}
        self.assertEqual(rows["study-1"]["start_date"], "2026/11/17/10/00")
        self.assertEqual(rows["study-7"]["start_date"], "2026/11/17/11/00")
        self.assertEqual(rows["study-7"]["end_date"], "2026/11/17/11/10")
        self.assertEqual(rows["study-7"]["topic"], TOPIC)
        for row in (ROWS[1], ROWS[2], ROWS[4]):
            self.assertEqual(rows[row["schedule_id"]], row)
        self.assertEqual(result["tool_calls"], [])
        self.assert_only_selected_csv_changed(self.plan)

    def test_partial_malformed_and_nonboolean_destinations_preserve_bytes(self):
        partial = self.confirmed_payload()
        del partial["remaining_sessions"][1]["new_start_date"]
        cases = [partial]
        for value in (None, 7, True, "2026-11-17T10:00", "2026/11/31/10/00"):
            malformed = self.confirmed_payload()
            malformed["remaining_sessions"][0]["new_start_date"] = value
            cases.append(malformed)
        for value in (None, 0, "true"):
            nonboolean = self.confirmed_payload()
            nonboolean["confirm_outside_availability"] = value
            cases.append(nonboolean)
        for payload in cases:
            with self.subTest(payload=payload):
                self.assert_rejected(payload, 422, "INVALID_INPUT")

    def test_confirmed_movement_rejections_are_ordered_and_atomic(self):
        cases = [
            (("2026/11/16/20/30", "2026/11/17/11/00"), "MANUAL_MOVE_IN_PAST", {}),
            (("2026/11/15/10/00", "2026/11/17/11/00"), "BEFORE_PREPARATION_START", {"clock": datetime(2026, 11, 14)}),
            (("2026/11/17/10/00", "2026/11/17/11/00"), "INVALID_INPUT", {"replan_from": "2026/11/17/12/00"}),
            (("2026/12/06/23/01", "2026/11/17/11/00"), "EXAM_BOUND_EXCEEDED", {}),
            (("2026/11/17/10/00", "2026/11/18/18/10"), "STUDY_SESSION_OVERLAP", {}),
            (("2026/11/17/10/00", "2026/11/17/10/59"), "STUDY_SESSION_OVERLAP", {}),
            (("2026/11/17/10/00", "2026/11/17/18/00"), "EXTERNAL_EVENT_OVERLAP", {}),
            (("2026/11/17/10/00", "2026/11/17/11/00"), "OUTSIDE_STUDY_WINDOWS", {"consent": False}),
        ]
        for starts, code, options in cases:
            with self.subTest(code=code, starts=starts):
                payload = self.confirmed_payload(starts)
                payload["confirm_outside_availability"] = options.get("consent", True)
                if "replan_from" in options:
                    payload["replan_from"] = options["replan_from"]
                with patch.object(api_service, "current_korea_minute", lambda: options.get("clock", FROZEN_NOW)):
                    self.assert_rejected(payload, 422, code)
        for consent in (None, False):
            payload = self.confirmed_payload()
            if consent is None:
                del payload["confirm_outside_availability"]
            else:
                payload["confirm_outside_availability"] = consent
            self.assert_rejected(payload, 422, "OUTSIDE_STUDY_WINDOWS")
        self.assert_rejected(self.confirmed_payload(confirm_external_overlap=True), 422, "INVALID_INPUT")

    def test_confirmed_exam_edge_and_inside_window_need_no_exception(self):
        payload = self.confirmed_payload(("2026/11/30/18/00", "2026/11/30/19/00"))
        del payload["confirm_outside_availability"]
        status, result = self.call("/schedules/adjust", payload)
        self.assertEqual(status, 200, result)
        # A separate plan accepts ending exactly at the deadline with consent.
        payload = self.confirmed_payload(("2026/12/06/23/00", "2026/11/17/11/00"), schedule_csv_file=self.other)
        status, result = self.call("/schedules/adjust", payload)
        self.assertEqual(status, 200, result)
        self.assertEqual(next(row for row in result["schedules"] if row["schedule_id"] == "study-1")["end_date"], "2026/12/07/00/00")

    def test_competing_confirmed_update_preserves_newer_csv_or_metadata(self):
        original = api_service.validate_remaining_destinations
        csv_path = self.root / self.csv_name(self.plan)
        metadata = self.root / (Path(self.csv_name(self.plan)).stem + ".meta.json")
        for changed in (csv_path, metadata):
            with self.subTest(changed=changed.name):
                newer = changed.read_bytes() + b"\n"
                def change_then_validate(*args, **kwargs):
                    changed.write_bytes(newer)
                    return original(*args, **kwargs)
                with patch.object(api_service, "validate_remaining_destinations", change_then_validate):
                    status, result = self.call("/schedules/adjust", self.confirmed_payload())
                self.assertEqual((status, result["error"]["code"]), (409, "PLAN_CONFLICT"))
                self.assertEqual(changed.read_bytes(), newer)
                changed.write_bytes(self.before[changed.name])
        self.assertEqual(self.files(), self.before)


PREVIEW_EXAMPLE = {
    "sources": [{"schedule_id": "study-7", "remaining_minutes": 120}],
    "replan_from": "2026/11/20/12/00", "first_new_study_id": "study-10", "exam_date": "2026/12/04/00/00",
    "weekly_availability": batch_tests._every_day(90), "availability_overrides": {},
    "busy_intervals": [{"start_date": "2026/11/25/19/00", "end_date": "2026/11/25/20/00"}],
}
# The period is long enough to keep recovery time, so pieces are at most an hour.
PREVIEW_PLACEMENTS = [
    {"schedule_id": "study-10", "source_schedule_id": "study-7", "start_date": "2026/11/20/19/00",
     "end_date": "2026/11/20/20/00", "topic": "정보 보안"},
    {"schedule_id": "study-11", "source_schedule_id": "study-7", "start_date": "2026/11/20/20/00",
     "end_date": "2026/11/20/20/30", "topic": "정보 보안"},
    {"schedule_id": "study-12", "source_schedule_id": "study-7", "start_date": "2026/11/22/20/00",
     "end_date": "2026/11/22/20/30", "topic": "정보 보안"},
]


class RemainingPreviewTests(unittest.TestCase):
    """Read-only remaining-work proposals and their batch commit."""

    setUp = batch_tests.BatchEditTests.setUp
    call, create, files, readback, batch, assert_rejected, commit = (
        batch_tests.BatchEditTests.call, batch_tests.BatchEditTests.create, batch_tests.BatchEditTests.files, batch_tests.BatchEditTests.readback,
        batch_tests.BatchEditTests.batch, batch_tests.BatchEditTests.assert_rejected, batch_tests.BatchEditTests.commit)

    def preview(self, identifier=None, **fields):
        return {**self.batch(identifier, **fields), "mode": "remaining_preview"}

    def edited_plan(self):
        self.commit(self.batch(**copy.deepcopy(batch_tests.BATCH_EXAMPLE)))
        self.before = self.files()

    def test_documented_preview_and_commit(self):
        self.edited_plan()
        base = self.readback()["revision"]
        status, result = self.call("/schedules/adjust", self.preview(**copy.deepcopy(PREVIEW_EXAMPLE)))
        self.assertEqual(status, 200, result)
        self.assertEqual(result["placements"], PREVIEW_PLACEMENTS)
        self.assertEqual((result["action"], result["revision"], result["exam_date"], result["tool_calls"]),
                         ("remaining_preview", base, "2026/12/04/00/00", []))
        self.assertEqual(result["agent_summary"], "남은 공부 1개, 총 120분을 일정 3개로 나눠 배치할 수 있어요.")
        preview_explanation = result["allocation_explanation"]
        self.assertEqual(preview_explanation["after_total_minutes"], sum(t["after_minutes"] for t in preview_explanation["topics"]))
        self.assertTrue(all(t["reasons"] for t in preview_explanation["topics"]))
        topic = next(t for t in preview_explanation["topics"] if t["topic"] == "정보 보안")
        self.assertEqual(topic["remaining_minutes"], 120)

        self.assertEqual(result["availability_snapshot"]["weekly_availability"]["monday"],
                         [{"start": "19:00", "duration_minutes": 90, "end": "20:30"}])
        self.assertNotIn("study-7", {row["schedule_id"] for row in result["schedules"]})
        self.assertEqual(self.files(), self.before)
        placements = [{key: item[key] for key in ("schedule_id", "source_schedule_id", "start_date", "end_date")}
                      for item in PREVIEW_PLACEMENTS]
        placements[1].update(start_date="2026/11/23/19/00", end_date="2026/11/23/19/30")
        commit = {"exam_date": "2026/12/04/00/00", "weekly_availability": batch_tests._every_day(90),
                  "availability_overrides": {}, "keep_after_exam_ids": ["study-5"],
                  "remaining": {"replan_from": "2026/11/20/12/00", "sources": PREVIEW_EXAMPLE["sources"],
                                "placements": placements},
                  "busy_intervals": PREVIEW_EXAMPLE["busy_intervals"]}
        # A fresh store instance (as after a restart) accepts the same base.
        result = self.commit({"mode": "batch", "schedule_csv_file": self.identifier, "base_revision": base, **commit})
        self.assertEqual(result["allocation_explanation"]["topics"], preview_explanation["topics"])
        rows = {row["schedule_id"]: row for row in result["schedules"]}
        self.assertNotIn("study-7", rows)
        self.assertEqual((rows["study-11"]["start_date"], rows["study-11"]["topic"]), ("2026/11/23/19/00", "정보 보안"))
        self.assertEqual(self.readback()["exam_date"], "2026/12/04/00/00")
        self.before = self.files()
        stale = {"mode": "batch", "schedule_csv_file": self.identifier, "base_revision": base, **commit}
        self.assert_rejected(stale, 409, "PLAN_CONFLICT")
        self.assert_rejected({**self.preview(**copy.deepcopy(PREVIEW_EXAMPLE)), "base_revision": base},
                             409, "PLAN_CONFLICT")

        # A later remaining edit uses the stored exam bound and preserves the kept row.
        sources = [{"schedule_id": "study-2", "remaining_minutes": 60}]
        replan_from = "2026/11/20/12/00"
        status, later_preview = self.call("/schedules/adjust", self.preview(
            sources=sources, replan_from=replan_from, first_new_study_id="study-13"))
        self.assertEqual(status, 200, later_preview)
        kept = rows["study-5"]
        self.assertIn(kept, later_preview["schedules"])
        placements = [{key: item[key] for key in ("schedule_id", "source_schedule_id", "start_date", "end_date")}
                      for item in later_preview["placements"]]
        later_commit = self.commit(self.batch(remaining={
            "replan_from": replan_from, "sources": sources, "placements": placements,
        }))
        self.assertIn(kept, later_commit["schedules"])
        self.assertEqual(later_commit["revision"], self.readback()["revision"])

    def sources(self, *pairs, identifier=None, **fields):
        return self.preview(identifier, sources=[{"schedule_id": s, "remaining_minutes": m} for s, m in pairs],
                            replan_from="2026/11/20/12/00", first_new_study_id="study-10", **fields)

    def placed(self, payload):
        status, result = self.call("/schedules/adjust", payload)
        self.assertEqual(status, 200, result)
        self.assertEqual(self.files(), self.before)
        return [(p["start_date"], p["end_date"]) for p in result["placements"]]

    def test_whole_fit_short_sources_and_remainders(self):
        # A source that fits whole is not split; the first date is kept free for recovery.
        self.assertEqual(self.placed(self.sources(("study-7", 120))), [("2026/11/23/19/30", "2026/11/23/21/30")])
        narrow = {"weekly_availability": batch_tests._every_day(90), "availability_overrides": {}}
        # 100 minutes in 90-minute windows: 40 + 30 + 30, since pieces are at most an hour and none is under 30 minutes.
        self.assertEqual(self.placed(self.sources(("study-7", 100), **narrow)),
                         [("2026/11/20/19/00", "2026/11/20/19/40"), ("2026/11/20/20/00", "2026/11/20/20/30"),
                          ("2026/11/21/20/00", "2026/11/21/20/30")])
        # A source under 60 minutes is never split.
        tiny = {"weekly_availability": batch_tests._every_day(40), "availability_overrides": {}}
        result = self.assert_rejected(self.sources(("study-6", 30), ("study-5", 50), **tiny),
                                      422, "INVALID_INPUT")
        self.assertIn("NOT_ENOUGH_TIME", result["error"]["message"])
        # A 10-minute source joins an existing session rather than standing alone.
        self.assertEqual(self.placed(self.sources(("study-6", 10))), [("2026/11/21/20/00", "2026/11/21/20/10")])

    def test_split_preview_does_not_count_one_overnight_window_twice(self):
        overnight = [{"start": "23:00", "duration_minutes": 90}]
        result = self.assert_rejected(self.sources(
            ("study-7", 120), exam_date="2026/11/22/00/00", weekly_availability={"friday": overnight},
            availability_overrides={}), 422, "INVALID_INPUT")
        self.assertIn("NOT_ENOUGH_TIME", result["error"]["message"])

    def test_automatic_previews_can_attach_short_work_before_existing_study(self):
        self.now = datetime(2026, 11, 20, 18, 11)
        rows = [
            {"schedule_id": "study-1", "start_date": "2026/11/20/18/00", "end_date": "2026/11/20/18/10",
             "topic": "A"},
            {"schedule_id": "study-2", "start_date": "2026/11/20/20/00", "end_date": "2026/11/20/20/30",
             "topic": "B"},
        ]
        availability = parse_availability_context({"friday": [{"start": "19:00", "end": "20:30"}]})
        plan = self.create(rows, availability=availability)
        context = {"exam_date": "2026/11/21/00/00", "keep_after_exam_ids": []}
        self.commit(self.batch(plan, **context))
        self.before = self.files()
        saved_plan = self.readback(plan)
        automatic = {"mode": "automatic_preview", "schedule_csv_file": plan,
                     "base_revision": saved_plan["revision"], "schedule_id": "study-1"}
        status, result = self.call("/schedules/adjust", automatic)
        self.assertEqual(status, 200, result)
        self.assertEqual(result["move"]["new_start_date"], "2026/11/20/19/50")

        preview = self.sources(("study-1", 10), identifier=plan)
        status, result = self.call("/schedules/adjust", preview)
        self.assertEqual(status, 200, result)
        self.assertEqual([(p["start_date"], p["end_date"]) for p in result["placements"]],
                         [("2026/11/20/19/50", "2026/11/20/20/00")])
        self.assertEqual(self.files(), self.before)
        placements = [{key: p[key] for key in ("schedule_id", "source_schedule_id", "start_date", "end_date")}
                      for p in result["placements"]]
        saved = self.commit(self.batch(plan, remaining={"replan_from": preview["replan_from"],
                                                         "sources": preview["sources"], "placements": placements}))
        self.assertEqual(self.readback(plan)["schedules"], saved["schedules"])
        self.assertEqual(saved["schedules"], result["schedules"])

    def test_automatic_move_warns_about_future_short_session_and_requires_confirmation(self):
        rows = [
            {"schedule_id": "study-1", "start_date": "2026/11/20/18/00", "end_date": "2026/11/20/20/00",
             "topic": "A"},
            {"schedule_id": "study-2", "start_date": "2026/11/20/20/00", "end_date": "2026/11/20/20/20",
             "topic": "B"},
        ]
        availability = parse_availability_context({"friday": [{"start": "18:00", "end": "20:20"},
                                                              {"start": "21:00", "end": "23:00"}]})
        plan = self.create(rows, availability=availability)
        self.commit(self.batch(plan, exam_date="2026/11/21/00/00"))
        self.before = self.files()
        preview = {"mode": "automatic_preview", "schedule_csv_file": plan,
                   "base_revision": self.readback(plan)["revision"], "schedule_id": "study-1"}
        legacy = {**preview, "mode": "automatic", "schedules": rows}
        del legacy["base_revision"]
        result = self.assert_rejected(legacy, 422, "INVALID_INPUT")
        self.assertIn("NOT_ENOUGH_TIME", result["error"]["message"])
        status, result = self.call("/schedules/adjust", preview)
        self.assertEqual(status, 200, result)
        self.assertEqual(result["shortened_sessions"], [{
            "start_date": "2026/11/20/20/00", "end_date": "2026/11/20/20/20", "duration_minutes": 20,
        }])
        request = self.batch(plan, moves=[result["move"]])
        self.assert_rejected(request, 422, "SHORT_STUDY_SESSION_CONFIRMATION_REQUIRED")

        original_now = self.now
        self.now = datetime(2026, 11, 20, 20, 21)
        status, past_preview = self.call("/schedules/adjust", preview)
        self.assertEqual(status, 200, past_preview)
        self.assertEqual(past_preview["shortened_sessions"], [])
        self.now = original_now

        self.assertEqual(self.files(), self.before)
        saved = self.commit({**request, "confirm_shortened_sessions": result["shortened_sessions"]})
        self.assertEqual(saved["schedules"], result["schedules"])
        self.assertEqual(self.readback(plan)["schedules"], saved["schedules"])
        self.assertIn(rows[1], saved["schedules"])

    def test_split_preview_uses_smaller_early_pieces_to_fit_all_minutes(self):
        window = [{"start": "21:00", "duration_minutes": 40}]
        context = {"exam_date": "2026/11/23/00/00", "availability_overrides": {},
                   "weekly_availability": {day: window for day in ("friday", "saturday", "sunday")}}
        preview = self.sources(("study-7", 90), **context)
        status, result = self.call("/schedules/adjust", preview)
        self.assertEqual(status, 200, result)
        self.assertEqual([(p["start_date"], p["end_date"]) for p in result["placements"]],
                         [(f"2026/11/{day}/21/00", f"2026/11/{day}/21/30") for day in (20, 21, 22)])
        self.assertEqual(self.files(), self.before)
        placements = [{key: p[key] for key in ("schedule_id", "source_schedule_id", "start_date", "end_date")}
                      for p in result["placements"]]
        saved = self.commit(self.commit_remaining(
            preview["sources"], placements, base_revision=result["revision"],
            keep_after_exam_ids=["study-5", "study-6"], **context))
        self.assertEqual(saved["schedules"], result["schedules"])
        self.assertEqual(self.readback()["schedules"], saved["schedules"])

    def test_split_preview_reports_shortened_session_and_batch_checks_exact_confirmation(self):
        original = [
            {"schedule_id": "study-1", "start_date": "2026/11/20/18/00", "end_date": "2026/11/20/20/00",
             "topic": "A"},
            {"schedule_id": "study-2", "start_date": "2026/11/20/20/00", "end_date": "2026/11/20/20/20",
             "topic": "B"},
        ]
        existing = parse_availability_context({"friday": [{"start": "18:00", "duration_minutes": 140}]})
        plan = self.create(original, availability=existing)
        self.before = self.files()
        context = {"exam_date": "2026/11/23/00/00", "availability_overrides": {}, "weekly_availability": {
            "saturday": [{"start": "21:00", "duration_minutes": 90}],
            "sunday": [{"start": "21:00", "duration_minutes": 30}],
        }}
        preview = self.sources(("study-1", 120), identifier=plan, **context)
        preview["replan_from"] = "2026/11/21/00/00"
        status, result = self.call("/schedules/adjust", preview)
        self.assertEqual(status, 200, result)
        self.assertEqual(result["shortened_sessions"], [{
            "start_date": "2026/11/20/20/00", "end_date": "2026/11/20/20/20", "duration_minutes": 20,
        }])
        self.assertEqual([(p["start_date"], p["end_date"]) for p in result["placements"]],
                         [("2026/11/21/21/00", "2026/11/21/22/30"), ("2026/11/22/21/00", "2026/11/22/21/30")])
        whole_preview = {**preview, "weekly_availability": {"saturday": [{"start": "21:00",
                                                                        "duration_minutes": 120}]}}
        status, whole = self.call("/schedules/adjust", whole_preview)
        self.assertEqual(status, 200, whole)
        self.assertEqual(len(whole["placements"]), 1)
        self.assertEqual(whole["shortened_sessions"], result["shortened_sessions"])
        self.assertEqual(self.files(), self.before)
        places = [{key: p[key] for key in ("schedule_id", "source_schedule_id", "start_date", "end_date")}
                  for p in result["placements"]]
        request = self.batch(plan, remaining={"replan_from": preview["replan_from"], "sources": preview["sources"],
                                              "placements": places}, **context)
        self.assert_rejected(request, 422, "SHORT_STUDY_SESSION_CONFIRMATION_REQUIRED")
        wrong = [{**result["shortened_sessions"][0], "duration_minutes": 21}]
        self.assert_rejected({**request, "confirm_shortened_sessions": wrong}, 422,
                             "SHORT_STUDY_SESSION_CONFIRMATION_REQUIRED")
        self.assertEqual(self.readback(plan)["schedules"], original)

        saved = self.commit({**request, "confirm_shortened_sessions": result["shortened_sessions"]})
        self.assertEqual(saved["schedules"], result["schedules"])
        self.assertEqual(self.readback(plan)["schedules"], saved["schedules"])

    def test_preview_splits_across_two_nights_and_saves_exact_placements(self):
        overnight = [{"start": "23:00", "duration_minutes": 90}]
        context = {"exam_date": "2026/11/23/00/00", "availability_overrides": {},
                   "weekly_availability": {"friday": overnight, "saturday": overnight}}
        payload = self.sources(("study-7", 120), **context)
        status, result = self.call("/schedules/adjust", payload)
        self.assertEqual(status, 200, result)
        self.assertEqual([(p["start_date"], p["end_date"]) for p in result["placements"]],
                         [("2026/11/20/23/00", "2026/11/21/00/30"),
                          ("2026/11/21/23/00", "2026/11/21/23/30")])
        self.assertEqual(self.files(), self.before)

        placements = [{key: p[key] for key in ("schedule_id", "source_schedule_id", "start_date", "end_date")}
                      for p in result["placements"]]
        saved = self.commit({
            "mode": "batch", "schedule_csv_file": self.identifier, "base_revision": result["revision"], **context,
            "keep_after_exam_ids": ["study-5", "study-6"],
            "remaining": {"replan_from": payload["replan_from"], "sources": payload["sources"],
                          "placements": placements},
        })
        self.assertEqual(saved["schedules"], result["schedules"])
        self.assertEqual(self.readback()["schedules"], saved["schedules"])

    def test_split_uses_overnight_window_already_open_at_replan_start(self):
        availability = {"friday": [{"start": "23:00", "duration_minutes": 90}],
                        "saturday": [{"start": "23:00", "duration_minutes": 90}]}
        payload = self.preview(sources=[{"schedule_id": "study-7", "remaining_minutes": 120}],
                               replan_from="2026/11/21/00/00", first_new_study_id="study-10",
                               exam_date="2026/11/23/00/00", weekly_availability=availability,
                               availability_overrides={})
        self.assertEqual(self.placed(payload), [("2026/11/21/00/00", "2026/11/21/00/30"),
                                               ("2026/11/21/23/00", "2026/11/22/00/30")])

    def test_not_enough_time_and_proposed_exam_bounds(self):
        result = self.assert_rejected(self.sources(("study-7", 120), exam_date="2026/11/21/00/00",
                                                   weekly_availability=batch_tests._every_day(30), availability_overrides={}),
                                      422, "INVALID_INPUT")
        self.assertIn("NOT_ENOUGH_TIME", result["error"]["message"])
        result = self.assert_rejected(self.sources(("study-7", 120), exam_date="2026/11/20/23/00"),
                                      422, "INVALID_INPUT")
        self.assertEqual(result["error"]["message"], "exam_date: must be after today's date in Korea")
        self.assertEqual(self.placed(self.sources(("study-6", 30), exam_date="2026/11/21/00/00")),
                         [("2026/11/20/19/00", "2026/11/20/19/30")])
        self.assertEqual(self.readback()["exam_date"], "2026/12/07/00/00")

    def test_invalid_sources_and_fields(self):
        for pairs, fields in (((("external-12345", 60),), {}), ((("study-99", 60),), {}),
                              ((("study-3", 60), ("study-3", 60)), {}), ((("study-3", 61),), {}),
                              ((("study-3", 0),), {}), ((("study-3", 60),), {"first_new_study_id": "study-7"}),
                              ((("study-3", 60),), {"moves": []}), ((("study-3", 60),), {"commit": False}),
                              ((("study-3", 60),), {"preparation_start": "2026/11/17/00/00"})):
            with self.subTest(pairs=pairs, fields=fields):
                payload = {**self.sources(*pairs), **fields}
                self.assert_rejected(payload, 422, "INVALID_INPUT")

    def test_foreign_and_contextless_plans(self):
        foreign = owner_store(self.plan_root, "fedcba9876543210" * 4).create(
            render_schedule_csv(parse_schedule_rows(ROWS)), EXAM)
        self.before = self.files()
        payload = {**self.sources(("study-3", 60)), "schedule_csv_file": foreign}
        self.assert_rejected(payload, 404, "PLAN_NOT_FOUND")
        legacy = self.store.create(render_schedule_csv(parse_schedule_rows(ROWS)), EXAM)
        self.before = self.files()
        result = self.assert_rejected(self.sources(("study-1", 60), identifier=legacy), 422, "INVALID_INPUT")
        self.assertEqual(result["error"]["message"], api_service.MISSING_STORED_CONTEXT)

    def commit_remaining(self, sources, placements, **fields):
        return {**self.batch(**fields), "remaining": {"replan_from": "2026/11/20/12/00", "sources": sources,
                                                       "placements": placements}}

    def test_commit_rules_for_started_sources_and_destinations(self):
        self.now = datetime(2026, 11, 21, 19, 30)  # study-3 started at 19:00; study-2 ended on 11/19.
        self.before = self.files()
        sources = [{"schedule_id": "study-3", "remaining_minutes": 60},
                   {"schedule_id": "study-2", "remaining_minutes": 60}]
        placements = [{"schedule_id": "study-3", "source_schedule_id": "study-3",
                       "start_date": "2026/11/25/20/00", "end_date": "2026/11/25/21/00"},
                      {"schedule_id": "study-12", "source_schedule_id": "study-2",
                       "start_date": "2026/11/26/19/00", "end_date": "2026/11/26/20/00"}]
        bad = [
            ([{**placements[0], "end_date": "2026/11/25/20/30"}, placements[1]], "INVALID_INPUT", None),
            ([placements[0], {**placements[1], "start_date": "2026/11/21/19/30", "end_date": "2026/11/21/20/30"}],
             "MANUAL_MOVE_IN_PAST", "study-12"),
            ([{**placements[0], "start_date": "2026/11/25/19/00", "end_date": "2026/11/25/20/00"}, placements[1]],
             "EXTERNAL_EVENT_OVERLAP", "study-3"),
            ([placements[0], {**placements[1], "schedule_id": "study-12", "end_date": "2026/11/26/19/20"},
              {**placements[1], "schedule_id": "study-13", "start_date": "2026/11/27/19/00",
               "end_date": "2026/11/27/19/40"}], "INVALID_INPUT", None),
        ]
        for chosen, code, schedule_id in bad:
            with self.subTest(code=code, chosen=chosen):
                payload = self.commit_remaining(sources, chosen, busy_intervals=[
                    {"start_date": "2026/11/25/19/00", "end_date": "2026/11/25/20/00"}])
                self.assert_rejected(payload, 422, code, schedule_id)
        result = self.commit(self.commit_remaining(sources, placements))
        ids = [row["schedule_id"] for row in result["schedules"]]
        self.assertEqual((ids.count("study-3"), "study-2" in ids, ids.count("study-12")), (1, False, 1))


if __name__ == "__main__":
    unittest.main()
