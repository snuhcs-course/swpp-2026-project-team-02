"""Controlled device fixture exercises the real API for each professional exam."""
import json
import unittest
from datetime import datetime
from urllib.error import HTTPError
from urllib.request import Request, urlopen

from scenarios.run_device_pass_fixture import device_pass_server
from license_planner.catalog import get_certification
from test_support.device_tokens import bearer


class ProfessionalDeviceFixtureTests(unittest.TestCase):
    def test_both_exams_generate_and_preview_changed_future_topics(self):
        now = datetime(2026, 12, 6, 12)
        for cert in ("real_estate_agent_first_exam", "housing_manager_assistant_first_exam"):
            with self.subTest(cert=cert), device_pass_server("professional-exam", now, certification_id=cert) as server:
                def call(path, payload=None):
                    request = Request(server.api_base_url + path,
                        data=json.dumps(payload).encode() if payload is not None else None,
                        headers={"Content-Type": "application/json", **bearer()})
                    try:
                        response = urlopen(request, timeout=10)
                    except HTTPError as error:
                        response = error
                    with response:
                        return response.status, json.loads(response.read())

                def results(questions):
                    return [{"problem_id": q["id"], "question": q["prompt"], "choices": q["choices"] | {"UNKNOWN": "모르겠음"},
                             "correct_answer": q["correct_answer"], "possible_score": q["possible_score"],
                             "user_answer": "UNKNOWN", "is_correct": False} for q in questions]

                onboarding = call(f"/certifications/{cert}/questions")[1]["questions"]
                weekly = {day: [{"start": "19:00", "duration_minutes": 90}] for day in
                          ("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")}
                payload = {"certification_id": cert, "preparation_start": "2026/12/07/00/00", "exam_date": "2026/12/21/00/00",
                           "self_assessment": "처음 공부합니다", "assessment_results": {"certification_id": cert, "results": results(onboarding)},
                           "study_days_per_week": 7, "weekly_availability": weekly, "availability_overrides": {}, "busy_schedules": []}
                wrong = payload | {"certification_id": "computer_specialist_level_2"}
                self.assertEqual(call("/study-plans", wrong)[0], 422)
                status, plan = call("/study-plans", payload)
                self.assertEqual(status, 200, plan)
                self.assertEqual({r["topic"] for r in plan["schedules"]}, set(get_certification(cert).topics))
                issued = call(f"/certifications/{cert}/reassessment-questions?attempt=1")[1]
                groups = issued["attempt"]["groups"]
                ids = {g["anchor_id"] for g in groups} | {g["easier_id"] for g in groups}
                answers = results([q for q in issued["questions"] if q["id"] in ids])
                adjustment = {"mode": "reassessment", "commit": False, "schedule_csv_file": plan["schedule_csv_file"],
                    "schedules": plan["schedules"], "weekly_availability": weekly, "availability_overrides": {},
                    "preparation_start": payload["preparation_start"], "exam_date": payload["exam_date"],
                    "replan_from": "2026/12/06/12/00", "keep_schedule_ids": [], "first_new_study_id": "study-9",
                    "assessment_results": {"certification_id": cert, "results": answers, "attempt_token": issued["attempt"]["attempt_token"]}}
                status, preview = call("/schedules/adjust", adjustment)
                self.assertEqual(status, 200, preview)
                self.assertTrue(preview["schedules"])
                self.assertNotEqual([r["topic"] for r in plan["schedules"]], [r["topic"] for r in preview["schedules"]])
